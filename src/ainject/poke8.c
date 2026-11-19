#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <sys/ptrace.h>
#include <sys/wait.h>
int main(int argc,char**argv){
    if(argc<4){printf("poke8 <pid> <hexaddr> <hex16bytes>\n");return 1;}
    int pid=atoi(argv[1]); unsigned long long a=strtoull(argv[2],0,16);
    unsigned char b[8]; const char*h=argv[3];
    for(int i=0;i<8;i++){unsigned v; sscanf(h+2*i,"%2x",&v); b[i]=(unsigned char)v;}
    if(ptrace(PTRACE_ATTACH,pid,0,0)){printf("attach %s\n",strerror(errno));return 2;}
    int st; waitpid(pid,&st,0);
    unsigned long long v=0; memcpy(&v,b,8);
    int r=ptrace(PTRACE_POKEDATA,pid,(void*)a,(void*)v);
    errno=0; long now=ptrace(PTRACE_PEEKDATA,pid,(void*)a,0);
    printf("poke8 %s at 0x%llx: now=%016llx\n", r?"fail":"ok",a,(unsigned long long)now);
    ptrace(PTRACE_DETACH,pid,0,0);
    return r?3:0;
}
