/* AegisCore native vtable hook
 * 只改数据：把 AudioPolicyManager 虚表里 getOutputForAttr 那一格换成我们的跳板，
 * 不动代码页 → 不会撞 BTI/PAC 的 SIGILL。
 */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <unistd.h>
#include <fcntl.h>
#include <pthread.h>

#define LIB   "libaudiopolicymanagerdefault.so"
#define FN_OFF 0x8a390UL
#define LOG   "/data/misc/audioserver/aegis_vt.log"
#define DRY   "/data/misc/audioserver/aegis_live"

static int fd = -1;
static unsigned g_hits;
__attribute__((visibility("hidden"))) uint64_t g_orig;

void aegis_stub(void) __attribute__((naked, visibility("hidden")));
void aegis_stub(void) {
    __asm__ volatile(
        ".inst 0xd503245f\n"        /* bti c：间接跳转进来必须的 */
        "cbz x1, 1f\n"
        "ldrb w9, [x1, #1]\n"       /* audio_attributes_t.usage */
        "cmp w9, #2\n"
        "b.ne 1f\n"
        "mov w9, #1\n"
        "strb w9, [x1, #1]\n"
        "1:\n"
        "adrp x16, g_orig\n"
        "ldr x16, [x16, #:lo12:g_orig]\n"
        "br x16\n");
}

static void w(const char *s) { if (fd >= 0) { ssize_t n = write(fd, s, strlen(s)); (void)n; } }
static void wh(uint64_t v) { char b[24]; int i = 22; b[23] = 0; b[0]='0'; b[1]='x';
    if (!v) { b[2]='0'; w(b); return; }
    while (v && i > 1) { unsigned d = (unsigned)(v & 0xf); b[i--] = (char)(d<10?'0'+d:'a'+d-10); v >>= 4; }
    w(b + i + 1); }
static void wn(unsigned v) { char b[16]; int i=15; b[15]=0; if(!v){ b[14]='0'; w(b+14); return; }
    while (v && i>0) { b[--i] = (char)('0'+v%10); v/=10; } w(b+i); }

static uint64_t base_of(const char *lib) {
    FILE *f = fopen("/proc/self/maps", "r"); if (!f) return 0;
    char line[512]; uint64_t best = 0;
    while (fgets(line, sizeof line, f)) {
        uint64_t a; char path[256] = {0};
        if (sscanf(line, "%lx-%*x %*s %*s %*s %*s %255[^\n]", &a, path) < 2) continue;
        if (strstr(path, lib) && (!best || a < best)) best = a;
    }
    fclose(f); return best;
}

static int region_of(uint64_t a, uint64_t *lo, uint64_t *hi, char *perms, size_t pn) {
    FILE *f = fopen("/proc/self/maps", "r"); if (!f) return 0;
    char line[512]; int ok = 0;
    while (fgets(line, sizeof line, f)) {
        uint64_t l, h; char p[8] = {0};
        if (sscanf(line, "%lx-%lx %7s", &l, &h, p) < 3) continue;
        if (a >= l && a < h) { *lo = l; *hi = h; snprintf(perms, pn, "%s", p); ok = 1; break; }
    }
    fclose(f); return ok;
}

static void patch_vt(uint64_t fn) {
    int dry = (access(DRY, F_OK) == 0);
    static char ranges[256][32];
    uint64_t lo[256], hi[256]; int nr = 0;
    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) { w("读 maps 失败\n"); return; }
    char line[512];
    while (fgets(line, sizeof line, f) && nr < 256) {
        uint64_t a, b; char perms[8] = {0}, path[256] = {0};
        if (sscanf(line, "%lx-%lx %7s %*s %*s %*s %255[^\n]", &a, &b, perms, path) < 3) continue;
        if (perms[0] != 'r' || perms[1] != 'w') continue;
        if (strstr(path, "aegis")) continue;
        lo[nr] = a; hi[nr] = b; nr++;
    }
    fclose(f);
    w("可写段 "); wn((unsigned)nr); w("\n");

    uint64_t stub = (uint64_t)&aegis_stub;
    w("跳板 "); wh(stub); w("  原函数 "); wh(fn); w(dry ? "  [dry]\n" : "  [真改]\n");

    int done = 0;
    for (int i = 0; i < nr; i++) {
        uint64_t *p = (uint64_t *)lo[i];
        uint64_t *e = (uint64_t *)hi[i];
        for (; p + 1 <= e; p++) {
            if (*p != fn) continue;
            w("找到虚表槽 "); wh((uint64_t)p); w("\n");
            if (dry) { done++; continue; }
            *p = stub;                    /* 只写数据，页本来就是 rw */
            __builtin___clear_cache((char *)p, (char *)(p + 1));
            if (*p == stub) { done++; w("  已替换 ✓\n"); }
            else w("  替换没生效\n");
        }
    }
    w("共替换 "); wn((unsigned)done); w(" 处\n");
}

static void *worker(void *arg) {
    (void)arg;
    uint64_t base = base_of(LIB);
    w("\n---- vtable hook ----\nlib base "); wh(base); w("\n");
    if (!base) { w("没找到库\n"); return NULL; }
    g_orig = base + FN_OFF;
    patch_vt(g_orig);
    w("---- 完 ----\n");
    return NULL;
}

__attribute__((constructor)) static void init(void) {
    fd = open(LOG, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd < 0) return;
    w("\n== vt loaded ==\n");
    pthread_t t;
    if (pthread_create(&t, NULL, worker, NULL) == 0) pthread_detach(t);
}
