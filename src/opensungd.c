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
#include <linux/uinput.h>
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

#define OPENSUNG_VERSION "4.0.0"

#define ARRAY_LEN(a) (sizeof(a) / sizeof((a)[0]))
#define LOG_QUIET 0
#define LOG_INFO 1
#define LOG_DEBUG 2
#define LOG_TRACE 3

#define MAX_TOUCH 8
#define MAX_PENS 2

#define DEFAULT_STATE_DIR "/data/adb/opensung"
/* the companion app that draws the hover menu; "" or "off" disables the link */
#define DEFAULT_APP_PACKAGE "com.smileyface.opensung"
#define LOG_MAX_BYTES (512 * 1024)

/* defined further down */
struct pevent;
struct idev;
static void write_status(void);
static int pen_hover_idle_ms(const struct idev *pen);
static int hover_idle_ms(void);
static int ev_is_finger_contact(const struct pevent *ev);
static void note_combined(struct idev *dev, const char *why);
static int pen_abs_range(int fd, uint16_t code, int *low, int *high);
static int pen_abs_limits(int fd, uint16_t code, int *low, int *high);

/* Digitisers that report proximity with BTN_TOOL_PEN track the pen exactly, so
 * only a short activity fallback is needed. Digitisers that never send tool
 * keys (some Samsung kernels report hover only as ABS pressure/distance, and a
 * pen held still can go completely silent while it is still in range) need a
 * much longer window or the block would drop out mid-hover - which is exactly
 * the failure this constant used to cause. */
#define ACTIVITY_IDLE_MS 400
#define HOVER_IDLE_TOOL_MS 400
#define HOVER_IDLE_NOTOOL_MS 1500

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
        fprintf(g_log_fp, "[%s] %s: %s\n", stamp,
                level == LOG_TRACE ? "trace" : level == LOG_DEBUG ? "debug" : "info", msg);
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
        fprintf(stderr, "[%s] %s%s\n", stamp,
                level == LOG_TRACE ? "trace: " : level == LOG_DEBUG ? "debug: " : "", msg);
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
    int hover_idle_ms;    /* -1 = per digitiser default, silence before "pen gone" */
    int stale_release_ms; /* -1 = per pen class default, 0 = disabled */
    int watch_screen;
    int skip_while_docked;
    char pen_node[64];
    char touch_node[64];
    char app_package[64]; /* companion app, "" = no integration */
    int app_heartbeat_ms; /* repeat the hover state this often, 0 = transitions only */
    int pen_button_code;  /* -1 = detect it, 0 = ignore the button, >0 = this code */
    int pen_swipes;       /* hold the side button and move over the digitiser */
    int swipe_distance_pct; /* axis span needed for a directional action */
    int tap_ms;           /* a press shorter than this is a tap */
    int multi_gap_ms;     /* longest gap between taps of one double/triple */
    int hold_ms;          /* a press at least this long is a hold */
    int log_level;
};

static void cfg_defaults(struct config *c)
{
    memset(c, 0, sizeof *c);
    c->enabled = 1;
    snprintf(c->pen_type, sizeof c->pen_type, "auto");
    c->release_ms = -1;
    c->hover_idle_ms = -1;
    c->stale_release_ms = -1;
    c->watch_screen = 1;
    c->skip_while_docked = 1;
    c->pen_node[0] = '\0';
    c->touch_node[0] = '\0';
    snprintf(c->app_package, sizeof c->app_package, "%s", DEFAULT_APP_PACKAGE);
    c->app_heartbeat_ms = 2500;
    c->pen_button_code = -1;
    c->pen_swipes = 1;
    c->swipe_distance_pct = 7;
    c->tap_ms = 250;
    c->multi_gap_ms = 350;
    c->hold_ms = 600;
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
    } else if (!strcmp(key, "hover_idle_ms")) {
        c->hover_idle_ms = parse_int_or_auto(value);
        if (c->hover_idle_ms < 1)
            c->hover_idle_ms = -1;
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
    } else if (!strcmp(key, "app_package")) {
        if (!strcasecmp(value, "off") || !strcasecmp(value, "none"))
            c->app_package[0] = '\0';
        else
            snprintf(c->app_package, sizeof c->app_package, "%s", value);
    } else if (!strcmp(key, "app_heartbeat_ms")) {
        c->app_heartbeat_ms = (int)strtol(value, NULL, 10);
        if (c->app_heartbeat_ms < 0)
            c->app_heartbeat_ms = 0;
    } else if (!strcmp(key, "pen_button_code")) {
        if (!strcasecmp(value, "off") || !strcasecmp(value, "none") || !strcmp(value, "0"))
            c->pen_button_code = 0;
        else if (!strcasecmp(value, "auto") || !strcmp(value, "-1"))
            c->pen_button_code = -1;
        else
            c->pen_button_code = (int)strtol(value, NULL, 0); /* 0x14b works */
        if (c->pen_button_code < -1 || c->pen_button_code >= KEY_CNT)
            c->pen_button_code = 0;
    } else if (!strcmp(key, "pen_swipes")) {
        c->pen_swipes = (int)strtol(value, NULL, 10) != 0;
        if (!strcasecmp(value, "off"))
            c->pen_swipes = 0;
    } else if (!strcmp(key, "swipe_distance_pct")) {
        c->swipe_distance_pct = (int)strtol(value, NULL, 10);
        if (c->swipe_distance_pct < 2 || c->swipe_distance_pct > 50)
            c->swipe_distance_pct = 7;
    } else if (!strcmp(key, "tap_ms")) {
        c->tap_ms = (int)strtol(value, NULL, 10);
        if (c->tap_ms < 50 || c->tap_ms > 2000)
            c->tap_ms = 250;
    } else if (!strcmp(key, "multi_gap_ms")) {
        c->multi_gap_ms = (int)strtol(value, NULL, 10);
        if (c->multi_gap_ms < 100 || c->multi_gap_ms > 2000)
            c->multi_gap_ms = 350;
    } else if (!strcmp(key, "hold_ms")) {
        c->hold_ms = (int)strtol(value, NULL, 10);
        if (c->hold_ms < 200 || c->hold_ms > 3000)
            c->hold_ms = 600;
    } else if (!strcmp(key, "log_level")) {
        if (!strcmp(value, "quiet"))
            c->log_level = LOG_QUIET;
        else if (!strcmp(value, "debug"))
            c->log_level = LOG_DEBUG;
        else if (!strcmp(value, "trace"))
            c->log_level = LOG_TRACE;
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

#define BIT_TEST(arr, bit) \
    (((arr)[(bit) / (8 * sizeof(unsigned long))] >> ((bit) % (8 * sizeof(unsigned long)))) & 1UL)
#define BIT_LONGS(n) ((n) / (8 * sizeof(unsigned long)) + 1)

struct devcaps {
    unsigned stylus_keys : 1; /* BTN_STYLUS[2] / BTN_TOOL_PEN / BTN_TOOL_RUBBER */
    unsigned tool_key : 1;    /* BTN_TOOL_PEN or BTN_TOOL_RUBBER: reports proximity */
    unsigned touch_key : 1;   /* BTN_TOUCH */
    unsigned tilt : 1;        /* ABS_TILT_X or ABS_TILT_Y: only pens have these */
    unsigned mult_touch : 1;  /* ABS_MT_POSITION_X and _Y */
    unsigned direct : 1;      /* INPUT_PROP_DIRECT: the panel itself */
    unsigned bluetooth : 1;   /* bus type BUS_BLUETOOTH */
};

enum devclass { DEV_OTHER = 0, DEV_PEN, DEV_TOUCH };

static const char *class_name(enum devclass c);

struct idev {
    char path[64];
    char name[96];
    char driver[40]; /* kernel driver behind it, e.g. wacom_w90xx, nt36xxx */
    char phys[40];
    struct devcaps caps;
    unsigned long absb[BIT_LONGS(ABS_CNT)];
    int fd;
    int grabbed;
    int err_logged;
    int combined;      /* this node carries pen *and* finger events */
    int combined_logged;
    int mirrored;      /* touch: Android reads our uinput mirror, not this node */
};

/*
 * Ask sysfs who is really behind an event node. EVIOCGNAME only gives the name
 * the driver chose; the driver itself (wacom_w90xx, nt36xxx, focaltech, ...) is
 * what makes a device report recognisable, and it is what a bug report needs.
 */
static void sysfs_dev_attr(const char *event_path, const char *attr, char *out, size_t len)
{
    char path[320];
    const char *base = strrchr(event_path, '/');
    const char *slash;

    if (len == 0)
        return;
    out[0] = '\0';
    base = base ? base + 1 : event_path;
    snprintf(path, sizeof path, "/sys/class/input/%s/device/%s", base, attr);
    if (!strcmp(attr, "driver")) {
        char target[256];
        ssize_t n = readlink(path, target, sizeof target - 1);

        if (n <= 0)
            return;
        target[n] = '\0';
        slash = strrchr(target, '/');
        snprintf(out, len, "%s", slash ? slash + 1 : target);
        return;
    }
    if (read_file_text(path, out, len) == 0)
        str_trim(out);
    else
        out[0] = '\0';
}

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
static enum devclass classify_dev_ex(const struct config *cfg, const char *path, const char *name,
                                     const struct devcaps *caps, char *why, size_t why_len)
{
    if (why_len)
        why[0] = '\0';
#define WHY(...)                                                                                   \
    do {                                                                                           \
        if (why_len)                                                                               \
            snprintf(why, why_len, __VA_ARGS__);                                                   \
    } while (0)

    if (dev_name_matches(cfg->pen_node, path, name)) {
        WHY("forced to PEN by pen_node in the config");
        return DEV_PEN;
    }
    if (dev_name_matches(cfg->touch_node, path, name)) {
        WHY("forced to TOUCH by touch_node in the config");
        return DEV_TOUCH;
    }
    if (pen_like_name(name)) {
        WHY("pen-like name");
        return DEV_PEN;
    }
    if (caps->stylus_keys) {
        WHY("reports stylus tool keys");
        return DEV_PEN;
    }
    /* tilt axes are a pen-only property, so an oddly named digitiser node that
     * reports no tool keys at all is still recognised as the pen - without
     * this, such a node would land in DEV_OTHER and nothing would ever block */
    if (caps->tilt && !caps->mult_touch) {
        WHY("tilt axes without multitouch");
        return DEV_PEN;
    }
    /* everything that can deliver a finger: multitouch, or a direct-input panel
     * that reports a single contact. Wide on purpose - a touch node that is not
     * grabbed is a finger that still works. */
    if (ignored_touch_name(name)) {
        WHY("name looks like keys/a touchpad, not the panel");
        return DEV_OTHER;
    }
    if (caps->mult_touch) {
        WHY("multitouch axes");
        return DEV_TOUCH;
    }
    if (caps->direct && caps->touch_key) {
        WHY("direct-input panel with BTN_TOUCH");
        return DEV_TOUCH;
    }
    WHY("nothing pen-like or finger-like");
    return DEV_OTHER;
#undef WHY
}


static int dev_probe(const char *path, struct idev *out)
{
    int fd;
    unsigned long evb[BIT_LONGS(EV_CNT)];
    unsigned long keyb[BIT_LONGS(KEY_CNT)];
    unsigned long absb[BIT_LONGS(ABS_CNT)];
    unsigned long propb[BIT_LONGS(INPUT_PROP_CNT)];
    struct input_id id;

    memset(out, 0, sizeof *out);
    snprintf(out->path, sizeof out->path, "%s", path);
    out->fd = -1;

    fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0)
        return -1;
    if (ioctl(fd, EVIOCGNAME(sizeof out->name - 1), out->name) < 0)
        snprintf(out->name, sizeof out->name, "(unknown)");
    sysfs_dev_attr(path, "driver", out->driver, sizeof out->driver);
    sysfs_dev_attr(path, "phys", out->phys, sizeof out->phys);

    memset(evb, 0, sizeof evb);
    memset(keyb, 0, sizeof keyb);
    memset(absb, 0, sizeof absb);
    memset(propb, 0, sizeof propb);
    ioctl(fd, EVIOCGBIT(0, sizeof evb), evb);
    ioctl(fd, EVIOCGBIT(EV_KEY, sizeof keyb), keyb);
    ioctl(fd, EVIOCGBIT(EV_ABS, sizeof absb), absb);
    ioctl(fd, EVIOCGPROP(sizeof propb), propb);

    out->caps.tool_key =
        (unsigned)(BIT_TEST(keyb, BTN_TOOL_PEN) || BIT_TEST(keyb, BTN_TOOL_RUBBER));
    out->caps.touch_key = (unsigned)BIT_TEST(keyb, BTN_TOUCH);
    out->caps.tilt =
        (unsigned)(BIT_TEST(absb, ABS_TILT_X) || BIT_TEST(absb, ABS_TILT_Y));
    out->caps.stylus_keys = (unsigned)(out->caps.tool_key || BIT_TEST(keyb, BTN_STYLUS) ||
                                       BIT_TEST(keyb, BTN_STYLUS2));
    out->caps.direct = (unsigned)BIT_TEST(propb, INPUT_PROP_DIRECT);
    out->caps.mult_touch =
        (unsigned)(BIT_TEST(absb, ABS_MT_POSITION_X) && BIT_TEST(absb, ABS_MT_POSITION_Y));
    memcpy(out->absb, absb, sizeof absb);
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

/* Battery / charging / dock state for a Bluetooth pen's power supply node. */

struct pen_power {
    int battery;  /* 0..100, -1 when unknown */
    int charging; /* 1 while the node reports Charging */
    int docked;   /* 1 while Charging or Full: magnetically attached */
    char name[64];
};

static int read_int_file(const char *path, int *out)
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
    if (end == buf || errno != 0 || v < -1000000 || v > 100000000)
        return -1;
    *out = (int)v;
    return 0;
}

