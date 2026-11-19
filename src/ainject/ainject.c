#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/ptrace.h>
#include <sys/wait.h>
#include <sys/uio.h>
#include <elf.h>
#include <stdint.h>

/* ---------- minimal ELF dynsym lookup ---------- */
static uint64_t elf_sym(const char *path, const char *want) {
    FILE *f = fopen(path, "rb");
    if (!f) return 0;
    Elf64_Ehdr eh;
    if (fread(&eh, sizeof eh, 1, f) != 1) { fclose(f); return 0; }
    if (memcmp(eh.e_ident, ELFMAG, 4) != 0) { fclose(f); return 0; }
    uint64_t res = 0;
    for (int i = 0; i < eh.e_shnum && !res; i++) {
        Elf64_Shdr sh;
        fseeko(f, (off_t)(eh.e_shoff + (uint64_t)i * eh.e_shentsize), SEEK_SET);
        if (fread(&sh, sizeof sh, 1, f) != 1) break;
        if (sh.sh_type != SHT_DYNSYM) continue;
        Elf64_Shdr str;
        fseeko(f, (off_t)(eh.e_shoff + (uint64_t)sh.sh_link * eh.e_shentsize), SEEK_SET);
        if (fread(&str, sizeof str, 1, f) != 1) break;
        char *names = malloc(str.sh_size);
        if (!names) break;
        fseeko(f, (off_t)str.sh_offset, SEEK_SET);
        if (fread(names, 1, str.sh_size, f) != str.sh_size) { free(names); break; }
        Elf64_Sym *syms = malloc(sh.sh_size);
        if (syms) {
            fseeko(f, (off_t)sh.sh_offset, SEEK_SET);
            size_t n = fread(syms, sizeof(Elf64_Sym), sh.sh_size / sizeof(Elf64_Sym), f);
            for (size_t k = 0; k < n; k++) {
                if (syms[k].st_name >= str.sh_size || !syms[k].st_value) continue;
                const char *nm = names + syms[k].st_name;
                if (!strcmp(nm, want)) { res = syms[k].st_value; break; }   /* 精确优先 */
                if (!res && strstr(nm, want)) res = syms[k].st_value;      /* 子串兜底 */
            }
            free(syms);
        }
        free(names);
    }
    fclose(f);
    return res;
}

static uint64_t maps_base(int pid, const char *lib, uint64_t *rx_off) {
    char p[64];
    snprintf(p, sizeof p, "/proc/%d/maps", pid);
    FILE *f = fopen(p, "r");
    if (!f) return 0;
    char line[512];
    uint64_t base = 0;
    while (fgets(line, sizeof line, f)) {
        if (!strstr(line, lib)) continue;
        unsigned long a = 0, b = 0, off = 0;
        char perms[8] = {0};
        if (sscanf(line, "%lx-%lx %7s %lx", &a, &b, perms, &off) != 4) continue;
        if (strchr(perms, 'x') && rx_off) *rx_off = off;
        if (!base || a < base) base = a;
        if (strchr(perms, 'x')) { base = a - off; break; }
    }
    fclose(f);
    return base;
}

static int poke(int pid, uint64_t addr, const void *buf, size_t len) {
    for (size_t i = 0; i < len; i += 8) {
        uint64_t w = 0;
        size_t n = (len - i >= 8) ? 8 : (len - i);
        memcpy(&w, (const char *)buf + i, n);
        if (ptrace(PTRACE_POKEDATA, pid, (void *)(addr + i), (void *)w) != 0) return -1;
    }
    return 0;
}

static int getregs(int pid, struct user_pt_regs *r) {
    struct iovec io = { r, sizeof *r };
    return ptrace(PTRACE_GETREGSET, pid, (void *)NT_PRSTATUS, &io);
}
static int setregs(int pid, struct user_pt_regs *r) {
    struct iovec io = { r, sizeof *r };
    return ptrace(PTRACE_SETREGSET, pid, (void *)NT_PRSTATUS, &io);
}

