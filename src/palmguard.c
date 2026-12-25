/*
 * palmguard - blocks all finger touch input while an S Pen is hovering.
 *
 * Written for Samsung tablets (Wacom EMR digitizer, e.g. the W9021 in the
 * Galaxy Tab S7 FE) running custom ROMs such as LineageOS, where the stock
 * "pen hovering kills finger input" behaviour is not implemented.
 *
 * How it works
 * ------------
 * The EMR digitizer always shows up as its own evdev device ("sec_e-pen" on
 * Samsung kernels) and reports proximity through BTN_TOOL_PEN / BTN_TOOL_RUBBER
 * plus ABS_PRESSURE, ABS_DISTANCE and SW_PEN_INSERTED. Fingers arrive on a
 * different device entirely (the touch controller, e.g. "fts_ts").
 *
 * While the pen is in range the touch controller's event nodes are taken over
 * with EVIOCGRAB(1). A grabbed evdev node delivers events only to the process
 * that grabbed it, so Android's input stack stops seeing fingers completely --
 * a full block, not a per-app filter. The pen node is never grabbed, so
 * drawing, pressure, the side button and the hover cursor keep working.
 *
 * Nothing here touches framework.jar, so it is ROM version independent.
 */

#define _GNU_SOURCE

#include <ctype.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

#define PALMGUARD_VERSION "1.0.0"

#define ARRAY_LEN(a) (sizeof(a) / sizeof((a)[0]))
#define LOG_QUIET 0
#define LOG_INFO 1
#define LOG_DEBUG 2

#define MAX_TOUCH 8
#define MAX_PENS 2

#define DEFAULT_STATE_DIR "/data/adb/palmguard"
#define LOG_MAX_BYTES (512 * 1024)

/* "no digitiser activity for this long" fallback, for pens that never send
 * BTN_TOOL_PEN; see penstate_update() */
#define ACTIVITY_IDLE_MS 400

/* ------------------------------------------------------------------ *
 * evdev records
 *
 * struct input_event embeds struct timeval, whose width differs between the
 * 32-bit and 64-bit kernels. The payload we care about always sits at the end
 * of the record, so decode by record size instead of trusting libc's layout.
 * ------------------------------------------------------------------ */

#if defined(__LP64__)
#define EV_REC_SIZE 24
#define EV_TYPE_OFF 16
#else
#define EV_REC_SIZE 16
#define EV_TYPE_OFF 8
#endif

struct pevent {
    uint16_t type;
    uint16_t code;
    int32_t value;
};

static int decode_events(const unsigned char *buf, size_t len, struct pevent *out, size_t max)
{
    size_t count = 0;

    while (len >= EV_REC_SIZE && count < max) {
        memcpy(&out[count].type, buf + EV_TYPE_OFF, sizeof(uint16_t));
        memcpy(&out[count].code, buf + EV_TYPE_OFF + 2, sizeof(uint16_t));
        memcpy(&out[count].value, buf + EV_TYPE_OFF + 4, sizeof(int32_t));
        count++;
        buf += EV_REC_SIZE;
        len -= EV_REC_SIZE;
    }
    return (int)count;
}

/* ------------------------------------------------------------------ *
 * small helpers
 * ------------------------------------------------------------------ */

static int64_t now_ms(void)
{
    struct timespec ts;

    /* BOOTTIME includes suspend, so a pen that went away while the tablet was
     * asleep is recognised as gone on resume instead of hours later */
    if (clock_gettime(CLOCK_BOOTTIME, &ts) < 0)
        clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static void sleep_ms(int ms)
{
    struct timespec ts;

    if (ms <= 0)
        return;
    ts.tv_sec = ms / 1000;
    ts.tv_nsec = (long)(ms % 1000) * 1000000L;
    nanosleep(&ts, NULL);
}

static void str_lower(char *s)
{
    for (; *s; s++)
        *s = (char)tolower((unsigned char)*s);
}

/* Case-insensitive substring test. */
static int str_has_ci(const char *hay, const char *needle)
{
    size_t nlen = strlen(needle);

    if (nlen == 0)
        return 1;
    for (; *hay; hay++) {
        size_t i = 0;

        while (i < nlen && hay[i] &&
               tolower((unsigned char)hay[i]) == tolower((unsigned char)needle[i]))
            i++;
        if (i == nlen)
            return 1;
    }
    return 0;
}

static void str_trim(char *s)
{
    char *end;

    while (*s && isspace((unsigned char)*s))
        memmove(s, s + 1, strlen(s));
    end = s + strlen(s);
    while (end > s && isspace((unsigned char)end[-1]))
        *--end = '\0';
}

/* Reads a whole (small) file, NUL terminated. 0 on success. */
static int read_file_text(const char *path, char *buf, size_t len)
{
    int fd;
    ssize_t n;
    size_t used = 0;

    if (len == 0)
        return -1;
    fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0)
        return -1;
    while (used + 1 < len) {
        n = read(fd, buf + used, len - 1 - used);
        if (n < 0) {
            if (errno == EINTR)
                continue;
            close(fd);
            return -1;
        }
        if (n == 0)
            break;
        used += (size_t)n;
    }
    close(fd);
    buf[used] = '\0';
    return 0;
}

