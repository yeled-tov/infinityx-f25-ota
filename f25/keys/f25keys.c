/*
 * f25keys - built-in key remapping for the Qin F25 keypad ("mtk-kpd").
 *
 * Started by init as root. Reads the choices of the "Key settings" screen (org.f25.settings) from
 * <dir>/keys.conf and, while at least one key has an action, grabs the keypad (EVIOCGRAB) and re-emits every
 * other key unchanged through a uinput copy of it (same name, ids and keys, so Android treats it exactly like the
 * keypad). Mapped keys get short / long / double press actions. Works with the screen off and needs no root on
 * the phone. If this program stops for any reason the kernel drops the grab and the keypad works as before.
 *
 * keys.conf lines (written by the app, validated here):
 *   long_ms 500
 *   double_ms 300
 *   <scancode> <short|long|double> <action> [argument]
 * Native actions (injected keys): screen screenshot home back recents assistant play_pause next previous
 *   volume_up volume_down mute none.
 * Everything else is run as: /system/bin/sh /system/bin/f25d.sh key <action> [argument]
 *
 * <dir>/keys.status (for the app): state=idle|grabbed|busy|nodevice, last=<scancode> <unix time>
 *
 * usage: f25keys <dir>
 */
#include <dirent.h>
#include <limits.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <sys/xattr.h>
#include <time.h>
#include <unistd.h>

#ifndef EVIOCSSUSPENDBLOCK
#define EVIOCSSUSPENDBLOCK _IOW('E', 0x91, int)
#endif

#define KPD_NAME "mtk-kpd"
#define MAX_MAP 64
#define ARG_MAX_LEN 160

enum press { P_SHORT, P_LONG, P_DOUBLE, P_N };
static const char *press_names[P_N] = {"short", "long", "double"};

struct action {
    char name[32];
    char arg[ARG_MAX_LEN];
};

struct keymap {
    int code;
    struct action act[P_N];   /* name[0] == 0 -> not set */
    /* runtime state */
    int down, taps, consumed, passthru;
    long long hold_deadline, double_deadline;
};

static struct keymap maps[MAX_MAP];
static int nmaps;
static int long_ms = 500, double_ms = 300;
static const char *dir;
static char conf_path[512], status_path[512];
static int kfd = -1, ufd = -1, grabbed;
static char state[16] = "idle";
static int last_code;
static long long last_time;

static void logmsg(const char *fmt, ...) {
    char buf[300];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof buf, fmt, ap);
    va_end(ap);
    int k = open("/dev/kmsg", O_WRONLY | O_CLOEXEC);
    if (k >= 0) {
        dprintf(k, "f25keys: %s\n", buf);
        close(k);
    }
}

static long long now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_BOOTTIME, &ts);
    return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

/* ------------------------------------------------------------------ status for the app */
static void write_status(void) {
    char tmp[600];
    struct stat st;
    if (stat(dir, &st) != 0) return;
    snprintf(tmp, sizeof tmp, "%s/.keys.status.tmp", dir);
    FILE *f = fopen(tmp, "w");
    if (!f) return;
    fprintf(f, "state=%s\nlast=%d %lld\nmaps=%d\n", state, last_code, last_time, nmaps);
    fclose(f);
    chown(tmp, st.st_uid, st.st_gid);
    chmod(tmp, 0644);
    char ctx[256];
    ssize_t n = lgetxattr(dir, "security.selinux", ctx, sizeof ctx);
    if (n > 0) lsetxattr(tmp, "security.selinux", ctx, n, 0);
    rename(tmp, status_path);
}

static void set_state(const char *s) {
    if (strcmp(state, s)) {
        snprintf(state, sizeof state, "%s", s);
        logmsg("state %s", s);
        write_status();
    }
}

/* ------------------------------------------------------------------ config */
static int valid_name(const char *s) {
    if (!*s || strlen(s) >= 32) return 0;
    for (; *s; s++)
        if (!((*s >= 'a' && *s <= 'z') || (*s >= '0' && *s <= '9') || *s == '_')) return 0;
    return 1;
}

static int valid_arg(const char *s) {
    if (strlen(s) >= ARG_MAX_LEN) return 0;
    for (; *s; s++)
        if (!((*s >= 'a' && *s <= 'z') || (*s >= 'A' && *s <= 'Z') || (*s >= '0' && *s <= '9') ||
              strchr("._/$+*#-", *s)))
            return 0;
    return 1;
}