static void pen_power_read(const char *dock_path, struct pen_power *out)
{
    char path[320];
    char status[64];
    const char *base;
    int v;
    int i;

    memset(out, 0, sizeof *out);
    out->battery = -1;
    if (!dock_path || !dock_path[0])
        return;
    base = strrchr(dock_path, '/');
    snprintf(out->name, sizeof out->name, "%s", base ? base + 1 : dock_path);

    snprintf(path, sizeof path, "%s/capacity", dock_path);
    if (read_int_file(path, &v) == 0 && v >= 0 && v <= 100) {
        out->battery = v;
    } else {
        static const char *const nows[] = { "charge_now", "energy_now" };
        static const char *const fulls[] = { "charge_full", "energy_full" };
        int now = -1;
        int full = -1;

        for (i = 0; i < 2 && (now < 0 || full < 0); i++) {
            snprintf(path, sizeof path, "%s/%s", dock_path, nows[i]);
            if (read_int_file(path, &v) == 0)
                now = v;
            snprintf(path, sizeof path, "%s/%s", dock_path, fulls[i]);
            if (read_int_file(path, &v) == 0)
                full = v;
        }
        if (now >= 0 && full > 0) {
            long pct = (long)now * 100 / full;

            out->battery = (int)(pct < 0 ? 0 : pct > 100 ? 100 : pct);
        }
    }

    status[0] = '\0';
    snprintf(path, sizeof path, "%s/status", dock_path);
    if (read_file_text(path, status, sizeof status) == 0) {
        str_trim(status);
        if (!strcasecmp(status, "charging")) {
            out->charging = 1;
            out->docked = 1;
        } else if (!strcasecmp(status, "full")) {
            out->docked = 1;
        }
    }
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

/*
 * 1 = screen off, 0 = on, -1 = unknown. root prefixes test fixtures, "" = real fs.
 *
 * This only decides whether to *skip* blocking, so a false "off" silently turns
 * the module into a no-op - which is exactly what used to happen. It therefore
 * trusts nothing but a backlight's actual_brightness, i.e. what the panel is
 * really showing. A plain "brightness" of 0 is a perfectly normal "screen on,
 * slider at minimum" state and must never be read as "off", and framebuffer or
 * LED nodes are guesses that are absent or meaningless on many kernels.
 */
static int drm_dpms_state(const char *root)
{
    char dirpath[256];
    DIR *dir;
    struct dirent *de;
    int result = -1;

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/drm", root);
    dir = opendir(dirpath);
    if (!dir)
        return -1;
    while ((de = readdir(dir)) && result < 0) {
        char path[512];
        char buf[32];

        if (strncmp(de->d_name, "card", 4) != 0)
            continue;
        snprintf(path, sizeof path, "%s/%s/dpms", dirpath, de->d_name);
        if (read_file_text(path, buf, sizeof buf) < 0)
            continue;
        str_trim(buf);
        if (!strcasecmp(buf, "on"))
            result = 0;
        else if (!strcasecmp(buf, "off") || !strcasecmp(buf, "standby") ||
                 !strcasecmp(buf, "suspend"))
            result = 1;
    }
    closedir(dir);
    return result;
}

static int backlight_is_off(const char *root)
{
    char dirpath[256];
    DIR *dir;
    struct dirent *de;
    long value;
    int result = -1;

    snprintf(dirpath, sizeof dirpath, "%s/sys/class/backlight", root);
    dir = opendir(dirpath);
    if (!dir)
        return -1;
    while ((de = readdir(dir)) && result < 0) {
        char path[512];

        if (de->d_name[0] == '.')
            continue;
        snprintf(path, sizeof path, "%s/%s/actual_brightness", dirpath, de->d_name);
        if (read_sysfs_long(path, &value) == 0)
            result = value <= 0 ? 1 : 0;
    }
    closedir(dir);
    return result;
}

/*
 * 1 = screen off, 0 = on, -1 = unknown. root prefixes test fixtures, "" = real fs.
 *
 * This only ever decides whether to *skip* blocking, so a wrong "off" turns the
 * module into a silent no-op - which is precisely what happened on the T733:
 * /sys/class/graphics/fb0/blank reads 1 there even while the panel is lit, and
 * that guess used to be trusted. Only two things are trusted now:
 *
 *   1. the DRM connector's dpms state - what the display pipeline is doing;
 *   2. a backlight's actual_brightness - what the panel is really showing.
 *
 * A plain "brightness" of 0 is "screen on, slider at minimum" and is never read
 * as "off". Unknown means "on": the guard may only make the module less eager,
 * never blind.
 */
static int screen_is_off(const char *root)
{
    int state = drm_dpms_state(root);

    if (state >= 0)
        return state;
    return backlight_is_off(root);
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
    long tilt_x;
    long tilt_y;
    int64_t last_event;
    int64_t transition;
    int near;
    char reason[28]; /* what made it decide, for the log */
};

static void penstate_init(struct penstate *s, int64_t now)
{
    memset(s, 0, sizeof *s);
    /* start out of range no matter which idle window the digitiser gets */
    s->last_event = now - 60000;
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
        case ABS_TILT_X:
            s->tilt_x = ev->value;
            s->last_event = now;
            break;
        case ABS_TILT_Y:
            s->tilt_y = ev->value;
            s->last_event = now;
            break;
        case ABS_X:
        case ABS_Y:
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

/*
 * Decode proximity out of a key bitset.
 *
 * The kernel reports the *current* state here, not the last event, which is what
 * makes this the one trustworthy source for a pen that is held still: evdev
 * filters unchanged values for devices without INPUT_PROP_DIRECT (the T733's
 * sec_e-pen is one), so a motionless hovering pen can be completely silent while
 * it is very much in range. 1 = in range, 0 = gone, -1 = this device cannot say.
 */
static int tool_from_keybits(const unsigned long *keyb)
{
    if (BIT_TEST(keyb, BTN_TOOL_PEN) || BIT_TEST(keyb, BTN_TOOL_RUBBER))
        return 1;
    if (BIT_TEST(keyb, BTN_TOUCH))
        return 1;
    return 0;
}

static int pen_tool_state(const struct idev *pen)
{
    unsigned long keyb[BIT_LONGS(KEY_CNT)];

    if (pen->fd < 0 || !pen->caps.tool_key)
        return -1;
    memset(keyb, 0, sizeof keyb);
    if (ioctl(pen->fd, EVIOCGKEY(sizeof keyb), keyb) < 0)
        return -1;
    return tool_from_keybits(keyb);
}

/* Returns the current "pen is in range" verdict and records transitions. */
static int penstate_update(struct penstate *s, int64_t now, int idle_ms, int stale_ms)
{
    int near;

    if (s->touching) {
        near = 1;
        snprintf(s->reason, sizeof s->reason, "tip on the glass");
    } else if (s->pressure > 0) {
        near = 1;
        snprintf(s->reason, sizeof s->reason, "pressure %ld", s->pressure);
    } else if (s->tool_pen || s->tool_rubber) {
        near = 1;
        snprintf(s->reason, sizeof s->reason, s->tool_rubber ? "eraser bit set" : "pen bit set");
    } else if (s->tool_reported_off) {
        near = 0;
        snprintf(s->reason, sizeof s->reason, "tool bit clear");
    } else {
        /* digitizer that never sends tool keys: treat activity as hovering */
        near = (now - s->last_event) <= idle_ms;
        snprintf(s->reason, sizeof s->reason, near ? "recent pen events" : "no pen events");
    }

    /*
     * Safety net: drivers occasionally lose the "pen left" report (resume from
     * suspend, controller reset). Never hold the block on a pen gone silent.
     */
    if (near && stale_ms > 0 && (s->tool_pen || s->tool_rubber) && !s->touching && s->pressure == 0 &&
        (now - s->last_event) > stale_ms) {
        near = 0;
        snprintf(s->reason, sizeof s->reason, "stale pen state (no events)");
    }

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

/*
 * Pen button gestures.
 *
 * The pen reports its side button as one evdev key, so tap/double/triple/hold is
 * a small timer problem, not a protocol: each press is timed, presses group while
 * they arrive within multi_gap_ms, and a press that lasts hold_ms fires
 * immediately instead of waiting for the release.
 */
enum btn_gesture { BTN_GESTURE_NONE = 0, BTN_GESTURE_TAP, BTN_GESTURE_DOUBLE, BTN_GESTURE_TRIPLE, BTN_GESTURE_HOLD };

struct btnstate {
    int down;
    int taps;
    int pending;
    int64_t down_ms;
    int64_t last_release_ms;
    int suppress; /* a directional move consumed this button press */
};

/*
 * Directional button gestures are intentionally not accelerometer gestures: a
 * passive EMR pen has no motion radio. Hold the side button and move on the
 * digitiser. Each axis gets its own threshold so this feels the same on small
 * and large panels. Only one action fires per press.
 */
enum swipe_direction { SWIPE_NONE = 0, SWIPE_LEFT, SWIPE_RIGHT, SWIPE_UP, SWIPE_DOWN };

struct swipe_state {
    int active;
    int known; /* bit 0: X was seen, bit 1: Y was seen */
    int fired;
    int moved;
    long ox, oy, x, y;
};

static void swipe_reset(struct swipe_state *s)
{
    memset(s, 0, sizeof *s);
}

static void swipe_button(struct swipe_state *s, int value, int enabled)
{
    if (!enabled || value == 0) {
        swipe_reset(s);
        return;
    }
    if (s->active)
        return; /* a repeated key report is not a new press */
    s->active = 1;
    s->known = 0;
    s->fired = 0;
    s->moved = 0;
}

static enum swipe_direction swipe_feed(struct swipe_state *s, uint16_t code, int32_t value,
                                       long threshold_x, long threshold_y)
{
    long dx, dy;
    long moved;

    if (!s->active || s->fired)
        return SWIPE_NONE;
    if (code == ABS_X) {
        if (!(s->known & 1))
            s->ox = value;
        s->x = value;
        s->known |= 1;
    } else if (code == ABS_Y) {
        if (!(s->known & 2))
            s->oy = value;
        s->y = value;
        s->known |= 2;
    } else {
        return SWIPE_NONE;
    }
    if (s->known != 3)
        return SWIPE_NONE;
    dx = s->x - s->ox;
    dy = s->y - s->oy;
    threshold_x = threshold_x > 0 ? threshold_x : 1;
    threshold_y = threshold_y > 0 ? threshold_y : 1;
    moved = labs(dx) * 1000 / threshold_x;
    if (labs(dy) * 1000 / threshold_y > moved)
        moved = labs(dy) * 1000 / threshold_y;
    if (moved >= 500)
        s->moved = 1;
    if (moved < 1000)
        return SWIPE_NONE;
    s->fired = 1;
    if (labs(dx) * threshold_y >= labs(dy) * threshold_x)
        return dx < 0 ? SWIPE_LEFT : SWIPE_RIGHT;
    return dy < 0 ? SWIPE_UP : SWIPE_DOWN;
}

static void btn_init(struct btnstate *b)
{
    memset(b, 0, sizeof *b);
    b->last_release_ms = -100000;
}

/* value: 1 = press, 0 = release, -1 = tick (no event, just time passing) */
static enum btn_gesture btn_step(struct btnstate *b, int value, int64_t now, const struct config *c)
{
    if (value > 0) {
        if (!b->down) {
            b->down = 1;
            b->down_ms = now;
        }
        return BTN_GESTURE_NONE;
    }
    if (value == 0) {
        int64_t held;

        if (!b->down)
            return BTN_GESTURE_NONE;
        b->down = 0;
        held = now - b->down_ms;
        if (b->suppress) {
            b->taps = 0;
            b->pending = 0;
            b->suppress = 0;
            return BTN_GESTURE_NONE;
        }
        if (held >= c->hold_ms) {
            b->taps = 0;
            b->pending = 0;
            return BTN_GESTURE_HOLD;
        }
        if (b->pending && now - b->last_release_ms <= c->multi_gap_ms)
            b->taps++;
        else
            b->taps = 1;
        b->last_release_ms = now;
        b->pending = 1;
        if (b->taps >= 3) {
            b->pending = 0;
            b->taps = 0;
            return BTN_GESTURE_TRIPLE;
        }
        return BTN_GESTURE_NONE;
    }
    /* tick */
    if (b->down) {
        if (!b->suppress && now - b->down_ms >= c->hold_ms) {
            b->down = 0;
            b->taps = 0;
            b->pending = 0;
            return BTN_GESTURE_HOLD;
        }
        return BTN_GESTURE_NONE;
    }
    if (b->pending && now - b->last_release_ms > c->multi_gap_ms) {
        enum btn_gesture g = b->taps >= 2 ? BTN_GESTURE_DOUBLE : BTN_GESTURE_TAP;

        b->pending = 0;
        b->taps = 0;
        return g;
    }
    return BTN_GESTURE_NONE;
}

static const char *btn_gesture_name(enum btn_gesture g)
{
    switch (g) {
    case BTN_GESTURE_TAP:
        return "tap";
    case BTN_GESTURE_DOUBLE:
        return "double";
    case BTN_GESTURE_TRIPLE:
        return "triple";
    case BTN_GESTURE_HOLD:
        return "hold";
    default:
        return "none";
    }
}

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

    struct penstate ps[MAX_PENS];
    struct blockstate bs;
    int pen_ready;

    int64_t last_scan;
    int64_t last_screen;
    int screen_off_hits;
    int64_t last_dock;
    int screen_off;

    char state_dir[192];
    int selftest_state; /* 0 = not run, 1 = ok, 2 = grab failed, 3 = no touch node */
    char suppress[48];  /* why near was dropped, "" when nothing did */
    struct btnstate btn;
    struct swipe_state swipe;
    char exempt_pkg[64]; /* foreground app that is exempt right now, "" = none */
    int64_t last_fg_check;
    int fg_cache_ok;
    int near_state;
    int app_near;            /* hover state the app was last told about */
    int64_t last_app_ping;
    int64_t last_finger_ping;
    int64_t near_transition;
    char near_reason[28];
    unsigned long fingers_seen;
    int64_t started;
    int64_t last_status;
    unsigned long blocks;
    unsigned long releases;
    unsigned long swallowed;
    int trace_events;
};

static struct daemon g;

/* ------------------------------------------------------------------ *
 * telling the companion app
 *
 * The app cannot read the pen node (it is not root) and cannot see hover state
 * on its own, so the daemon pushes it: an explicit broadcast to the app on every
 * transition, plus a slow heartbeat while the pen is in range. The heartbeat is
 * what makes a dead daemon fail safe - without one the app hides its icon instead
 * of leaving a menu button on screen that nobody answers.
 *
 * `am broadcast` is a process spawn, so it only happens on transitions and at the
 * heartbeat rate, never per pen event.
 * ------------------------------------------------------------------ */

#define HOVER_ACTION ".HOVER"

/* Pure scheduling decision, so the cadence is testable without a device. */
static int app_ping_due(int near, int last_state, int64_t last_ms, int64_t now, int heartbeat_ms)
{
    if (near != last_state)
        return 1;
    if (!near)
        return 0; /* "not hovering" needs no heartbeat: silence means the same */
    if (heartbeat_ms <= 0)
        return 0;
    return now - last_ms >= heartbeat_ms;
}

static void app_ping(const struct config *cfg, int near, int heartbeat, const char *reason)
{
    char action[96];
    char near_s[8];
    char hb_s[8];
    char user[8];
    pid_t pid;

    if (!cfg->app_package[0] || g.dry_run)
        return;

    snprintf(action, sizeof action, "%s%s", cfg->app_package, HOVER_ACTION);
    snprintf(near_s, sizeof near_s, "%d", near);
    snprintf(hb_s, sizeof hb_s, "%d", heartbeat);
    snprintf(user, sizeof user, "%d", 0);

    pid = fork();
    if (pid < 0)
        return;
    if (pid == 0) {
        int devnull = open("/dev/null", O_WRONLY);

        if (devnull >= 0) {
            dup2(devnull, STDOUT_FILENO);
            dup2(devnull, STDERR_FILENO);
            close(devnull);
        }
        /* 0x20 = FLAG_INCLUDE_STOPPED_PACKAGES: the app must be woken even if
         * Android has stopped it since boot */
        execl("/system/bin/am", "am", "broadcast", "-a", action, "-p", cfg->app_package,
              "-f", "0x20", "--ei", "near", near_s, "--ei", "heartbeat", hb_s, "--es",
              "reason", reason ? reason : "", "--user", user, (char *)NULL);
        _exit(127);
    }
    /* reaped by the SIGCHLD handler, which is set to ignore */
}

/*
 * Finger contact: "a hand touched the screen".
 *
 * The menu is a pen control, so a finger anywhere on the glass dismisses it - and the
 * daemon is the only thing that sees touches outside the app's own windows, because it
 * reads the touch nodes on every poll whether or not the block is engaged. One broadcast
 * per contact, no more often than FINGER_PING_GAP_MS: `am broadcast` spawns a process,
 * and the app only needs to know that a hand arrived, not where it went.
 */
#define FINGER_ACTION ".FINGER"
#define FINGER_PING_GAP_MS 250

/* Pure scheduling decision, so the cadence is testable without a device. */
static int finger_ping_due(int64_t last_ms, int64_t now, int gap_ms)
{
    if (last_ms <= 0)
        return 1;
    if (gap_ms <= 0)
        return 1;
    return now - last_ms >= gap_ms;
}

static void app_finger_ping(const struct config *cfg)
{
    char action[96];
    char user[8];
    pid_t pid;

    if (!cfg->app_package[0] || g.dry_run)
        return;

    snprintf(action, sizeof action, "%s%s", cfg->app_package, FINGER_ACTION);
    snprintf(user, sizeof user, "%d", 0);

    pid = fork();
    if (pid < 0)
        return;
    if (pid == 0) {
        int devnull = open("/dev/null", O_WRONLY);

        if (devnull >= 0) {
            dup2(devnull, STDOUT_FILENO);
            dup2(devnull, STDERR_FILENO);
            close(devnull);
        }
        execl("/system/bin/am", "am", "broadcast", "-a", action, "-p", cfg->app_package, "-f",
              "0x20", "--user", user, (char *)NULL);
        _exit(127);
    }
}

static void app_finger_ping_step(int64_t now)
{
    if (!g.cfg.app_package[0] || g.dry_run)
        return;
    if (!finger_ping_due(g.last_finger_ping, now, FINGER_PING_GAP_MS))
        return;
    g.last_finger_ping = now;
    app_finger_ping(&g.cfg);
}

/* Runs the scheduling decision and sends when it is due. */
static void app_ping_step(const struct config *cfg, int near, const char *reason, int64_t now)
{
    if (!cfg->app_package[0])
        return;
    if (!app_ping_due(near, g.app_near, g.last_app_ping, now, cfg->app_heartbeat_ms))
        return;
    app_ping(cfg, near, near == g.app_near ? 1 : 0, reason);
    g.app_near = near;
    g.last_app_ping = now;
}

/*
 * The pen button is handled here, not in the app: only the daemon sees the raw
 * evdev timing, and a gesture has to be decided before it can mean anything.
 * The app gets a broadcast and does the visible part (launch, screenshot, key).
 */
static void app_button_ping(const struct config *cfg, const char *gesture)
{
    char action[96];
    char user[8];
    pid_t pid;

    if (!cfg->app_package[0] || g.dry_run)
        return;

    snprintf(action, sizeof action, "%s.PENBUTTON", cfg->app_package);
    snprintf(user, sizeof user, "%d", 0);

    pid = fork();
    if (pid < 0)
        return;
    if (pid == 0) {
        int devnull = open("/dev/null", O_WRONLY);

        if (devnull >= 0) {
            dup2(devnull, STDOUT_FILENO);
            dup2(devnull, STDERR_FILENO);
            close(devnull);
        }
        execl("/system/bin/am", "am", "broadcast", "-a", action, "-p", cfg->app_package, "-f",
              "0x20", "--es", "gesture", gesture, "--user", user, (char *)NULL);
        _exit(127);
    }
}

static void button_report(enum btn_gesture gst)
{
    if (gst == BTN_GESTURE_NONE)
        return;
    log_msg(LOG_INFO, "pen button: %s", btn_gesture_name(gst));
    app_button_ping(&g.cfg, btn_gesture_name(gst));
}

static const char *swipe_name(enum swipe_direction direction)
{
    switch (direction) {
    case SWIPE_LEFT:
        return "left";
    case SWIPE_RIGHT:
        return "right";
    case SWIPE_UP:
        return "up";
    case SWIPE_DOWN:
        return "down";
    default:
        return "none";
    }
}

static void report_swipe(enum swipe_direction direction)
{
    if (direction == SWIPE_NONE)
        return;
    g.btn.suppress = 1;
    log_msg(LOG_INFO, "pen button swipe: %s", swipe_name(direction));
    app_button_ping(&g.cfg, swipe_name(direction));
}

static void pen_swipe_event(const struct idev *pen, const struct pevent *ev)
{
    int low, high;
    long span_x = 1, span_y = 1;

    if (!g.cfg.pen_swipes || !g.swipe.active || g.swipe.fired || ev->type != EV_ABS ||
        (ev->code != ABS_X && ev->code != ABS_Y))
        return;
    if (pen_abs_range(pen->fd, ABS_X, &low, &high) == 0)
        span_x = high - low;
    if (pen_abs_range(pen->fd, ABS_Y, &low, &high) == 0)
        span_y = high - low;
    report_swipe(swipe_feed(&g.swipe, ev->code, ev->value,
                            span_x * g.cfg.swipe_distance_pct / 100,
                            span_y * g.cfg.swipe_distance_pct / 100));
    if (g.swipe.moved)
        g.btn.suppress = 1;
}

/*
 * Per-app exceptions.
 *
 * The app knows which package is in front (it has the usage-stats appop, which
 * root grants) and writes it to <state>/foreground; the exempt packages are one
 * per line in <state>/exclude. Both are tiny files, read at most twice a second,
 * so this costs nothing on the hot path.
 */
static int exclude_matches(const char *list, const char *pkg)
{
    size_t n = strlen(pkg);
    const char *p = list;

    if (!n || !list || !list[0])
        return 0;
    while (*p) {
        const char *start;

        while (*p && (isspace((unsigned char)*p) || *p == ',' || *p == ';' || *p == ':'))
            p++;
        start = p;
        while (*p && !isspace((unsigned char)*p) && *p != ',' && *p != ';' && *p != ':')
            p++;
        if ((size_t)(p - start) == n && !strncmp(start, pkg, n))
            return 1;
    }
    return 0;
}

/* reads a whole state file; returns 0 when it exists and is non-empty */
static int read_state_text(const char *name, char *buf, size_t len)
{
    char path[256];

    if (!g.state_dir[0])
        return -1;
    snprintf(path, sizeof path, "%s/%s", g.state_dir, name);
    if (read_file_text(path, buf, len) != 0)
        return -1;
    str_trim(buf);
    return buf[0] ? 0 : -1;
}

static int fg_excluded(void)
{
    char fg[64];
    char list[512];
    int64_t now = now_ms();

    if (g.last_fg_check && now - g.last_fg_check < 400)
        return g.exempt_pkg[0] != '\0';
    g.last_fg_check = now;
    g.exempt_pkg[0] = '\0';
    if (read_state_text("foreground", fg, sizeof fg) != 0)
        return 0;
    if (read_state_text("exclude", list, sizeof list) != 0)
        return 0;
    if (!exclude_matches(list, fg))
        return 0;
    snprintf(g.exempt_pkg, sizeof g.exempt_pkg, "%s", fg);
    return 1;
}

static void poll_button_gestures(void)
{
    if (!g.cfg.pen_button_code)
        return;
    button_report(btn_step(&g.btn, -1, now_ms(), &g.cfg));
}

static volatile sig_atomic_t g_stop;
static int64_t g_trace_until;
static char g_scan_err[96];
/* only the daemon mirrors touch nodes; -d, -p and -B must leave the panel alone */
static int g_mirror_touch;

/* ------------------------------------------------------------------ *
 * combined nodes: filter instead of grab
 *
 * Some ROMs expose one evdev node that carries the pen *and* the fingers
 * (Synaptics/Samsung "active pen" setups, MT digitisers). Grabbing that node
 * would take the pen down with the fingers, so instead the node is grabbed and
 * mirrored into a uinput device: everything is forwarded except finger contacts
 * while the pen is in range. Android then sees a normal pen device whose
 * fingers never arrive - a complete block that keeps the pen alive.
 *
 * The decision part (filter_plan) is pure: it turns a batch of source events
 * plus "should fingers be suppressed right now" into the batch to forward, and
 * it is covered by the host tests. filter_forward only writes those events.
 * ------------------------------------------------------------------ */

#define MAX_SLOTS 32
#define FILTER_PLAN_MAX 192

struct filterdev {
    char src[64];
    int uinp;
    int state; /* 0 = not tried, 1 = ready, 2 = unusable */
    int active[MAX_SLOTS];
    int cur_slot;
    int fingers_down;
    int suppressing;
    int64_t retry_at; /* a mirror that failed to appear is retried later */
    unsigned long dropped;
};

/* one slot per touch node and one per pen node: a pen node can carry fingers too */
static struct filterdev g_filters[MAX_TOUCH + MAX_PENS];

static struct filterdev *filter_for(const struct idev *dev)
{
    int i;

    /* Lookup by source path, not by array position: devices are removed with
     * swap-and-pop, so an index would silently point at another node's mirror. */
    for (i = 0; i < MAX_TOUCH + MAX_PENS; i++)
        if (g_filters[i].src[0] && !strcmp(g_filters[i].src, dev->path))
            return &g_filters[i];
    return NULL;
}

static struct filterdev *filter_alloc(const char *path)
{
    struct filterdev *free_slot = NULL;
    int i;

    for (i = 0; i < MAX_TOUCH + MAX_PENS; i++) {
        if (g_filters[i].src[0] && !strcmp(g_filters[i].src, path))
            return &g_filters[i];
        if (!g_filters[i].src[0] && !free_slot)
            free_slot = &g_filters[i];
    }
    if (!free_slot)
        return NULL;
    memset(free_slot, 0, sizeof *free_slot);
    free_slot->uinp = -1;
    snprintf(free_slot->src, sizeof free_slot->src, "%s", path);
    return free_slot;
}

/*
 * Build the frame to forward.
 *
 * suppress != 0 means "the pen is in range: fingers must not reach Android".
 * tool is the source node's own BTN_TOOL_PEN/RUBBER state, which is what tells a
 * pen tip apart from a finger on a node that reports both through the same
 * BTN_TOUCH.
 */
static int filter_plan(struct filterdev *f, const struct pevent *in, int count, int suppress,
                       int tool, struct pevent *out, int out_max)
{
    int i;
    int n = 0;

#define EMIT(T, C, V)                                                                              \
    do {                                                                                           \
        if (n < out_max) {                                                                         \
            out[n].type = (T);                                                                     \
            out[n].code = (C);                                                                     \
            out[n].value = (V);                                                                    \
            n++;                                                                                   \
        }                                                                                          \
    } while (0)

    /* entering suppression: cancel any finger contact Android already knows
     * about, or a touch would stay "down" for the whole hover */
    if (suppress && !f->suppressing) {
        int slot;

        for (slot = 0; slot < MAX_SLOTS; slot++) {
            if (!f->active[slot])
                continue;
            EMIT(EV_ABS, ABS_MT_SLOT, slot);
            EMIT(EV_ABS, ABS_MT_TRACKING_ID, -1);
            f->active[slot] = 0;
        }
        if (f->fingers_down || tool == 0) {
            EMIT(EV_KEY, BTN_TOOL_FINGER, 0);
            EMIT(EV_KEY, BTN_TOUCH, 0);
        }
        EMIT(EV_SYN, SYN_REPORT, 0);
        f->fingers_down = 0;
        f->suppressing = 1;
    } else if (!suppress) {
        f->suppressing = 0;
    }

    for (i = 0; i < count; i++) {
        const struct pevent *ev = &in[i];
        int drop = 0;

        if (ev->type == EV_ABS) {
            switch (ev->code) {
            case ABS_MT_SLOT:
                /* slot bookkeeping only matters for events Android actually
                 * receives, so nothing is tracked while fingers are dropped */
                drop = suppress;
                if (!drop && ev->value >= 0 && ev->value < MAX_SLOTS)
                    f->cur_slot = ev->value;
                break;
            case ABS_MT_TRACKING_ID:
                drop = suppress;
                if (!drop && f->cur_slot >= 0 && f->cur_slot < MAX_SLOTS)
                    f->active[f->cur_slot] = ev->value >= 0;
                break;
            case ABS_MT_POSITION_X:
            case ABS_MT_POSITION_Y:
            case ABS_MT_PRESSURE:
            case ABS_MT_TOUCH_MAJOR:
            case ABS_MT_WIDTH_MAJOR:
            case ABS_MT_TOOL_TYPE:
            case ABS_MT_DISTANCE:
                drop = suppress;
                break;
            case ABS_X:
            case ABS_Y:
            case ABS_PRESSURE:
            case ABS_DISTANCE:
            case ABS_TILT_X:
            case ABS_TILT_Y:
                /* pen coordinates while the tool bit is set, finger otherwise */
                drop = suppress && !tool;
                break;
            default:
                break;
            }
        } else if (ev->type == EV_KEY) {
            switch (ev->code) {
            case BTN_TOOL_FINGER:
                drop = suppress;
                break;
            case BTN_TOUCH:
                /* on a combined node BTN_TOUCH is the finger *and* the pen tip;
                 * with the tool bit set it can only be the pen */
                drop = suppress && !tool;
                if (!drop && !tool)
                    f->fingers_down = ev->value != 0;
                break;
            default:
                break; /* BTN_TOOL_PEN/RUBBER/STYLUS always go through */
            }
        }
        if (drop) {
            f->dropped++;
            continue;
        }
        EMIT(ev->type, ev->code, ev->value);
    }
#undef EMIT
    return n;
}

/* serialise one event into the raw record the kernel expects */
static void write_event(int fd, const struct pevent *ev)
{
    unsigned char rec[EV_REC_SIZE];

    memset(rec, 0, sizeof rec);
    memcpy(rec + EV_TYPE_OFF, &ev->type, sizeof(uint16_t));
    memcpy(rec + EV_TYPE_OFF + 2, &ev->code, sizeof(uint16_t));
    memcpy(rec + EV_TYPE_OFF + 4, &ev->value, sizeof(int32_t));
    if (write(fd, rec, sizeof rec) < 0) {
        /* nothing useful to do here; the status file reports the filter state */
    }
}

static int filter_create(struct filterdev *f, const struct idev *src)
{
    struct uinput_setup usetup;
    unsigned long evb[BIT_LONGS(EV_CNT)];
    unsigned long keyb[BIT_LONGS(KEY_CNT)];
    unsigned long absb[BIT_LONGS(ABS_CNT)];
    unsigned long propb[BIT_LONGS(INPUT_PROP_CNT)];
    struct input_id ids;
    int fd;
    int i;
    int src_fd;

    snprintf(f->src, sizeof f->src, "%s", src->path);
    f->uinp = -1;
    f->state = 2;
    fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) {
        log_msg(LOG_INFO, "cannot open /dev/uinput (%s): %s cannot be mirrored, falling back "
                          "to a direct grab",
                strerror(errno), src->name);
        return -1;
    }
    src_fd = open(src->path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    if (src_fd < 0) {
        close(fd);
        return -1;
    }
    memset(evb, 0, sizeof evb);
    memset(keyb, 0, sizeof keyb);
    memset(absb, 0, sizeof absb);
    memset(propb, 0, sizeof propb);
    ioctl(src_fd, EVIOCGBIT(0, sizeof evb), evb);
    ioctl(src_fd, EVIOCGBIT(EV_KEY, sizeof keyb), keyb);
    ioctl(src_fd, EVIOCGBIT(EV_ABS, sizeof absb), absb);
    ioctl(src_fd, EVIOCGPROP(sizeof propb), propb);
    memset(&ids, 0, sizeof ids);
    ioctl(src_fd, EVIOCGID, &ids);

    ioctl(fd, UI_SET_EVBIT, EV_SYN);
    for (i = 0; i < EV_CNT; i++)
        if (BIT_TEST(evb, i))
            ioctl(fd, UI_SET_EVBIT, i);
    for (i = 0; i < KEY_CNT; i++)
        if (BIT_TEST(keyb, i))
            ioctl(fd, UI_SET_KEYBIT, i);
    for (i = 0; i < ABS_CNT; i++) {
        struct input_absinfo ai;

        if (!BIT_TEST(absb, i))
            continue;
        ioctl(fd, UI_SET_ABSBIT, i);
        if (ioctl(src_fd, EVIOCGABS(i), &ai) == 0) {
            struct uinput_abs_setup setup;

            memset(&setup, 0, sizeof setup);
            setup.code = (uint16_t)i;
            setup.absinfo = ai;
            ioctl(fd, UI_ABS_SETUP, &setup);
        }
    }
    for (i = 0; i < INPUT_PROP_CNT; i++)
        if (BIT_TEST(propb, i))
            ioctl(fd, UI_SET_PROPBIT, i);
    close(src_fd);

    memset(&usetup, 0, sizeof usetup);
    usetup.id = ids;
    snprintf(usetup.name, sizeof usetup.name, "%s", src->name);
    if (ioctl(fd, UI_DEV_SETUP, &usetup) < 0 || ioctl(fd, UI_DEV_CREATE) < 0) {
        log_msg(LOG_INFO, "cannot create a virtual device for %s: %s", src->name, strerror(errno));
        close(fd);
        return -1;
    }
    f->uinp = fd;
    f->state = 1;
    f->cur_slot = 0;
    f->suppressing = 0;
    memset(f->active, 0, sizeof f->active);
    log_msg(LOG_INFO, "mirroring %s (%s) through a virtual device: pen input is kept, fingers "
                      "are dropped while the pen is in range",
            src->name, src->path);
    return 0;
}

static void filter_destroy(struct filterdev *f)
{
    if (f->uinp >= 0) {
        ioctl(f->uinp, UI_DEV_DESTROY);
        close(f->uinp);
    }
    f->uinp = -1;
    f->state = 0;
    f->suppressing = 0;
    memset(f->active, 0, sizeof f->active);
}

/* Detach a mirror from a device that disappeared (or is closing). */
static void filter_release(struct idev *dev)
{
    struct filterdev *f = filter_for(dev);

    if (!f)
        return;
    filter_destroy(f);
    memset(f, 0, sizeof *f);
    f->uinp = -1;
}

/* forward a batch read from a filtered node */
static void filter_forward(struct filterdev *f, struct idev *dev, const struct pevent *evs,
                           int count, int suppress)
{
    struct pevent out[FILTER_PLAN_MAX];
    int n;
    int i;
    int tool = 0;
    int state;

    if (f->uinp < 0)
        return;
    state = pen_tool_state(dev); /* the node's own tool bit, refreshed */
    if (state > 0)
        tool = 1;
    n = filter_plan(f, evs, count, suppress, tool, out, (int)ARRAY_LEN(out));
    for (i = 0; i < n; i++)
        write_event(f->uinp, &out[i]);
}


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
    if (dev->mirrored) {
        filter_release(dev);
        dev->mirrored = 0;
    }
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
        return 0; /* reopened by the next scan */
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

/* create the mirror when needed, then grab (or release) the source node */
static void filter_open_and_grab(struct idev *dev, int on)
{
    struct filterdev *f = filter_for(dev);

    if (!f) {
        if (!on)
            return;
        f = filter_alloc(dev->path);
        if (!f)
            return;
    }
    if (!on) {
        if (f->state == 1) {
            filter_forward(f, dev, NULL, 0, 0); /* flush + unsuppress */
            touch_grab(dev, 0);
        }
        return;
    }
    /*
     * Splitting pen from finger on one node needs the pen's tool key: without it
     * a pen tip and a fingertip are the same BTN_TOUCH, so "block the fingers"
     * would also block the pen. Better to say so than to break writing.
     */
    if (!dev->caps.tool_key) {
        if (!dev->err_logged) {
            dev->err_logged = 1;
            log_msg(LOG_INFO, "%s carries pen and finger input but reports no pen tool key, so "
                              "it cannot be split safely: fingers on it are NOT blocked",
                    dev->name);
        }
        return;
    }
    if (f->state == 0 || (f->state == 2 && now_ms() >= f->retry_at))
        filter_create(f, dev);
    if (f->state != 1) {
        f->retry_at = now_ms() + 30000;
        if (!dev->err_logged) {
            dev->err_logged = 1;
            log_msg(LOG_INFO, "%s cannot be filtered, fingers on it are NOT blocked", dev->name);
        }
        return;
    }
    touch_grab(dev, 1);
}

/*
 * Put a pure touchscreen behind a persistent uinput mirror.
 *
 * Raw EVIOCGRAB has a subtle trap: Android's InputReader keeps reading the same
 * evdev fd, which simply stops delivering events while we hold the grab. If a
 * finger (or palm) was already down when the pen arrived, Android never sees its
 * up - it missed it while grabbed - and stays convinced that contact is still
 * down. After the pen leaves the touchscreen looks "dead" to fingers (only the
 * separate pen device works) until the screen turns off and InputReader resets.
 *
 * A mirror keeps Android's view consistent: it only ever reads our uinput
 * device, and the filter emits proper slot cancels when the block engages. The
 * physical node stays grabbed for as long as the mirror lives, so Android can
 * never race it. If uinput is unavailable the old grab-only path remains.
 */
static int filter_start_touch(struct idev *dev)
{
    struct filterdev *f = filter_alloc(dev->path);

    if (!f)
        return 0;
    if (f->state == 0)
        filter_create(f, dev);
    if (f->state != 1) {
        f->retry_at = now_ms() + 30000;
        return 0;
    }
    if (touch_grab(dev, 1) < 0) {
        filter_release(dev);
        return 0;
    }
    dev->mirrored = 1;
    return 1;
}

static void apply_block(int on)
{
    int i;

    for (i = 0; i < g.ntouch; i++) {
        struct idev *dev = &g.touch[i];

        if (dev->mirrored) {
            /* The source is always grabbed; just tell the mirror to start/stop
             * dropping fingers. An empty batch flushes the cancel frame. */
            struct filterdev *f = filter_for(dev);

            if (f && f->state == 1)
                filter_forward(f, dev, NULL, 0, on);
            continue;
        }
        if (!dev->combined) {
            touch_grab(dev, on);
            continue;
        }
        /*
         * A node that carries the pen too cannot simply be grabbed: the pen
         * would die with the fingers. Grab it and mirror it into a uinput
         * device instead, so pen events still reach Android while finger
         * contacts are dropped. If the mirror cannot be created the node is
         * left alone - losing the pen is never acceptable.
         */
        filter_open_and_grab(dev, on);
    }

    /*
     * A pen node that also reports fingers gets the same treatment: it cannot be
     * grabbed outright (that is where the pen lives) but it can be grabbed and
     * mirrored, which blocks its fingers and keeps the pen alive. A pure pen node
     * is never grabbed.
     */
    for (i = 0; i < g.npens; i++) {
        struct idev *pen = &g.pens[i];

        if (!pen->combined)
            continue;
        filter_open_and_grab(pen, on);
    }
}

static void pen_add(const struct idev *probe, const char *why)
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
    log_msg(LOG_INFO, "pen device: %s (%s, driver %s) - %s", probe->name, probe->path,
            probe->driver[0] ? probe->driver : "?", why);
}

static void touch_add(const struct idev *probe, const char *why)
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
    log_msg(LOG_INFO, "touch device: %s (%s, driver %s) - %s", probe->name, probe->path,
            probe->driver[0] ? probe->driver : "?", why);
    /* keep a read-only fd open at all times: reading a node does not disturb
     * Android, and it lets the daemon see finger contacts and notice a node that
     * also reports the pen before it decides how to block it */
    dev_open_fd(&g.touch[g.ntouch - 1]);
    if (g_mirror_touch && !g.dry_run && filter_start_touch(&g.touch[g.ntouch - 1])) {
        struct filterdev *f = filter_for(&g.touch[g.ntouch - 1]);

        if (g.bs.blocked && f)
            filter_forward(f, &g.touch[g.ntouch - 1], NULL, 0, 1);
    } else if (g.bs.blocked) {
        touch_grab(&g.touch[g.ntouch - 1], 1);
    }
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
            if (g.touch[i].mirrored)
                filter_release(&g.touch[i]); /* destroy the virtual twin too */
            g.touch[i].mirrored = 0;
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
        {
            char why[96] = "";

            cls = classify_dev_ex(&g.cfg, probe.path, probe.name, &probe.caps, why, sizeof why);
            log_msg(LOG_DEBUG, "probe %s \"%s\" [driver %s] -> %s (%s)", probe.path, probe.name,
                    probe.driver[0] ? probe.driver : "?", class_name(cls), why);
            if (cls == DEV_PEN)
                pen_add(&probe, why);
            else if (cls == DEV_TOUCH)
                touch_add(&probe, why);
            else
                log_msg(LOG_DEBUG, "ignoring %s (%s)", path, probe.name);
        }
    }
    closedir(dir);

    if (g.bs.blocked)
        apply_block(1); /* pick up devices that appeared while blocking */
}

