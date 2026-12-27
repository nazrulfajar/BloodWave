/* Stateful Opus decoding session for BloodWave streaming.
 * One decoder per call chain; packets are fed in file order and
 * decoded to interleaved signed 16-bit PCM at 48 kHz (Opus always
 * decodes at 48 kHz). The encoder lookahead (preskip from the
 * WebM OpusHead) is dropped from the first packet so output starts
 * at the true sample zero. Samples are copied out byte-exactly as
 * the decoder produced them; nothing here resamples or gains.
 *
 * The public API deliberately avoids mutable-slice out-params:
 * decode_packet stores its output in the session, and callers read
 * it back packed eight bytes at a time with bw_opus_read_word.
 *
 * Encoder entry points are stubbed with OPUS_UNIMPLEMENTED so the
 * encoder translation unit (and its analysis dependency) is not
 * linked at all: opus.c's API wrappers reference them, and the
 * decoder path never calls them. This also keeps GPL-adjacent
 * encoder analysis code out of the build.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <opus.h>
#include "vendor/opus/src/opus_private.h"

typedef struct {
    OpusDecoder *dec;
    uint32_t channels;
    uint64_t preskip_left;
    opus_int16 *scratch; /* 5760 samples per channel, max packet */
    opus_int16 *last;    /* most recently decoded packet samples */
    uint64_t last_frames;
} BwOpus;

int64_t bw_opus_create(uint64_t channels_u, uint64_t preskip_u, uint64_t *out_handle) {
    uint32_t channels = (uint32_t)channels_u;
    if (!out_handle || channels == 0 || channels > 8) return -1;
    BwOpus *s = (BwOpus *)calloc(1, sizeof(BwOpus));
    if (!s) return -2;
    int err = 0;
    s->dec = opus_decoder_create(48000, (int)channels, &err);
    if (!s->dec || err != OPUS_OK) { free(s); return -3; }
    s->scratch = (opus_int16 *)malloc(5760u * 8u * sizeof(opus_int16));
    s->last = (opus_int16 *)malloc(5760u * 8u * sizeof(opus_int16));
    if (!s->scratch || !s->last) {
        opus_decoder_destroy(s->dec);
        free(s->scratch);
        free(s->last);
        free(s);
        return -4;
    }
    s->channels = channels;
    s->preskip_left = preskip_u;
    *out_handle = (uint64_t)(uintptr_t)s;
    return 0;
}

/* Decodes one packet into the session buffer. Returns the number
 * of samples per channel available via bw_opus_read_word (after
 * preskip drop), or a negative error. */
int64_t bw_opus_decode_packet(uint64_t handle_u, const uint8_t *packet, uint64_t packet_len) {
    BwOpus *s = (BwOpus *)(uintptr_t)handle_u;
    if (!s || !s->dec || !packet) return -1;
    int frames = opus_decode(s->dec, packet, (opus_int32)packet_len, s->scratch, 5760, 0);
    if (frames < 0) return -10 + frames;
    uint64_t drop = 0;
    if (s->preskip_left > 0) {
        drop = s->preskip_left < (uint64_t)frames ? s->preskip_left : (uint64_t)frames;
        s->preskip_left -= drop;
    }
    uint64_t keep = (uint64_t)frames - drop;
    if (keep > 0) {
        memcpy(s->last, s->scratch + drop * s->channels,
               (size_t)(keep * s->channels) * sizeof(opus_int16));
    }
    s->last_frames = keep;
    return (int64_t)keep;
}

/* Reads eight bytes of the last decoded packet at a byte offset,
 * little-endian packed, zero-padded past the end. */
uint64_t bw_opus_read_word(uint64_t handle_u, uint64_t byte_offset) {
    BwOpus *s = (BwOpus *)(uintptr_t)handle_u;
    uint64_t out = 0;
    if (!s || !s->last) return 0;
    uint64_t total = s->last_frames * s->channels * 2u;
    if (byte_offset >= total) return 0;
    uint64_t avail = total - byte_offset;
    uint64_t n = avail < 8 ? avail : 8;
    uint8_t tmp[8];
    memset(tmp, 0, sizeof(tmp));
    memcpy(tmp, (uint8_t *)s->last + byte_offset, (size_t)n);
    memcpy(&out, tmp, 8);
    return out;
}

int64_t bw_opus_free(uint64_t handle_u) {
    BwOpus *s = (BwOpus *)(uintptr_t)handle_u;
    if (!s) return -1;
    if (s->dec) opus_decoder_destroy(s->dec);
    free(s->scratch);
    free(s->last);
    free(s);
    return 0;
}

/* --- Encoder stubs: this build decodes only. --- */

OpusEncoder *opus_encoder_create(opus_int32 Fs, int channels, int application, int *error) {
    (void)Fs; (void)channels; (void)application;
    if (error) *error = OPUS_UNIMPLEMENTED;
    return NULL;
}

void opus_encoder_destroy(OpusEncoder *st) {
    (void)st;
}

int opus_encoder_get_size(int channels) {
    (void)channels;
    return 0;
}

int opus_encoder_init(OpusEncoder *st, opus_int32 Fs, int channels, int application) {
    (void)st; (void)Fs; (void)channels; (void)application;
    return OPUS_UNIMPLEMENTED;
}

int opus_encoder_ctl(OpusEncoder *st, int request, ...) {
    (void)st; (void)request;
    return OPUS_UNIMPLEMENTED;
}

void downmix_float(const void *_x, opus_val32 *sub, int subframe, int offset, int c1, int c2, int C) {
    (void)_x; (void)sub; (void)subframe; (void)offset; (void)c1; (void)c2; (void)C;
}

void downmix_int(const void *_x, opus_val32 *sub, int subframe, int offset, int c1, int c2, int C) {
    (void)_x; (void)sub; (void)subframe; (void)offset; (void)c1; (void)c2; (void)C;
}

void downmix_int24(const void *_x, opus_val32 *sub, int subframe, int offset, int c1, int c2, int C) {
    (void)_x; (void)sub; (void)subframe; (void)offset; (void)c1; (void)c2; (void)C;
}

opus_int32 frame_size_select(int application, opus_int32 frame_size, int variable_duration, opus_int32 Fs) {
    (void)application; (void)variable_duration; (void)Fs;
    return frame_size;
}

opus_int32 opus_encode_native(OpusEncoder *st, const opus_res *pcm, int frame_size,
                              unsigned char *data, opus_int32 out_data_bytes, int lsb_depth,
                              const void *analysis_pcm, opus_int32 analysis_size, int c1, int c2,
                              int analysis_channels, downmix_func downmix, int float_api) {
    (void)st; (void)pcm; (void)frame_size; (void)data; (void)out_data_bytes;
    (void)lsb_depth; (void)analysis_pcm; (void)analysis_size; (void)c1; (void)c2;
    (void)analysis_channels; (void)downmix; (void)float_api;
    return OPUS_UNIMPLEMENTED;
}