/* Reads a numeric sysfs attribute. 0 on success. */
static int read_sysfs_long(const char *path, long *value)
{
    char buf[64];
    char *end;
    long v;

    if (read_file_text(path, buf, sizeof buf) < 0)
        return -1;
    str_trim(buf);
    if (!buf[0])
        return -1;
    errno = 0;
    v = strtol(buf, &end, 10);
    if (end == buf || errno)
        return -1;
    *value = v;
    return 0;
}

/* ------------------------------------------------------------------ *
 * logging
 * ------------------------------------------------------------------ */

static int g_log_level = LOG_INFO;
static FILE *g_log_fp;
static int g_log_echo;
static unsigned g_log_writes;

static void log_msg(int level, const char *fmt, ...)
{
    char msg[512];
    va_list ap;
    char stamp[32];
    time_t t;
    struct tm tm;

    if (level > g_log_level)
        return;

    va_start(ap, fmt);
    vsnprintf(msg, sizeof msg, fmt, ap);
    va_end(ap);

    t = time(NULL);
    localtime_r(&t, &tm);
    strftime(stamp, sizeof stamp, "%Y-%m-%d %H:%M:%S", &tm);

    if (g_log_fp) {
        fprintf(g_log_fp, "[%s] %s: %s\n", stamp, level == LOG_DEBUG ? "debug" : "info", msg);
        fflush(g_log_fp);
        if (++g_log_writes > 200) {
            g_log_writes = 0;
            if (ftell(g_log_fp) > LOG_MAX_BYTES) {
                /* stop writing rather than grow forever on a long uptime */
                fclose(g_log_fp);
                g_log_fp = NULL;
            }
        }
    }
    if (g_log_echo)
        fprintf(stderr, "[%s] %s%s\n", stamp, level == LOG_DEBUG ? "debug: " : "", msg);
}

static void log_open(const char *path)
{
    struct stat st;

    if (stat(path, &st) == 0 && st.st_size > LOG_MAX_BYTES) {
        char old[256];

        snprintf(old, sizeof old, "%s.old", path);
        rename(path, old);
    }
    g_log_fp = fopen(path, "a");
    if (!g_log_fp)
        g_log_echo = 1; /* nowhere to write: fall back to stderr */
}

/* ------------------------------------------------------------------ *
 * configuration
 * ------------------------------------------------------------------ */

struct config {
    int enabled;
    char pen_type[8];     /* auto | emr | bt */
    int release_ms;       /* -1 = per pen class default */
    int stale_release_ms; /* -1 = per pen class default, 0 = disabled */
    int watch_screen;
    int skip_while_docked;
    char pen_node[64];
    char touch_node[64];
    int log_level;
};

static void cfg_defaults(struct config *c)
{
    memset(c, 0, sizeof *c);
    c->enabled = 1;
    snprintf(c->pen_type, sizeof c->pen_type, "auto");
    c->release_ms = -1;
    c->stale_release_ms = -1;
    c->watch_screen = 1;
    c->skip_while_docked = 1;
    c->pen_node[0] = '\0';
    c->touch_node[0] = '\0';
    c->log_level = LOG_INFO;
}

static int parse_int_or_auto(const char *v)
{
    if (!strcmp(v, "auto"))
        return -1;
    return (int)strtol(v, NULL, 10);
}

/* 0 when applied, -1 when the key is unknown. */
static int cfg_apply(struct config *c, const char *key, const char *value)
{
    if (!strcmp(key, "enabled")) {
        c->enabled = (int)strtol(value, NULL, 10) != 0;
    } else if (!strcmp(key, "pen_type")) {
        snprintf(c->pen_type, sizeof c->pen_type, "%s", value);
        str_lower(c->pen_type);
    } else if (!strcmp(key, "release_ms")) {
        c->release_ms = parse_int_or_auto(value);
        if (c->release_ms < 0)
            c->release_ms = -1;
    } else if (!strcmp(key, "stale_release_ms")) {
        c->stale_release_ms = parse_int_or_auto(value);
        if (c->stale_release_ms < 0)
            c->stale_release_ms = -1;
    } else if (!strcmp(key, "watch_screen")) {
        c->watch_screen = (int)strtol(value, NULL, 10) != 0;
    } else if (!strcmp(key, "skip_while_docked")) {
        c->skip_while_docked = (int)strtol(value, NULL, 10) != 0;
    } else if (!strcmp(key, "pen_node")) {
        if (!strcasecmp(value, "auto"))
            c->pen_node[0] = '\0';
        else
            snprintf(c->pen_node, sizeof c->pen_node, "%s", value);
    } else if (!strcmp(key, "touch_node")) {
        if (!strcasecmp(value, "auto"))
            c->touch_node[0] = '\0';
        else
            snprintf(c->touch_node, sizeof c->touch_node, "%s", value);
    } else if (!strcmp(key, "log_level")) {
        if (!strcmp(value, "quiet"))
            c->log_level = LOG_QUIET;
        else if (!strcmp(value, "debug"))
            c->log_level = LOG_DEBUG;
        else
            c->log_level = LOG_INFO;
    } else {
        return -1;
    }
    return 0;
}

