// AegisCore Native — 只读探测版 v0.2（无 C++ 运行时，体积小、依赖少）
// 只做三件事：1) 列出 system_server 里已加载的音频相关库
//             2) 读这些库的 .dynsym，找"属性→流"相关的符号
//             3) 写成一个文本文件
// 不 dlopen 目标库、不 hook、不改任何参数、不写系统分区。

#include <sys/types.h>

#include "zygisk.hpp"

#include <android/log.h>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cerrno>
#include <fcntl.h>
#include <pthread.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>
#include <link.h>
#include <dlfcn.h>
#include <elf.h>

#define LOG_TAG "AegisCoreProbe"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

#define WORK_DIR "/data/adb/aegiscore-native"
#define OUT_MAX (256 * 1024)
#define MAX_LIBS 48

static char g_out[OUT_MAX];
static size_t g_len = 0;
static char g_libs[MAX_LIBS][512];
static int g_libN = 0;
static int g_moddir = -1;
static bool g_trunc = false;
static long g_startMs = 0;
#define TIME_BUDGET_MS 45000L   // 整个探测最多跑 45 秒，超时就把已拿到的写出去

static long nowMs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000L + ts.tv_nsec / 1000000L;
}

static inline bool rangeOk(uint64_t off, uint64_t len, uint64_t total) {
    return off <= total && len <= total - off;
}

static void app(const char *fmt, ...) {
    if (g_len + 512 >= OUT_MAX) { g_trunc = true; return; }
    va_list ap;
    va_start(ap, fmt);
    size_t room = OUT_MAX - g_len - 1;
    int n = vsnprintf(g_out + g_len, room, fmt, ap);
    va_end(ap);
    if (n <= 0) return;
    size_t wrote = (size_t) n;
    if (wrote > room) {          // vsnprintf 返回"本该写多少"，超了就按实际写入算
        wrote = room;
        g_trunc = true;
    }
    g_len += wrote;
    if (g_len < OUT_MAX - 1) g_out[g_len++] = '\n';
}

static void sleepMs(long ms) {
    struct timespec ts;
    ts.tv_sec = ms / 1000;
    ts.tv_nsec = (ms % 1000) * 1000000L;
    nanosleep(&ts, nullptr);
}

static bool writeText(const char *path, const char *text, size_t len) {
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd < 0) return false;
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::write(fd, text + off, len - off);
        if (n <= 0) break;
        off += (size_t) n;
    }
    fsync(fd);
    close(fd);
    return off == len;
}

static bool readSmall(const char *path, char *buf, size_t cap) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    ssize_t n = ::read(fd, buf, cap - 1);
    close(fd);
    if (n <= 0) return false;
    buf[n] = 0;
    return true;
}

static bool libWanted(const char *p) {
    return strstr(p, "audiopolicy") || strstr(p, "audio_policy") ||
           strstr(p, "audioflinger") || strstr(p, "libaudiohal") ||
           strstr(p, "audioeffects") || strstr(p, "audio.primary") ||
           strstr(p, "libaudioclient") || strstr(p, "libmedia.so") ||
           strstr(p, "audioprocessing");
}

static void addLib(const char *p) {
    if (g_libN >= MAX_LIBS) return;
    for (int i = 0; i < g_libN; i++) {
        if (strcmp(g_libs[i], p) == 0) return;
    }
    strncpy(g_libs[g_libN], p, 511);
    g_libs[g_libN][511] = 0;
    g_libN++;
}

// 1) /proc/self/maps 里的音频库
static void scanMaps() {
    FILE *f = fopen("/proc/self/maps", "re");
    if (!f) {
        app("[/proc/self/maps 打不开]");
        return;
    }
    char *line = nullptr;
    size_t cap = 0;
    ssize_t got;
    while ((got = getline(&line, &cap, f)) > 0) {
        char *slash = strchr(line, '/');
        if (!slash) continue;
        size_t n = strlen(slash);
        while (n > 0 && (slash[n - 1] == '\n' || slash[n - 1] == ' ')) slash[--n] = 0;
        if (!strstr(slash, ".so")) continue;
        if (libWanted(slash)) addLib(slash);
    }
    free(line);
    fclose(f);
}

