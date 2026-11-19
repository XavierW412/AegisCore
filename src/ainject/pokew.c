#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <sys/ptrace.h>
#include <sys/wait.h>
int main(int argc,char**argv){
    if(argc<4){printf("pokew <pid> <hexaddr> <hex32>\n");return 1;}
    int pid=atoi(argv[1]); unsigned long long a=strtoull(argv[2],0,16); unsigned long long v=strtoull(argv[3],0,16);
    if(ptrace(PTRACE_ATTACH,pid,0,0)){printf("attach %s\n",strerror(errno));return 2;}
    int st; waitpid(pid,&st,0);
    /* 保留高 4 字节，只改低 32 位 */
    errno=0; long old=ptrace(PTRACE_PEEKDATA,pid,(void*)a,0);
    unsigned long long keep=(unsigned long long)old & 0xffffffff00000000ULL;
    unsigned long long nv=keep|(v&0xffffffffULL);
    int r=ptrace(PTRACE_POKEDATA,pid,(void*)a,(void*)nv);
    errno=0; long now=ptrace(PTRACE_PEEKDATA,pid,(void*)a,0);
    printf("poke %s at 0x%llx: now=0x%llx\n", r?"fail":"ok",a,(unsigned long long)now);
    ptrace(PTRACE_DETACH,pid,0,0);
    return r?3:0;
}
