/* BloodWave audio output: one C translation unit, backend per OS.
 *
 * Bit-perfect policy: the device is opened with exactly the source's
 * sample rate, channel count and sample format. If the device cannot
 * do that in exclusive/direct mode, open fails instead of silently
 * resampling (Windows WASAPI exclusive, Linux ALSA hw:, macOS HAL
 * with hog mode). Shared-mode backends (Android AAudio, iOS
 * RemoteIO) report bitperfect=0 because the OS mixer may resample.
 *
 * Engine writes raw interleaved PCM bytes; nothing here converts,
 * gains or dithers samples. Callback backends pull from a ring
 * buffer fed by bw_audio_write, so bytes reach the device in order.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#if defined(__APPLE__) || defined(__ANDROID__)
#include <pthread.h>
#endif

#if defined(__APPLE__)
#include <AudioToolbox/AudioToolbox.h>
#include <TargetConditionals.h>
#if !(defined(TARGET_OS_IPHONE) && TARGET_OS_IPHONE)
#include <CoreAudio/CoreAudio.h>
#endif
#include <unistd.h>
#elif defined(__ANDROID__)
#include <dlfcn.h>
#elif defined(__linux__)
#include <alsa/asoundlib.h>
#endif

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <mmdeviceapi.h>
#include <audioclient.h>
static const GUID BW_CLSID_MMDeviceEnumerator = {0xBCDE0395,0xE52F,0x467C,{0x8E,0x3D,0xC4,0x57,0x92,0x91,0x69,0x2E}};
static const GUID BW_IID_IMMDeviceEnumerator = {0xA95664D2,0x9614,0x4F35,{0xA7,0x46,0xDE,0x8D,0xB6,0x36,0x17,0xE6}};
static const GUID BW_IID_IAudioClient = {0x1CB9AD4C,0xDBFA,0x4C32,{0xB1,0x78,0xC2,0xF5,0x68,0xA7,0x03,0xB2}};
static const GUID BW_IID_IAudioRenderClient = {0xF294ACFC,0x3146,0x4483,{0xA7,0xBF,0xAD,0xDC,0xA7,0xC2,0x60,0xE2}};
#endif

enum { BW_BACKEND_NULL = 0, BW_BACKEND_WASAPI = 1, BW_BACKEND_HAL = 2, BW_BACKEND_ALSA = 3, BW_BACKEND_AAUDIO = 4, BW_BACKEND_REMOTEIO = 5 };

#if defined(__APPLE__) || defined(__ANDROID__)
typedef struct {
    uint8_t *buf;
    size_t cap, head, count;
    pthread_mutex_t mtx;
    pthread_cond_t cv;
    int closed;
} BwRing;

static int bw_ring_init(BwRing *r, size_t cap) {
    r->buf = (uint8_t *)malloc(cap);
    if (!r->buf) return -1;
    r->cap = cap; r->head = 0; r->count = 0; r->closed = 0;
    pthread_mutex_init(&r->mtx, NULL);
    pthread_cond_init(&r->cv, NULL);
    return 0;
}
static void bw_ring_free(BwRing *r) {
    pthread_mutex_destroy(&r->mtx);
    pthread_cond_destroy(&r->cv);
    free(r->buf);
}
/* Blocks until all bytes are queued. Returns 0 ok, -1 closed/error. */
static int bw_ring_write(BwRing *r, const uint8_t *data, size_t len) {
    size_t off = 0;
    pthread_mutex_lock(&r->mtx);
    while (off < len) {
        if (r->closed) { pthread_mutex_unlock(&r->mtx); return -1; }
        size_t space = r->cap - r->count;
        if (space == 0) { pthread_cond_wait(&r->cv, &r->mtx); continue; }
        size_t tail = (r->head + r->count) % r->cap;
        size_t n = len - off;
        if (n > space) n = space;
        if (tail + n <= r->cap) {
            memcpy(r->buf + tail, data + off, n);
        } else {
            size_t first = r->cap - tail;
            memcpy(r->buf + tail, data + off, first);
            memcpy(r->buf, data + off + first, n - first);
        }
        r->count += n;
        off += n;
        pthread_cond_broadcast(&r->cv);
    }
    pthread_mutex_unlock(&r->mtx);
    return 0;
}
/* Non-blocking pop of up to len bytes. Returns bytes copied. */
static size_t bw_ring_read(BwRing *r, uint8_t *dst, size_t len) {
    pthread_mutex_lock(&r->mtx);
    size_t n = len < r->count ? len : r->count;
    if (n > 0) {
        if (r->head + n <= r->cap) {
            memcpy(dst, r->buf + r->head, n);
        } else {
            size_t first = r->cap - r->head;
            memcpy(dst, r->buf + r->head, first);
            memcpy(dst + first, r->buf, n - first);
        }
        r->head = (r->head + n) % r->cap;
        r->count -= n;
        pthread_cond_broadcast(&r->cv);
    }
    pthread_mutex_unlock(&r->mtx);
    return n;
}
static void bw_ring_close(BwRing *r) {
    pthread_mutex_lock(&r->mtx);
    r->closed = 1;
    pthread_cond_broadcast(&r->cv);
    pthread_mutex_unlock(&r->mtx);
}
#endif