static void cfg_load(struct config *c, const char *path)
{
    FILE *fp = fopen(path, "r");
    char line[256];
    int lineno = 0;

    if (!fp)
        return;
    while (fgets(line, sizeof line, fp)) {
        char *hash;
        char *eq;

        lineno++;
        hash = strchr(line, '#');
        if (hash)
            *hash = '\0';
        str_trim(line);
        if (!line[0])
            continue;
        eq = strchr(line, '=');
        if (!eq) {
            log_msg(LOG_INFO, "config %s:%d: ignoring line without '='", path, lineno);
            continue;
        }
        *eq = '\0';
        str_trim(line);
        str_trim(eq + 1);
        if (cfg_apply(c, line, eq + 1) < 0)
            log_msg(LOG_INFO, "config %s:%d: unknown key '%s'", path, lineno, line);
    }
    fclose(fp);
}

/* ------------------------------------------------------------------ *
 * device classification
 * ------------------------------------------------------------------ */

struct devcaps {
    unsigned stylus_keys : 1; /* BTN_STYLUS[2] / BTN_TOOL_PEN / BTN_TOOL_RUBBER */
    unsigned tool_key : 1;    /* BTN_TOOL_PEN or BTN_TOOL_RUBBER: reports proximity */
    unsigned mult_touch : 1;  /* ABS_MT_POSITION_X and _Y */
    unsigned bluetooth : 1;   /* bus type BUS_BLUETOOTH */
};

enum devclass { DEV_OTHER = 0, DEV_PEN, DEV_TOUCH };

struct idev {
    char path[64];
    char name[96];
    struct devcaps caps;
    int fd;
    int grabbed;
    int err_logged;
};

static int dev_name_matches(const char *spec, const char *path, const char *name)
{
    const char *base;

    if (!spec[0])
        return 0;
    if (!strcasecmp(spec, name))
        return 1;
    if (!strcmp(spec, path))
        return 1;
    base = strrchr(path, '/');
    base = base ? base + 1 : path;
    return !strcasecmp(spec, base);
}

static int pen_like_name(const char *name)
{
    static const char *const words[] = { "pen", "stylus", "digitizer", "wacom" };
    size_t i;

    for (i = 0; i < ARRAY_LEN(words); i++)
        if (str_has_ci(name, words[i]))
            return 1;
    return 0;
}

static int ignored_touch_name(const char *name)
{
    static const char *const words[] = {
        "touchpad", "trackpad", "keyboard", "keypad", "mouse",
        "gpio", "pogo", "hall", "button", "rotary",
    };
    size_t i;

    for (i = 0; i < ARRAY_LEN(words); i++)
        if (str_has_ci(name, words[i]))
            return 1;
    return 0;
}

/*
 * Classification order matters: anything that looks like a stylus must never
 * land in the "touch device to grab" bucket, or a finger block would take the
 * pen down with it. Ambiguity therefore resolves to DEV_PEN, which at worst
 * means "module does nothing" instead of "pen is dead".
 */
static enum devclass classify_dev(const struct config *cfg, const char *path, const char *name,
                                  const struct devcaps *caps)
{
    if (dev_name_matches(cfg->pen_node, path, name))
        return DEV_PEN;
    if (dev_name_matches(cfg->touch_node, path, name))
        return DEV_TOUCH;
    if (pen_like_name(name))
        return DEV_PEN;
    if (caps->stylus_keys)
        return DEV_PEN;
    if (caps->mult_touch && !ignored_touch_name(name))
        return DEV_TOUCH;
    return DEV_OTHER;
}

#define BIT_TEST(arr, bit) \
    (((arr)[(bit) / (8 * sizeof(unsigned long))] >> ((bit) % (8 * sizeof(unsigned long)))) & 1UL)
#define BIT_LONGS(n) ((n) / (8 * sizeof(unsigned long)) + 1)

static int dev_probe(const char *path, struct idev *out)
{
    int fd;
    unsigned long evb[BIT_LONGS(EV_CNT)];
    unsigned long keyb[BIT_LONGS(KEY_CNT)];
    unsigned long absb[BIT_LONGS(ABS_CNT)];
    struct input_id id;

    memset(out, 0, sizeof *out);
    snprintf(out->path, sizeof out->path, "%s", path);
    out->fd = -1;

    fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0)
        return -1;
    if (ioctl(fd, EVIOCGNAME(sizeof out->name - 1), out->name) < 0)
        snprintf(out->name, sizeof out->name, "(unknown)");

    memset(evb, 0, sizeof evb);
    memset(keyb, 0, sizeof keyb);
    memset(absb, 0, sizeof absb);
    ioctl(fd, EVIOCGBIT(0, sizeof evb), evb);
    ioctl(fd, EVIOCGBIT(EV_KEY, sizeof keyb), keyb);
    ioctl(fd, EVIOCGBIT(EV_ABS, sizeof absb), absb);

    out->caps.tool_key =
        (unsigned)(BIT_TEST(keyb, BTN_TOOL_PEN) || BIT_TEST(keyb, BTN_TOOL_RUBBER));
    out->caps.stylus_keys = (unsigned)(out->caps.tool_key || BIT_TEST(keyb, BTN_STYLUS) ||
                                       BIT_TEST(keyb, BTN_STYLUS2));
    out->caps.mult_touch =
        (unsigned)(BIT_TEST(absb, ABS_MT_POSITION_X) && BIT_TEST(absb, ABS_MT_POSITION_Y));
    if (ioctl(fd, EVIOCGID, &id) == 0 && id.bustype == BUS_BLUETOOTH)
        out->caps.bluetooth = 1;

    close(fd);
    return 0;
}

