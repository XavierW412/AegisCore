#include <stdio.h>
#include <unistd.h>
#include <fcntl.h>
#include <string.h>

__attribute__((constructor)) static void hello(void) {
    const char *mark = "/data/misc/audioserver/entry_ok.txt";
    int fd = open(mark, O_WRONLY | O_CREAT | O_TRUNC, 0666);
    if (fd >= 0) {
        const char *t = "aegis native entry ok\n";
        write(fd, t, strlen(t));
        close(fd);
    }
}