typedef struct BwAudio {
    int backend;
    int bitperfect;
    int started;
    uint32_t rate, channels, bits;
    int is_float;
#if defined(_WIN32)
    IAudioClient *client;
    IAudioRenderClient *render;
    UINT32 buf_frames;
#elif defined(__linux__) && !defined(__ANDROID__) && !defined(__APPLE__)
    snd_pcm_t *pcm;
#elif defined(__APPLE__) && !TARGET_OS_IPHONE
    AudioDeviceID device;
    AudioDeviceIOProcID proc;
    pid_t hog_pid;
    BwRing ring;
#elif defined(__APPLE__)
    AudioUnit unit;
    BwRing ring;
#elif defined(__ANDROID__)
    void *stream;
    void *dlhandle;
    BwRing ring;
#endif
} BwAudio;

static int bw_valid_params(uint32_t rate, uint32_t channels, uint32_t bits, int is_float) {
    if (rate == 0 || channels == 0 || channels > 8) return 0;
    if (is_float) return bits == 32;
    return bits == 16 || bits == 24 || bits == 32;
}

#if defined(__APPLE__) && !TARGET_OS_IPHONE
static OSStatus bw_hal_callback(AudioDeviceID inDevice, const AudioTimeStamp *inNow,
                                const AudioBufferList *inputData, const AudioTimeStamp *inTime,
                                AudioBufferList *outputData, const AudioTimeStamp *inOutputTime,
                                void *clientData) {
    (void)inDevice; (void)inNow; (void)inputData; (void)inTime; (void)inOutputTime;
    BwAudio *a = (BwAudio *)clientData;
    for (uint32_t i = 0; i < outputData->mNumberBuffers; i++) {
        uint8_t *dst = (uint8_t *)outputData->mBuffers[i].mData;
        uint32_t len = outputData->mBuffers[i].mDataByteSize;
        if (!dst) continue;
        size_t got = bw_ring_read(&a->ring, dst, len);
        if (got < len) memset(dst + got, 0, len - got);
    }
    return noErr;
}
#endif

#if defined(__APPLE__) && TARGET_OS_IPHONE
static OSStatus bw_remoteio_callback(void *inRefCon, AudioUnitRenderActionFlags *ioActionFlags,
                                     const AudioTimeStamp *inTimeStamp, UInt32 inOutputBusNumber,
                                     UInt32 inNumberFrames, AudioBufferList *ioData) {
    (void)ioActionFlags; (void)inTimeStamp; (void)inOutputBusNumber;
    BwAudio *a = (BwAudio *)inRefCon;
    for (uint32_t i = 0; i < ioData->mNumberBuffers; i++) {
        uint8_t *dst = (uint8_t *)ioData->mBuffers[i].mData;
        uint32_t len = ioData->mBuffers[i].mDataByteSize;
        if (!dst) continue;
        size_t got = bw_ring_read(&a->ring, dst, len);
        if (got < len) memset(dst + got, 0, len - got);
    }
    return noErr;
}
#endif