/* 调用目标进程里的普通函数（如 dlopen）：x0..x7 摆参数，lr 指向 trap，pc=函数 */
static uint64_t remote_call6(int pid, uint64_t fn, uint64_t a0, uint64_t a1, uint64_t a2,
                             uint64_t a3, uint64_t a4, uint64_t a5) {
    struct user_pt_regs r;
    if (getregs(pid, &r) != 0) return (uint64_t)-1;
    struct user_pt_regs save = r;
    r.regs[0] = a0; r.regs[1] = a1; r.regs[2] = a2;
    r.regs[3] = a3; r.regs[4] = a4; r.regs[5] = a5;
    r.pc = fn;
    r.regs[30] = 0;
    if (setregs(pid, &r) != 0) return (uint64_t)-1;
    ptrace(PTRACE_CONT, pid, 0, 0);
    int st = 0;
    waitpid(pid, &st, __WALL);
    uint64_t ret = (uint64_t)-1;
    if (getregs(pid, &r) == 0) ret = r.regs[0];
    setregs(pid, &save);
    return ret;
}

static void read_str(int pid, uint64_t addr, char *out, size_t cap) {
    size_t i = 0;
    while (i + 8 <= cap) {
        errno = 0;
        long w = ptrace(PTRACE_PEEKDATA, pid, (void *)(addr + i), 0);
        if (errno) break;
        memcpy(out + i, &w, 8);
        if (memchr(&w, 0, 8)) break;
        i += 8;
    }
    out[cap - 1] = 0;
}

static int brk_at(int pid, uint64_t addr, uint64_t brk) {
    errno = 0;
    uint64_t old = (uint64_t)ptrace(PTRACE_PEEKDATA, pid, (void *)addr, 0);
    if (errno) { printf("读 0x%llx 失败: %s\n", (unsigned long long)addr, strerror(errno)); return -1; }
    /* 只在对的位置下断点：函数首指令必须是 bti c（0xd503245f），否则宁可不下 */
    if ((old & 0xffffffffULL) != 0xd503245fULL) {
        printf("跳过 0x%llx：首指令是 %08llx，不是 bti c\n",
               (unsigned long long)addr, (unsigned long long)(old & 0xffffffffULL));
        return -2;
    }
    uint64_t v = (old & 0xffffffff00000000ULL) | (brk & 0xffffffffULL);
    if (ptrace(PTRACE_POKEDATA, pid, (void *)addr, (void *)v) != 0) return -3;
    errno = 0;
    uint64_t back = (uint64_t)ptrace(PTRACE_PEEKDATA, pid, (void *)addr, 0);
    if (errno || back != v) {
        printf("回读不一致 0x%llx: 写 %016llx 读 %016llx\n",
               (unsigned long long)addr, (unsigned long long)v, (unsigned long long)back);
        ptrace(PTRACE_POKEDATA, pid, (void *)addr, (void *)old);
        return -4;
    }
    return 0;
}

static uint64_t g_apm = 0, g_o1 = 0, g_o2 = 0;