static void load_config(void) {
    nmaps = 0;
    long_ms = 500;
    double_ms = 300;
    FILE *f = fopen(conf_path, "r");
    if (!f) return;
    char line[400];
    while (fgets(line, sizeof line, f)) {
        char a[64] = "", b[64] = "", c[64] = "", d[ARG_MAX_LEN + 8] = "";
        int n = sscanf(line, "%63s %63s %63s %167s", a, b, c, d);
        if (n < 2 || a[0] == '#') continue;
        if (!strcmp(a, "long_ms")) {
            int v = atoi(b);
            if (v >= 200 && v <= 2000) long_ms = v;
            continue;
        }
        if (!strcmp(a, "double_ms")) {
            int v = atoi(b);
            if (v >= 150 && v <= 1000) double_ms = v;
            continue;
        }
        if (n < 3) continue;
        int code = atoi(a);
        if (code <= 0 || code >= KEY_CNT) continue;
        int p = -1;
        for (int i = 0; i < P_N; i++)
            if (!strcmp(b, press_names[i])) p = i;
        if (p < 0 || !valid_name(c) || (n == 4 && !valid_arg(d))) continue;
        struct keymap *m = NULL;
        for (int i = 0; i < nmaps; i++)
            if (maps[i].code == code) m = &maps[i];
        if (!m) {
            if (nmaps >= MAX_MAP) continue;
            m = &maps[nmaps++];
            memset(m, 0, sizeof *m);
            m->code = code;
        }
        snprintf(m->act[p].name, sizeof m->act[p].name, "%s", c);
        snprintf(m->act[p].arg, sizeof m->act[p].arg, "%s", n == 4 ? d : "");
    }
    fclose(f);
    logmsg("config: %d keys, long %d ms, double %d ms", nmaps, long_ms, double_ms);
}

static struct keymap *find_map(int code) {
    for (int i = 0; i < nmaps; i++)
        if (maps[i].code == code) return &maps[i];
    return NULL;
}

/* ------------------------------------------------------------------ devices */
/* uinput devices (ours, Key Mapper's ...) live under /sys/devices/virtual */
static int is_virtual(int n) {
    char p[64], real[PATH_MAX];
    snprintf(p, sizeof p, "/sys/class/input/event%d", n);
    if (!realpath(p, real)) return 1;
    return strstr(real, "/virtual/") != NULL;
}

static int open_keypad(void) {
    const char *forced = getenv("F25KEYS_DEVICE");   /* testing only: use this event device */
    if (forced && *forced) return open(forced, O_RDWR | O_NONBLOCK | O_CLOEXEC);
    DIR *d = opendir("/dev/input");
    if (!d) return -1;
    struct dirent *e;
    int fd = -1;
    while ((e = readdir(d))) {
        int n;
        if (sscanf(e->d_name, "event%d", &n) != 1 || is_virtual(n)) continue;
        char p[64], name[128] = "";
        snprintf(p, sizeof p, "/dev/input/%s", e->d_name);
        int f = open(p, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (f < 0) continue;
        if (ioctl(f, EVIOCGNAME(sizeof name - 1), name) >= 0 && !strcmp(name, KPD_NAME)) {
            fd = f;
            break;
        }
        close(f);
    }
    closedir(d);
    if (fd >= 0) {
        int on = 1;
        ioctl(fd, EVIOCSSUSPENDBLOCK, &on);   /* keep the system awake until we read the event */
    }
    return fd;
}

static const int extra_keys[] = {KEY_POWER, KEY_WAKEUP, KEY_SYSRQ, KEY_HOMEPAGE, KEY_BACK, KEY_APPSELECT,
                                 KEY_ASSISTANT, KEY_PLAYPAUSE, KEY_NEXTSONG, KEY_PREVIOUSSONG, KEY_VOLUMEUP,
                                 KEY_VOLUMEDOWN, KEY_MUTE, KEY_CAMERA};

static int create_uinput(int src) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -1;
    unsigned char bits[KEY_MAX / 8 + 1];
    memset(bits, 0, sizeof bits);
    ioctl(src, EVIOCGBIT(EV_KEY, sizeof bits), bits);
    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_EVBIT, EV_SYN);
    for (int k = 0; k < KEY_MAX; k++)
        if (bits[k / 8] & (1 << (k % 8))) ioctl(fd, UI_SET_KEYBIT, k);
    for (size_t i = 0; i < sizeof extra_keys / sizeof *extra_keys; i++) ioctl(fd, UI_SET_KEYBIT, extra_keys[i]);
    struct uinput_user_dev u;
    memset(&u, 0, sizeof u);
    snprintf(u.name, sizeof u.name, "%s", KPD_NAME);
    struct input_id id;
    if (ioctl(src, EVIOCGID, &id) == 0) u.id = id;
    else u.id.bustype = BUS_HOST;
    if (write(fd, &u, sizeof u) != sizeof u || ioctl(fd, UI_DEV_CREATE) < 0) {
        close(fd);
        return -1;
    }
    return fd;
}