/* ------------------------------------------------------------------ *
 * pen type detection
 *
 * Both pen families write through the same passive EMR digitizer, so the hover
 * logic is identical for both. What differs are the traces a battery ("Air")
 * pen leaves behind: it is a Bluetooth device, and on Samsung hardware it
 * usually brings a charger/battery node with it. Those are what we look for;
 * when nothing proves otherwise we assume the standard passive pen.
 * ------------------------------------------------------------------ */

enum penclass { PENCLASS_EMR = 0, PENCLASS_BT = 1 };

static int scan_bt_bonds(const char *root, char *why, size_t why_len)
{
    static const char *const paths[] = {
        "/data/misc/bluedroid/bt_config.conf",
        "/data/vendor/bluedroid/bt_config.conf",
        "/data/misc/bluetooth/bt_config.conf",
    };
    static char buf[32768];
    size_t i;

    for (i = 0; i < ARRAY_LEN(paths); i++) {
        char path[256];

        snprintf(path, sizeof path, "%s%s", root, paths[i]);
        if (read_file_text(path, buf, sizeof buf) < 0)
            continue;
        if (str_has_ci(buf, "s pen") || str_has_ci(buf, "spen") || str_has_ci(buf, "s-pen")) {
            snprintf(why, why_len, "Bluetooth S Pen bonded (%s)", paths[i]);
            return 1;
        }
    }
    return 0;
}

static int scan_pen_power_supply(const char *root, char *why, size_t why_len, char *dock_path,
                                 size_t dock_len)
{
    char dirpath[256];
    DIR *dir;
    struct dirent *de;
    int found = 0;

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/power_supply", root);
    dir = opendir(dirpath);
    if (!dir)
        return 0;
    while ((de = readdir(dir))) {
        char candidate[512];
        char namebuf[128];
        int hit;

        if (de->d_name[0] == '.')
            continue;
        hit = str_has_ci(de->d_name, "pen");
        if (!hit) {
            snprintf(candidate, sizeof candidate, "%s/%s/name", dirpath, de->d_name);
            if (read_file_text(candidate, namebuf, sizeof namebuf) == 0)
                hit = str_has_ci(namebuf, "pen");
        }
        if (hit) {
            snprintf(why, why_len, "pen charger/battery node (%s)", de->d_name);
            if (dock_path && dock_len)
                snprintf(dock_path, dock_len, "%s/%s", dirpath, de->d_name);
            found = 1;
            break;
        }
    }
    closedir(dir);
    return found;
}

static int scan_pen_sysfs(const char *root, char *why, size_t why_len)
{
    char dirpath[256];
    DIR *dir;
    struct dirent *de;
    int found = 0;

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/sec/epen", root);
    dir = opendir(dirpath);
    if (!dir)
        return 0;
    while ((de = readdir(dir))) {
        if (str_has_ci(de->d_name, "charg") || str_has_ci(de->d_name, "batt")) {
            snprintf(why, why_len, "pen battery attribute /sys/class/sec/epen/%s", de->d_name);
            found = 1;
            break;
        }
    }
    closedir(dir);
    return found;
}

static enum penclass detect_pen_class(const char *root, const struct config *cfg,
                                      const struct idev *pens, int npens, char *why, size_t why_len,
                                      char *dock_path, size_t dock_len)
{
    int i;

    if (dock_path && dock_len)
        dock_path[0] = '\0';

    if (!strcasecmp(cfg->pen_type, "emr")) {
        snprintf(why, why_len, "pen_type=emr in config");
        return PENCLASS_EMR;
    }
    if (!strcasecmp(cfg->pen_type, "bt")) {
        snprintf(why, why_len, "pen_type=bt in config");
        return PENCLASS_BT;
    }

    for (i = 0; i < npens; i++) {
        if (pens[i].caps.bluetooth) {
            snprintf(why, why_len, "Bluetooth stylus input device '%s'", pens[i].name);
            return PENCLASS_BT;
        }
    }
    if (scan_bt_bonds(root, why, why_len))
        return PENCLASS_BT;
    if (scan_pen_power_supply(root, why, why_len, dock_path, dock_len))
        return PENCLASS_BT;
    if (scan_pen_sysfs(root, why, why_len))
        return PENCLASS_BT;

    snprintf(why, why_len, "no Bluetooth S Pen and no pen battery node found");
    return PENCLASS_EMR;
}

/* 1 when the (battery) pen reports itself charging, i.e. is magnetically docked */
static int pen_docked(const char *dock_path)
{
    char path[512];
    char buf[64];

    if (!dock_path || !dock_path[0])
        return 0;
    snprintf(path, sizeof path, "%s/status", dock_path);
    if (read_file_text(path, buf, sizeof buf) < 0)
        return 0;
    str_trim(buf);
    /* power_supply status is "Charging" / "Discharging" / "Full" / "Not charging" */
    return !strcasecmp(buf, "charging") || !strcasecmp(buf, "full");
}