// 2) dl_iterate_phdr：把实际加载的路径再补一遍（maps 有时只给 inode 路径）
static int phdrCb(struct dl_phdr_info *info, size_t, void *) {
    if (info->dlpi_name && info->dlpi_name[0] == '/' && libWanted(info->dlpi_name))
        addLib(info->dlpi_name);
    return 0;
}

static bool secondarySymbol(const char *s) {
    return strstr(s, "getDeviceForStrategy") || strstr(s, "getDevicesForStrategy") ||
           strstr(s, "getStrategyForUsage") || strstr(s, "getOutputDevicesForAttributes");
}

static bool interestingSymbol(const char *s) {
    return strstr(s, "StreamForAttributes") || strstr(s, "streamForAttributes") ||
           strstr(s, "getOutputForAttr") || strstr(s, "getInputForAttr") ||
           strstr(s, "AudioPolicyManager") || strstr(s, "getStrategyForUsage") ||
           strstr(s, "strategyForAttributes") || strstr(s, "StreamForAttributesInternal");
}

// 3) 逐个库读 .dynsym（只 mmap 文件，不执行目标库代码）
static void dumpElf(const char *path) {
    if (g_startMs == 0) g_startMs = nowMs();   // 单独调用（自测）时也要有时间基准
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        int e = errno;
        app("    [打不开 errno=%d]", e);
        return;
    }
    struct stat st;
    if (fstat(fd, &st) != 0 || st.st_size <= 0) {
        close(fd);
        app("    [拿不到大小]");
        return;
    }
    size_t size = (size_t) st.st_size;
    void *base = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (base == MAP_FAILED) {
        app("    [映射失败]");
        return;
    }
    const unsigned char *p = (const unsigned char *) base;
    if (size < sizeof(Elf64_Ehdr) || memcmp(p, ELFMAG, SELFMAG) != 0 ||
        p[EI_CLASS] != ELFCLASS64) {
        app("    [不是 64 位 ELF]");
        munmap(base, size);
        return;
    }
    const Elf64_Ehdr *eh = (const Elf64_Ehdr *) p;
    if (eh->e_shoff == 0 || eh->e_shnum == 0 || eh->e_shentsize < sizeof(Elf64_Shdr) ||
        !rangeOk(eh->e_shoff, (uint64_t) eh->e_shnum * eh->e_shentsize, (uint64_t) size)) {
        app("    [没有段表（被裁过）]");
        munmap(base, size);
        return;
    }
    const Elf64_Shdr *sh = (const Elf64_Shdr *) (p + eh->e_shoff);
    unsigned long dynTotal = 0, hit = 0, hit2 = 0;
    for (int i = 0; i < eh->e_shnum; i++) {
        if (sh[i].sh_type != SHT_DYNSYM || sh[i].sh_link >= eh->e_shnum) continue;
        if (!rangeOk(sh[i].sh_offset, sh[i].sh_size, (uint64_t) size)) continue;
        const Elf64_Shdr &str = sh[sh[i].sh_link];
        if (!rangeOk(str.sh_offset, str.sh_size, (uint64_t) size)) continue;
        const Elf64_Sym *sym = (const Elf64_Sym *) (p + sh[i].sh_offset);
        size_t count = sh[i].sh_size / sizeof(Elf64_Sym);
        const char *strtab = (const char *) (p + str.sh_offset);
        if (count > 400000) count = 400000;
        for (size_t k = 0; k < count; k++) {
            if ((k & 0x3FFF) == 0 && nowMs() - g_startMs > TIME_BUDGET_MS) break;
            if (sym[k].st_name == 0 || sym[k].st_name >= str.sh_size) continue;
            size_t nameMax = (size_t) (str.sh_size - sym[k].st_name);
            const char *nm = strtab + sym[k].st_name;
            if (strnlen(nm, nameMax) >= nameMax) continue;   // 没有结尾 0，跳过
            dynTotal++;
            if (interestingSymbol(nm)) {
                hit++;
                if (hit <= 60)
                    app("    ★ %s (off=0x%llx size=%llu type=%u)",
                        nm, (unsigned long long) sym[k].st_value,
                        (unsigned long long) sym[k].st_size,
                        ELF64_ST_TYPE(sym[k].st_info));
            } else if (secondarySymbol(nm)) {
                hit2++;
                if (hit2 <= 12)
                    app("    · %s", nm);
            }
        }
    }
    app("    动态符号 %lu，主符号 %lu，路由符号 %lu", dynTotal, hit, hit2);
    munmap(base, size);
}


