/* AegisCore native audio hook
 * 在 audioserver 里把 USAGE_VOICE_COMMUNICATION(2) 的播放流改成 USAGE_MEDIA(1)，
 * 让通话声音留在 A2DP 通路上；对应"游戏开麦"效果。
 *
 * 稳定性设计（v7）：
 *  - 目标地址在构造函数里一次性读入内存（处理器里不做任何文件 IO / 字符串解析）
 *  - 处理器里只有：地址比较、process_vm_readv/writev、pc+=4、计数
 *  - 独立信号栈（sigaltstack），避免线程栈告警时二次崩
 *  - 日志只写前 20 条，手写十六进制，不用 snprintf
 */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <errno.h>
#include <sys/uio.h>
#include <ucontext.h>
#include <pthread.h>

#define LOG_PATH     "/data/misc/audioserver/aegis_hook.log"
#define TARGETS_PATH "/data/misc/audioserver/aegis_targets.txt"
#define DRY_PATH     "/data/misc/audioserver/aegis_dry"
#define ATTR_MIN     12
#define ATTR_MAX     512

static volatile uintptr_t g_t1, g_t2;
static volatile int g_dry;
static volatile unsigned g_hits, g_rewrote;
static int g_fd = -1;

/* ---- 极简输出（只用于构造期与少量命中） ---- */
static void wrs(const char *s) { if (g_fd >= 0) { ssize_t n = write(g_fd, s, strlen(s)); (void)n; } }
static void wrhex(uintptr_t v) {
    char b[20]; int i = 18; b[19] = 0;
    b[0] = '0'; b[1] = 'x';
    if (!v) { b[2] = '0'; wrs(b); return; }
    while (v && i > 1) { unsigned d = (unsigned)(v & 0xf); b[i--] = (char)(d < 10 ? '0' + d : 'a' + d - 10); v >>= 4; }
    wrs(b + i + 1);
}
static void wrnum(unsigned v) { char b[16]; int i = 15; b[15] = 0; if (!v) { b[14] = '0'; wrs(b + 14); return; } while (v && i > 0) { b[--i] = (char)('0' + v % 10); v /= 10; } wrs(b + i); }

/* ---- 参数校验：audio_attributes_t ---- */
static int looks_like(const unsigned char *p) {
    /* content_type 0..8 / usage 0..16 / source 0..16 / flags 低 16 位 */
    if (p[0] > 8) return 0;
    if (p[1] > 16) return 0;
    if (p[2] > 16) return 0;
    if (p[10] || p[11]) return 0;
    return 1;
}

static uintptr_t find_attr(void **regs, int n) {
    for (int i = 0; i < n; i++) {
        uintptr_t cand = (uintptr_t)regs[i];
        if (cand < 0x1000 || (cand & 3)) continue;
        unsigned char buf[ATTR_MAX];
        struct iovec l = { buf, sizeof buf }, r = { (void *)cand, ATTR_MIN };
        ssize_t got = process_vm_readv(getpid(), &l, 1, &r, 1, 0);
        if (got < ATTR_MIN) continue;
        if (!looks_like(buf)) continue;
        return cand;
    }
    return 0;
}

static void on_trap(int sig, siginfo_t *si, void *ucv) {
    (void)sig; (void)si;
    ucontext_t *uc = (ucontext_t *)ucv;
    uintptr_t pc = (uintptr_t)uc->uc_mcontext.pc;
    if (pc != g_t1 && pc != g_t2) return;          /* 不是我们下的点，交回系统 */

    uintptr_t *regs = uc->uc_mcontext.regs;
    uintptr_t at = find_attr((void **)(regs + 1), 5);   /* x1..x5 */
    if (at) {
        unsigned char usage = 0;
        struct iovec l = { &usage, 1 }, r = { (void *)(at + 1), 1 };
        if (process_vm_readv(getpid(), &l, 1, &r, 1, 0) == 1) {
            g_hits++;
            if (usage == 2 && !g_dry) {
                unsigned char one = 1;
                struct iovec l2 = { &one, 1 }, r2 = { (void *)(at + 1), 1 };
                if (process_vm_writev(getpid(), &l2, 1, &r2, 1, 0) == 1) g_rewrote++;
            }
            if (g_hits <= 20) {
                wrs("hit "); wrhex(pc); wrs("  usage="); wrnum(usage);
                wrs(g_dry ? " (dry)\n" : "\n");
            }
        }
    }
    uc->uc_mcontext.pc = pc + 4;                    /* 跳过 brk */
}

static int install_handler(void) {
    static char altstk[SIGSTKSZ < 32768 ? 32768 : SIGSTKSZ];
    stack_t ss;
    ss.ss_sp = altstk; ss.ss_size = sizeof altstk; ss.ss_flags = 0;
    sigaltstack(&ss, NULL);

    struct sigaction sa;
    memset(&sa, 0, sizeof sa);
    sa.sa_sigaction = on_trap;
    sa.sa_flags = SA_SIGINFO | SA_ONSTACK | SA_RESTART;
    sigemptyset(&sa.sa_mask);
    return sigaction(SIGTRAP, &sa, NULL);
}

static void *sync_thread(void *arg) {
    (void)arg;
    for (int i = 0; i < 1200; i++) {
        __builtin___clear_cache((char *)g_t1, (char *)g_t1 + 8);
        if (g_t2) __builtin___clear_cache((char *)g_t2, (char *)g_t2 + 8);
        usleep(50000);
    }
    return NULL;
}

__attribute__((constructor)) static void init_hook(void) {
    g_fd = open(LOG_PATH, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (g_fd < 0) return;
    wrs("\n---- aegis native loaded ----\n");
    wrs("pid="); wrnum((unsigned)getpid()); wrs("\n");

    g_dry = (access(DRY_PATH, F_OK) == 0);

    int fd = open(TARGETS_PATH, O_RDONLY);
    if (fd >= 0) {
        char b[128]; ssize_t n = read(fd, b, sizeof b - 1); close(fd);
        if (n > 0) {
            b[n] = 0; char *p = b;
            uintptr_t v1 = (uintptr_t)strtoull(p, &p, 16);
            uintptr_t v2 = (uintptr_t)strtoull(p, &p, 16);
            g_t1 = v1;
            if (v2 && v2 != v1) g_t2 = v2;
        }
    }
    wrs("targets "); wrhex(g_t1); wrs(" "); wrhex(g_t2);
    wrs(g_dry ? "  模式: 只记录\n" : "  模式: 改写 usage\n");

    if (!g_t1) { wrs("没有目标地址，不装 handler\n"); return; }
    if (install_handler() != 0) { wrs("装 handler 失败\n"); return; }
    /* ptrace 改代码不会自动刷指令缓存：起个线程刷 60 秒，确保断点真的生效 */
    pthread_t th;
    if (pthread_create(&th, NULL, sync_thread, NULL) == 0) pthread_detach(th);
    wrs("handler 就绪\n");
}
