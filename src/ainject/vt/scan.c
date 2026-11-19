/* 只读侦察：在 audioserver 里找 AudioPolicyManager 对象的 vtable 与实例地址 */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <unistd.h>
#include <fcntl.h>
#include <pthread.h>

#define LIB "libaudiopolicymanagerdefault.so"
#define FN_OFF 0x8a390UL
#define LOG "/data/misc/audioserver/aegis_vt.log"

static int fd = -1;
static void w(const char *s) { if (fd >= 0) { ssize_t n = write(fd, s, strlen(s)); (void)n; } }
static void wh(uint64_t v) { char b[24]; int i = 22; b[23] = 0; b[0]='0'; b[1]='x';
    if (!v) { b[2]='0'; w(b); return; }
    while (v && i > 1) { unsigned d = (unsigned)(v & 0xf); b[i--] = (char)(d<10?'0'+d:'a'+d-10); v >>= 4; }
    w(b + i + 1); }
static void wn(unsigned v) { char b[16]; int i=15; b[15]=0; if(!v){ b[14]='0'; w(b+14); return; }
    while (v && i>0) { b[--i] = (char)('0'+v%10); v/=10; } w(b+i); }

typedef struct { uint64_t lo, hi; } rng;

static int ranges(rng *r, int max) {
    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) return 0;
    char line[512]; int n = 0;
    while (fgets(line, sizeof line, f) && n < max) {
        uint64_t a, b; char perms[8] = {0}, path[256] = {0};
        if (sscanf(line, "%lx-%lx %7s %*s %*s %*s %255[^\n]", &a, &b, perms, path) < 3) continue;
        if (perms[0] != 'r' || perms[1] != 'w') continue;      /* 只要可读写段 */
        if (strstr(path, "aegis")) continue;                    /* 跳过我们自己 */
        r[n].lo = a; r[n].hi = b; n++;
    }
    fclose(f);
    return n;
}

static uint64_t libbase(void) {
    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) return 0;
    char line[512]; uint64_t best = 0;
    while (fgets(line, sizeof line, f)) {
        uint64_t a; char path[256] = {0};
        if (sscanf(line, "%lx-%*x %*s %*s %*s %*s %255[^\n]", &a, path) < 2) continue;
        if (strstr(path, LIB) && (!best || a < best)) best = a;
    }
    fclose(f);
    return best;
}

static void *worker(void *arg) {
    (void)arg;
    uint64_t base = libbase();
    w("\n---- vtable 侦察 ----\nlib base "); wh(base); w("\n");
    if (!base) { w("没找到库\n"); return NULL; }
    uint64_t fn = base + FN_OFF;
    w("getOutputForAttr "); wh(fn); w("\n");

    static rng rs[256];
    int nr = ranges(rs, 256);
    w("可读写段 "); wn((unsigned)nr); w(" 个\n");

    int vt = 0, obj = 0;
    for (int i = 0; i < nr; i++) {
        uint64_t *p = (uint64_t *)rs[i].lo;
        uint64_t *e = (uint64_t *)rs[i].hi;
        for (; p + 1 <= e; p++) {
            if (*p != fn) continue;
            uint64_t slot = (uint64_t)p;
            vt++;
            if (vt <= 8) { w("  可能是 vtable 槽: "); wh(slot); w("\n"); }
            /* 这个槽的地址往前 16 个 qword 起算的 vtable 基址附近，搜谁指向它 */
            for (int j = 0; j < nr; j++) {
                uint64_t *q = (uint64_t *)rs[j].lo;
                uint64_t *qe = (uint64_t *)rs[j].hi;
                for (; q + 1 <= qe; q++) {
                    if (*q != slot) continue;
                    obj++;
                    if (obj <= 8) { w("    可能是对象 vptr: "); wh((uint64_t)q); w("\n"); }
                }
            }
        }
    }
    w("vtable 槽命中 "); wn((unsigned)vt); w("；对象 vptr 命中 "); wn((unsigned)obj); w("\n");
    w("---- 完 ----\n");
    return NULL;
}

__attribute__((constructor)) static void init(void) {
    fd = open(LOG, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd < 0) return;
    w("\n== scan loaded ==\n");
    pthread_t t;
    if (pthread_create(&t, NULL, worker, NULL) == 0) pthread_detach(t);
}