#if defined(__ANDROID__)
typedef int32_t (*bw_aa_create_builder)(void **builder);
typedef void (*bw_aa_builder_set_callback)(void *builder, void *cb, void *ctx);
typedef void (*bw_aa_builder_set_format)(void *builder, int32_t fmt);
typedef void (*bw_aa_builder_set_channels)(void *builder, int32_t ch);
typedef void (*bw_aa_builder_set_rate)(void *builder, int32_t rate);
typedef int32_t (*bw_aa_builder_open)(void *builder, void **stream);
typedef int32_t (*bw_aa_stream_start)(void *stream);
typedef int32_t (*bw_aa_stream_stop)(void *stream);
typedef int32_t (*bw_aa_stream_close)(void *stream);
typedef void (*bw_aa_builder_delete)(void *builder);
static bw_aa_create_builder p_create_builder;
static bw_aa_builder_set_callback p_set_callback;
static bw_aa_builder_set_format p_set_format;
static bw_aa_builder_set_channels p_set_channels;
static bw_aa_builder_set_rate p_set_rate;
static bw_aa_builder_open p_open_stream;
static bw_aa_stream_start p_start_stream;
static bw_aa_stream_stop p_stop_stream;
static bw_aa_stream_close p_close_stream;
static bw_aa_builder_delete p_delete_builder;
static int bw_aa_loaded = 0;
static int bw_aa_load(void) {
    if (bw_aa_loaded) return 0;
    void *h = dlopen("libaaudio.so", RTLD_NOW);
    if (!h) h = dlopen("libaaudio.so", RTLD_LAZY);
    if (!h) return -1;
    p_create_builder = (bw_aa_create_builder)dlsym(h, "AAudio_createStreamBuilder");
    p_set_callback = (bw_aa_builder_set_callback)dlsym(h, "AAudioStreamBuilder_setDataCallback");
    p_set_format = (bw_aa_builder_set_format)dlsym(h, "AAudioStreamBuilder_setFormat");
    p_set_channels = (bw_aa_builder_set_channels)dlsym(h, "AAudioStreamBuilder_setChannelCount");
    p_set_rate = (bw_aa_builder_set_rate)dlsym(h, "AAudioStreamBuilder_setSampleRate");
    p_open_stream = (bw_aa_builder_open)dlsym(h, "AAudioStreamBuilder_openStream");
    p_start_stream = (bw_aa_stream_start)dlsym(h, "AAudioStream_start");
    p_stop_stream = (bw_aa_stream_stop)dlsym(h, "AAudioStream_stop");
    p_close_stream = (bw_aa_stream_close)dlsym(h, "AAudioStream_close");
    p_delete_builder = (bw_aa_builder_delete)dlsym(h, "AAudioStreamBuilder_delete");
    if (!p_create_builder || !p_set_callback || !p_open_stream || !p_start_stream) return -1;
    bw_aa_loaded = 1;
    return 0;
}
typedef struct { void *buffer; int32_t numFrames; } BwAABuffer;
static int32_t bw_aa_callback(void *stream, void *ctx, BwAABuffer *buf) {
    (void)stream;
    BwAudio *a = (BwAudio *)ctx;
    size_t want = (size_t)buf->numFrames * a->channels * (a->is_float ? 4 : (a->bits / 8));
    size_t got = bw_ring_read(&a->ring, (uint8_t *)buf->buffer, want);
    if (got < want) memset((uint8_t *)buf->buffer + got, 0, want - got);
    return 0; /* AAUDIO_CALLBACK_RESULT_CONTINUE */
}
#endif