// 4) 符号可用性检查：只在内存里 dlsym，不 hook、不改代码
static void checkSymbols() {
    app("");
    app("---- 关键符号可用性（只 dlsym，不 hook）----");
    struct Item { const char *lib; const char *sym; const char *note; };
    static const Item items[] = {
        {"libaudiopolicymanagerdefault.so",
         "_ZN7android18AudioPolicyManager16getOutputForAttrEPK18audio_attributes_tPi15audio_session_tP19audio_stream_type_tRKNS_7content22AttributionSourceStateEP12audio_configP20audio_output_flags_tPNSt3__16vectorIiNSG_9allocatorIiEEEES4_SL_PNS_20AudioPolicyInterface13output_type_tEPbSP_",
         "输出流：attributes→stream（这里改 usage 2→1）"},
        {"libaudiopolicymanagerdefault.so",
         "_ZN7android18AudioPolicyManager19getOutputForAttrIntEP18audio_attributes_tPi15audio_session_tPKS1_P19audio_stream_type_tjP12audio_configP20audio_output_flags_tPNSt3__16vectorIiNSD_9allocatorIiEEEEPbPNSE_INS_2spINS_14AudioPolicyMixEEENSF_ISM_EEEEPNS_20AudioPolicyInterface13output_type_tESJ_SJ_",
         "输出流内部实现（同上，兜底用）"},
        {"libaudiopolicymanagerdefault.so",
         "_ZN7android18AudioPolicyManager15getInputForAttrE18audio_attributes_tii17audio_config_base19audio_input_flags_ti15audio_session_tRKNS_7content22AttributionSourceStateE",
         "输入流：录音音源（这里改 7→1 机身麦）"},
    };
    for (size_t i = 0; i < sizeof(items) / sizeof(items[0]); i++) {
        void *h = dlopen(items[i].lib, RTLD_NOW | RTLD_NOLOAD);
        if (h == nullptr) {
            app("  ✗ %s 没加载（%s）", items[i].lib, dlerror());
            continue;
        }
        void *addr = dlsym(h, items[i].sym);
        app("  %s %s @ %p   (%s)", addr ? "✓" : "✗", items[i].lib, addr, items[i].note);
        if (!addr) app("      dlerror: %s", dlerror());
        dlclose(h);
    }
    void *hb = dlopen("libaudiobase.so", RTLD_NOW | RTLD_NOLOAD);
    app("  libaudiobase.so 可 dlopen: %s", hb ? "是" : "否");
    if (hb) dlclose(hb);
}

static void probeBody() {
    g_startMs = nowMs();
    app("==== AegisCore Native 探测 v0.2 ====");
    time_t now = time(nullptr);
    struct tm tmv;
    localtime_r(&now, &tmv);
    char tbuf[64];
    strftime(tbuf, sizeof(tbuf), "%Y-%m-%d %H:%M:%S", &tmv);
    app("时间: %s", tbuf);
    char prop[PROP_VALUE_MAX + 1];
    if (__system_property_get("ro.build.display.id", prop) > 0) app("系统: %s", prop);
    if (__system_property_get("ro.build.version.release", prop) > 0) app("Android: %s", prop);
    if (__system_property_get("ro.build.version.sdk", prop) > 0) app("SDK: %s", prop);
    if (__system_property_get("ro.product.device", prop) > 0) app("机型: %s", prop);
    app("pid=%d uid=%d moddir_fd=%d", getpid(), getuid(), g_moddir);

    scanMaps();
    dl_iterate_phdr(phdrCb, nullptr);

    // Java 层的配置镜像：native 正式版要靠它读白名单，这里先确认系统层读得到
    const char *mirror = "/data/misc/aegiscore/aegiscore.conf";
    char mb[256] = {0};
    bool okMirror = readSmall(mirror, mb, sizeof(mb));
    app("");
    app("配置镜像 %s: %s", mirror, okMirror ? "可读" : "读不到（正式版将只用内置名单）");
    if (okMirror) {
        for (char *q = mb; *q; q++) if (*q == '\n') { *q = 0; break; }
        app("  首行: %s", mb);
    }

    app("");
    app("音频相关库 %d 个：", g_libN);
    for (int i = 0; i < g_libN; i++) {
        if (nowMs() - g_startMs > TIME_BUDGET_MS) {
            app("（时间到 45 秒，剩下的库跳过：%d 个）", g_libN - i);
            break;
        }
        app("-- %s", g_libs[i]);
        dumpElf(g_libs[i]);
    }
    checkSymbols();
    if (g_trunc) app("（输出已截断到 256KB）");
    app("==== 结束（本版不 hook、不改任何参数）====");
}