/*
 * A pen can already be in range (or on the glass) when the daemon starts, and
 * then no new event arrives until it moves. Treat that as recent activity so
 * the first decision is "in range" instead of "nothing is happening".
 */
static void seed_pen_state(struct idev *pen, struct penstate *ps)
{
    unsigned long keyb[BIT_LONGS(KEY_CNT)];
    struct input_absinfo ai;
    int in_range = 0;

    if (pen->fd < 0)
        return;
    memset(keyb, 0, sizeof keyb);
    if (ioctl(pen->fd, EVIOCGKEY(sizeof keyb), keyb) == 0 &&
        (BIT_TEST(keyb, BTN_TOOL_PEN) || BIT_TEST(keyb, BTN_TOOL_RUBBER) ||
         BIT_TEST(keyb, BTN_TOUCH)))
        in_range = 1;
    if (ioctl(pen->fd, EVIOCGABS(ABS_PRESSURE), &ai) == 0 && ai.value > 0)
        in_range = 1;
    if (in_range) {
        ps->last_event = now_ms();
        log_msg(LOG_INFO, "%s is already in range at startup", pen->name);
    }
}

/*
 * Prove the mechanism once per start: grab and release every touch node. If the
 * grab fails (permissions, another grabber) the module cannot possibly block,
 * and that must be visible instead of looking like "the pen was never seen".
 */