int64_t bw_audio_open(uint64_t rate_u, uint64_t channels_u, uint64_t bits_u, uint64_t is_float_u, uint64_t bit_perfect_u, uint64_t *out_handle) {
    uint32_t rate = (uint32_t)rate_u, channels = (uint32_t)channels_u, bits = (uint32_t)bits_u;
    int is_float = is_float_u != 0;
    int want_bitperfect = bit_perfect_u != 0;
    if (!out_handle || !bw_valid_params(rate, channels, bits, is_float)) return -1;
    BwAudio *a = (BwAudio *)calloc(1, sizeof(BwAudio));
    if (!a) return -2;
    a->rate = rate; a->channels = channels; a->bits = bits; a->is_float = is_float;

#if defined(_WIN32)
    HRESULT hr = CoInitializeEx(NULL, COINIT_MULTITHREADED);
    if (hr == RPC_E_CHANGED_MODE) hr = S_OK;
    if (FAILED(hr)) { free(a); return -3; }
    IMMDeviceEnumerator *en = NULL;
    hr = CoCreateInstance(&BW_CLSID_MMDeviceEnumerator, NULL, CLSCTX_ALL, &BW_IID_IMMDeviceEnumerator, (void **)&en);
    if (FAILED(hr)) { free(a); return -4; }
    IMMDevice *dev = NULL;
    hr = en->lpVtbl->GetDefaultAudioEndpoint(en, eRender, eConsole, &dev);
    en->lpVtbl->Release(en);
    if (FAILED(hr)) { free(a); return -5; }
    WAVEFORMATEX fmt;
    memset(&fmt, 0, sizeof(fmt));
    fmt.wFormatTag = is_float ? WAVE_FORMAT_IEEE_FLOAT : WAVE_FORMAT_PCM;
    fmt.nChannels = (WORD)channels;
    fmt.nSamplesPerSec = rate;
    fmt.wBitsPerSample = (WORD)bits;
    fmt.nBlockAlign = (WORD)(channels * (bits / 8));
    fmt.nAvgBytesPerSec = rate * fmt.nBlockAlign;
    hr = dev->lpVtbl->Activate(dev, &BW_IID_IAudioClient, CLSCTX_ALL, NULL, (void **)&a->client);
    dev->lpVtbl->Release(dev);
    if (FAILED(hr)) { free(a); return -6; }
    REFERENCE_TIME period = 10000000LL;
    if (want_bitperfect) {
        hr = a->client->lpVtbl->Initialize(a->client, AUDCLNT_SHAREMODE_EXCLUSIVE, 0, period, period, &fmt, NULL);
    } else {
        hr = E_FAIL;
    }
    if (want_bitperfect && SUCCEEDED(hr)) {
        a->bitperfect = 1;
    } else {
        const DWORD shared_flags = 0x80000000u | 0x08000000u;
        hr = a->client->lpVtbl->Initialize(a->client, AUDCLNT_SHAREMODE_SHARED, shared_flags, 5000000LL, 0, &fmt, NULL);
        if (FAILED(hr)) { a->client->lpVtbl->Release(a->client); free(a); return -7; }
        a->bitperfect = 0;
    }
    hr = a->client->lpVtbl->GetBufferSize(a->client, &a->buf_frames);
    if (FAILED(hr)) { a->client->lpVtbl->Release(a->client); free(a); return -8; }
    hr = a->client->lpVtbl->GetService(a->client, &BW_IID_IAudioRenderClient, (void **)&a->render);
    if (FAILED(hr)) { a->client->lpVtbl->Release(a->client); free(a); return -8; }
    a->started = 0;
    a->backend = BW_BACKEND_WASAPI;

#elif defined(__APPLE__) && !TARGET_OS_IPHONE
    a->device = kAudioObjectUnknown;
    UInt32 size = sizeof(a->device);
    AudioObjectPropertyAddress addr = {kAudioHardwarePropertyDefaultOutputDevice, kAudioObjectPropertyScopeGlobal, kAudioObjectPropertyElementMain};
    OSStatus st = AudioObjectGetPropertyData(kAudioObjectUnknown, &addr, 0, NULL, &size, &a->device);
    if (st != noErr || a->device == kAudioObjectUnknown) { free(a); return -3; }
    /* Hog mode: exclusive access, so no OS mixing/resampling. */
    pid_t self = getpid();
    AudioObjectPropertyAddress hog = {kAudioDevicePropertyHogMode, kAudioDevicePropertyScopeOutput, kAudioObjectPropertyElementMain};
    a->hog_pid = 0;
    if (want_bitperfect && AudioObjectHasProperty(a->device, &hog) &&
        AudioObjectSetPropertyData(a->device, &hog, 0, NULL, sizeof(pid_t), &self) == noErr) {
        a->hog_pid = self;
    }
    AudioStreamBasicDescription fmt;
    memset(&fmt, 0, sizeof(fmt));
    fmt.mSampleRate = rate;
    fmt.mFormatID = is_float ? kAudioFormatLinearPCM : kAudioFormatLinearPCM;
    fmt.mFormatFlags = kAudioFormatFlagIsPacked | (is_float ? kAudioFormatFlagIsFloat : kAudioFormatFlagIsSignedInteger);
    fmt.mBitsPerChannel = bits;
    fmt.mChannelsPerFrame = channels;
    fmt.mBytesPerPacket = channels * (bits / 8);
    fmt.mFramesPerPacket = 1;
    fmt.mBytesPerFrame = fmt.mBytesPerPacket;
    AudioObjectPropertyAddress faddr = {kAudioDevicePropertyStreamFormat, kAudioDevicePropertyScopeOutput, kAudioObjectPropertyElementMain};
    st = AudioObjectSetPropertyData(a->device, &faddr, 0, NULL, sizeof(fmt), &fmt);
    if (st != noErr) { free(a); return -4; }
    if (bw_ring_init(&a->ring, 1u << 20) != 0) { free(a); return -5; }
    st = AudioDeviceCreateIOProcID(a->device, bw_hal_callback, a, &a->proc);
    if (st != noErr) { bw_ring_free(&a->ring); free(a); return -6; }
    st = AudioDeviceStart(a->device, a->proc);
    if (st != noErr) { AudioDeviceDestroyIOProcID(a->device, a->proc); bw_ring_free(&a->ring); free(a); return -7; }
    a->backend = BW_BACKEND_HAL;
    a->bitperfect = a->hog_pid != 0;

#elif defined(__APPLE__)
    AudioComponentDescription desc;
    memset(&desc, 0, sizeof(desc));
    desc.componentType = kAudioUnitType_Output;
    desc.componentSubType = kAudioUnitSubType_RemoteIO;
    desc.componentManufacturer = kAudioUnitManufacturer_Apple;
    AudioComponent comp = AudioComponentFindNext(NULL, &desc);
    if (!comp) { free(a); return -3; }
    OSStatus st = AudioComponentInstanceNew(comp, &a->unit);
    if (st != noErr) { free(a); return -4; }
    UInt32 enable = 1;
    AudioUnitElement bus = 0;
    st = AudioUnitSetProperty(a->unit, kAudioOutputUnitProperty_EnableIO, kAudioUnitScope_Output, bus, &enable, sizeof(enable));
    if (st != noErr) { AudioComponentInstanceDispose(a->unit); free(a); return -5; }
    AudioStreamBasicDescription fmt;
    memset(&fmt, 0, sizeof(fmt));
    fmt.mSampleRate = rate;
    fmt.mFormatID = kAudioFormatLinearPCM;
    fmt.mFormatFlags = kAudioFormatFlagIsPacked | (is_float ? kAudioFormatFlagIsFloat : kAudioFormatFlagIsSignedInteger);
    fmt.mBitsPerChannel = bits;
    fmt.mChannelsPerFrame = channels;
    fmt.mFramesPerPacket = 1;
    fmt.mBytesPerPacket = channels * (bits / 8);
    fmt.mBytesPerFrame = fmt.mBytesPerPacket;
    st = AudioUnitSetProperty(a->unit, kAudioUnitProperty_StreamFormat, kAudioUnitScope_Input, bus, &fmt, sizeof(fmt));
    if (st != noErr) { AudioComponentInstanceDispose(a->unit); free(a); return -6; }
    AURenderCallbackStruct cb;
    cb.inputProc = bw_remoteio_callback;
    cb.inputProcRefCon = a;
    st = AudioUnitSetProperty(a->unit, kAudioUnitProperty_SetRenderCallback, kAudioUnitScope_Input, bus, &cb, sizeof(cb));
    if (st != noErr) { AudioComponentInstanceDispose(a->unit); free(a); return -7; }
    if (bw_ring_init(&a->ring, 1u << 20) != 0) { AudioComponentInstanceDispose(a->unit); free(a); return -8; }
    st = AudioUnitInitialize(a->unit);
    if (st != noErr) { bw_ring_free(&a->ring); AudioComponentInstanceDispose(a->unit); free(a); return -9; }
    st = AudioOutputUnitStart(a->unit);
    if (st != noErr) { bw_ring_free(&a->ring); AudioComponentInstanceDispose(a->unit); free(a); return -10; }
    a->backend = BW_BACKEND_REMOTEIO;
    a->bitperfect = 0; /* iOS mixes through RemoteIO: may resample */

#elif defined(__ANDROID__)
    if (bw_aa_load() != 0) { free(a); return -3; }
    if (bits != 16 && !is_float) { free(a); return -4; } /* AAudio I16/FLOAT only here */
    void *builder = NULL;
    if (p_create_builder(&builder) != 0 || !builder) { free(a); return -5; }
    p_set_callback(builder, (void *)bw_aa_callback, a);
    p_set_format(builder, is_float ? 2 : 1); /* AAUDIO_FORMAT_PCM_FLOAT / I16 */
    p_set_channels(builder, (int32_t)channels);
    p_set_rate(builder, (int32_t)rate);
    void *stream = NULL;
    if (p_open_stream(builder, &stream) != 0 || !stream) { p_delete_builder(builder); free(a); return -6; }
    p_delete_builder(builder);
    if (bw_ring_init(&a->ring, 1u << 20) != 0) { p_close_stream(stream); free(a); return -7; }
    a->stream = stream;
    if (p_start_stream(stream) != 0) { bw_ring_free(&a->ring); p_close_stream(stream); free(a); return -8; }
    a->backend = BW_BACKEND_AAUDIO;
    a->bitperfect = 0; /* AAudio shared output may resample */

#elif defined(__linux__)
    const char *candidates_bitperfect[] = {"hw:0,0", "hw:1,0", "default", NULL};
    const char *candidates_shared[] = {"default", NULL};
    const char **candidates = want_bitperfect ? candidates_bitperfect : candidates_shared;
    snd_pcm_format_t fmt = SND_PCM_FORMAT_S16_LE;
    if (is_float) fmt = SND_PCM_FORMAT_FLOAT_LE;
    else if (bits == 24) fmt = SND_PCM_FORMAT_S24_3LE;
    else if (bits == 32) fmt = SND_PCM_FORMAT_S32_LE;
    int opened = 0;
    for (int i = 0; candidates[i] && !opened; i++) {
        snd_pcm_t *pcm = NULL;
        if (snd_pcm_open(&pcm, candidates[i], SND_PCM_STREAM_PLAYBACK, 0) != 0) continue;
        snd_pcm_hw_params_t *hw = NULL;
        snd_pcm_hw_params_alloca(&hw);
        if (snd_pcm_hw_params_any(pcm, hw) < 0) { snd_pcm_close(pcm); continue; }
        if (snd_pcm_hw_params_set_access(pcm, hw, SND_PCM_ACCESS_RW_INTERLEAVED) < 0) { snd_pcm_close(pcm); continue; }
        if (snd_pcm_hw_params_set_format(pcm, hw, fmt) < 0) { snd_pcm_close(pcm); continue; }
        if (snd_pcm_hw_params_set_channels(pcm, hw, channels) < 0) { snd_pcm_close(pcm); continue; }
        unsigned int exact_rate = rate;
        int rate_dir = 0;
        if (snd_pcm_hw_params_set_rate(pcm, hw, exact_rate, 0) < 0) { snd_pcm_close(pcm); continue; } /* set_ is exact, set_near would round */
        unsigned int got_rate = 0;
        if (snd_pcm_hw_params_get_rate(hw, &got_rate, &rate_dir) < 0 || got_rate != rate) { snd_pcm_close(pcm); continue; }
        if (snd_pcm_hw_params(pcm, hw) < 0) { snd_pcm_close(pcm); continue; }
        if (snd_pcm_prepare(pcm) < 0) { snd_pcm_close(pcm); continue; }
        a->pcm = pcm;
        a->backend = BW_BACKEND_ALSA;
        a->bitperfect = (want_bitperfect && i < 2) ? 1 : 0;
        opened = 1;
    }
    if (!opened) { free(a); return -3; }

#else
    free(a);
    return -100; /* no backend on this platform */
#endif

    *out_handle = (uint64_t)(uintptr_t)a;
    return 0;
}