/* 1 = screen off, 0 = on, -1 = unknown. root prefixes test fixtures, "" = real fs */
static int screen_is_off(const char *root)
{
    char dirpath[256];
    DIR *dir;
    struct dirent *de;
    long value;

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/backlight", root);
    dir = opendir(dirpath);
    if (dir) {
        int result = -1;

        while ((de = readdir(dir))) {
            char path[512];

            if (de->d_name[0] == '.')
                continue;
            snprintf(path, sizeof path, "%s/%s/actual_brightness", dirpath, de->d_name);
            if (read_sysfs_long(path, &value) < 0) {
                snprintf(path, sizeof path, "%s/%s/brightness", dirpath, de->d_name);
                if (read_sysfs_long(path, &value) < 0)
                    continue;
            }
            result = value <= 0 ? 1 : 0;
        }
        closedir(dir);
        if (result >= 0)
            return result;
    }

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/leds", root);
    dir = opendir(dirpath);
    if (dir) {
        while ((de = readdir(dir))) {
            char path[512];

            if (!str_has_ci(de->d_name, "backlight") && !str_has_ci(de->d_name, "lcd"))
                continue;
            snprintf(path, sizeof path, "%s/%s/brightness", dirpath, de->d_name);
            if (read_sysfs_long(path, &value) == 0) {
                closedir(dir);
                return value <= 0;
            }
        }
        closedir(dir);
    }

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/graphics/fb0/blank", root);
    if (read_sysfs_long(dirpath, &value) == 0)
        return value != 0;
    return -1;
}

/* ------------------------------------------------------------------ *
 * pen state machine
 * ------------------------------------------------------------------ */

struct penstate {
    int tool_reported_off; /* driver sent BTN_TOOL_PEN 0: it reports proximity */
    int tool_pen;
    int tool_rubber;
    int touching; /* BTN_TOUCH */
    long pressure;
    long distance;
    int64_t last_event;
    int64_t transition;
    int near;
};

static void penstate_init(struct penstate *s, int64_t now, int idle_ms)
{
    memset(s, 0, sizeof *s);
    s->last_event = now - idle_ms - 1000; /* start out of range */
    s->transition = now;
    s->near = 0;
}

static void penstate_feed(struct penstate *s, const struct pevent *ev, int64_t now)
{
    if (ev->type == EV_KEY) {
        switch (ev->code) {
        case BTN_TOOL_PEN:
            s->tool_pen = ev->value != 0;
            s->tool_reported_off |= ev->value == 0;
            s->last_event = now;
            break;
        case BTN_TOOL_RUBBER:
            s->tool_rubber = ev->value != 0;
            s->tool_reported_off |= ev->value == 0;
            s->last_event = now;
            break;
        case BTN_TOUCH:
            s->touching = ev->value != 0;
            s->last_event = now;
            break;
        case BTN_STYLUS:
        case BTN_STYLUS2:
            s->last_event = now;
            break;
        default:
            break;
        }
    } else if (ev->type == EV_ABS) {
        switch (ev->code) {
        case ABS_PRESSURE:
            s->pressure = ev->value;
            s->last_event = now;
            break;
        case ABS_DISTANCE:
            s->distance = ev->value;
            s->last_event = now;
            break;
        case ABS_X:
        case ABS_Y:
        case ABS_TILT_X:
        case ABS_TILT_Y:
            s->last_event = now;
            break;
        default:
            break;
        }
    } else if (ev->type == EV_SYN && ev->code == SYN_DROPPED) {
        /* we lost events; do not let the safety timeout fire immediately */
        s->last_event = now;
    }
}

/* Returns the current "pen is in range" verdict and records transitions. */
static int penstate_update(struct penstate *s, int64_t now, int idle_ms, int stale_ms)
{
    int near;

    if (s->touching || s->pressure > 0) {
        near = 1; /* tip on the panel */
    } else if (s->tool_pen || s->tool_rubber) {
        near = 1; /* hovering */
    } else if (s->tool_reported_off) {
        near = 0; /* the driver reports proximity and says the pen left */
    } else {
        /* digitizer that never sends tool keys: treat activity as hovering */
        near = (now - s->last_event) <= idle_ms;
    }

    /*
     * Safety net: drivers occasionally lose the "pen left" report (resume from
     * suspend, controller reset). Never hold the block on a pen gone silent.
     */
    if (near && stale_ms > 0 && (s->tool_pen || s->tool_rubber) && !s->touching && s->pressure == 0 &&
        (now - s->last_event) > stale_ms)
        near = 0;

    if (near != s->near) {
        s->near = near;
        s->transition = now;
    }
    return near;
}

/* ------------------------------------------------------------------ *
 * block scheduling (grab / release timing)
 * ------------------------------------------------------------------ */

enum block_action { BLOCK_NONE = 0, BLOCK_GRAB, BLOCK_RELEASE };

struct blockstate {
    int blocked;
    int64_t due; /* when the deferred release is due, 0 = not scheduled */
};

static enum block_action block_step(struct blockstate *bs, int near, int64_t transition_ms,
                                    int64_t now, int release_ms)
{
    if (near) {
        bs->due = 0;
        if (!bs->blocked) {
            bs->blocked = 1;
            return BLOCK_GRAB;
        }
        return BLOCK_NONE;
    }
    if (!bs->blocked)
        return BLOCK_NONE;
    if (bs->due == 0)
        bs->due = transition_ms + release_ms;
    if (now >= bs->due) {
        bs->blocked = 0;
        bs->due = 0;
        return BLOCK_RELEASE;
    }
    return BLOCK_NONE;
}

/* ------------------------------------------------------------------ *
 * daemon
 * ------------------------------------------------------------------ */

struct daemon {
    struct config cfg;
    const char *root; /* sysfs root prefix, "" in production */
    int dry_run;

