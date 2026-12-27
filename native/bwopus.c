/* Stateful Opus decoding session for BloodWave streaming.
 * One decoder per call chain; packets are fed in file order and
 * decoded to interleaved signed 16-bit PCM at 48 kHz (Opus always
 * decodes at 48 kHz). The encoder lookahead (preskip from the
 * WebM OpusHead) is dropped from the first packet so output starts
 * at the true sample zero. Samples are copied out byte-exactly as
 * the decoder produced them; nothing here resamples or gains.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <opus.h>

typedef struct {
    OpusDecoder *dec;
    uint32_t channels;
    uint64_t preskip_left;
    opus_int16 *scratch; /* 5760 samples per channel, max packet */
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
    if (!s->scratch) { opus_decoder_destroy(s->dec); free(s); return -4; }
    s->channels = channels;
    s->preskip_left = preskip_u;
    *out_handle = (uint64_t)(uintptr_t)s;
    return 0;
}

/* Decodes one packet into out_pcm (interleaved s16le). Returns the
 * number of samples per channel written (after preskip drop), or a
 * negative error. out_cap is the capacity of out_pcm in bytes. */
int64_t bw_opus_decode_packet(uint64_t handle_u, const uint8_t *packet, uint64_t packet_len,
                              uint8_t *out_pcm, uint64_t out_cap) {
    BwOpus *s = (BwOpus *)(uintptr_t)handle_u;
    if (!s || !s->dec || !out_pcm) return -1;
    int frames = opus_decode(s->dec, packet, (opus_int32)packet_len, s->scratch, 5760, 0);
    if (frames < 0) return -10 + frames;
    uint64_t drop = 0;
    if (s->preskip_left > 0) {
        drop = s->preskip_left < (uint64_t)frames ? s->preskip_left : (uint64_t)frames;
        s->preskip_left -= drop;
    }
    uint64_t keep = (uint64_t)frames - drop;
    uint64_t bytes = keep * s->channels * 2u;
    if (bytes > out_cap) return -2;
    if (keep > 0) {
        memcpy(out_pcm, (uint8_t *)(s->scratch + drop * s->channels), (size_t)bytes);
    }
    return (int64_t)keep;
}

int64_t bw_opus_free(uint64_t handle_u) {
    BwOpus *s = (BwOpus *)(uintptr_t)handle_u;
    if (!s) return -1;
    if (s->dec) opus_decoder_destroy(s->dec);
    free(s->scratch);
    free(s);
    return 0;
}