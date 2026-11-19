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

static void where(uint64_t a, const char *tag) {
    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) return;
    char line[512];
    while (fgets(line, sizeof line, f)) {
        uint64_t lo, hi; char perms[8] = {0};
        if (sscanf(line, "%lx-%lx %7s", &lo, &hi, perms) < 3) continue;
        if (a >= lo && a < hi) {
            w(tag); w(" "); wh(lo); w("-"); wh(hi); w(" "); w(perms);
            char *p = strchr(line, '/');
            if (p) { size_t n = strlen(p); if (n && p[n-1]=='\n') p[n-1]=0; w(" "); w(p); }
            w("\n"); break;
        }
    }
    fclose(f);
}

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

    uint64_t text_lo = 0, text_hi = 0;
    {
        FILE *f = fopen("/proc/self/maps", "r");
        if (f) {
            char line[512];
            while (fgets(line, sizeof line, f)) {
                uint64_t a, b; char path[256] = {0};
                if (sscanf(line, "%lx-%lx %*s %*s %*s %*s %255[^\n]", &a, &b, path) < 3) continue;
                if (!strstr(path, LIB)) continue;
                if (!text_lo || a < text_lo) text_lo = a;
                if (b > text_hi) text_hi = b;
            }
            fclose(f);
        }
    }
    w("库映射范围 "); wh(text_lo); w("-"); wh(text_hi); w("\n");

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
            if (vt <= 8) { w("  vtable 槽: "); wh(slot); w("\n"); where(slot, "    所在段:"); }
            /* 往前回溯，找这串函数指针的起点（表头） */
            uint64_t *q = p;
            int idx = 0;
            while (idx < 200 && q > (uint64_t *)rs[i].lo) {
                uint64_t prev = *(q - 1);
                if (prev < text_lo || prev >= text_hi) break;
                q--; idx++;
            }
            uint64_t base = (uint64_t)q;
            w("    表头 "); wh(base); w("  偏移槽位 "); wn((unsigned)idx); w("\n");
            /* 找谁把 vptr 指到这个表头 */
            int found = 0;
            for (int j = 0; j < nr && found < 6; j++) {
                uint64_t *o = (uint64_t *)rs[j].lo;
                uint64_t *oe = (uint64_t *)rs[j].hi;
                for (; o + 1 <= oe; o++) {
                    if (*o != base) continue;
                    found++; obj++;
                    w("    vptr 候选 "); wh((uint64_t)o); where((uint64_t)o, "      在:");
                    if (found >= 6) break;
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