static void emit(int type, int code, int value) {
    struct input_event ev;
    memset(&ev, 0, sizeof ev);
    ev.type = type;
    ev.code = code;
    ev.value = value;
    if (ufd >= 0 && write(ufd, &ev, sizeof ev) != sizeof ev) {
        logmsg("uinput write failed: %s", strerror(errno));
        exit(1);   /* init restarts us; the grab goes away with the process */
    }
}

static void key_event(int code, int value) {
    emit(EV_KEY, code, value);
    emit(EV_SYN, SYN_REPORT, 0);
}

static void tap(int code) {
    key_event(code, 1);
    key_event(code, 0);
}

static void set_grab(int want) {
    if (kfd < 0 || want == grabbed) return;
    if (want) {
        if (ufd < 0) ufd = create_uinput(kfd);
        if (ufd < 0) {
            logmsg("uinput: %s", strerror(errno));
            return;
        }
        if (ioctl(kfd, EVIOCGRAB, 1) < 0) {
            set_state("busy");   /* another program (for example Key Mapper) holds the keypad */
            return;
        }
        grabbed = 1;
        set_state("grabbed");
    } else {
        ioctl(kfd, EVIOCGRAB, 0);
        grabbed = 0;
        set_state("idle");
    }
}

/* ------------------------------------------------------------------ actions */
static void run_action(const struct action *a) {
    static const struct { const char *name; int key; } native[] = {
        {"screen", KEY_POWER}, {"screenshot", KEY_SYSRQ}, {"home", KEY_HOMEPAGE}, {"back", KEY_BACK},
        {"recents", KEY_APPSELECT}, {"assistant", KEY_ASSISTANT}, {"play_pause", KEY_PLAYPAUSE},
        {"next", KEY_NEXTSONG}, {"previous", KEY_PREVIOUSSONG}, {"volume_up", KEY_VOLUMEUP},
        {"volume_down", KEY_VOLUMEDOWN}, {"mute", KEY_MUTE}};
    if (!strcmp(a->name, "none")) return;
    for (size_t i = 0; i < sizeof native / sizeof *native; i++)
        if (!strcmp(a->name, native[i].name)) {
            tap(native[i].key);
            return;
        }
    logmsg("action %s %s", a->name, a->arg);
    pid_t pid = fork();
    if (pid == 0) {
        if (fork() == 0) {   /* double fork: never wait for a slow action */
            setsid();
            int nul = open("/dev/null", O_RDWR);
            if (nul >= 0) {
                dup2(nul, 0); dup2(nul, 1); dup2(nul, 2);
            }
            if (a->arg[0])
                execl("/system/bin/sh", "sh", "/system/bin/f25d.sh", "key", a->name, a->arg, (char *)NULL);
            else
                execl("/system/bin/sh", "sh", "/system/bin/f25d.sh", "key", a->name, (char *)NULL);
            _exit(127);
        }
        _exit(0);
    }
    if (pid > 0) waitpid(pid, NULL, 0);
}

/* ------------------------------------------------------------------ press logic */
static void reset_key(struct keymap *m) {
    m->down = m->taps = m->consumed = m->passthru = 0;
    m->hold_deadline = m->double_deadline = 0;
}

/* a short press: its action, or the key itself when none is set */
static void do_short(struct keymap *m) {
    if (m->act[P_SHORT].name[0]) run_action(&m->act[P_SHORT]);
    else tap(m->code);
}

static void on_key(int code, int value) {
    long long t = now_ms();
    if (value == 1) {
        last_code = code;
        last_time = time(NULL);
        write_status();
    }
    if (!grabbed) return;
    struct keymap *m = find_map(code);
    if (!m) {
        key_event(code, value);
        return;
    }
    if (value == 2) {               /* auto repeat */
        if (m->passthru) key_event(code, 2);
        return;
    }
    if (value == 1) {
        if (m->taps == 1 && t <= m->double_deadline && m->act[P_DOUBLE].name[0]) {
            m->taps = 2;
            m->down = 1;
            m->consumed = 1;
            m->double_deadline = 0;
            run_action(&m->act[P_DOUBLE]);
            return;
        }
        reset_key(m);
        m->down = 1;
        m->hold_deadline = t + long_ms;
        return;
    }
    /* release */
    if (!m->down) return;
    m->down = 0;
    m->hold_deadline = 0;
    if (m->consumed) {
        reset_key(m);
    } else if (m->passthru) {
        key_event(code, 0);
        reset_key(m);
    } else if (m->act[P_DOUBLE].name[0] && m->taps == 0) {
        m->taps = 1;
        m->double_deadline = t + double_ms;
    } else {
        do_short(m);
        reset_key(m);
    }
}