static void *worker(void *) {
    sleepMs(6000);          // 等 system_server 稳定，别抢启动
    probeBody();
    const char *p1 = WORK_DIR "/probe.txt";
    const char *p2 = "/data/local/tmp/aegiscore_probe.txt";
    if (!writeText(p1, g_out, g_len)) writeText(p2, g_out, g_len);
    writeText(WORK_DIR "/state", "done", 4);
    writeText(WORK_DIR "/boots", "0", 1);   // 成功即清零：boots 表示"连续失败次数"
    writeText(WORK_DIR "/crashes", "0", 1); // 崩溃计数也清零，不然三次意外就永久停用
    LOGI("probe done: %zu bytes", g_len);
    return nullptr;
}

class ProbeModule : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api *api, JNIEnv *) override {
        g_moddir = api ? api->getModuleDir() : -1;
        this->api = api;
    }

    // 普通 App 进程：我们不参与，直接让 zygisk 卸载本模块
    void preAppSpecialize(zygisk::AppSpecializeArgs *) override {
        if (api) api->setOption(zygisk::DLCLOSE_MODULE_LIBRARY);
    }

    void postServerSpecialize(const zygisk::ServerSpecializeArgs *) override {
        mkdir(WORK_DIR, 0755);
        // 运行时开关：action.sh 建/删这个文件，删了才干活（不用重启）
        if (::access(WORK_DIR "/off", F_OK) == 0) {
            app("AegisCore Native：已在模块页关闭（执行 action.sh 可重新开启），本次不做任何事");
            const char *msg = "state=off\n打开方式：KSU 模块页 → 执行\n";
            writeText(WORK_DIR "/probe.txt", msg, strlen(msg));
            return;
        }

        // 崩溃感知：上次留了 "running" 说明它没走到结尾，就累加崩溃次数
        char buf[64] = {0};
        int boots = 0, crashes = 0;
        if (readSmall(WORK_DIR "/boots", buf, sizeof(buf))) boots = atoi(buf);
        if (readSmall(WORK_DIR "/crashes", buf, sizeof(buf))) crashes = atoi(buf);
        if (readSmall(WORK_DIR "/state", buf, sizeof(buf)) && strcmp(buf, "running") == 0) {
            crashes++;
            char cb[16];
            snprintf(cb, sizeof(cb), "%d", crashes);
            writeText(WORK_DIR "/crashes", cb, strlen(cb));
        }
        boots++;
        char nb[16];
        snprintf(nb, sizeof(nb), "%d", boots);
        writeText(WORK_DIR "/boots", nb, strlen(nb));
        writeText(WORK_DIR "/state", "running", 7);

        if (boots > 5 || crashes > 2) {
            const char *msg = "已跳过：启动/崩溃次数超限（防止连环崩）\n";
            writeText(WORK_DIR "/probe.txt", msg, strlen(msg));
            writeText(WORK_DIR "/state", "done", 4);
            return;
        }

        pthread_t tid;
        if (pthread_create(&tid, nullptr, worker, nullptr) != 0) {
            LOGI("pthread_create failed");
            writeText(WORK_DIR "/state", "done", 4);
            return;
        }
        pthread_detach(tid);
    }

private:
    zygisk::Api *api = nullptr;
};

REGISTER_ZYGISK_MODULE(ProbeModule)
