/* Bounded cross-thread job/result mailboxes for the desktop workers. */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
static SRWLOCK g_lock = SRWLOCK_INIT;
static void bw_lock(void) { AcquireSRWLockExclusive(&g_lock); }
static void bw_unlock(void) { ReleaseSRWLockExclusive(&g_lock); }
#else
#include <pthread.h>
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static void bw_lock(void) { pthread_mutex_lock(&g_lock); }
static void bw_unlock(void) { pthread_mutex_unlock(&g_lock); }
#endif

#define BW_CHANNELS 4
#define BW_RESULTS 16

typedef struct {
    uint64_t kind, gen, a, b, c;
    uint8_t *data;
    size_t len;
    int has;
} BwJob;

typedef struct {
    BwJob pending;
    BwJob working;
    BwJob shown;
    BwJob queue[BW_RESULTS];
    size_t head;
    size_t count;
} BwChannel;

static BwChannel g_channels[BW_CHANNELS];
static int g_stop = 0;

static void job_clear(BwJob *j) {
    free(j->data);
    memset(j, 0, sizeof(*j));
}

static int job_set(BwJob *j, uint64_t kind, uint64_t gen, uint64_t a, uint64_t b, uint64_t c, const uint8_t *data, size_t len) {
    uint8_t *copy = NULL;
    if (len > 0) {
        copy = (uint8_t *)malloc(len);
        if (!copy) return -1;
        if (data) memcpy(copy, data, len);
    }
    free(j->data);
    j->kind = kind;
    j->gen = gen;
    j->a = a;
    j->b = b;
    j->c = c;
    j->data = copy;
    j->len = len;
    j->has = 1;
    return 0;
}

static BwChannel *channel_at(uint64_t ch) {
    if (ch >= BW_CHANNELS) return NULL;
    return &g_channels[ch];
}

void bw_work_reset(void) {
    bw_lock();
    for (size_t i = 0; i < BW_CHANNELS; i++) {
        job_clear(&g_channels[i].pending);
        job_clear(&g_channels[i].working);
        job_clear(&g_channels[i].shown);
        for (size_t k = 0; k < BW_RESULTS; k++) job_clear(&g_channels[i].queue[k]);
        g_channels[i].head = 0;
        g_channels[i].count = 0;
    }
    g_stop = 0;
    bw_unlock();
}

int64_t bw_work_request_stop(void) {
    bw_lock();
    g_stop = 1;
    bw_unlock();
    return 0;
}

int64_t bw_work_should_stop(void) {
    int64_t stop;
    bw_lock();
    stop = g_stop;
    bw_unlock();
    return stop;
}

int64_t bw_work_submit(uint64_t ch, uint64_t kind, uint64_t gen, uint64_t a, uint64_t b, uint64_t c, const uint8_t *data, size_t len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0) { bw_unlock(); return -1; }
    int rc = job_set(&c0->pending, kind, gen, a, b, c, data, len);
    bw_unlock();
    return rc;
}

int64_t bw_work_take(uint64_t ch, uint64_t *kind, uint64_t *gen, uint64_t *a, uint64_t *b, uint64_t *c, uint64_t *len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0 || !c0->pending.has) { bw_unlock(); return 0; }
    job_clear(&c0->working);
    c0->working = c0->pending;
    c0->pending = (BwJob){0};
    if (kind) *kind = c0->working.kind;
    if (gen) *gen = c0->working.gen;
    if (a) *a = c0->working.a;
    if (b) *b = c0->working.b;
    if (c) *c = c0->working.c;
    if (len) *len = (uint64_t)c0->working.len;
    bw_unlock();
    return 1;
}

int64_t bw_work_read(uint64_t ch, uint8_t *out, size_t out_len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0 || !c0->working.has) { bw_unlock(); return -1; }
    size_t n = c0->working.len;
    if (n > out_len) n = out_len;
    if (n > 0 && out) memcpy(out, c0->working.data, n);
    bw_unlock();
    return (int64_t)n;
}

int64_t bw_work_done(uint64_t ch) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (c0) job_clear(&c0->working);
    bw_unlock();
    return 0;
}

int64_t bw_work_complete(uint64_t ch, uint64_t kind, uint64_t gen, uint64_t a, uint64_t b, uint64_t c, const uint8_t *data, size_t len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0) { bw_unlock(); return -1; }
    if (c0->count == BW_RESULTS) {
        job_clear(&c0->queue[c0->head]);
        c0->head = (c0->head + 1) % BW_RESULTS;
        c0->count--;
    }
    size_t slot = (c0->head + c0->count) % BW_RESULTS;
    if (job_set(&c0->queue[slot], kind, gen, a, b, c, data, len) != 0) { bw_unlock(); return -1; }
    c0->count++;
    bw_unlock();
    return 0;
}

int64_t bw_work_complete2(uint64_t ch, uint64_t kind, uint64_t gen, uint64_t a, uint64_t b, uint64_t c, const uint8_t *head, size_t head_len, const uint8_t *body, size_t body_len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0) { bw_unlock(); return -1; }
    if (c0->count == BW_RESULTS) {
        job_clear(&c0->queue[c0->head]);
        c0->head = (c0->head + 1) % BW_RESULTS;
        c0->count--;
    }
    size_t total = head_len + body_len;
    uint8_t *copy = NULL;
    if (total > 0) {
        copy = (uint8_t *)malloc(total);
        if (!copy) { bw_unlock(); return -1; }
        if (head_len > 0 && head) memcpy(copy, head, head_len);
        if (body_len > 0 && body) memcpy(copy + head_len, body, body_len);
    }
    size_t slot = (c0->head + c0->count) % BW_RESULTS;
    job_clear(&c0->queue[slot]);
    c0->queue[slot].kind = kind;
    c0->queue[slot].gen = gen;
    c0->queue[slot].a = a;
    c0->queue[slot].b = b;
    c0->queue[slot].c = c;
    c0->queue[slot].data = copy;
    c0->queue[slot].len = total;
    c0->queue[slot].has = 1;
    c0->count++;
    bw_unlock();
    return 0;
}

int64_t bw_work_poll(uint64_t ch, uint64_t *kind, uint64_t *gen, uint64_t *a, uint64_t *b, uint64_t *c, uint64_t *len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0) { bw_unlock(); return 0; }
    job_clear(&c0->shown);
    if (c0->count == 0) { bw_unlock(); return 0; }
    c0->shown = c0->queue[c0->head];
    c0->queue[c0->head] = (BwJob){0};
    c0->head = (c0->head + 1) % BW_RESULTS;
    c0->count--;
    if (kind) *kind = c0->shown.kind;
    if (gen) *gen = c0->shown.gen;
    if (a) *a = c0->shown.a;
    if (b) *b = c0->shown.b;
    if (c) *c = c0->shown.c;
    if (len) *len = (uint64_t)c0->shown.len;
    bw_unlock();
    return 1;
}

int64_t bw_work_read_result(uint64_t ch, uint8_t *out, size_t out_len) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (!c0 || !c0->shown.has) { bw_unlock(); return -1; }
    size_t n = c0->shown.len;
    if (n > out_len) n = out_len;
    if (n > 0 && out) memcpy(out, c0->shown.data, n);
    bw_unlock();
    return (int64_t)n;
}

int64_t bw_work_free_result(uint64_t ch) {
    bw_lock();
    BwChannel *c0 = channel_at(ch);
    if (c0) job_clear(&c0->shown);
    bw_unlock();
    return 0;
}