static void grab_selftest(void)
{
    int i;
    int ok = 0;
    int failed = 0;

    if (g.selftest_state || g.bs.blocked)
        return;
    if (g.ntouch == 0) {
        /* give the input stack a few seconds to enumerate before calling it
         * missing, otherwise a slow boot reports a failure that never happened */
        if (now_ms() - g.started < 5000)
            return;
        g.selftest_state = 3;
        log_msg(LOG_INFO, "grab self-test: no touch device to grab - nothing can be blocked");
        write_status();
        return;
    }
    for (i = 0; i < g.ntouch; i++) {
        if (g.touch[i].mirrored && g.touch[i].grabbed) {
            ok++; /* already grabbed by the persistent mirror */
        } else if (touch_grab(&g.touch[i], 1) == 0) {
            touch_grab(&g.touch[i], 0);
            ok++;
        } else {
            failed++;
        }
    }
    g.selftest_state = failed == 0 ? 1 : 2;
    log_msg(LOG_INFO, "grab self-test: %d ok, %d failed", ok, failed);
    write_status();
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

    for (i = 0; i < g.npens; i++) {
        penstate_init(&g.ps[i], now_ms());
        dev_open_fd(&g.pens[i]);
        seed_pen_state(&g.pens[i], &g.ps[i]);
    }
    g.pen_ready = 1;
}

