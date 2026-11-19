#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <sys/ptrace.h>
#include <sys/wait.h>
int main(int argc,char**argv){
    int pid=atoi(argv[1]); unsigned long long a=strtoull(argv[2],0,16);
    if(ptrace(PTRACE_ATTACH,pid,0,0)){printf("attach %s\n",strerror(errno));return 2;}
    int st; waitpid(pid,&st,0);
    errno=0; unsigned long long v=(unsigned long long)ptrace(PTRACE_PEEKDATA,pid,(void*)a,0);
    printf("0x%llx = %016llx errno=%d\n",a,v,errno);
    ptrace(PTRACE_DETACH,pid,0,0);
    return 0;
}