    struct idev pens[MAX_PENS];
    int npens;
    struct idev touch[MAX_TOUCH];
    int ntouch;

    enum penclass pen_class;
    char class_why[192];
    char dock_path[192];

    struct penstate ps;
    struct blockstate bs;
    int pen_ready;

    int64_t last_scan;
    int64_t last_screen;
    int64_t last_dock;
    int screen_off;
};

static struct daemon g;
static volatile sig_atomic_t g_stop;
static char g_scan_err[96];

static void on_signal(int sig)
{
    (void)sig;
    g_stop = 1;
}

static int dev_open_fd(struct idev *dev)
{
    if (dev->fd >= 0)
        return 0;
    dev->fd = open(dev->path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    return dev->fd >= 0 ? 0 : -1;
}

static void dev_close(struct idev *dev)
{
    if (dev->fd < 0)
        return;
    if (dev->grabbed) {
        ioctl(dev->fd, EVIOCGRAB, (void *)0);
        dev->grabbed = 0;
    }
    close(dev->fd);
    dev->fd = -1;
}

static int dev_alive(const struct idev *dev)
{
    char buf[8];

    if (dev->fd < 0)
        return 0;
    if (ioctl(dev->fd, EVIOCGNAME(sizeof buf), buf) >= 0)
        return 1;
    return errno != ENODEV;
}

static int touch_grab(struct idev *dev, int on)
{
    if (dev->fd < 0 && dev_open_fd(dev) < 0)
        return -1;
    if (dev->grabbed == on)
        return 0;
    if (!g.dry_run && ioctl(dev->fd, EVIOCGRAB, (void *)(intptr_t)on) < 0) {
        if (!dev->err_logged) {
            log_msg(LOG_INFO, "cannot %s grab on %s (%s): %s", on ? "set" : "clear", dev->name,
                    dev->path, strerror(errno));
            dev->err_logged = 1;
        }
        return -1;
    }
    dev->err_logged = 0;
    dev->grabbed = on;
    return 0;
}

static void apply_block(int on)
{
    int i;

    for (i = 0; i < g.ntouch; i++)
        touch_grab(&g.touch[i], on);
}

static void pen_add(const struct idev *probe)
{
    int i;
    int slot;

    for (i = 0; i < g.npens; i++)
        if (!strcmp(g.pens[i].path, probe->path))
            return;
    if (g.npens >= MAX_PENS)
        return;

    /* the digitiser itself (the one with BTN_TOOL_PEN) comes first */
    slot = (probe->caps.tool_key || g.npens == 0) ? 0 : g.npens;
    for (i = g.npens; i > slot; i--)
        g.pens[i] = g.pens[i - 1];
    g.pens[slot] = *probe;
    g.pens[slot].fd = -1;
    g.npens++;
    log_msg(LOG_INFO, "pen device: %s (%s)", probe->name, probe->path);
}

static void touch_add(const struct idev *probe)
{
    int i;

    for (i = 0; i < g.ntouch; i++)
        if (!strcmp(g.touch[i].path, probe->path))
            return;
    if (g.ntouch >= MAX_TOUCH)
        return;
    g.touch[g.ntouch] = *probe;
    g.touch[g.ntouch].fd = -1;
    g.ntouch++;
    log_msg(LOG_INFO, "touch device: %s (%s)", probe->name, probe->path);
    if (g.bs.blocked)
        touch_grab(&g.touch[g.ntouch - 1], 1);
}

static int dev_is_tracked(const char *path)
{
    int i;

    for (i = 0; i < g.npens; i++)
        if (!strcmp(g.pens[i].path, path))
            return 1;
    for (i = 0; i < g.ntouch; i++)
        if (!strcmp(g.touch[i].path, path))
            return 1;
    return 0;
}

static void scan_devices(void)
{
    DIR *dir;
    struct dirent *de;
    int i;

    for (i = 0; i < g.npens;) {
        if (!dev_alive(&g.pens[i])) {
            log_msg(LOG_INFO, "pen device %s disappeared", g.pens[i].name);
            dev_close(&g.pens[i]);
            g.pens[i] = g.pens[--g.npens];
            g.pen_ready = 0;
            continue;
        }
        i++;
    }
    for (i = 0; i < g.ntouch;) {
        if (!dev_alive(&g.touch[i])) {
            log_msg(LOG_INFO, "touch device %s disappeared", g.touch[i].name);
            dev_close(&g.touch[i]);
            g.touch[i] = g.touch[--g.ntouch];
            continue;
        }
        i++;
    }

    dir = opendir("/dev/input");
    if (!dir) {
        char msg[96];

        snprintf(msg, sizeof msg, "cannot open /dev/input: %s", strerror(errno));
        if (strcmp(msg, g_scan_err)) { /* only when the problem changes */
            snprintf(g_scan_err, sizeof g_scan_err, "%s", msg);
            log_msg(LOG_INFO, "%s", msg);
        }
        return;
    }
    g_scan_err[0] = '\0';
    while ((de = readdir(dir))) {
        char path[64];
        struct idev probe;
        enum devclass cls;

        if (strncmp(de->d_name, "event", 5) != 0)
            continue;
        snprintf(path, sizeof path, "/dev/input/%s", de->d_name);
        if (dev_is_tracked(path))
            continue;
        if (dev_probe(path, &probe) < 0)
            continue;
        cls = classify_dev(&g.cfg, probe.path, probe.name, &probe.caps);
        if (cls == DEV_PEN)
            pen_add(&probe);
        else if (cls == DEV_TOUCH)
            touch_add(&probe);
        else
            log_msg(LOG_DEBUG, "ignoring %s (%s)", path, probe.name);
    }
    closedir(dir);

    if (g.bs.blocked)
        apply_block(1); /* pick up devices that appeared while blocking */
}

static void prepare_pen(void)
{
    struct idev *pen;
    int i;

    if (g.pen_ready || g.npens == 0)
        return;

    pen = &g.pens[0];
    if (dev_open_fd(pen) < 0) {
        char msg[96];

        snprintf(msg, sizeof msg, "cannot open pen device %s: %s", pen->path, strerror(errno));
        if (strcmp(msg, g_scan_err)) {
            snprintf(g_scan_err, sizeof g_scan_err, "%s", msg);
            log_msg(LOG_INFO, "%s", msg);
        }
        return;
    }
    for (i = 1; i < g.npens; i++)
        dev_open_fd(&g.pens[i]);

    g.pen_class = detect_pen_class(g.root, &g.cfg, g.pens, g.npens, g.class_why, sizeof g.class_why,
                                   g.dock_path, sizeof g.dock_path);
    log_msg(LOG_INFO, "pen class: %s (%s)",
            g.pen_class == PENCLASS_BT ? "Bluetooth / Air pen" : "passive EMR pen", g.class_why);

    penstate_init(&g.ps, now_ms(), ACTIVITY_IDLE_MS);
    g.pen_ready = 1;
}

static void read_pen_events(void)
{
    int i;

    for (i = 0; i < g.npens; i++) {
        struct idev *pen = &g.pens[i];

        if (pen->fd < 0)
            continue;
        for (;;) {
            unsigned char buf[EV_REC_SIZE * 64];
            struct pevent evs[64];
            ssize_t n;
            int count, j;
            int64_t now;

            n = read(pen->fd, buf, sizeof buf);
            if (n <= 0) {
                if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK))
                    break;
                if (n < 0 && errno == EINTR)
                    continue;
                log_msg(LOG_INFO, "read from %s failed: %s", pen->name, strerror(errno));
                dev_close(pen);
                g.pen_ready = 0;
                break;
            }
            if (n % EV_REC_SIZE) {
                log_msg(LOG_DEBUG, "short evdev read (%ld bytes) on %s", (long)n, pen->name);
                break;
            }
            count = decode_events(buf, (size_t)n, evs, ARRAY_LEN(evs));
            now = now_ms();
            for (j = 0; j < count; j++)
                penstate_feed(&g.ps, &evs[j], now);
        }
    }
}