static const char *key_name(uint16_t code)
{
    switch (code) {
    case BTN_TOOL_PEN:
        return "BTN_TOOL_PEN";
    case BTN_TOOL_RUBBER:
        return "BTN_TOOL_RUBBER";
    case BTN_TOUCH:
        return "BTN_TOUCH";
    case BTN_STYLUS:
        return "BTN_STYLUS";
    case BTN_STYLUS2:
        return "BTN_STYLUS2";
#ifdef BTN_STYLUS3
    case BTN_STYLUS3:
        return "BTN_STYLUS3";
#endif
    default:
        return "key";
    }
}

/*
 * Which key is "the pen button" is a property of the pen, not of this module:
 * BTN_STYLUS on most S Pens, BTN_STYLUS2 on some, BTN_STYLUS3 on a few, and vendor
 * codes on others. Rather than making the user press a Calibrate button and wait,
 * the daemon works it out from the keys the pen actually sends:
 *
 *   pen_button_code = auto   (the default) take a known stylus button code, and
 *                            adopt the first other key the pen sends, remembering
 *                            it in the state directory across restarts
 *   pen_button_code = 0xNNN  only that code
 *   pen_button_code = off    ignore the button
 */
static int g_button_code; /* discovered code, 0 = not known yet */

static void button_code_path(char *out, size_t len)
{
    if (!g.state_dir[0]) {
        out[0] = '\0';
        return;
    }
    snprintf(out, len, "%s/button", g.state_dir);
}

static void write_button_code(void)
{
    char path[256];
    char tmp[264];
    FILE *fp;

    button_code_path(path, sizeof path);
    if (!path[0])
        return;
    snprintf(tmp, sizeof tmp, "%s.tmp", path);
    fp = fopen(tmp, "w");
    if (!fp)
        return;
    fprintf(fp, "%d\n", g_button_code);
    fclose(fp);
    rename(tmp, path);
}

static void read_button_code(void)
{
    char path[256];
    FILE *fp;
    int code = 0;

    button_code_path(path, sizeof path);
    if (!path[0] || !(fp = fopen(path, "r")))
        return;
    if (fscanf(fp, "%d", &code) == 1 && code > 0 && code < KEY_CNT)
        g_button_code = code;
    fclose(fp);
}

/* Keys the pen sends about its *state* (tip down, in range, eraser), not its
 * button: those must never be mistakken for a press. */
static int is_tool_key(uint16_t code)
{
    switch (code) {
    case BTN_TOOL_PEN:
    case BTN_TOOL_RUBBER:
    case BTN_TOOL_BRUSH:
    case BTN_TOOL_PENCIL:
    case BTN_TOOL_AIRBRUSH:
    case BTN_TOOL_MOUSE:
    case BTN_TOOL_LENS:
    case BTN_TOOL_FINGER:
    case BTN_TOUCH:
    case BTN_TOOL_DOUBLETAP:
    case BTN_TOOL_TRIPLETAP:
    case BTN_TOOL_QUADTAP:
    case BTN_TOOL_QUINTTAP:
        return 1;
    }
    return 0;
}

static int is_known_stylus_button(uint16_t code)
{
    if (code == BTN_STYLUS || code == BTN_STYLUS2)
        return 1;
#ifdef BTN_STYLUS3
    if (code == BTN_STYLUS3)
        return 1;
#endif
    return 0;
}

static int pen_button_wanted(uint16_t code)
{
    if (g.cfg.pen_button_code == 0)
        return 0;
    if (g.cfg.pen_button_code > 0)
        return code == (uint16_t)g.cfg.pen_button_code;
    if (is_known_stylus_button(code))
        return 1;
    return g_button_code > 0 && code == (uint16_t)g_button_code;
}

/* In auto mode the first key that is not a tool key becomes the button. */
static void note_pen_key(uint16_t code)
{
    if (g.cfg.pen_button_code != -1 || is_tool_key(code) || g_button_code == (int)code)
        return;
    if (g_button_code > 0 && !is_known_stylus_button((uint16_t)g_button_code))
        return; /* already adopted something better */
    g_button_code = (int)code;
    log_msg(LOG_INFO, "pen button detected: %s (0x%x) - using it from now on",
            key_name(code), (unsigned)code);
    write_button_code();
}

/* How the button reads in the status file and the log. */
static const char *button_label(char *buf, size_t len)
{
    if (g.cfg.pen_button_code == 0)
        return "off";
    if (g.cfg.pen_button_code > 0) {
        snprintf(buf, len, "%s (0x%x, set in config.conf)", key_name((uint16_t)g.cfg.pen_button_code),
                 (unsigned)g.cfg.pen_button_code);
        return buf;
    }
    if (g_button_code > 0) {
        snprintf(buf, len, "%s (0x%x, detected)", key_name((uint16_t)g_button_code),
                 (unsigned)g_button_code);
        return buf;
    }
    return "auto (no button seen yet)";
}

static const char *abs_name(uint16_t code)
{
    switch (code) {
    case ABS_PRESSURE:
        return "ABS_PRESSURE";
    case ABS_DISTANCE:
        return "ABS_DISTANCE";
    case ABS_TILT_X:
        return "ABS_TILT_X";
    case ABS_TILT_Y:
        return "ABS_TILT_Y";
    case ABS_X:
        return "ABS_X";
    case ABS_Y:
        return "ABS_Y";
    default:
        return "abs";
    }
}

/* In trace mode (-t) every proximity-relevant pen event is logged, so a single
 * run shows whether the digitiser says anything at all while the pen hovers. */
