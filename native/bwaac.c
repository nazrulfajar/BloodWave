/* Stateful AAC (ADTS) decoding session via vendored faad2.
 * Mirrors bw_opus.c: decode_frame stores s16 PCM in the session,
 * callers read it back packed eight bytes at a time. Output is
 * configured to FAAD_FMT_16BIT; format (rate/channels) is learned
 * from the first ADTS frame via NeAACDecInit. No resampling is
 * done here: SBR upsampling, if stream-signaled, is part of the
 * decoded output format reported by bw_aac_rate.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <neaacdec.h>

typedef struct {
    NeAACDecHandle dec;
    uint32_t channels;
    uint32_t rate;
    int inited;
    uint8_t *last;
    uint64_t last_bytes;
    uint64_t last_cap;
} BwAac;

int64_t bw_aac_create(uint64_t *out_handle) {
    if (!out_handle) return -1;
    BwAac *s = (BwAac *)calloc(1, sizeof(BwAac));
    if (!s) return -2;
    s->dec = NeAACDecOpen();
    if (!s->dec) { free(s); return -3; }
    NeAACDecConfigurationPtr cfg = NeAACDecGetCurrentConfiguration(s->dec);
    if (cfg) {
        cfg->outputFormat = FAAD_FMT_16BIT;
        NeAACDecSetConfiguration(s->dec, cfg);
    }
    *out_handle = (uint64_t)(uintptr_t)s;
    return 0;
}

/* Decodes one ADTS frame. Returns total samples across channels
 * (info.samples), or a negative error. */
int64_t bw_aac_decode_frame(uint64_t handle_u, const uint8_t *frame, uint64_t len_u) {
    BwAac *s = (BwAac *)(uintptr_t)handle_u;
    if (!s || !s->dec || !frame || len_u == 0) return -1;
    if (!s->inited) {
        unsigned long rate = 0;
        unsigned char channels = 0;
        NeAACDecInit(s->dec, (unsigned char *)frame, (unsigned long)len_u, &rate, &channels);
        if (rate == 0 || channels == 0) return -3;
        s->rate = (uint32_t)rate;
        s->channels = channels;
        s->inited = 1;
    }
    NeAACDecFrameInfo info;
    memset(&info, 0, sizeof(info));
    void *out = NeAACDecDecode(s->dec, &info, (unsigned char *)frame, (unsigned long)len_u);
    if (info.error) return -20 - (int64_t)info.error;
    if (info.samplerate) s->rate = (uint32_t)info.samplerate;
    if (info.channels) s->channels = info.channels;
    uint64_t bytes = (uint64_t)info.samples * 2u; /* FAAD_FMT_16BIT */
    s->last_bytes = 0;
    if (!out || bytes == 0) return (int64_t)info.samples;
    if (bytes > s->last_cap) {
        uint8_t *nb = (uint8_t *)realloc(s->last, (size_t)bytes);
        if (!nb) return -4;
        s->last = nb;
        s->last_cap = bytes;
    }
    memcpy(s->last, out, (size_t)bytes);
    s->last_bytes = bytes;
    return (int64_t)info.samples;
}

int64_t bw_aac_channels(uint64_t handle_u) {
    BwAac *s = (BwAac *)(uintptr_t)handle_u;
    return s ? (int64_t)s->channels : -1;
}

int64_t bw_aac_rate(uint64_t handle_u) {
    BwAac *s = (BwAac *)(uintptr_t)handle_u;
    return s ? (int64_t)s->rate : -1;
}

uint64_t bw_aac_read_word(uint64_t handle_u, uint64_t byte_offset) {
    BwAac *s = (BwAac *)(uintptr_t)handle_u;
    uint64_t out = 0;
    if (!s || !s->last) return 0;
    if (byte_offset >= s->last_bytes) return 0;
    uint64_t avail = s->last_bytes - byte_offset;
    uint64_t n = avail < 8 ? avail : 8;
    uint8_t tmp[8];
    memset(tmp, 0, sizeof(tmp));
    memcpy(tmp, s->last + byte_offset, (size_t)n);
    memcpy(&out, tmp, 8);
    return out;
}

int64_t bw_aac_free(uint64_t handle_u) {
    BwAac *s = (BwAac *)(uintptr_t)handle_u;
    if (!s) return -1;
    if (s->dec) NeAACDecClose(s->dec);
    free(s->last);
    free(s);
    return 0;
}