static void update_state(void)
{
    int64_t now = now_ms();
    int stale_ms;
    int release_ms;
    int near;
    enum block_action action;

    if (!g.pen_ready) {
        if (g.bs.blocked) {
            apply_block(0);
            g.bs.blocked = 0;
            g.bs.due = 0;
            log_msg(LOG_INFO, "pen device lost -> touch input restored");
        }
        return;
    }

    stale_ms = g.cfg.stale_release_ms >= 0 ? g.cfg.stale_release_ms
                                           : (g.pen_class == PENCLASS_BT ? 12000 : 8000);
    release_ms = g.cfg.release_ms >= 0 ? g.cfg.release_ms : (g.pen_class == PENCLASS_BT ? 300 : 120);
    near = penstate_update(&g.ps, now, ACTIVITY_IDLE_MS, stale_ms);

    /* a docked, charging battery pen must never be able to lock touch out */
    if (near && g.pen_class == PENCLASS_BT && g.cfg.skip_while_docked) {
        if (now - g.last_dock >= 2000) {
            g.last_dock = now;
            if (pen_docked(g.dock_path)) {
                log_msg(LOG_DEBUG, "pen is docked/charging, not blocking");
                near = 0;
                g.ps.transition = now;
            }
        }
    }

    if (g.cfg.watch_screen && now - g.last_screen >= 500) {
        g.last_screen = now;
        g.screen_off = screen_is_off(g.root) > 0;
    }
    if (near && g.screen_off) {
        /* pen hovering with the panel off: do not swallow the next wake touch */
        near = 0;
        g.ps.transition = now;
    }

    action = block_step(&g.bs, near, g.ps.transition, now, release_ms);
    if (action == BLOCK_GRAB) {
        apply_block(1);
        log_msg(LOG_INFO, "pen hovering -> touch input blocked");
    } else if (action == BLOCK_RELEASE) {
        apply_block(0);
        log_msg(LOG_INFO, "pen away -> touch input restored");
    }
}

static const char *class_name(enum devclass c)
{
    switch (c) {
    case DEV_PEN:
        return "PEN";
    case DEV_TOUCH:
        return "TOUCH";
    default:
        return "other";
    }
}

