/* What the ramdisk of the phone does before Android: finds the partitions, makes the system the root and starts /system/bin/init.
 * It takes the place of the maker's first program in tests/slot/run.sh. Magisk finds the words "/system/bin/init" and
 * "selinux_setup" in it and changes them, as it does with the real one. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/reboot.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/sysmacros.h>
#include <unistd.h>

static int log_ = -1;
static void say(const char *what, const char *more) {
    char line[400];
    int n = snprintf(line, sizeof line, "<4>slot-test: %s %s (%d)\n", what, more, errno);
    if (log_ < 0) log_ = open("/dev/kmsg", O_WRONLY | O_CLOEXEC);
    if (log_ >= 0 && write(log_, line, n) < 0) {}
}
static void must(int r, const char *what) { if (r) { say("FAILED", what); sleep(1); reboot(RB_POWER_OFF); for (;;) pause(); } }

/* the drivers of the disk, which this kernel has beside it. One needs another: they are tried until nothing changes */
static void drivers(void) {
    static const char *const names[] = {"virtio_mmio", "virtio_blk"};
    int done = 0;
    for (int round = 0; round < 2; round++)
        for (int i = 0; i < 2; i++) {
            char f[40];
            snprintf(f, sizeof f, "/drivers/%s.ko", names[i]);
            int fd = open(f, O_RDONLY | O_CLOEXEC);
            if (fd < 0 || done >> i & 1) continue;
            if (!syscall(SYS_finit_module, fd, "", 0)) { done |= 1 << i; say("driver", names[i]); }
            close(fd);
        }
}

/* the partition with this name, from what the kernel says about it */
static void node(const char *name, const char *path) {
    for (int i = 1; i < 9; i++) {
        char f[64], text[400] = "", want[64];
        snprintf(f, sizeof f, "/sys/class/block/vda%d/uevent", i);
        snprintf(want, sizeof want, "PARTNAME=%s\n", name);
        int fd = open(f, O_RDONLY | O_CLOEXEC);
        if (fd < 0) continue;
        if (read(fd, text, sizeof text - 1) < 0) {}
        close(fd);
        if (!strstr(text, want)) continue;
        int major = atoi(strstr(text, "MAJOR=") + 6), minor = atoi(strstr(text, "MINOR=") + 6);
        must(mknod(path, S_IFBLK | 0600, makedev(major, minor)), path);
        return;
    }
    must(1, name);
}

/* A second program that says after a while how it went, and switches off. The root changes under it, so it keeps its folders open. */
static void look(void) {
    int proc = open("/proc", O_RDONLY | O_DIRECTORY | O_CLOEXEC), names = open("/metadata", O_RDONLY | O_DIRECTORY | O_CLOEXEC);
    say("watching", "");
    if (fork()) return;
    setsid();
    char text[256] = "", said[256] = "?";
    int was = -1, end = 0;
    for (int i = 0; i < 2000 && (!end || i < end); i++) {       /* it may begin anew at any moment, so what is new is said at once */
        usleep(200000);
        int now = (faccessat(names, "phh/img", F_OK, 0) ? 0 : 1) + (faccessat(names, "phh/tried", F_OK, 0) ? 0 : 2);
        if (now != was) say(now & 1 ? "img yes" : "img no", now & 2 ? "tried yes" : "tried no");
        was = now;
        int fd = openat(proc, "1/attr/current", O_RDONLY | O_CLOEXEC);
        ssize_t n = fd < 0 ? -1 : read(fd, text, sizeof text - 1);
        text[n > 0 ? n : 0] = 0;
        if (fd >= 0) close(fd);
        if (strcmp(text, said)) say("init is", strcpy(said, text));
        if (!end && strstr(text, "u:r:init:s0")) end = i + 100;
    }
    say("end", "");
    sleep(2);
    reboot(RB_POWER_OFF);
}

static const char *const words[] = {"/system/bin/init", "selinux_setup"};

int main(void) {
    const char *moved[] = {"/dev", "/proc", "/sys", "/data", "/metadata", "/debug_ramdisk", "/vendor", "/mnt", "/second_stage_resources"};
    char to[64];
    mkdir("/dev", 0755); mkdir("/proc", 0755); mkdir("/sys", 0755); mkdir("/metadata", 0755); mkdir("/system", 0755);
    mkdir("/vendor", 0755); mkdir("/debug_ramdisk", 0755);
    mount("tmpfs", "/dev", "tmpfs", MS_NOSUID, "mode=0755");
    mkdir("/dev/pts", 0755); mkdir("/dev/socket", 0755); mkdir("/dev/block", 0755);
    mount("devpts", "/dev/pts", "devpts", 0, NULL);
    mount("proc", "/proc", "proc", 0, NULL);
    mount("sysfs", "/sys", "sysfs", 0, NULL);
    mount("selinuxfs", "/sys/fs/selinux", "selinuxfs", 0, NULL);
    mknod("/dev/kmsg", S_IFCHR | 0600, makedev(1, 11));
    mknod("/dev/random", S_IFCHR | 0666, makedev(1, 8));
    mknod("/dev/urandom", S_IFCHR | 0666, makedev(1, 9));
    mknod("/dev/null", S_IFCHR | 0666, makedev(1, 3));
    mknod("/dev/ptmx", S_IFCHR | 0666, makedev(5, 2));
    drivers();
    for (int i = 0; i < 100 && access("/sys/class/block/vda1", F_OK); i++) usleep(100000);
    node("system_a", "/dev/system.block"); node("metadata", "/dev/names.block"); node("vendor", "/dev/vendor.block");
    must(mount("/dev/system.block", "/system", "ext4", MS_RDONLY, ""), "system");
    must(mount("/dev/names.block", "/metadata", "ext4", MS_NOATIME | MS_NOSUID | MS_NODEV, ""), "metadata");
    must(mount("/dev/vendor.block", "/vendor", "ext4", MS_RDONLY, ""), "vendor");
    mount("tmpfs", "/debug_ramdisk", "tmpfs", 0, "mode=0755");
    mkdir("/mnt", 0755); mkdir("/second_stage_resources", 0755);
    mount("tmpfs", "/mnt", "tmpfs", MS_NOEXEC | MS_NOSUID | MS_NODEV, "mode=0755,uid=0,gid=1000");
    mkdir("/mnt/vendor", 0755); mkdir("/mnt/product", 0755);
    mount("tmpfs", "/second_stage_resources", "tmpfs", MS_NOEXEC | MS_NOSUID | MS_NODEV, "mode=0755,uid=0,gid=0");
    look();
    for (unsigned i = 0; i < sizeof moved / sizeof *moved; i++) {
        snprintf(to, sizeof to, "/system%s", moved[i]);
        if (mount(moved[i], to, NULL, MS_MOVE, NULL)) say("not moved:", moved[i]);
    }
    must(chdir("/system") || mount("/system", "/", NULL, MS_MOVE, NULL) || chroot("."), "new root");
    say("start of", words[0]);
    execl(words[0], words[0], words[1], (char *)NULL);
    must(1, words[0]);
}