static void on_timers(void) {
    long long t = now_ms();
    for (int i = 0; i < nmaps; i++) {
        struct keymap *m = &maps[i];
        if (m->down && m->hold_deadline && t >= m->hold_deadline && !m->consumed && !m->passthru) {
            m->hold_deadline = 0;
            if (m->act[P_LONG].name[0]) {
                m->consumed = 1;
                run_action(&m->act[P_LONG]);
            } else {
                m->passthru = 1;        /* no long action: behave like the key held down */
                key_event(m->code, 1);
            }
        }
        if (!m->down && m->taps == 1 && m->double_deadline && t >= m->double_deadline) {
            do_short(m);
            reset_key(m);
        }
    }
}

static int next_timeout(void) {
    long long t = now_ms(), best = -1;
    for (int i = 0; i < nmaps; i++) {
        long long d = 0;
        if (maps[i].down && maps[i].hold_deadline && !maps[i].consumed && !maps[i].passthru) d = maps[i].hold_deadline;
        else if (!maps[i].down && maps[i].taps == 1 && maps[i].double_deadline) d = maps[i].double_deadline;
        if (d && (best < 0 || d < best)) best = d;
    }
    if (best < 0) return 30000;
    return best <= t ? 0 : (int)(best - t);
}

/* ------------------------------------------------------------------ main */
static int ino = -1, wd = -1;

static void watch_dir(void) {
    if (ino < 0) ino = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
    if (ino >= 0 && wd < 0) wd = inotify_add_watch(ino, dir, IN_CLOSE_WRITE | IN_MOVED_TO | IN_DELETE);
}

static void apply_config(void) {
    for (int i = 0; i < nmaps; i++) reset_key(&maps[i]);
    load_config();
    set_grab(nmaps > 0);
    write_status();
}

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: f25keys <dir>\n");
        return 2;
    }
    signal(SIGPIPE, SIG_IGN);
    dir = argv[1];
    snprintf(conf_path, sizeof conf_path, "%s/keys.conf", dir);
    snprintf(status_path, sizeof status_path, "%s/keys.status", dir);
    for (;;) {
        if (kfd < 0) {
            kfd = open_keypad();
            if (kfd < 0) {
                set_state("nodevice");
                sleep(10);
                continue;
            }
            grabbed = 0;
            set_state("idle");
            apply_config();
        }
        watch_dir();
        if (!grabbed && nmaps > 0) set_grab(1);     /* retry while another program holds the keypad */
        struct pollfd fds[2] = {{kfd, POLLIN, 0}, {ino, POLLIN, 0}};
        int timeout = next_timeout();
        if (!grabbed && nmaps > 0 && (timeout > 5000 || timeout < 0)) timeout = 5000;
        if (wd < 0 && timeout > 30000) timeout = 30000;
        int r = poll(fds, ino >= 0 ? 2 : 1, timeout);
        if (r < 0 && errno != EINTR) break;
        if (r > 0 && (fds[0].revents & (POLLERR | POLLHUP | POLLNVAL))) {
            logmsg("keypad went away");
            close(kfd);
            kfd = -1;
            grabbed = 0;
            continue;
        }
        if (r > 0 && (fds[0].revents & POLLIN)) {
            struct input_event ev[64];
            ssize_t n = read(kfd, ev, sizeof ev);
            for (ssize_t i = 0; n > 0 && i < n / (ssize_t)sizeof *ev; i++)
                if (ev[i].type == EV_KEY) on_key(ev[i].code, ev[i].value);
        }
        if (r > 0 && ino >= 0 && (fds[1].revents & POLLIN)) {
            char buf[4096];
            int changed = 0;
            ssize_t n;
            while ((n = read(ino, buf, sizeof buf)) > 0) {
                for (char *p = buf; p < buf + n;) {
                    struct inotify_event *e = (struct inotify_event *)p;
                    if (e->len && !strcmp(e->name, "keys.conf")) changed = 1;
                    if (e->mask & IN_IGNORED) wd = -1;
                    p += sizeof *e + e->len;
                }
            }
            if (changed) apply_config();
        }
        on_timers();
    }
    return 1;
}
