/*
 * f25policy - stands in the place of /system/bin/secilc, the program that makes the rules of SELinux at every start.
 *
 * A phone takes the rules its maker has made beforehand, but those are for the maker's own Android. With this system on the
 * phone, init makes them anew out of all their parts at every start, before anything else: 5 seconds on the F21, and always the
 * same rules. Here they are kept. The same parts and the same order (SHA-256 of every file and of everything init asks for) give
 * the same rules back; anything else, or any doubt, and the real program (/system/bin/secilc.orig) makes them as before.
 *
 * Where: /metadata/f25/policy. It is the only place that is there so early and can be written to. If it is not there, nothing
 * is kept, and every start is as it was.
 *
 * No library is there yet at that time, so this is a static program.
 *
 * usage: as init calls it: secilc FILE -m -M true -G -N -c VERSION FILE -o OUT -f /sys/fs/selinux/null FILE ...
 */
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/wait.h>
#include <unistd.h>

#ifndef REAL                                            /* the tests have their own places */
#define REAL "/system/bin/secilc.orig"
#define ROOM "/metadata"
#define HOME "/metadata/f25"
#endif
#define KEPT HOME "/policy"
#define MAGIC "F25POL1\n"
#define MOST (32u << 20)

/* ---- SHA-256 (FIPS 180-4) */
struct sha { uint32_t h[8]; uint64_t n; uint8_t b[64]; };
static const uint32_t K[64] = {
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be,
    0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa,
    0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85,
    0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3,
    0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070, 0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f,
    0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2};
#define R(x, k) ((x) >> (k) | (x) << (32 - (k)))

static void block(struct sha *s, const uint8_t *p) {
    uint32_t w[64], v[8], a, b;
    int i;
    for (i = 0; i < 16; i++) w[i] = (uint32_t)p[4 * i] << 24 | p[4 * i + 1] << 16 | p[4 * i + 2] << 8 | p[4 * i + 3];
    for (; i < 64; i++)
        w[i] = w[i - 16] + w[i - 7] + (R(w[i - 15], 7) ^ R(w[i - 15], 18) ^ w[i - 15] >> 3) + (R(w[i - 2], 17) ^ R(w[i - 2], 19) ^ w[i - 2] >> 10);
    memcpy(v, s->h, sizeof v);
    for (i = 0; i < 64; i++) {
        a = v[7] + (R(v[4], 6) ^ R(v[4], 11) ^ R(v[4], 25)) + ((v[4] & v[5]) ^ (~v[4] & v[6])) + K[i] + w[i];
        b = (R(v[0], 2) ^ R(v[0], 13) ^ R(v[0], 22)) + ((v[0] & v[1]) ^ (v[0] & v[2]) ^ (v[1] & v[2]));
        memmove(v + 1, v, 7 * sizeof *v);
        v[4] += a;
        v[0] = a + b;
    }
    for (i = 0; i < 8; i++) s->h[i] += v[i];
}

static void sha_begin(struct sha *s) {
    static const uint32_t h[8] = {0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};
    memcpy(s->h, h, sizeof h);
    s->n = 0;
}

static void sha_add(struct sha *s, const void *data, size_t n) {
    const uint8_t *p = data;
    while (n) {
        size_t at = s->n % 64, k = 64 - at < n ? 64 - at : n;
        if (k == 64) block(s, p);
        else {
            memcpy(s->b + at, p, k);
            if (at + k == 64) block(s, s->b);
        }
        s->n += k; p += k; n -= k;
    }
}

static void sha_end(struct sha *s, uint8_t out[32]) {
    uint64_t bits = s->n * 8;
    uint8_t e[8];
    int i;
    sha_add(s, "\x80", 1);
    while (s->n % 64 != 56) sha_add(s, "", 1);
    for (i = 0; i < 8; i++) e[i] = bits >> (56 - 8 * i);
    sha_add(s, e, 8);
    for (i = 0; i < 32; i++) out[i] = s->h[i / 4] >> (24 - 8 * (i % 4));
}

/* ---- files */
struct file { uint8_t *p; size_t n; };

static int take(const char *path, struct file *f) {             /* the whole file, which may be empty; 0 = here it is */
    struct stat st;
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    if (fstat(fd, &st) || !S_ISREG(st.st_mode) || st.st_size < 0 || st.st_size > MOST) { close(fd); return -1; }
    f->n = st.st_size;
    f->p = NULL;
    if (!f->n) { close(fd); return 0; }
    f->p = mmap(NULL, f->n, PROT_READ, MAP_PRIVATE | MAP_POPULATE, fd, 0);
    close(fd);
    return f->p == MAP_FAILED ? -1 : 0;
}

