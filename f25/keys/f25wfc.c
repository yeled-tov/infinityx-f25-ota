/*
 * f25wfc - calls over Wi-Fi with every operator (Qin F25 and Qin F21 Pro; both have the same program of the maker for this).
 *
 * For a call over Wi-Fi the phone opens an encrypted tunnel to a server of the operator. MediaTek's program (epdg_wod) writes a
 * file with the settings of every attempt, <dir>/pdn_<line>_<attempt>.conf, and its helper (charon) connects with them. Its
 * settings ask the server for a certificate, also with an operator that MediaTek has no settings for. The server of Pelephone
 * (425-03) refuses every request that asks for one: AUTHENTICATION_FAILED at once, before the SIM is even looked at. Without the
 * question it lets the SIM in. Nothing gets weaker: the phone takes a server without a certificate anyway ("server_nocert"),
 * and what proves both sides to each other is the key in the SIM (EAP-AKA).
 *
 * This waits for those files. At the first attempt with such an operator it tells epdg_wod, through the door that its helper
 * uses too, not to ask on this line ("cert_used" 0); the next attempt, less than a second later, goes through. It also does so
 * with an operator it does not know when three attempts in a row are refused at once (three files within six seconds: a network
 * that does not answer is much slower), and takes it back if that does not help. The other line of the phone keeps its own way.
 *
 * On the F21 two more things are missing for these calls, whatever the operator is:
 *   - epdg_wod asks Android to keep the tunnel alive in the Wi-Fi chip. MediaTek's part for this modem may not ask for that in
 *     this Android and stops. So the helper does it itself ("wdrv_keep_alive" 0).
 *   - messages that are encrypted a second time inside of the tunnel come back to the kernel to be sent on with the mark 0x10000,
 *     and the rule that says "through the Wi-Fi" is made in a way this Android does not accept (the maker's part of the F25 makes
 *     it in another way). Without it they are dropped, and the phone does not register.
 *
 * usage: f25wfc [dir [door [f21|f25]]]        started by init as root (f25wfc.rc); sleeps until there is a file
 */
#include <errno.h>
#include <net/if.h>
#include <poll.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <sys/system_properties.h>
#endif

#define LINES 8
#define QUICK 6                 /* seconds in which three attempts are too many */
#define REST 1800               /* after it did not help: seconds until it is tried again */

static const char *const refuse[] = {"425-03"};         /* the servers that refuse the question for a certificate */

static struct line {
    char net[8];                /* the operator of the last attempt */
    int off;                    /* the question was switched off by us */
    int attempt;                /* number of the last attempt */
    long when[3];               /* the last three */
    long rest;                  /* not before */
} lines[LINES];

static const char *dir = "/data/vendor/ipsec/wo", *door = "wod_ipsec";
static int f21;

static void say(const char *fmt, ...) {
    char s[200];
    va_list a;
    va_start(a, fmt);
    vsnprintf(s, sizeof s, fmt, a);
    va_end(a);
    FILE *f = fopen("/dev/kmsg", "w");
    if (f) { fprintf(f, "f25wfc: %s\n", s); fclose(f); }
    puts(s);
    fflush(stdout);
}

static long now(void) {
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);
    return t.tv_sec;
}

/* one setting of a line, as MediaTek's own test program would give it */
static int set(int line, const char *name, const char *value) {
    char m[96];
    int n = snprintf(m, sizeof m, "woemset=%d,\"%s\",\"%s\"", line, name, value) + 1;
    struct sockaddr_un a = {.sun_family = AF_UNIX};
    size_t l = strlen(door);
    int s = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0), ok;
    if (s < 0 || l + 1 > sizeof a.sun_path) return 0;
    memcpy(a.sun_path + 1, door, l);
    ok = !connect(s, (struct sockaddr *)&a, offsetof(struct sockaddr_un, sun_path) + 1 + l) && send(s, m, n, MSG_NOSIGNAL) == n;
    close(s);
    if (!ok) say("%s of line %d was not set (%s)", name, line, strerror(errno));
    return ok;
}

static void ip(const char *family, const char *what, const char *table) {
    pid_t p = fork();
    if (!p) {
        if (!freopen("/dev/null", "w", stderr)) _exit(1);
        execl("/system/bin/ip", "ip", family, "rule", what, "pref", "31500", "fwmark", "0x10000/0x1ffff", "lookup", table, (char *)0);
        _exit(127);
    }
    if (p > 0) waitpid(p, 0, 0);
}

/* Android gives every interface the table 1000 + its number. The rule stands behind all of Android's own ones: it only takes
 * what would have no way at all */