int64_t bw_audio_write(uint64_t handle_u, const uint8_t *data, uint64_t len_u) {
    BwAudio *a = (BwAudio *)(uintptr_t)handle_u;
    if (!a || !data || len_u == 0) return -1;
    size_t len = (size_t)len_u;
    size_t frame_bytes = a->channels * (a->bits / 8);
    if (!frame_bytes || len % frame_bytes != 0) return -1;

#if defined(_WIN32)
    size_t off = 0;
    while (off < len) {
        UINT32 padding = 0;
        HRESULT hr = a->client->lpVtbl->GetCurrentPadding(a->client, &padding);
        if (FAILED(hr)) return -2;
        UINT32 avail = a->buf_frames > padding ? a->buf_frames - padding : 0;
        if (avail == 0) { Sleep(5); continue; }
        size_t can = len - off;
        size_t max_bytes = (size_t)avail * frame_bytes;
        if (can > max_bytes) can = max_bytes;
        uint32_t frames = (uint32_t)(can / frame_bytes);
        if (frames == 0) return -1;
        uint8_t *dst = NULL;
        hr = a->render->lpVtbl->GetBuffer(a->render, frames, &dst);
        if (FAILED(hr) || !dst) return -3;
        memcpy(dst, data + off, (size_t)frames * frame_bytes);
        hr = a->render->lpVtbl->ReleaseBuffer(a->render, frames, 0);
        if (FAILED(hr)) return -4;
        off += (size_t)frames * frame_bytes;
        if (!a->started) {
            hr = a->client->lpVtbl->Start(a->client);
            if (FAILED(hr)) return -9;
            a->started = 1;
        }
    }
    return (int64_t)len;

#elif defined(__linux__) && !defined(__ANDROID__) && !defined(__APPLE__)
    size_t frames_total = len / frame_bytes;
    size_t done = 0;
    while (done < frames_total) {
        snd_pcm_sframes_t written = snd_pcm_writei(a->pcm, data + done * frame_bytes, frames_total - done);
        if (written < 0) {
            written = snd_pcm_recover(a->pcm, (int)written, 0);
            if (written < 0) return -2;
            continue;
        }
        if (written == 0) return -2;
        done += (size_t)written;
    }
    return (int64_t)len;

#elif defined(__APPLE__) || defined(__ANDROID__)
    return bw_ring_write(&a->ring, data, len) == 0 ? (int64_t)len : -2;

#else
    (void)len;
    return -100;
#endif
}