static void trace_pen_event(const struct idev *pen, const struct pevent *ev)
{
    if (!g.trace_events || g.trace_events > 400)
        return;
    g.trace_events++;
    if (ev->type == EV_KEY &&
        (ev->code == BTN_TOOL_PEN || ev->code == BTN_TOOL_RUBBER || ev->code == BTN_TOUCH ||
         ev->code == BTN_STYLUS || ev->code == BTN_STYLUS2))
        log_msg(LOG_INFO, "trace %s: %s = %d", pen->name, key_name(ev->code), ev->value);
    else if (ev->type == EV_ABS &&
             (ev->code == ABS_PRESSURE || ev->code == ABS_DISTANCE || ev->code == ABS_TILT_X ||
              ev->code == ABS_TILT_Y))
        log_msg(LOG_INFO, "trace %s: %s = %d", pen->name, abs_name(ev->code), ev->value);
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
            if (pen->combined && pen->grabbed) {
                struct filterdev *f = filter_for(pen);

                /* grabbed to block its fingers: the pen half has to be re-injected
                 * or the pen would stop working */
                if (f && f->state == 1)
                    filter_forward(f, pen, evs, count, g.bs.blocked);
            }
            for (j = 0; j < count; j++) {
                trace_pen_event(pen, &evs[j]);
                if (ev_is_finger_contact(&evs[j])) {
                    note_combined(pen, "finger contacts on the pen node");
                    if (pen->grabbed)
                        g.fingers_seen++;
                }
                if (evs[j].type == EV_KEY) {
                    if (evs[j].value)
                        note_pen_key(evs[j].code);
                    if (pen_button_wanted(evs[j].code)) {
                        int down = evs[j].value != 0;

                        if (!down && g.swipe.fired) {
                            /* a move is not also a tap/double/hold */
                            g.btn.taps = 0;
                            g.btn.pending = 0;
                            g.btn.suppress = 1;
                        }
                        swipe_button(&g.swipe, down, g.cfg.pen_swipes);
                        button_report(btn_step(&g.btn, evs[j].value, now, &g.cfg));
                    }
                }
                pen_swipe_event(pen, &evs[j]);
                penstate_feed(&g.ps[i], &evs[j], now);
            }
        }
    }
}

/*
 * While the block is engaged we are the only reader of those nodes, so fingers
 * land in our buffer instead of Android's. Counting them is the proof that the
 * grab is doing its job: "swallowed N" means N finger events never reached the
 * system. Zero means either nobody touched the screen or the grab is not on.
 */
static int ev_is_finger_contact(const struct pevent *ev)
{
    if (ev->type == EV_ABS && ev->code == ABS_MT_TRACKING_ID && ev->value >= 0)
        return 1;
    if (ev->type == EV_KEY && ev->code == BTN_TOOL_FINGER && ev->value)
        return 1;
    return 0;
}

static int ev_is_pen_signal(const struct pevent *ev)
{
    if (ev->type == EV_KEY &&
        (ev->code == BTN_TOOL_PEN || ev->code == BTN_TOOL_RUBBER || ev->code == BTN_STYLUS ||
         ev->code == BTN_STYLUS2))
        return 1;
    if (ev->type == EV_ABS &&
        (ev->code == ABS_TILT_X || ev->code == ABS_TILT_Y || ev->code == ABS_DISTANCE))
        return 1;
    return 0;
}

/*
 * A node that reports the pen and the fingers is the one case a grab cannot
 * solve: grabbing it would take the pen down with the fingers. Notice it as soon
 * as it happens instead of silently doing nothing.
 */
static void note_combined(struct idev *dev, const char *why)
{
    if (dev->combined)
        return;
    dev->combined = 1;
    if (dev->combined_logged)
        return;
    dev->combined_logged = 1;
    log_msg(LOG_INFO, "%s (%s, driver %s) carries both pen and finger input (%s)", dev->name,
            dev->path, dev->driver[0] ? dev->driver : "?", why);
}

static void drain_touch_events(void)
{
    int i;

    for (i = 0; i < g.ntouch; i++) {
        struct idev *dev = &g.touch[i];

        if (dev->fd < 0)
            continue;
        for (;;) {
            unsigned char buf[EV_REC_SIZE * 64];
            struct pevent evs[64];
            ssize_t n;
            int count, j;
            int filtered = 0;
            int finger_down = 0;

            n = read(dev->fd, buf, sizeof buf);
            if (n <= 0) {
                if (n < 0 && errno == EINTR)
                    continue;
                break;
            }
            count = decode_events(buf, (size_t)n, evs, ARRAY_LEN(evs));
            if ((dev->combined || dev->mirrored) && dev->grabbed) {
                struct filterdev *f = filter_for(dev);

                if (f && f->state == 1) {
                    unsigned long before = f->dropped;

                    filter_forward(f, dev, evs, count, g.bs.blocked);
                    /* only what the filter really dropped was swallowed; the pen
                     * half of the batch was re-injected and still reaches Android */
                    g.swallowed += f->dropped - before;
                    filtered = 1;
                }
            }
            if (dev->grabbed && !filtered)
                g.swallowed += (unsigned long)count;
            for (j = 0; j < count; j++) {
                if (ev_is_pen_signal(&evs[j]))
                    note_combined(dev, "pen events on a touch node");
                if (ev_is_finger_contact(&evs[j])) {
                    g.fingers_seen++;
                    finger_down = 1;
                }
                if (g.trace_events) {
                    if (evs[j].type == EV_KEY && evs[j].code == BTN_TOUCH)
                        log_msg(LOG_TRACE, "trace %s: finger %s%s", dev->name,
                                evs[j].value ? "down" : "up", dev->grabbed ? " (suppressed)" : "");
                    else if (evs[j].type == EV_ABS && evs[j].code == ABS_MT_TRACKING_ID &&
                             evs[j].value >= 0)
                        log_msg(LOG_TRACE, "trace %s: contact id %d%s", dev->name, evs[j].value,
                                dev->grabbed ? " (suppressed)" : "");
                }
            }
            /* a hand arrived anywhere on the glass: the app dismisses its menu */
            if (finger_down)
                app_finger_ping_step(now_ms());
        }
    }
}

static int combined_count(void)
{
    int i;
    int n = 0;

    for (i = 0; i < g.ntouch; i++)
        if (g.touch[i].combined)
            n++;
    for (i = 0; i < g.npens; i++)
        if (g.pens[i].combined)
            n++;
    return n;
}

/* What the Action button shows. Rewritten atomically (tmp + rename). */
static void write_status(void)
{
    char path[256];
    char tmp[264];
    char label[64];
    char touch[768];
    size_t used = 0;
    FILE *fp;
    int i;

    if (!g.state_dir[0])
        return;
    snprintf(path, sizeof path, "%s/status", g.state_dir);
    snprintf(tmp, sizeof tmp, "%s/.status.tmp", g.state_dir);

    touch[0] = '\0';
    for (i = 0; i < g.ntouch && used + 8 < sizeof touch; i++) {
        int n = snprintf(touch + used, sizeof touch - used, "%s%s (%s)%s", i ? ", " : "",
                         g.touch[i].name, g.touch[i].path,
                         g.touch[i].grabbed ? " [grabbed]" : "");

        if (n < 0 || (size_t)n >= sizeof touch - used)
            break;
        used += (size_t)n;
    }

    fp = fopen(tmp, "w");
    if (!fp)
        return;
    fprintf(fp, "version=%s\n", OPENSUNG_VERSION);
    fprintf(fp, "pid=%ld\n", (long)getpid());
    fprintf(fp, "uptime_s=%ld\n", (long)((now_ms() - g.started) / 1000));
    fprintf(fp, "state=%s\n", g.bs.blocked ? "blocking" : "idle");
    fprintf(fp, "pen_class=%s\n",
            g.pen_class == PENCLASS_BT ? "bluetooth / air pen" : "passive emr pen");
    fprintf(fp, "pen_class_reason=%s\n", g.class_why);
    fprintf(fp, "pen_device=%s\n", g.npens > 0 ? g.pens[0].name : "(none found)");
    fprintf(fp, "pen_driver=%s\n", g.npens > 0 && g.pens[0].driver[0] ? g.pens[0].driver : "?");
    fprintf(fp, "pen_path=%s\n", g.npens > 0 ? g.pens[0].path : "-");
    fprintf(fp, "pen_reports_tool_keys=%d\n", g.npens > 0 ? (int)g.pens[0].caps.tool_key : 0);
    fprintf(fp, "pen_button=%s\n", button_label(label, sizeof label));
    {
        struct pen_power pp;
        struct idev *pen = g.npens > 0 ? &g.pens[0] : NULL;
        int pfd = pen && pen->fd >= 0 ? pen->fd : -1;
        int lo = 0, hi = 0;
        int has_pressure = 0, has_distance = 0;
        int pmax = 0, dmax = 0;
        int xmax = 0, ymax = 0;

        pen_power_read(g.dock_path, &pp);
        if (pfd >= 0) {
            if (pen_abs_limits(pfd, ABS_PRESSURE, &lo, &hi) == 0 && (hi > lo || hi > 0)) {
                has_pressure = 1;
                pmax = hi;
            }
            if (pen_abs_limits(pfd, ABS_DISTANCE, &lo, &hi) == 0 && (hi > lo || hi > 0)) {
                has_distance = 1;
                dmax = hi;
            }
            if (pen_abs_limits(pfd, ABS_X, &lo, &hi) == 0)
                xmax = hi;
            if (pen_abs_limits(pfd, ABS_Y, &lo, &hi) == 0)
                ymax = hi;
        }
        if (pen) {
            if (BIT_TEST(pen->absb, ABS_PRESSURE))
                has_pressure = 1;
            if (BIT_TEST(pen->absb, ABS_DISTANCE))
                has_distance = 1;
        }
        fprintf(fp, "pen_has_pressure=%d\n", has_pressure);
        fprintf(fp, "pen_has_distance=%d\n", has_distance);
        fprintf(fp, "pen_pressure_max=%d\n", pmax);
        fprintf(fp, "pen_distance_max=%d\n", dmax);
        fprintf(fp, "pen_abs_x_max=%d\n", xmax);
        fprintf(fp, "pen_abs_y_max=%d\n", ymax);
        fprintf(fp, "pen_has_tilt=%d\n", pen ? (int)pen->caps.tilt : 0);
        fprintf(fp, "pen_pressure=%ld\n", g.npens > 0 && g.pen_ready ? g.ps[0].pressure : 0L);
        fprintf(fp, "pen_distance=%ld\n", g.npens > 0 && g.pen_ready ? g.ps[0].distance : 0L);
        fprintf(fp, "pen_tilt_x=%ld\n", g.npens > 0 && g.pen_ready ? g.ps[0].tilt_x : 0L);
        fprintf(fp, "pen_tilt_y=%ld\n", g.npens > 0 && g.pen_ready ? g.ps[0].tilt_y : 0L);
        fprintf(fp, "pen_battery=%d\n", pp.battery);
        fprintf(fp, "pen_charging=%d\n", pp.charging);
        fprintf(fp, "pen_docked=%d\n", pp.docked);
        fprintf(fp, "pen_power_name=%s\n", pp.name[0] ? pp.name : "-");
    }
    fprintf(fp, "hover_idle_ms=%d\n", hover_idle_ms());
    fprintf(fp, "screen_off=%d\n", g.screen_off);
    fprintf(fp, "grab_selftest=%s\n",
            g.selftest_state == 1   ? "ok"
            : g.selftest_state == 2 ? "FAILED - cannot grab the touch device"
            : g.selftest_state == 3 ? "FAILED - no touch device found"
                                    : "not run yet");
    fprintf(fp, "pen_in_range=%d\n", g.near_state);
    fprintf(fp, "pen_reason=%s\n", g.near_reason[0] ? g.near_reason : "-");
    fprintf(fp, "not_blocking_because=%s\n", g.suppress[0] ? g.suppress : "-");
    fprintf(fp, "touch_count=%d\n", g.ntouch);
    fprintf(fp, "touch_devices=%s\n", touch[0] ? touch : "(none found)");
    fprintf(fp, "blocks=%lu\n", g.blocks);
    fprintf(fp, "releases=%lu\n", g.releases);
    fprintf(fp, "swallowed_touch_events=%lu\n", g.swallowed);
    fprintf(fp, "finger_contacts_seen=%lu\n", g.fingers_seen);
    fprintf(fp, "combined_nodes=%d\n", combined_count());
    fclose(fp);
    rename(tmp, path);
}

static int pen_hover_idle_ms(const struct idev *pen)
{
    if (g.cfg.hover_idle_ms > 0)
        return g.cfg.hover_idle_ms;
    /* a digitiser that reports proximity itself needs no long fallback; one
     * that stays quiet while the pen is held still needs a generous window */
    if (pen->caps.tool_key)
        return HOVER_IDLE_TOOL_MS;
    return HOVER_IDLE_NOTOOL_MS;
}