static int put(int fd, const void *data, size_t n) {
    const uint8_t *p = data;
    while (n) {
        ssize_t k = write(fd, p, n);
        if (k < 0 && errno == EINTR) continue;
        if (k <= 0) return -1;
        p += k; n -= k;
    }
    return 0;
}

struct head { char magic[8]; uint8_t key[32], sum[32]; uint64_t n; };

/*
 * What the rules are made of: every word of the order but the name of the result, and what is in every file it names. The names
 * of the files are left out: init unpacks the parts anew at every start, into a folder with a name of chance
 * (/dev/selinux-cil.8OJexF/0.cil), and only what is in them, and their order, makes the rules.
 */
static const char *key_of(int argc, char **argv, uint8_t key[32]) {
    const char *out = NULL;
    struct sha s;
    uint8_t d[32];
    int i, files = 0;
    sha_begin(&s);
    for (i = 1; i < argc; i++) {
        if (!strcmp(argv[i], "-o") && i + 1 < argc && !out) { out = argv[++i]; continue; }
        if (argv[i][0] != '/' || !strncmp(argv[i], "/sys/", 5)) { sha_add(&s, argv[i], strlen(argv[i]) + 1); continue; }
        sha_add(&s, "/", 2);                            /* no word is like this one: here is a file */
        struct file f;
        if (take(argv[i], &f)) return NULL;
        struct sha c;
        sha_begin(&c); sha_add(&c, f.p, f.n); sha_end(&c, d);
        if (f.n) munmap(f.p, f.n);
        sha_add(&s, d, 32);
        files++;
    }
    sha_end(&s, key);
    return files ? out : NULL;
}

static int give(const uint8_t key[32], const char *out) {       /* 0 = the kept rules are these, and OUT has them */
    struct file f;
    struct head h;
    struct sha s;
    uint8_t d[32];
    int fd, bad;
    if (take(KEPT, &f)) return -1;
    if (f.n <= sizeof h) return -1;
    memcpy(&h, f.p, sizeof h);
    if (memcmp(h.magic, MAGIC, 8) || memcmp(h.key, key, 32) || h.n != f.n - sizeof h) return -1;
    sha_begin(&s); sha_add(&s, f.p + sizeof h, h.n); sha_end(&s, d);
    if (memcmp(d, h.sum, 32)) return -1;
    fd = open(out, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) return -1;
    bad = put(fd, f.p + sizeof h, h.n);
    return close(fd) || bad ? -1 : 0;
}

static void keep(const uint8_t key[32], const char *out) {
    struct stat a, b;
    struct statvfs v;
    struct file f;
    struct head h;
    struct sha s;
    int fd, bad;
    /* a place of its own, not a folder of the system; it is small, and updates need some of it */
    if (stat(ROOM, &a) || stat("/", &b) || a.st_dev == b.st_dev || take(out, &f) || !f.n) return;
    if (statvfs(ROOM, &v) || (uint64_t)v.f_bavail * v.f_frsize < f.n + (2u << 20)) return;
    memcpy(h.magic, MAGIC, 8);
    memcpy(h.key, key, 32);
    h.n = f.n;
    sha_begin(&s); sha_add(&s, f.p, f.n); sha_end(&s, h.sum);
    mkdir(HOME, 0700);
    unlink(KEPT ".new");
    fd = open(KEPT ".new", O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
    if (fd < 0) return;
    bad = put(fd, &h, sizeof h) || put(fd, f.p, f.n) || fsync(fd);
    if (close(fd) || bad || rename(KEPT ".new", KEPT)) unlink(KEPT ".new");
}

int main(int argc, char **argv) {
    uint8_t key[32];
    const char *out = key_of(argc, argv, key);
    int st = 0;
    pid_t p;
    if (out && !give(key, out)) return 0;
    signal(SIGCHLD, SIG_DFL);                           /* or there may be no answer of the real one to wait for */
    if (!out || (p = fork()) < 0) {
        execv(REAL, argv);
        return 127;
    }
    if (!p) {
        execv(REAL, argv);
        _exit(127);
    }
    while (waitpid(p, &st, 0) < 0)
        if (errno != EINTR) {                           /* not known how it went: once more, without us */
            execv(REAL, argv);
            return 127;
        }
    if (!WIFEXITED(st)) return 125;
    if (!WEXITSTATUS(st)) keep(key, out);
    return WEXITSTATUS(st);
}