static void way_out(void) {
    char t[16];
    unsigned i = if_nametoindex("wlan0");
    if (!i) return;
    snprintf(t, sizeof t, "%u", i + 1000);
    for (int v6 = 0; v6 < 2; v6++) {
        ip(v6 ? "-6" : "-4", "del", t);
        ip(v6 ? "-6" : "-4", "add", t);
    }
}

static int refuses(const char *net) {
    for (size_t i = 0; i < sizeof refuse / sizeof *refuse; i++) if (!strcmp(refuse[i], net)) return 1;
    return 0;
}

/* is there a third attempt within a few seconds? */
static int in_a_row(struct line *l) { return l->when[2] && l->when[0] - l->when[2] <= QUICK; }
static void forget(struct line *l) { memset(l->when, 0, sizeof l->when); }

static void attempt(int n, int number, const char *net, int asks) {
    struct line *l = &lines[n];
    int other = strcmp(l->net, net);
    if (!other && number == l->attempt) return;         /* the same file, written again */
    l->attempt = number;
    if (other) { snprintf(l->net, sizeof l->net, "%s", net); forget(l); l->rest = 0; }
    memmove(l->when + 1, l->when, 2 * sizeof *l->when);
    l->when[0] = now() + 1;
    if (asks) {
        l->off = 0;             /* the modem gave the line its settings anew */
        if (refuses(net) || (in_a_row(l) && now() >= l->rest)) {
            if (set(n, "cert_used", "0")) { l->off = 1; say("line %d, %s: the server is not asked for a certificate", n, net); }
            forget(l);
        }
    } else if (l->off && !refuses(net) && (other || in_a_row(l))) {
        if (set(n, "cert_used", "1")) { l->off = 0; say("line %d, %s: the server is asked for a certificate again", n, net); }
        if (!other) l->rest = now() + REST;
        forget(l);
    }
}

static void look(const char *name) {
    int line, number, mnc, mcc, end = 0;
    if (sscanf(name, "pdn_%d_%d.conf%n", &line, &number, &end) != 2 || !end || name[end] || line < 0 || line >= LINES) return;
    char path[256], s[8192], net[8] = "";
    snprintf(path, sizeof path, "%s/%s", dir, name);
    FILE *f = fopen(path, "r");
    if (!f) return;             /* that attempt is over already */
    size_t n = fread(s, 1, sizeof s - 1, f);
    fclose(f);
    s[n] = 0;
    /* leftid=0<number of the SIM>@nai.epc.mnc003.mcc425.3gppnetwork.org */
    char *p = strstr(s, "leftid="), *cert = strstr(s, "rightsendcert=");
    if (!p || !cert) return;
    p[strcspn(p, "\n")] = 0;
    p = strstr(p, ".mnc");
    if (!p || sscanf(p, ".mnc%3d.mcc%3d", &mnc, &mcc) != 2) return;
    snprintf(net, sizeof net, "%03d-%02d", mcc % 1000, mnc % 1000);
    attempt(line, number, net, !strncmp(cert + 14, "always", 6));
    if (f21) { set(line, "wdrv_keep_alive", "0"); way_out(); }
}

int main(int argc, char **argv) {
    char b[4096] __attribute__((aligned(8)));
#ifdef __ANDROID__
    char v[PROP_VALUE_MAX] = "";
    __system_property_get("ro.board.platform", v);
    f21 = !strcmp(v, "mt6761");
#endif
    if (argc > 1) dir = argv[1];
    if (argc > 2) door = argv[2];
    if (argc > 3) f21 = !strcmp(argv[3], "f21");
    if (argc < 2 && access("/vendor/bin/epdg_wod", F_OK)) for (;;) pause();        /* not one of these phones */
    for (;; sleep(5)) {
        int fd = inotify_init1(IN_CLOEXEC);
        if (fd < 0 || inotify_add_watch(fd, dir, IN_CLOSE_WRITE | IN_MOVED_TO | IN_ONLYDIR) < 0) { if (fd >= 0) close(fd); continue; }
        for (int gone = 0; !gone;) {
            ssize_t n = read(fd, b, sizeof b);
            if (n <= 0) { if (n < 0 && errno == EINTR) continue; break; }
            for (char *p = b; p < b + n;) {
                struct inotify_event *e = (struct inotify_event *)p;
                if (e->mask & IN_IGNORED) gone = 1;
                else if (e->len) look(e->name);
                p += sizeof *e + e->len;
            }
        }
        close(fd);
    }
}