static int hover_idle_ms(void)
{
    return g.npens > 0 ? pen_hover_idle_ms(&g.pens[0]) : HOVER_IDLE_NOTOOL_MS;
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
    /*
     * Every pen device is evaluated on its own, and any one of them being in
     * range blocks. Digitisers that report a tool key are asked directly through
     * EVIOCGKEY: that costs one ioctl per loop and makes the decision
     * independent of whether an event was ever delivered, so a pen resting
     * motionless above the glass stays "in range" instead of timing out, and the
     * moment it leaves the field the bit clears.
     */
    {
        int i;

        near = 0;
        for (i = 0; i < g.npens && i < MAX_PENS; i++) {
            int tool = pen_tool_state(&g.pens[i]);
            int pnear;

            if (tool >= 0) {
                int was_tool = g.ps[i].tool_pen;

                g.ps[i].tool_pen = tool;
                g.ps[i].tool_reported_off = 1; /* proximity known: silence is not proximity */
                /* Refresh activity only on a real 0->1 transition, never on every
                 * poll: a tool bit that is stuck set (lost out-of-range report, or
                 * a pen sensor that holds it) must still be caught by the safety
                 * release, while a genuine motionless hover still gets the full
                 * stale window from the event that brought the pen in. */
                if (tool && !was_tool)
                    g.ps[i].last_event = now;
            }
            pnear = penstate_update(&g.ps[i], now, pen_hover_idle_ms(&g.pens[i]), stale_ms);
            if (pnear && !near) {
                near = 1;
                snprintf(g.near_reason, sizeof g.near_reason, "%s (%s)", g.pens[i].name,
                         g.ps[i].reason);
            }
        }
        if (near != g.near_state) {
            g.near_state = near;
            g.near_transition = now;
        }
    }

    /* a docked, charging battery pen must never be able to lock touch out */
    if (near && g.pen_class == PENCLASS_BT && g.cfg.skip_while_docked) {
        if (now - g.last_dock >= 2000) {
            g.last_dock = now;
            if (pen_docked(g.dock_path)) {
                log_msg(LOG_DEBUG, "pen is docked/charging, not blocking");
                near = 0;
                g.near_transition = now;
                snprintf(g.suppress, sizeof g.suppress, "pen docked");
            }
        }
    }

    /*
     * An exempted app gets its fingers back. Some apps do their own palm
     * rejection, and doubling up makes them drop strokes, so the user can list
     * them and pick whether the exception is for palm rejection, the pen button
     * or both (the button side is enforced in the app, which owns the actions).
     */
    if (near && fg_excluded()) {
        near = 0;
        g.near_transition = now;
        snprintf(g.suppress, sizeof g.suppress, "app exempt: %s", g.exempt_pkg);
        log_msg(LOG_DEBUG, "not blocking: %s is exempt", g.exempt_pkg);
    }

    if (g.cfg.watch_screen && now - g.last_screen >= 500) {
        int off = screen_is_off(g.root);

        g.last_screen = now;
        if (off > 0) {
            if (g.screen_off_hits < 3)
                g.screen_off_hits++;
        } else {
            g.screen_off_hits = 0;
        }
        /* two polls in a row (~1 s): a brightness dip while the panel is being
         * dimmed must not count as "screen off" */
        if ((off > 0 && g.screen_off_hits >= 2) != g.screen_off) {
            g.screen_off = off > 0 && g.screen_off_hits >= 2;
            log_msg(LOG_INFO, "screen %s", g.screen_off ? "off -> not blocking" : "on");
        }
    }
    if (near && g.screen_off) {
        /* pen hovering with the panel off: do not swallow the next wake touch */
        near = 0;
        g.near_transition = now;
        if (strcmp(g.suppress, "screen off") != 0)
            log_msg(LOG_INFO, "pen is in range but the screen is off -> not blocking");
        snprintf(g.suppress, sizeof g.suppress, "screen off");
    }
    if (near)
        g.suppress[0] = '\0';

    action = block_step(&g.bs, near, g.near_transition, now, release_ms);
    /* tell the companion app before blocking so its icon is on screen while the
     * pen is already being tracked */
    app_ping_step(&g.cfg, near, g.near_reason, now);

    if (action == BLOCK_GRAB) {
        unsigned long before = g.swallowed;

        apply_block(1);
        g.blocks++;
        log_msg(LOG_INFO, "pen in range: %s -> fingers blocked on %d touch node%s", g.near_reason,
                g.ntouch, g.ntouch == 1 ? "" : "s");
        if (g.ntouch == 0)
            log_msg(LOG_INFO, "warning: no touch device found to block - run 'palmguard -d'");
        (void)before;
        write_status();
    } else if (action == BLOCK_RELEASE) {
        apply_block(0);
        g.releases++;
        log_msg(LOG_INFO, "pen away (%s) -> touch restored (%lu finger events swallowed)",
                g.near_reason[0] ? g.near_reason : "no pen in range", g.swallowed);
        write_status();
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

static void axes_str(const unsigned long *absb, char *out, size_t len)
{
    static const struct {
        int code;
        const char *name;
    } interesting[] = {
        { ABS_X, "x" },           { ABS_Y, "y" },
        { ABS_PRESSURE, "pressure" }, { ABS_DISTANCE, "distance" },
        { ABS_TILT_X, "tilt_x" }, { ABS_TILT_Y, "tilt_y" },
        { ABS_MT_POSITION_X, "mt_x" }, { ABS_MT_POSITION_Y, "mt_y" },
        { ABS_MT_PRESSURE, "mt_pressure" }, { ABS_MT_TRACKING_ID, "mt_id" },
    };
    size_t used = 0;
    size_t i;

    out[0] = '\0';
    for (i = 0; i < ARRAY_LEN(interesting) && used + 2 < len; i++) {
        int n;

        if (!BIT_TEST(absb, interesting[i].code))
            continue;
        n = snprintf(out + used, len - used, "%s%s", used ? "," : "", interesting[i].name);
        if (n < 0 || (size_t)n >= len - used)
            break;
        used += (size_t)n;
    }
    if (!used)
        snprintf(out, len, "-");
}

/* What the kernel reports for this device right now, without waiting for events. */
static const char *live_state_str(const struct idev *dev)
{
    static char msg[128];
    unsigned long keyb[BIT_LONGS(KEY_CNT)];
    struct input_absinfo ai;
    int fd;
    size_t used = 0;

    msg[0] = '\0';
    fd = open(dev->path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) {
        snprintf(msg, sizeof msg, "unreadable: %s", strerror(errno));
        return msg;
    }
    memset(keyb, 0, sizeof keyb);
    if (ioctl(fd, EVIOCGKEY(sizeof keyb), keyb) == 0) {
        if (BIT_TEST(keyb, BTN_TOOL_PEN))
            used += (size_t)snprintf(msg + used, sizeof msg - used, "%sBTN_TOOL_PEN",
                                     used ? " " : "");
        if (BIT_TEST(keyb, BTN_TOOL_RUBBER))
            used += (size_t)snprintf(msg + used, sizeof msg - used, "%sBTN_TOOL_RUBBER",
                                     used ? " " : "");
        if (BIT_TEST(keyb, BTN_TOUCH))
            used += (size_t)snprintf(msg + used, sizeof msg - used, "%sBTN_TOUCH", used ? " " : "");
    }
    if (ioctl(fd, EVIOCGABS(ABS_PRESSURE), &ai) == 0 && ai.value)
        used += (size_t)snprintf(msg + used, sizeof msg - used, "%spressure=%d", used ? " " : "",
                                 ai.value);
    close(fd);
    if (!used)
        snprintf(msg, sizeof msg, "nothing pressed / not in range");
    return msg;
}

static const char *grab_test(const char *path)
{
    static char msg[128];
    int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);

    if (fd < 0) {
        snprintf(msg, sizeof msg, "open failed: %s", strerror(errno));
        return msg;
    }
    if (ioctl(fd, EVIOCGRAB, (void *)1) < 0) {
        snprintf(msg, sizeof msg, "GRAB FAILED: %s%s", strerror(errno),
                 errno == EBUSY ? " (already grabbed - that is palmguard itself when it runs)"
                                : "");
    } else {
        ioctl(fd, EVIOCGRAB, (void *)0);
        snprintf(msg, sizeof msg, "grab ok");
    }
    close(fd);
    return msg;
}

static void dump_devices(void)
{
    DIR *dir;
    struct dirent *de;

    printf("input devices (/dev/input):\n");
    dir = opendir("/dev/input");
    if (!dir) {
        printf("  cannot open /dev/input: %s\n", strerror(errno));
        return;
    }
    while ((de = readdir(dir))) {
        char path[64];
        char axes[160];
        char why[96];
        struct idev probe;
        enum devclass cls;

        if (strncmp(de->d_name, "event", 5) != 0)
            continue;
        snprintf(path, sizeof path, "/dev/input/%s", de->d_name);
        if (dev_probe(path, &probe) < 0) {
            printf("  %-20s unreadable: %s\n", path, strerror(errno));
            continue;
        }
        cls = classify_dev_ex(&g.cfg, probe.path, probe.name, &probe.caps, why, sizeof why);
        axes_str(probe.absb, axes, sizeof axes);
        printf("  %-20s %-26s driver=%-18s class=%-5s\n", path, probe.name,
               probe.driver[0] ? probe.driver : "?", class_name(cls));
        printf("  %-20s %s\n", "", why);
        printf("  %-20s caps:%s%s%s%s%s  axes=%s\n", "",
               probe.caps.tool_key ? " tool_key" : "", probe.caps.touch_key ? " btn_touch" : "",
               probe.caps.mult_touch ? " multitouch" : "", probe.caps.tilt ? " tilt" : "",
               probe.caps.direct ? " direct" : "", axes);
        if (cls != DEV_OTHER) {
            printf("  %-20s %s\n", "", grab_test(path));
            printf("  %-20s live state: %s\n", "", live_state_str(&probe));
        }
    }
    closedir(dir);

    printf("\nwhat palmguard would do:\n");
    printf("  pen:   %s\n", g.npens > 0 ? g.pens[0].name : "(none found - nothing can block)");
    if (g.npens > 0)
        printf("         driver %s, %s\n", g.pens[0].driver[0] ? g.pens[0].driver : "?",
               g.pens[0].caps.tool_key ? "reports a tool key: proximity is polled from the kernel"
                                       : "no tool key: proximity comes from events");
    printf("  touch: %d node(s) would be grabbed\n", g.ntouch);
    if (g.cfg.log_level < LOG_DEBUG)
        printf("\nfor the full probe log per boot add log_level = debug to %s\n",
               DEFAULT_STATE_DIR "/config.conf");
}

static void usage(FILE *out)
{
    fprintf(out,
            "opensungd %s - block touch input while an S Pen is hovering\n"
            "\n"
            "usage: palmguard [options]\n"
            "  -c FILE   configuration file (default " DEFAULT_STATE_DIR "/config.conf)\n"
            "  -s DIR    state directory (default " DEFAULT_STATE_DIR ")\n"
            "  -d        dump input devices, classification and grab test, then exit\n"
            "  -t SECS   trace: run for SECS seconds, logging every decision and\n"
            "            every pen event; hover the pen and tap the screen with a\n"
            "            finger while it runs, then read the summary\n"
            "  -n        dry run: log decisions, never grab\n"
            "  -p        print the hover pointer stream (normalised pen x/y, pressure,\n"
            "            in-range) on stdout and exit on SIGTERM: this is what the app\n"
            "            draws its pointer from\n"
            "  -B        learn the pen's side-button evdev code: press the button while\n"
            "            hovering and the code is printed, then it exits\n"
            "  -v        also log to stderr\n"
            "  -h        this help\n",
            OPENSUNG_VERSION);
}

static void maybe_write_status(int64_t now)
{
    if (g.state_dir[0] && now - g.last_status >= 2000) {
        g.last_status = now;
        write_status();
    }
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

/* ------------------------------------------------------------------ *
 * standalone modes: hover pointer and button learning
 *
 * Neither grabs anything: `opensungd -p` is a normalised coordinate stream for
 * the app's pointer (a second reader on an evdev node is harmless), and
 * `opensungd -B` reports which evdev code the pen's side button sends, so the
 * app can calibrate the button instead of guessing at BTN_STYLUS.
 * ------------------------------------------------------------------ */

static int pen_abs_limits(int fd, uint16_t code, int *low, int *high)
{
    struct input_absinfo ai;

    if (fd < 0 || ioctl(fd, EVIOCGABS(code), &ai) != 0)
        return -1;
    if (low)
        *low = ai.minimum;
    if (high)
        *high = ai.maximum;
    return 0;
}

static int pen_abs_range(int fd, uint16_t code, int *low, int *high)
{
    struct input_absinfo ai;

    if (ioctl(fd, EVIOCGABS(code), &ai) != 0)
        return -1;
    *low = ai.minimum;
    *high = ai.maximum;
    return *high > *low ? 0 : -1;
}

/* 0..10000 so the app can multiply by its own pixel size, no float in the pipe */
static int scale_to_unit(int value, int low, int high)
{
    long v;

    if (high <= low)
        return 0;
    v = ((long)value - low) * 10000L / ((long)high - low);
    if (v < 0)
        v = 0;
    if (v > 10000)
        v = 10000;
    return (int)v;
}

static int run_pointer_stream(void)
{
    struct idev *pen;
    int xlow = 0, xhigh = 0, ylow = 0, yhigh = 0;
    int x = 0, y = 0, pressure = 0, tool = 0, touching = 0;
    int64_t last_probe = 0;

    scan_devices();
    if (g.npens < 1 || g.pens[0].fd < 0) {
        fprintf(stderr, "opensungd: no pen device found\n");
        return 1;
    }
    pen = &g.pens[0];
    if (pen_abs_range(pen->fd, ABS_X, &xlow, &xhigh) != 0 ||
        pen_abs_range(pen->fd, ABS_Y, &ylow, &yhigh) != 0) {
        fprintf(stderr, "opensungd: %s has no absolute axes\n", pen->name);
        return 1;
    }
    setvbuf(stdout, NULL, _IOLBF, 0);
    printf("# device %s\n", pen->name);
    fflush(stdout);

    while (!g_stop) {
        struct pollfd pfd;
        unsigned char buf[EV_REC_SIZE * 64];
        struct pevent evs[64];
        ssize_t n;
        int count, j, moved = 0;

        pfd.fd = pen->fd;
        pfd.events = POLLIN;
        pfd.revents = 0;
        if (poll(&pfd, 1, 400) <= 0) {
            /*
             * A resting pen sends nothing, but it is still in range. Ask the
             * kernel for the tool bit now and then so the pointer does not
             * disappear while the user holds still.
             */
            if (now_ms() - last_probe >= 300) {
                int t = pen_tool_state(pen);

                last_probe = now_ms();
                if (t >= 0 && t != tool) {
                    tool = t;
                    printf("%d %d %d %d\n", scale_to_unit(x, xlow, xhigh),
                           scale_to_unit(y, ylow, yhigh), pressure,
                           (tool || touching || pressure > 0) ? 1 : 0);
                    fflush(stdout);
                }
            }
            continue;
        }
        n = read(pen->fd, buf, sizeof buf);
        if (n <= 0) {
            if (n < 0 && (errno == EAGAIN || errno == EINTR))
                continue;
            break;
        }
        if (n % EV_REC_SIZE)
            break;
        count = decode_events(buf, (size_t)n, evs, ARRAY_LEN(evs));
        for (j = 0; j < count; j++) {
            const struct pevent *ev = &evs[j];

            if (ev->type == EV_ABS) {
                if (ev->code == ABS_X) {
                    x = ev->value;
                    moved = 1;
                } else if (ev->code == ABS_Y) {
                    y = ev->value;
                    moved = 1;
                } else if (ev->code == ABS_PRESSURE) {
                    pressure = ev->value;
                }
            } else if (ev->type == EV_KEY) {
                if (ev->code == BTN_TOOL_PEN || ev->code == BTN_TOOL_RUBBER)
                    tool = ev->value;
                else if (ev->code == BTN_TOUCH)
                    touching = ev->value;
            } else if (ev->type == EV_SYN && ev->code == SYN_REPORT && moved) {
                printf("%d %d %d %d\n", scale_to_unit(x, xlow, xhigh),
                       scale_to_unit(y, ylow, yhigh), pressure,
                       (tool || touching || pressure > 0) ? 1 : 0);
                fflush(stdout);
                moved = 0;
            }
        }
    }
    return 0;
}

/*
 * Learning the button: whatever key the pen sends while the user presses its
 * side button is the code to remap. Nib and tool keys are skipped, because those
 * are just "the pen is here" and firing on them would make the menu unusable.
 */
static int run_learn_button(void)
{
    int64_t deadline;
    int seconds = 25;

    scan_devices();
    if (g.npens < 1 || g.pens[0].fd < 0) {
        fprintf(stderr, "opensungd: no pen device found\n");
        return 1;
    }
    fprintf(stderr, "hover the pen over the screen and press its side button\n");
    fflush(stderr);
    deadline = now_ms() + seconds * 1000;

    while (!g_stop && now_ms() < deadline) {
        struct pollfd pfd;
        unsigned char buf[EV_REC_SIZE * 16];
        struct pevent evs[16];
        ssize_t n;
        int count, j;

        pfd.fd = g.pens[0].fd;
        pfd.events = POLLIN;
        pfd.revents = 0;
        if (poll(&pfd, 1, 250) <= 0)
            continue;
        n = read(g.pens[0].fd, buf, sizeof buf);
        if (n <= 0) {
            if (n < 0 && (errno == EAGAIN || errno == EINTR))
                continue;
            break;
        }
        if (n % EV_REC_SIZE)
            break;
        count = decode_events(buf, (size_t)n, evs, ARRAY_LEN(evs));
        for (j = 0; j < count; j++) {
            const struct pevent *ev = &evs[j];

            if (ev->type != EV_KEY || ev->value == 0)
                continue;
            if (ev->code == BTN_TOUCH || ev->code == BTN_TOOL_PEN || ev->code == BTN_TOOL_FINGER)
                continue;
            printf("%d\n", ev->code);
            fflush(stdout);
            return 0;
        }
    }
    fprintf(stderr, "opensungd: no button press seen\n");
    return 1;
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
    int trace_secs = 0;
    int pointer_mode = 0;
    int learn_mode = 0;
    int opt;

    g.root = "";
    g_log_level = LOG_QUIET; /* stay quiet until the config is read */
    cfg_defaults(&g.cfg);

    while ((opt = getopt(argc, argv, "c:s:dt:nvhp:B")) != -1) {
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
        case 't':
            trace_secs = (int)strtol(optarg, NULL, 10);
            if (trace_secs <= 0)
                trace_secs = 10;
            break;
        case 'n':
            g.dry_run = 1;
            break;
        case 'v':
            g_log_echo = 1;
            break;
        case 'p':
            pointer_mode = 1;
            break;
        case 'B':
            learn_mode = 1;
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
    snprintf(g.state_dir, sizeof g.state_dir, "%s", state_dir);

    /* the two standalone modes never grab anything, so they run before the
     * daemon machinery (pid file, log file, scans) is started */
    if (pointer_mode || learn_mode) {
        signal(SIGTERM, on_signal);
        signal(SIGINT, on_signal);
        return pointer_mode ? run_pointer_stream() : run_learn_button();
    }

    if (trace_secs) {
        g.cfg.log_level = LOG_DEBUG;
        g_log_level = LOG_DEBUG;
        g_log_echo = 1;
        g.trace_events = 1;
    }

    if (dump) {
        printf("opensungd %s\n", OPENSUNG_VERSION);
        printf("config: %s (enabled=%d, pen_type=%s, hover_idle_ms=%d, log_level=%d)\n", conf_path,
               g.cfg.enabled, g.cfg.pen_type, g.cfg.hover_idle_ms, g.cfg.log_level);
        snprintf(pid_path, sizeof pid_path, "%s/opensungd.pid", state_dir);
        {
            char buf[32];
            const char *running = "no (no pid file)";

            if (read_file_text(pid_path, buf, sizeof buf) == 0) {
                long pid = strtol(buf, NULL, 10);

                running = (pid > 0 && kill((pid_t)pid, 0) == 0) ? "yes" : "stale pid file";
                printf("daemon: %s (pid %ld)\n", running, pid);
            } else {
                printf("daemon: %s\n", running);
            }
        }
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

    if (!g.cfg.enabled && !trace_secs) {
        fprintf(stderr, "palmguard: disabled in %s\n", conf_path);
        return 0;
    }

    snprintf(log_path, sizeof log_path, "%s/opensungd.log", state_dir);
    snprintf(pid_path, sizeof pid_path, "%s/opensungd.pid", state_dir);
    log_open(log_path);

    if (geteuid() != 0)
        log_msg(LOG_INFO, "warning: not running as root, grabbing input devices will fail");

    signal(SIGTERM, on_signal);
    signal(SIGINT, on_signal);
    signal(SIGHUP, SIG_IGN);
    signal(SIGCHLD, SIG_IGN); /* the `am` helpers are fire and forget */

    log_msg(LOG_INFO, "starting (version %s, dry-run %s, hover idle %d ms)", OPENSUNG_VERSION,
            g.dry_run ? "yes" : "no", hover_idle_ms());
    g_mirror_touch = 1;
    write_pidfile(pid_path);
    g.started = now_ms();
    btn_init(&g.btn);
    read_button_code();
    g.last_status = g.started;
    write_status();

    {
        int i;
        int filtering = 0;

        for (i = 0; i < g.ntouch; i++)
            if (g.touch[i].combined)
                filtering++;
        log_msg(LOG_INFO, "looked at /dev/input: %d pen node(s), %d touch node(s), %d combined "
                          "node(s) that need filtering",
                g.npens, g.ntouch, filtering);
        if (g.npens == 0)
            log_msg(LOG_INFO, "no pen device found: palm rejection cannot do anything. Run "
                              "'palmguard -d' on a PC-free device shell or check the boot log "
                              "for the probe lines (log_level = debug)");
        if (g.npens > 0 && g.ntouch == 0)
            log_msg(LOG_INFO, "pen found but no touch node: fingers cannot be blocked, see the "
                              "probe lines with log_level = debug");
    }

    if (trace_secs) {
        g_trace_until = now_ms() + (int64_t)trace_secs * 1000;
        dump_devices();
        log_msg(LOG_INFO, "tracing for %d s: hover the pen and tap the screen with a finger",
                trace_secs);
    }

    while (!g_stop) {
        int64_t now = now_ms();
        struct pollfd pfds[MAX_PENS + MAX_TOUCH];
        int timeout = 200;
        int nfds = 0;
        int i;

        if (g_trace_until && now >= g_trace_until)
            break;
        if (now - g.last_scan >= 1000) {
            g.last_scan = now;
            scan_devices();
        }
        prepare_pen();
        grab_selftest();

        for (i = 0; i < g.npens; i++) {
            if (g.pens[i].fd < 0)
                continue;
            pfds[nfds].fd = g.pens[i].fd;
            pfds[nfds].events = POLLIN;
            pfds[nfds].revents = 0;
            nfds++;
        }
        /* Touch nodes are always open and always polled: while blocked they are ours
         * to read and the swallowed events can be counted, and while not blocked the
         * same reads are how a finger *anywhere* is noticed - which is what lets the
         * app dismiss its pen-only menu. Reading a node that is not grabbed steals
         * nothing: evdev delivers every event to every open reader. */
        {
            for (i = 0; i < g.ntouch; i++) {
                if (g.touch[i].fd < 0 && g.touch[i].path[0])
                    dev_open_fd(&g.touch[i]);
                if (g.touch[i].fd < 0)
                    continue;
                pfds[nfds].fd = g.touch[i].fd;
                pfds[nfds].events = POLLIN;
                pfds[nfds].revents = 0;
                nfds++;
            }
        }
        if (nfds == 0) {
            update_state();
            if (g.bs.blocked)
                sleep_ms(200);
            else
                sleep_ms(200);
            maybe_write_status(now_ms());
            continue;
        }

        if (g.bs.blocked && g.bs.due > 0) {
            int64_t left = g.bs.due - now;

            if (left < 0)
                left = 0;
            if (left < timeout)
                timeout = (int)left;
        }

        if (poll(pfds, (nfds_t)nfds, timeout) > 0) {
            read_pen_events();
            drain_touch_events();
        }

        update_state();
        poll_button_gestures();
        maybe_write_status(now_ms());
    }

    log_msg(LOG_INFO, "stopping, releasing input devices (%lu block(s), %lu touch event(s) swallowed)",
            g.blocks, g.swallowed);
    {
        int i;

        for (i = 0; i < MAX_TOUCH + MAX_PENS; i++)
            filter_destroy(&g_filters[i]);
    }
    apply_block(0);
    write_status();
    {
        int i;

        for (i = 0; i < g.ntouch; i++)
            dev_close(&g.touch[i]);
        for (i = 0; i < g.npens; i++)
            dev_close(&g.pens[i]);
    }
    unlink(pid_path);
    if (trace_secs) {
        printf("\nsummary: %lu block(s), %lu release(s), %lu touch event(s) swallowed\n", g.blocks,
               g.releases, g.swallowed);
        printf("         pen device: %s, touch device(s): %d\n",
               g.npens > 0 ? g.pens[0].name : "(none found)", g.ntouch);
        if (g.blocks == 0)
            printf("         no block happened: the pen never reported being in range.\n"
                   "         report this together with the trace lines above.\n");
        else if (g.swallowed == 0)
            printf("         the block engaged but no finger event was seen on the grabbed\n"
                   "         node(s) - if fingers still worked, they are arriving on a\n"
                   "         node that is not in the list above. report this.\n");
        else
            printf("         the block engaged and swallowed finger events: touch input\n"
                   "         was really taken away from the system.\n");
    }
    return 0;
}

#endif /* PALMGUARD_NO_MAIN */