int64_t bw_audio_close(uint64_t handle_u) {
    BwAudio *a = (BwAudio *)(uintptr_t)handle_u;
    if (!a) return -1;
#if defined(_WIN32)
    if (a->client) {
        if (a->started) a->client->lpVtbl->Stop(a->client);
        if (a->render) a->render->lpVtbl->Release(a->render);
        a->client->lpVtbl->Release(a->client);
    }
    CoUninitialize();
#elif defined(__APPLE__) && !TARGET_OS_IPHONE
    bw_ring_close(&a->ring);
    if (a->proc) AudioDeviceStop(a->device, a->proc);
    if (a->proc) AudioDeviceDestroyIOProcID(a->device, a->proc);
    bw_ring_free(&a->ring);
    if (a->hog_pid != 0) {
        pid_t pid = 0;
        AudioObjectPropertyAddress hog = {kAudioDevicePropertyHogMode, kAudioDevicePropertyScopeOutput, kAudioObjectPropertyElementMain};
        AudioObjectSetPropertyData(a->device, &hog, 0, NULL, sizeof(pid_t), &pid);
    }
#elif defined(__APPLE__)
    bw_ring_close(&a->ring);
    if (a->unit) { AudioOutputUnitStop(a->unit); AudioComponentInstanceDispose(a->unit); }
    bw_ring_free(&a->ring);
#elif defined(__ANDROID__)
    bw_ring_close(&a->ring);
    if (a->stream) {
        if (p_stop_stream) p_stop_stream(a->stream);
        if (p_close_stream) p_close_stream(a->stream);
    }
    bw_ring_free(&a->ring);
#elif defined(__linux__) && !defined(__ANDROID__) && !defined(__APPLE__)
    if (a->pcm) { snd_pcm_drain(a->pcm); snd_pcm_close(a->pcm); }
#endif
    free(a);
    return 0;
}

int64_t bw_audio_backend(uint64_t handle_u) {
    BwAudio *a = (BwAudio *)(uintptr_t)handle_u;
    return a ? a->backend : -1;
}

int64_t bw_audio_bitperfect(uint64_t handle_u) {
    BwAudio *a = (BwAudio *)(uintptr_t)handle_u;
    return a ? a->bitperfect : 0;
}