static void dump_devices(void)
{
    DIR *dir;
    struct dirent *de;

    printf("input devices:\n");
    dir = opendir("/dev/input");
    if (!dir) {
        printf("  cannot open /dev/input: %s\n", strerror(errno));
        return;
    }
    while ((de = readdir(dir))) {
        char path[64];
        struct idev probe;

        if (strncmp(de->d_name, "event", 5) != 0)
            continue;
        snprintf(path, sizeof path, "/dev/input/%s", de->d_name);
        if (dev_probe(path, &probe) < 0)
            continue;
        printf("  %-20s %-26s %-5s%s%s\n", path, probe.name,
               class_name(classify_dev(&g.cfg, probe.path, probe.name, &probe.caps)),
               probe.caps.tool_key ? " tool" : "", probe.caps.bluetooth ? " bluetooth" : "");
    }
    closedir(dir);
}

static void usage(FILE *out)
{
    fprintf(out,
            "palmguard %s - block touch input while an S Pen is hovering\n"
            "\n"
            "usage: palmguard [options]\n"
            "  -c FILE   configuration file (default " DEFAULT_STATE_DIR "/config.conf)\n"
            "  -s DIR    state directory (default " DEFAULT_STATE_DIR ")\n"
            "  -d        dump detected input devices and exit\n"
            "  -n        dry run: log decisions, never grab\n"
            "  -v        also log to stderr\n"
            "  -h        this help\n",
            PALMGUARD_VERSION);
}

static int write_pidfile(const char *path)
{
    FILE *fp = fopen(path, "w");
    int rc;

    if (!fp)
        return -1;
    rc = fprintf(fp, "%ld\n", (long)getpid()) < 0 ? -1 : 0;
    fclose(fp);
    return rc;
}

#ifndef PALMGUARD_NO_MAIN

int main(int argc, char **argv)
{
    char state_dir[192] = DEFAULT_STATE_DIR;
    char conf_path[256];
    char log_path[256];
    char pid_path[256];
    const char *conf_opt = NULL;
    int dump = 0;
    int opt;

    g.root = "";
    g_log_level = LOG_QUIET; /* stay quiet until the config is read */
    cfg_defaults(&g.cfg);

    while ((opt = getopt(argc, argv, "c:s:dnvh")) != -1) {
        switch (opt) {
        case 'c':
            conf_opt = optarg;
            break;
        case 's':
            snprintf(state_dir, sizeof state_dir, "%s", optarg);
            break;
        case 'd':
            dump = 1;
            break;
        case 'n':
            g.dry_run = 1;
            break;
        case 'v':
            g_log_echo = 1;
            break;
        case 'h':
            usage(stdout);
            return 0;
        default:
            usage(stderr);
            return 2;
        }
    }

    if (conf_opt)
        snprintf(conf_path, sizeof conf_path, "%s", conf_opt);
    else
        snprintf(conf_path, sizeof conf_path, "%s/config.conf", state_dir);

    cfg_load(&g.cfg, conf_path);
    g_log_level = g.cfg.log_level;

    if (dump) {
        scan_devices();
        dump_devices();
        if (g.npens > 0) {
            enum penclass cls = detect_pen_class(g.root, &g.cfg, g.pens, g.npens, g.class_why,
                                                 sizeof g.class_why, g.dock_path, sizeof g.dock_path);

            printf("pen class: %s (%s)\n", cls == PENCLASS_BT ? "Bluetooth / Air pen" : "passive EMR pen",
                   g.class_why);
        } else {
            printf("pen class: unknown (no pen device found)\n");
        }
        return 0;
    }

    if (!g.cfg.enabled) {
        fprintf(stderr, "palmguard: disabled in %s\n", conf_path);
        return 0;
    }

    snprintf(log_path, sizeof log_path, "%s/palmguard.log", state_dir);
    snprintf(pid_path, sizeof pid_path, "%s/palmguard.pid", state_dir);
    log_open(log_path);

    if (geteuid() != 0)
        log_msg(LOG_INFO, "warning: not running as root, grabbing input devices will fail");

    signal(SIGTERM, on_signal);
    signal(SIGINT, on_signal);
    signal(SIGHUP, SIG_IGN);

    log_msg(LOG_INFO, "starting (version %s, dry-run %s)", PALMGUARD_VERSION, g.dry_run ? "yes" : "no");
    write_pidfile(pid_path);

    while (!g_stop) {
        int64_t now = now_ms();
        struct pollfd pfds[MAX_PENS];
        int timeout = 200;
        int nfds = 0;
        int i;

        if (now - g.last_scan >= 1000) {
            g.last_scan = now;
            scan_devices();
        }
        prepare_pen();

        for (i = 0; i < g.npens; i++) {
            if (g.pens[i].fd < 0)
                continue;
            pfds[nfds].fd = g.pens[i].fd;
            pfds[nfds].events = POLLIN;
            pfds[nfds].revents = 0;
            nfds++;
        }
        if (nfds == 0) {
            update_state();
            sleep_ms(200);
            continue;
        }

        if (g.bs.blocked && g.bs.due > 0) {
            int64_t left = g.bs.due - now;

            if (left < 0)
                left = 0;
            if (left < timeout)
                timeout = (int)left;
        }

        if (poll(pfds, (nfds_t)nfds, timeout) > 0)
            read_pen_events();

        update_state();
    }

    log_msg(LOG_INFO, "stopping, releasing input devices");
    apply_block(0);
    {
        int i;

        for (i = 0; i < g.ntouch; i++)
            dev_close(&g.touch[i]);
        for (i = 0; i < g.npens; i++)
            dev_close(&g.pens[i]);
    }
    unlink(pid_path);
    return 0;
}

#endif /* PALMGUARD_NO_MAIN */