int main(int argc, char **argv) {
    int no_patch = (argc > 3 && strcmp(argv[3], "nopatch") == 0);
    if (argc < 3) { printf("usage: ainject <pid> <abs path of so>\n"); return 1; }
    int pid = atoi(argv[1]);
    const char *so = argv[2];
    printf("target pid=%d so=%s\n", pid, so);

    uint64_t dl_rx = 0, libc_rx = 0;
    uint64_t dl_base = maps_base(pid, "libdl.so", &dl_rx);
    uint64_t libc_base = maps_base(pid, "libc.so", &libc_rx);
    printf("libdl base=0x%llx  libc base=0x%llx\n",
           (unsigned long long)dl_base, (unsigned long long)libc_base);
    if (!dl_base || !libc_base) { printf("RESULT: no libdl/libc\n"); return 2; }

    uint64_t dlopen_off = elf_sym("/system/lib64/libdl.so", "dlopen");
    if (!dlopen_off) dlopen_off = elf_sym("/system/lib64/libc.so", "dlopen");
    printf("dlopen off=0x%llx\n", (unsigned long long)dlopen_off);
    if (!dlopen_off) { printf("RESULT: no dlopen symbol\n"); return 3; }
    uint64_t mmap_off = elf_sym("/system/lib64/libc.so", "mmap");
    printf("mmap off=0x%llx\n", (unsigned long long)mmap_off);
    if (!mmap_off) { printf("RESULT: no mmap symbol\n"); return 3; }

    if (ptrace(PTRACE_ATTACH, pid, 0, 0) != 0) {
        printf("attach failed: %s\n", strerror(errno));
        printf("RESULT: denied\n");
        return 4;
    }
    int st = 0;
    waitpid(pid, &st, 0);
    printf("attached, status=0x%x\n", st);

    /* 直接调目标进程自己的 mmap(NULL, 0x4000, RWX, PRIVATE|ANON, -1, 0) */
    uint64_t mem = remote_call6(pid, libc_base + mmap_off, 0, 0x4000, 3 /*RW，不能带 X：W^X 会拒*/, 0x22, (uint64_t)-1, 0);
    printf("remote mmap -> 0x%llx (errno=%lld)\n", (unsigned long long)mem, (long long)mem);
    if ((int64_t)mem < 0) { ptrace(PTRACE_DETACH, pid, 0, 0); printf("RESULT: mmap failed\n"); return 6; }

    if (poke(pid, mem, so, strlen(so) + 1) != 0) {
        printf("poke failed: %s\n", strerror(errno));
        ptrace(PTRACE_DETACH, pid, 0, 0);
        printf("RESULT: poke failed\n");
        return 7;
    }
    /* 先把目标地址落盘：库的构造函数要用它装 handler（下断点之前必须就绪） */
    g_apm = maps_base(pid, "libaudiopolicymanagerdefault.so", NULL);
    g_o1 = elf_sym("/system/lib64/libaudiopolicymanagerdefault.so", "18AudioPolicyManager16getOutputForAttr");
    g_o2 = elf_sym("/system/lib64/libaudiopolicymanagerdefault.so", "19getOutputForAttrInt");
    printf("apm base=0x%llx o1=0x%llx o2=0x%llx\n",
           (unsigned long long)g_apm, (unsigned long long)g_o1, (unsigned long long)g_o2);
    if (g_apm && (g_o1 || g_o2)) {
        int tf = open("/data/misc/audioserver/aegis_targets.txt", O_WRONLY | O_CREAT | O_TRUNC, 0644);
        if (tf >= 0) {
            char b[128];
            int n = snprintf(b, sizeof b, "%llx\n%llx\n",
                             (unsigned long long)(g_apm + g_o1), (unsigned long long)(g_apm + g_o2));
            ssize_t wr = write(tf, b, (size_t)n); (void)wr;
            close(tf);
            printf("targets 已写入\n");
        }
    }

    uint64_t dlopen_addr = dl_base + dlopen_off;
    uint64_t h = remote_call6(pid, dlopen_addr, mem, 2 /*RTLD_NOW*/, 0, 0, 0, 0);
    printf("dlopen(\"%s\") -> 0x%llx\n", so, (unsigned long long)h);
    if (!h) {
        uint64_t derr = elf_sym("/system/lib64/libdl.so", "dlerror");
        if (derr) {
            uint64_t p = remote_call6(pid, dl_base + derr, 0, 0, 0, 0, 0, 0);
            if (p) {
                char msg[256] = {0};
                read_str(pid, p, msg, sizeof msg);
                printf("dlerror: %s\n", msg);
            }
        }
    }

    if (h) {
        uint64_t apm = g_apm, o1 = g_o1, o2 = g_o2;
        if (no_patch) { printf("nopatch：不下断点\n"); }
        if (!no_patch && apm && o1) {
            uint64_t w = 0xd4200000ULL;   /* brk #0（低 4 字节生效） */
            if (brk_at(pid, apm + o1, w) != 0)
                printf("poke1 失败: %s\n", strerror(errno));
            else printf("断点1 -> 0x%llx\n", (unsigned long long)(apm + o1));
        }
        if (!no_patch && apm && o2) {
            uint64_t w = 0xd4200000ULL;
            if (brk_at(pid, apm + o2, w) != 0)
                printf("poke2 失败: %s\n", strerror(errno));
            else printf("断点2 -> 0x%llx\n", (unsigned long long)(apm + o2));
        }
    }
    ptrace(PTRACE_DETACH, pid, 0, 0);
    printf("RESULT: %s\n", h ? "injected" : "dlopen_failed");
    return h ? 0 : 8;
}
