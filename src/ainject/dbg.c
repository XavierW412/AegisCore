#define _GNU_SOURCE
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <errno.h>
#include <unistd.h>
#include <sys/ptrace.h>
#include <sys/wait.h>
#include <sys/uio.h>
#include <elf.h>
#include <stdint.h>

static uint64_t elf_sym(const char *path, const char *want) {
    FILE *f = fopen(path, "rb"); if (!f) return 0;
    Elf64_Ehdr eh; if (fread(&eh, sizeof eh, 1, f) != 1) { fclose(f); return 0; }
    uint64_t res = 0;
    for (int i = 0; i < eh.e_shnum && !res; i++) {
        Elf64_Shdr sh; fseeko(f, (off_t)(eh.e_shoff + (uint64_t)i * eh.e_shentsize), SEEK_SET);
        if (fread(&sh, sizeof sh, 1, f) != 1) break;
        if (sh.sh_type != SHT_DYNSYM) continue;
        Elf64_Shdr str; fseeko(f, (off_t)(eh.e_shoff + (uint64_t)sh.sh_link * eh.e_shentsize), SEEK_SET);
        if (fread(&str, sizeof str, 1, f) != 1) break;
        char *names = malloc(str.sh_size); if (!names) break;
        fseeko(f, (off_t)str.sh_offset, SEEK_SET);
        if (fread(names, 1, str.sh_size, f) != str.sh_size) { free(names); break; }
        Elf64_Sym *sy = malloc(sh.sh_size);
        if (sy) {
            fseeko(f, (off_t)sh.sh_offset, SEEK_SET);
            size_t n = fread(sy, sizeof(Elf64_Sym), sh.sh_size / sizeof(Elf64_Sym), f);
            for (size_t k = 0; k < n; k++)
                if (sy[k].st_name < str.sh_size && !strcmp(names + sy[k].st_name, want)) { res = sy[k].st_value; break; }
            free(sy);
        }
        free(names);
    }
    fclose(f); return res;
}
static uint64_t maps_base(int pid, const char *lib) {
    char p[64]; snprintf(p, sizeof p, "/proc/%d/maps", pid);
    FILE *f = fopen(p, "r"); if (!f) return 0;
    char line[512]; uint64_t base = 0;
    while (fgets(line, sizeof line, f)) {
        if (!strstr(line, lib)) continue;
        unsigned long a=0,b=0,off=0; char perms[8]={0};
        if (sscanf(line, "%lx-%lx %7s %lx", &a,&b,perms,&off) != 4) continue;
        if (strchr(perms,'x')) { base = a - off; fclose(f); return base; }
    }
    fclose(f); return base;
}
int main(int argc, char **argv) {
    int pid = atoi(argv[1]);
    uint64_t libc = maps_base(pid, "libc.so");
    uint64_t getpid_off = elf_sym("/system/lib64/libc.so", "getpid");
    uint64_t mmap_off = elf_sym("/system/lib64/libc.so", "mmap");
    printf("libc=0x%llx getpid=0x%llx mmap=0x%llx\n",
        (unsigned long long)libc, (unsigned long long)getpid_off, (unsigned long long)mmap_off);
    if (ptrace(PTRACE_ATTACH, pid, 0, 0)) { printf("attach: %s\n", strerror(errno)); return 1; }
    int st; waitpid(pid, &st, 0);
    struct user_pt_regs r, save;
    struct iovec io = { &r, sizeof r };
    if (ptrace(PTRACE_GETREGSET, pid, (void*)NT_PRSTATUS, &io)) { printf("getregs fail\n"); return 2; }
    save = r;
    printf("pc=0x%llx sp=0x%llx x8=0x%llx\n",
        (unsigned long long)r.pc, (unsigned long long)r.sp, (unsigned long long)r.regs[8]);

    /* 试调 getpid() */
    r.regs[0]=0; r.pc = libc + getpid_off; r.regs[30] = 0;
    io.iov_len = sizeof r;
    ptrace(PTRACE_SETREGSET, pid, (void*)NT_PRSTATUS, &io);
    ptrace(PTRACE_CONT, pid, 0, 0);
    waitpid(pid, &st, 0);
    int sig = WIFSTOPPED(st) ? WSTOPSIG(st) : -1;
    ptrace(PTRACE_GETREGSET, pid, (void*)NT_PRSTATUS, &io);
    printf("call getpid -> x0=%llu sig=%d\n", (unsigned long long)r.regs[0], sig);

    /* 试调 mmap(NULL,0x4000,3(RW),0x22, -1, 0) */
    r = save;
    r.regs[0]=0; r.regs[1]=0x4000; r.regs[2]=3; r.regs[3]=0x22; r.regs[4]=(uint64_t)-1; r.regs[5]=0;
    r.pc = libc + mmap_off; r.regs[30]=0;
    ptrace(PTRACE_SETREGSET, pid, (void*)NT_PRSTATUS, &io);
    ptrace(PTRACE_CONT, pid, 0, 0);
    waitpid(pid, &st, 0);
    sig = WIFSTOPPED(st) ? WSTOPSIG(st) : -1;
    ptrace(PTRACE_GETREGSET, pid, (void*)NT_PRSTATUS, &io);
    printf("call mmap -> x0=0x%llx sig=%d\n", (unsigned long long)r.regs[0], sig);

    r = save; ptrace(PTRACE_SETREGSET, pid, (void*)NT_PRSTATUS, &io);
    ptrace(PTRACE_DETACH, pid, 0, 0);
    printf("detached\n");
    return 0;
}
