/*
 * Host-side tests for opensungd's decision logic.
 *
 * The evdev grabbing itself can only be exercised on a device, but everything
 * that decides "is the pen in range" and "should touch be grabbed right now"
 * is plain logic, and that is what this file covers. Build with build.sh, which
 * compiles the daemon itself with the same source file.
 */

#include <assert.h>
#include <linux/input.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define PALMGUARD_NO_MAIN
#include "../src/opensungd.c"

static int g_failures;
static int g_checks;

#define CHECK(cond)                                                       \
    do {                                                                  \
        g_checks++;                                                       \
        if (!(cond)) {                                                    \
            g_failures++;                                                 \
            printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond);        \
        }                                                                 \
    } while (0)

static struct pevent ev_key(uint16_t code, int32_t value)
{
    struct pevent e;

    e.type = EV_KEY;
    e.code = code;
    e.value = value;
    return e;
}

static struct pevent ev_abs(uint16_t code, int32_t value)
{
    struct pevent e;

    e.type = EV_ABS;
    e.code = code;
    e.value = value;
    return e;
}

/* ---------------------------------------------------------------- */

static void test_decode(void)
{
    unsigned char rec[EV_REC_SIZE * 2];
    struct pevent out[2];
    int n;

    memset(rec, 0, sizeof rec);
    rec[EV_TYPE_OFF + 0] = EV_KEY & 0xff;
    rec[EV_TYPE_OFF + 1] = EV_KEY >> 8;
    rec[EV_TYPE_OFF + 2] = BTN_TOOL_PEN & 0xff;
    rec[EV_TYPE_OFF + 3] = BTN_TOOL_PEN >> 8;
    rec[EV_TYPE_OFF + 4] = 1;

    n = decode_events(rec, sizeof rec, out, 2);
    CHECK(n == 2);
    CHECK(out[0].type == EV_KEY);
    CHECK(out[0].code == BTN_TOOL_PEN);
    CHECK(out[0].value == 1);
    CHECK(out[1].type == 0); /* empty record */

    /* a trailing partial record must not be decoded */
    n = decode_events(rec, sizeof rec - 1, out, 2);
    CHECK(n == 1);
}

static void test_config(void)
{
    struct config c;

    cfg_defaults(&c);
    CHECK(c.enabled == 1);
    CHECK(!strcmp(c.pen_type, "auto"));
    CHECK(c.release_ms == -1);
    CHECK(c.stale_release_ms == -1);
    CHECK(c.pen_node[0] == '\0');

    CHECK(cfg_apply(&c, "enabled", "0") == 0);
    CHECK(c.enabled == 0);
    CHECK(cfg_apply(&c, "pen_type", "BT") == 0);
    CHECK(!strcmp(c.pen_type, "bt"));
    CHECK(cfg_apply(&c, "release_ms", "250") == 0);
    CHECK(c.release_ms == 250);
    CHECK(cfg_apply(&c, "release_ms", "auto") == 0);
    CHECK(c.release_ms == -1);
    CHECK(cfg_apply(&c, "stale_release_ms", "0") == 0);
    CHECK(c.stale_release_ms == 0);
    CHECK(c.hover_idle_ms == -1);
    CHECK(cfg_apply(&c, "hover_idle_ms", "2500") == 0);
    CHECK(c.hover_idle_ms == 2500);
    CHECK(cfg_apply(&c, "hover_idle_ms", "auto") == 0);
    CHECK(c.hover_idle_ms == -1);
    CHECK(cfg_apply(&c, "pen_node", "/dev/input/event4") == 0);
    CHECK(!strcmp(c.pen_node, "/dev/input/event4"));
    CHECK(cfg_apply(&c, "pen_node", "auto") == 0);
    CHECK(c.pen_node[0] == '\0');
    CHECK(cfg_apply(&c, "bogus_key", "1") == -1);
}

/* the daemon itself only uses the reason-carrying variant */
static enum devclass classify_dev(const struct config *cfg, const char *path, const char *name,
                                 const struct devcaps *caps)
{
    char why[96];

    return classify_dev_ex(cfg, path, name, caps, why, sizeof why);
}

static void test_classify(void)
{
    struct config c;
    struct devcaps pen, touch, touchpad, keys, mts;

    cfg_defaults(&c);
    memset(&pen, 0, sizeof pen);
    pen.stylus_keys = 1;
    pen.tool_key = 1;

    memset(&touch, 0, sizeof touch);
    touch.mult_touch = 1;

    memset(&touchpad, 0, sizeof touchpad);
    touchpad.mult_touch = 1;

    memset(&keys, 0, sizeof keys);

    memset(&mts, 0, sizeof mts); /* pen that also reports MT slots (Tab S11 style) */
    mts.mult_touch = 1;
    mts.stylus_keys = 1;
    mts.tool_key = 1;

    CHECK(classify_dev(&c, "/dev/input/event4", "sec_e-pen", &pen) == DEV_PEN);
    CHECK(classify_dev(&c, "/dev/input/event11", "fts_ts", &touch) == DEV_TOUCH);
    CHECK(classify_dev(&c, "/dev/input/event5", "sec_touchpad", &touchpad) == DEV_OTHER);
    CHECK(classify_dev(&c, "/dev/input/event6", "gpio_keys", &keys) == DEV_OTHER);
    CHECK(classify_dev(&c, "/dev/input/event7", "sec_e-pen", &mts) == DEV_PEN);
    CHECK(classify_dev(&c, "/dev/input/event8", "stylus_pen", &keys) == DEV_PEN);
    /* a finger panel that also exposes stylus keys stays out of the pen bucket
       only if it is named like a touchscreen; ambiguity resolves to PEN */
    CHECK(classify_dev(&c, "/dev/input/event9", "sec_touchscreen", &touch) == DEV_TOUCH);

    /* explicit overrides win */
    snprintf(c.pen_node, sizeof c.pen_node, "event9");
    CHECK(classify_dev(&c, "/dev/input/event9", "sec_touchscreen", &touch) == DEV_PEN);
    cfg_defaults(&c);
    snprintf(c.touch_node, sizeof c.touch_node, "/dev/input/event4");
    CHECK(classify_dev(&c, "/dev/input/event4", "sec_e-pen", &pen) == DEV_TOUCH);
}

/* Anything that can deliver a finger has to end up in the touch bucket, and
 * nothing that can deliver a pen may. This is the list that decides whether a
 * hover actually blocks, so it is checked for each shape seen in the wild. */
static void test_classify_wide(void)
{
    struct config c;
    struct devcaps direct_single, direct_no_key, mt_not_direct, keys_only, pen_mt_direct;

    cfg_defaults(&c);
    memset(&direct_single, 0, sizeof direct_single);
    direct_single.direct = 1;
    direct_single.touch_key = 1;

    memset(&direct_no_key, 0, sizeof direct_no_key);
    direct_no_key.direct = 1;

    memset(&mt_not_direct, 0, sizeof mt_not_direct);
    mt_not_direct.mult_touch = 1;
    mt_not_direct.touch_key = 1;

    memset(&keys_only, 0, sizeof keys_only);
    keys_only.direct = 1;

    memset(&pen_mt_direct, 0, sizeof pen_mt_direct); /* digitiser that also does MT + DIRECT */
    pen_mt_direct.mult_touch = 1;
    pen_mt_direct.direct = 1;
    pen_mt_direct.stylus_keys = 1;
    pen_mt_direct.tool_key = 1;

    /* single-contact DIRECT panel: still a finger device */
    CHECK(classify_dev(&c, "/dev/input/event3", "sec_touchscreen", &direct_single) == DEV_TOUCH);
    CHECK(classify_dev(&c, "/dev/input/event3", "ft5x06_ts", &direct_single) == DEV_TOUCH);
    /* DIRECT without BTN_TOUCH is not necessarily a finger device */
    CHECK(classify_dev(&c, "/dev/input/event3", "something_panel", &direct_no_key) == DEV_OTHER);
    /* classic mt touchscreen without INPUT_PROP_DIRECT */
    CHECK(classify_dev(&c, "/dev/input/event7", "fts_ts", &mt_not_direct) == DEV_TOUCH);
    /* keyboards, power buttons, cover keyboard nodes stay untouched */
    CHECK(classify_dev(&c, "/dev/input/event6", "gpio-keys", &keys_only) == DEV_OTHER);
    CHECK(classify_dev(&c, "/dev/input/event6", "sec_touchpad", &mt_not_direct) == DEV_OTHER);
    CHECK(classify_dev(&c, "/dev/input/event6", "bluetooth keyboard", &mt_not_direct) == DEV_OTHER);
    CHECK(classify_dev(&c, "/dev/input/event6", "sec_touchkey", &keys_only) == DEV_OTHER);
    /* an oddly named digitiser without tool keys is still the pen */
    direct_no_key.tilt = 1;
    CHECK(classify_dev(&c, "/dev/input/event5", "some_digitizer_input", &direct_no_key) == DEV_PEN);
    direct_no_key.tilt = 0;

    /* pen capability wins over every finger shape */
    CHECK(classify_dev(&c, "/dev/input/event4", "sec_e-pen", &pen_mt_direct) == DEV_PEN);
}

static void test_penstate_tool_keys(void)
{
    struct penstate s;
    struct pevent e;

    penstate_init(&s, 1000);
    CHECK(penstate_update(&s, 1000, 400, 8000) == 0);

    /* pen enters range */
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1100);
    CHECK(penstate_update(&s, 1100, 400, 8000) == 1);
    CHECK(s.transition == 1100);

    /* tip touches the panel: still blocked */
    e = ev_key(BTN_TOUCH, 1);
    penstate_feed(&s, &e, 1200);
    CHECK(penstate_update(&s, 1200, 400, 8000) == 1);

    /* lift the tip, pen still hovering: still blocked */
    e = ev_key(BTN_TOUCH, 0);
    penstate_feed(&s, &e, 1300);
    CHECK(penstate_update(&s, 1300, 400, 8000) == 1);

    /* pen leaves the digitizer */
    e = ev_key(BTN_TOOL_PEN, 0);
    penstate_feed(&s, &e, 1400);
    CHECK(penstate_update(&s, 1400, 400, 8000) == 0);
    CHECK(s.transition == 1400);

    /* a driver that reports tool state only around contact events: after the
       first tool-up we follow the tool state, so silence means out of range */
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1500);
    CHECK(penstate_update(&s, 1500, 400, 8000) == 1);
    CHECK(penstate_update(&s, 1600, 400, 8000) == 1); /* sticky while tool is down */
    e = ev_key(BTN_TOOL_PEN, 0);
    penstate_feed(&s, &e, 1700);
    CHECK(penstate_update(&s, 1700, 400, 8000) == 0);
    CHECK(penstate_update(&s, 1800, 400, 8000) == 0);

    /* pressure without a tool key still counts as in range */
    e = ev_abs(ABS_PRESSURE, 512);
    penstate_feed(&s, &e, 1900);
    CHECK(penstate_update(&s, 1900, 400, 8000) == 1);
    e = ev_abs(ABS_PRESSURE, 0);
    penstate_feed(&s, &e, 2000);
    CHECK(penstate_update(&s, 2000, 400, 8000) == 0);
}

static void test_penstate_activity_fallback(void)
{
    struct penstate s;
    struct pevent e;

    /* digitizer that never sends BTN_TOOL_PEN */
    penstate_init(&s, 1000);
    CHECK(penstate_update(&s, 1000, 400, 8000) == 0);

    e = ev_abs(ABS_X, 900);
    penstate_feed(&s, &e, 2000);
    CHECK(penstate_update(&s, 2050, 400, 8000) == 1);
    CHECK(penstate_update(&s, 2399, 400, 8000) == 1);
    CHECK(penstate_update(&s, 2401, 400, 8000) == 0);
}

/* A digitiser that never sends BTN_TOOL_PEN goes completely silent while the
 * pen is held still in range. The window has to be wide enough to survive that,
 * or the block drops out mid-hover - the bug this guards against. */
static void test_hover_idle_window(void)
{
    struct penstate s;
    struct pevent e;
    int idle = HOVER_IDLE_NOTOOL_MS;

    penstate_init(&s, 1000);
    e = ev_abs(ABS_X, 500);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 1000, idle, 8000) == 1);
    CHECK(penstate_update(&s, 1000 + idle - 1, idle, 8000) == 1); /* still hovering */
    CHECK(penstate_update(&s, 1000 + idle + 1, idle, 8000) == 0); /* pen gone */
    CHECK(idle > ACTIVITY_IDLE_MS);

    /* the same silence with the old 400 ms window would already have dropped */
    penstate_init(&s, 1000);
    e = ev_abs(ABS_TILT_X, 3);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 1000 + ACTIVITY_IDLE_MS + 1, ACTIVITY_IDLE_MS, 8000) == 0);

    /* a hover exit that IS reported still wins immediately */
    penstate_init(&s, 1000);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 1100, idle, 8000) == 1);
    e = ev_key(BTN_TOOL_PEN, 0);
    penstate_feed(&s, &e, 1200);
    CHECK(penstate_update(&s, 1200, idle, 8000) == 0);

    /* fingertip on the glass keeps the block up even in total silence */
    penstate_init(&s, 1000);
    e = ev_abs(ABS_PRESSURE, 900);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 60000, idle, 8000) == 1);
}

static void test_hover_idle_config(void)
{
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
    g.npens = 1;
    g.pens[0].caps.tool_key = 0;
    CHECK(hover_idle_ms() == HOVER_IDLE_NOTOOL_MS);
    g.pens[0].caps.tool_key = 1;
    CHECK(hover_idle_ms() == HOVER_IDLE_TOOL_MS);
    g.cfg.hover_idle_ms = 2500;
    CHECK(hover_idle_ms() == 2500);
    g.cfg.hover_idle_ms = -1;
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
}

/* The status file is what the Magisk Action button prints, and what a bug
 * report is built from - so its contents are pinned down here. */
static void test_status_file(void)
{
    char dir[] = "/tmp/palmguard_status_XXXXXX";
    char path[256];
    char buf[1024];

    if (!mkdtemp(dir)) {
        printf("mkdtemp failed\n");
        exit(2);
    }
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
    snprintf(g.state_dir, sizeof g.state_dir, "%s", dir);
    g.started = now_ms() - 5000;
    g.pen_class = PENCLASS_EMR;
    snprintf(g.class_why, sizeof g.class_why, "no bluetooth bond, no charger node");
    snprintf(g.pens[0].name, sizeof g.pens[0].name, "sec_e-pen");
    snprintf(g.pens[0].path, sizeof g.pens[0].path, "/dev/input/event4");
    g.npens = 1;
    snprintf(g.touch[0].name, sizeof g.touch[0].name, "fts_ts");
    snprintf(g.touch[0].path, sizeof g.touch[0].path, "/dev/input/event11");
    g.touch[0].grabbed = 1;
    g.ntouch = 1;
    g.bs.blocked = 1;
    g.blocks = 3;
    g.releases = 2;
    g.swallowed = 42;

    write_status();
    snprintf(path, sizeof path, "%s/status", dir);
    CHECK(read_file_text(path, buf, sizeof buf) == 0);
    CHECK(strstr(buf, "version=" OPENSUNG_VERSION) != NULL);
    CHECK(strstr(buf, "state=blocking") != NULL);
    CHECK(strstr(buf, "pen_class=passive emr pen") != NULL);
    CHECK(strstr(buf, "pen_device=sec_e-pen") != NULL);
    CHECK(strstr(buf, "touch_devices=fts_ts (/dev/input/event11) [grabbed]") != NULL);
    CHECK(strstr(buf, "swallowed_touch_events=42") != NULL);
    CHECK(strstr(buf, "blocks=3") != NULL);
    CHECK(strstr(buf, "grab_selftest=") != NULL);
    CHECK(strstr(buf, "not_blocking_because=-") != NULL);
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
}

/* Every event read from a grabbed node is a finger event that never reached
 * the system; the counter is what proves the grab is doing its job. */
static void test_swallow_counter(void)
{
    unsigned char rec[EV_REC_SIZE * 3];
    int fds[2];

    memset(rec, 0, sizeof rec);
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
    if (pipe(fds) != 0) {
        printf("pipe failed\n");
        exit(2);
    }
    /* three complete records, then EOF from the closed write end */
    CHECK(write(fds[1], rec, sizeof rec) == (ssize_t)sizeof rec);
    close(fds[1]);
    g.ntouch = 1;
    g.touch[0].fd = fds[0];
    g.touch[0].grabbed = 1;
    g.swallowed = 0;
    drain_touch_events();
    CHECK(g.swallowed == 3);
    drain_touch_events(); /* nothing left, must not hang or double count */
    CHECK(g.swallowed == 3);
    close(fds[0]);

    /* an ungrabbed node must not be read at all */
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
    if (pipe(fds) != 0) {
        printf("pipe failed\n");
        exit(2);
    }
    CHECK(write(fds[1], rec, sizeof rec) == (ssize_t)sizeof rec);
    close(fds[1]);
    g.ntouch = 1;
    g.touch[0].fd = fds[0];
    g.touch[0].grabbed = 0;
    drain_touch_events();
    CHECK(g.swallowed == 0);
    close(fds[0]);
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
}

/*
 * End-to-end pass over update_state(): the same code the daemon runs, with
 * fabricated device fds (dry run, so no ioctl is attempted). It has to decide
 * "hover -> grab", count the finger events it swallows, and release again when
 * the pen goes away - that is the whole module in one function.
 */
static void test_update_state_flow(void)
{
    char dir[] = "/tmp/palmguard_flow_XXXXXX";
    char path[256];
    char buf[1024];
    unsigned char rec[EV_REC_SIZE * 2];
    struct pevent e;
    int touch_fds[2];
    int pen_fds[2];

    if (!mkdtemp(dir)) {
        printf("mkdtemp failed\n");
        exit(2);
    }
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
    g.dry_run = 1;
    snprintf(g.state_dir, sizeof g.state_dir, "%s", dir);
    g.root = "";
    g.started = now_ms() - 1000;

    if (pipe(pen_fds) != 0 || pipe(touch_fds) != 0) {
        printf("pipe failed\n");
        exit(2);
    }
    /* evdev nodes are opened O_NONBLOCK; a blocking pipe here would hang the
       reader once the two records are consumed */
    fcntl(touch_fds[0], F_SETFL, O_NONBLOCK);
    fcntl(pen_fds[0], F_SETFL, O_NONBLOCK);
    snprintf(g.pens[0].name, sizeof g.pens[0].name, "sec_e-pen");
    snprintf(g.pens[0].path, sizeof g.pens[0].path, "/dev/input/event4");
    g.pens[0].caps.tool_key = 1;
    g.pens[0].fd = pen_fds[0];
    g.npens = 1;
    snprintf(g.touch[0].name, sizeof g.touch[0].name, "fts_ts");
    snprintf(g.touch[0].path, sizeof g.touch[0].path, "/dev/input/event11");
    g.touch[0].fd = touch_fds[0];
    g.ntouch = 1;
    penstate_init(&g.ps[0], now_ms());
    g.pen_ready = 1;
    g.pen_class = PENCLASS_EMR;

    /* pen hovers: block engages and the touch node is grabbed */
    update_state();
    CHECK(g.bs.blocked == 0);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&g.ps[0], &e, now_ms());
    update_state();
    CHECK(g.bs.blocked == 1);
    CHECK(g.touch[0].grabbed == 1);
    CHECK(g.blocks == 1);

    /* two fingers worth of events arrive on the grabbed node */
    memset(rec, 0, sizeof rec);
    CHECK(write(touch_fds[1], rec, sizeof rec) == (ssize_t)sizeof rec);
    drain_touch_events();
    CHECK(g.swallowed == 2);

    /* the pen leaves: the block is kept for the hysteresis window. The window
       is widened for the assertion and then expired by hand, so this does not
       depend on how fast the machine is. */
    g.cfg.release_ms = 5000;
    g.near_transition = now_ms();
    e = ev_key(BTN_TOOL_PEN, 0);
    penstate_feed(&g.ps[0], &e, now_ms());
    update_state();
    CHECK(g.bs.blocked == 1);
    CHECK(g.touch[0].grabbed == 1);
    g.near_transition = now_ms() - 1;
    g.bs.due = now_ms() - 1;
    update_state();
    CHECK(g.bs.blocked == 0);
    CHECK(g.touch[0].grabbed == 0);
    CHECK(g.releases == 1);

    /* and the status file followed along */
    snprintf(path, sizeof path, "%s/status", dir);
    CHECK(read_file_text(path, buf, sizeof buf) == 0);
    CHECK(strstr(buf, "state=idle") != NULL);
    CHECK(strstr(buf, "swallowed_touch_events=2") != NULL);
    CHECK(strstr(buf, "blocks=1") != NULL);
    CHECK(strstr(buf, "releases=1") != NULL);

    close(pen_fds[0]);
    close(pen_fds[1]);
    close(touch_fds[0]);
    close(touch_fds[1]);
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
}

/*
 * Proximity straight from the kernel's key state. This is the signal that makes
 * a motionless hovering pen work, so it is pinned down for every shape: the
 * digitiser's tool key, the eraser, and a tip that is on the glass.
 */
static void kbit_set(unsigned long *bits, int bit)
{
    bits[bit / (8 * sizeof(unsigned long))] |= 1UL << (bit % (8 * sizeof(unsigned long)));
}

static void test_tool_from_keybits(void)
{
    unsigned long keyb[BIT_LONGS(KEY_CNT)];

    memset(keyb, 0, sizeof keyb);
    CHECK(tool_from_keybits(keyb) == 0);

    memset(keyb, 0, sizeof keyb);
    kbit_set(keyb, BTN_TOOL_PEN);
    CHECK(tool_from_keybits(keyb) == 1);

    memset(keyb, 0, sizeof keyb);
    kbit_set(keyb, BTN_TOOL_RUBBER);
    CHECK(tool_from_keybits(keyb) == 1);

    memset(keyb, 0, sizeof keyb);
    kbit_set(keyb, BTN_TOUCH);
    CHECK(tool_from_keybits(keyb) == 1);

    /* keys that have nothing to do with proximity must not count */
    memset(keyb, 0, sizeof keyb);
    kbit_set(keyb, BTN_STYLUS);
    kbit_set(keyb, KEY_VOLUMEUP);
    CHECK(tool_from_keybits(keyb) == 0);

    /* a device that cannot report tool keys says so, never "gone" */
    {
        struct idev pen;

        memset(&pen, 0, sizeof pen);
        pen.fd = -1;
        pen.caps.tool_key = 1;
        CHECK(pen_tool_state(&pen) == -1);
        pen.fd = 0;
        pen.caps.tool_key = 0;
        CHECK(pen_tool_state(&pen) == -1);
    }
}

/*
 * A tool bit that stays set with no events is the "fingers never come back"
 * bug: the pen sensor or driver loses the out-of-range report, so the daemon
 * would believe the pen hovers forever. The stale safety release has to fire
 * after the last real event even though the polled bit is still 1. A tip that
 * is actually on the glass (BTN_TOUCH/pressure) is never released this way.
 */
static void test_stale_tool_release(void)
{
    struct penstate s;
    struct pevent e;

    penstate_init(&s, 1000);
    s.tool_pen = 1;
    s.tool_reported_off = 1;
    s.last_event = 1000;

    /* still inside the stale window: a motionless hover keeps the block */
    CHECK(penstate_update(&s, 8000, HOVER_IDLE_TOOL_MS, 8000) == 1);
    /* the window expires: the stuck bit cannot hold the block forever */
    CHECK(penstate_update(&s, 9001, HOVER_IDLE_TOOL_MS, 8000) == 0);
    CHECK(strstr(s.reason, "stale") != NULL);

    /* a real event brings the block straight back even while the bit is set */
    s.last_event = 10000;
    CHECK(penstate_update(&s, 10000, HOVER_IDLE_TOOL_MS, 8000) == 1);

    /* pen touching the glass must never be dropped by the stale guard */
    e = ev_key(BTN_TOUCH, 1);
    penstate_feed(&s, &e, 10000);
    CHECK(penstate_update(&s, 60000, HOVER_IDLE_TOOL_MS, 8000) == 1);

    /* and the moment the bit clears the block goes at once */
    s.touching = 0;
    s.tool_pen = 0;
    CHECK(penstate_update(&s, 60100, HOVER_IDLE_TOOL_MS, 8000) == 0);
}

/* helper: build a batch of events */
static int mk(struct pevent *evs, int n, uint16_t type, uint16_t code, int32_t value)
{
    evs[n].type = type;
    evs[n].code = code;
    evs[n].value = value;
    return n + 1;
}

/*
 * Combined nodes: the filter has to (a) stop finger contacts from reaching
 * Android, (b) leave the pen completely intact, and (c) cancel a finger contact
 * that was already down when the pen arrived, or a key would stay "pressed" for
 * the whole hover.
 */
static void test_filter_plan(void)
{
    struct filterdev f;
    struct pevent in[16];
    struct pevent out[64];
    int n;
    int i;
    int saw_slot = 0;
    int saw_cancel = 0;
    int saw_syn = 0;
    int saw_btn_touch_up = 0;

    /* --- nothing suppressed: a finger goes straight through --- */
    memset(&f, 0, sizeof f);
    n = 0;
    n = mk(in, n, EV_ABS, ABS_MT_SLOT, 0);
    n = mk(in, n, EV_ABS, ABS_MT_TRACKING_ID, 7);
    n = mk(in, n, EV_KEY, BTN_TOUCH, 1);
    n = mk(in, n, EV_SYN, SYN_REPORT, 0);
    CHECK(filter_plan(&f, in, n, 0, 0, out, (int)ARRAY_LEN(out)) == n);
    CHECK(f.suppressing == 0);
    CHECK(f.active[0] == 1);

    /* --- pen arrives: that contact must be cancelled, then dropped --- */
    n = 0;
    n = mk(in, n, EV_ABS, ABS_MT_POSITION_X, 100);
    n = mk(in, n, EV_KEY, BTN_TOUCH, 1);
    n = mk(in, n, EV_SYN, SYN_REPORT, 0);
    {
        int m = filter_plan(&f, in, n, 1, 1, out, (int)ARRAY_LEN(out));

        for (i = 0; i < m; i++) {
            if (out[i].type == EV_ABS && out[i].code == ABS_MT_SLOT)
                saw_slot = 1;
            if (out[i].type == EV_ABS && out[i].code == ABS_MT_TRACKING_ID && out[i].value == -1)
                saw_cancel = 1;
            if (out[i].type == EV_SYN)
                saw_syn = 1;
            if (out[i].type == EV_KEY && out[i].code == BTN_TOUCH && out[i].value == 0)
                saw_btn_touch_up = 1;
        }
        CHECK(saw_slot == 1);   /* the slot that was down is named ... */
        CHECK(saw_cancel == 1); /* ... and released */
        CHECK(saw_syn == 1);
        CHECK(saw_btn_touch_up == 1); /* Android is told the finger came up */
        CHECK(f.active[0] == 0);
        CHECK(f.suppressing == 1);
    }

    /* --- while suppressed with the tool bit set, the pen goes through --- */
    n = 0;
    n = mk(in, n, EV_KEY, BTN_TOOL_PEN, 1);
    n = mk(in, n, EV_ABS, ABS_X, 500);
    n = mk(in, n, EV_ABS, ABS_PRESSURE, 900);
    n = mk(in, n, EV_KEY, BTN_TOUCH, 1); /* the pen tip, not a finger */
    n = mk(in, n, EV_SYN, SYN_REPORT, 0);
    {
        int m = filter_plan(&f, in, n, 1, 1, out, (int)ARRAY_LEN(out));

        CHECK(m == n); /* everything survives */
        for (i = 0; i < m; i++)
            CHECK(!(out[i].type == EV_KEY && out[i].code == BTN_TOUCH && out[i].value == 0));
    }

    /* --- while suppressed without the tool bit, fingers are dropped --- */
    n = 0;
    n = mk(in, n, EV_ABS, ABS_MT_SLOT, 1);
    n = mk(in, n, EV_ABS, ABS_MT_TRACKING_ID, 3);
    n = mk(in, n, EV_ABS, ABS_X, 700);
    n = mk(in, n, EV_KEY, BTN_TOUCH, 1);
    n = mk(in, n, EV_KEY, BTN_TOOL_FINGER, 1);
    n = mk(in, n, EV_SYN, SYN_REPORT, 0);
    {
        int m = filter_plan(&f, in, n, 1, 0, out, (int)ARRAY_LEN(out));

        CHECK(m == 1); /* only the SYN gets through */
        CHECK(out[0].type == EV_SYN);
        CHECK(f.dropped > 0);
        /* the slot was never allowed to become active */
        CHECK(f.active[1] == 0);
    }

    /* --- pen leaves: fingers work again --- */
    n = 0;
    n = mk(in, n, EV_ABS, ABS_MT_SLOT, 0);
    n = mk(in, n, EV_ABS, ABS_MT_TRACKING_ID, 9);
    n = mk(in, n, EV_KEY, BTN_TOUCH, 1);
    n = mk(in, n, EV_SYN, SYN_REPORT, 0);
    {
        int m = filter_plan(&f, in, n, 0, 0, out, (int)ARRAY_LEN(out));

        CHECK(m == n);
        CHECK(f.suppressing == 0);
        CHECK(f.active[0] == 1);
    }

    /* --- never write past the caller's buffer --- */
    {
        struct pevent many[FILTER_PLAN_MAX + 40];

        memset(&f, 0, sizeof f);
        for (i = 0; i < (int)ARRAY_LEN(many); i++) {
            many[i].type = EV_SYN;
            many[i].code = SYN_REPORT;
            many[i].value = 0;
        }
        CHECK(filter_plan(&f, many, (int)ARRAY_LEN(many), 0, 0, out, (int)ARRAY_LEN(out)) <=
              (int)ARRAY_LEN(out));
    }
}

/*
 * Two pen nodes (digitiser + a Bluetooth pen, or a ROM that splits the pen
 * across two devices): the block has to engage while *either* of them reports
 * the pen, and the log has to say which one it was.
 */
static void test_multipen(void)
{
    char dir[] = "/tmp/palmguard_multipen_XXXXXX";

    if (!mkdtemp(dir)) {
        printf("mkdtemp failed\n");
        exit(2);
    }
    memset(&g, 0, sizeof g);
    cfg_defaults(&g.cfg);
    g.dry_run = 1;
    snprintf(g.state_dir, sizeof g.state_dir, "%s", dir);
    g.root = "";
    g.started = now_ms() - 1000;

    snprintf(g.pens[0].name, sizeof g.pens[0].name, "sec_e-pen");
    g.pens[0].fd = -1;
    snprintf(g.pens[1].name, sizeof g.pens[1].name, "sec_bt_pen");
    g.pens[1].fd = -1;
    g.npens = 2;
    snprintf(g.touch[0].name, sizeof g.touch[0].name, "fts_ts");
    g.touch[0].fd = -1;
    g.ntouch = 1;
    penstate_init(&g.ps[0], now_ms());
    penstate_init(&g.ps[1], now_ms());
    g.pen_ready = 1;

    update_state();
    CHECK(g.near_state == 0);
    CHECK(g.bs.blocked == 0);

    /* only the second pen reports anything */
    {
        struct pevent e = ev_key(BTN_TOOL_PEN, 1);

        penstate_feed(&g.ps[1], &e, now_ms());
    }
    update_state();
    CHECK(g.near_state == 1);
    CHECK(strstr(g.near_reason, "sec_bt_pen") != NULL); /* the log says which pen */
    CHECK(g.bs.blocked == 1);

    /* the first pen leaves again: the second one keeps the block up */
    {
        struct pevent e = ev_key(BTN_TOOL_PEN, 0);

        penstate_feed(&g.ps[1], &e, now_ms());
        penstate_feed(&g.ps[0], &e, now_ms());
    }
    g.near_transition = now_ms();
    update_state();
    CHECK(g.bs.blocked == 1); /* hysteresis still holding */
}

/*
 * The companion app is driven by these two decisions: when to say something, and
 * what it means when the daemon goes quiet.
 */
static void test_app_ping(void)
{
    struct config c;

    cfg_defaults(&c);
    CHECK(c.app_package[0] != '\0');   /* app integration is on by default */
    CHECK(c.app_heartbeat_ms > 0);

    /* a transition is always sent */
    CHECK(app_ping_due(1, 0, 1000, 1000, 2500) == 1);
    CHECK(app_ping_due(0, 1, 1000, 1000, 2500) == 1);
    /* nothing to say while idle, however long it has been */
    CHECK(app_ping_due(0, 0, 0, 999999, 2500) == 0);
    /* while hovering: heartbeat keeps the icon alive ... */
    CHECK(app_ping_due(1, 1, 1000, 3499, 2500) == 0);
    CHECK(app_ping_due(1, 1, 1000, 3500, 2500) == 1);
    /* ... unless heartbeats are switched off */
    CHECK(app_ping_due(1, 1, 1000, 999999, 0) == 0);

    /* a finger contact is reported once per gesture, not once per event */
    CHECK(finger_ping_due(0, 100000, 250) == 1);
    CHECK(finger_ping_due(100000, 100100, 250) == 0);
    CHECK(finger_ping_due(100000, 100250, 250) == 1);
    /* a zero gap means "every contact", which is what trace testing wants */
    CHECK(finger_ping_due(100000, 100001, 0) == 1);

    /* app_package = off disables the whole channel */
    CHECK(cfg_apply(&c, "app_package", "off") == 0);
    CHECK(c.app_package[0] == '\0');
    CHECK(cfg_apply(&c, "app_package", "com.smileyface.opensung") == 0);
    CHECK(strcmp(c.app_package, "com.smileyface.opensung") == 0);
}

static void test_reasons(void)
{
    struct config c;
    struct devcaps pen, keys;
    char why[96];
    enum devclass cls;

    cfg_defaults(&c);
    memset(&pen, 0, sizeof pen);
    pen.tool_key = 1;
    pen.tilt = 1;
    cls = classify_dev_ex(&c, "/dev/input/event4", "sec_e-pen", &pen, why, sizeof why);
    CHECK(cls == DEV_PEN);
    CHECK(why[0] != '\0'); /* every decision carries a reason for the log */

    memset(&keys, 0, sizeof keys);
    cls = classify_dev_ex(&c, "/dev/input/event0", "gpio-keys", &keys, why, sizeof why);
    CHECK(cls == DEV_OTHER);
    CHECK(why[0] != '\0');

    /* log_level = trace is accepted and means "log every event" */
    CHECK(cfg_apply(&c, "log_level", "trace") == 0);
    CHECK(c.log_level == LOG_TRACE);
    CHECK(cfg_apply(&c, "log_level", "debug") == 0);
    CHECK(c.log_level == LOG_DEBUG);
    CHECK(cfg_apply(&c, "log_level", "nonsense") == 0);
    CHECK(c.log_level == LOG_INFO); /* unknown values fall back, never go silent */
}

static void test_penstate_stale(void)
{
    struct penstate s;
    struct pevent e;

    penstate_init(&s, 1000);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 1000, 400, 8000) == 1);
    /* driver lost the "pen left" report: the safety timeout releases it */
    CHECK(penstate_update(&s, 9001, 400, 8000) == 0);

    /* but never while the tip is down */
    penstate_init(&s, 1000);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1000);
    e = ev_key(BTN_TOUCH, 1);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 9001, 400, 8000) == 1);

    /* stale_release_ms = 0 disables the timeout */
    penstate_init(&s, 1000);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 60000, 400, 0) == 1);
}

static void test_block_step(void)
{
    struct blockstate bs = { 0, 0 };

    CHECK(block_step(&bs, 1, 1000, 1000, 120) == BLOCK_GRAB);
    CHECK(bs.blocked == 1);
    CHECK(block_step(&bs, 1, 1000, 1100, 120) == BLOCK_NONE);

    /* released release_ms after the pen left, never before */
    CHECK(block_step(&bs, 0, 2000, 2119, 120) == BLOCK_NONE);
    CHECK(bs.blocked == 1);
    CHECK(block_step(&bs, 0, 2000, 2120, 120) == BLOCK_RELEASE);
    CHECK(bs.blocked == 0);
    CHECK(block_step(&bs, 0, 2000, 3000, 120) == BLOCK_NONE);

    /* a pen that comes back inside the window keeps the block engaged */
    CHECK(block_step(&bs, 1, 4000, 4000, 120) == BLOCK_GRAB);
    CHECK(block_step(&bs, 0, 4000, 4050, 120) == BLOCK_NONE); /* hover flicker */
    CHECK(block_step(&bs, 1, 4100, 4100, 120) == BLOCK_NONE);
    CHECK(bs.blocked == 1);
    CHECK(bs.due == 0);
}

/* ---------------------------------------------------------------- */

static void write_file(const char *path, const char *text)
{
    FILE *fp = fopen(path, "w");

    if (!fp) {
        printf("cannot create %s\n", path);
        exit(2);
    }
    fputs(text, fp);
    fclose(fp);
}

static void make_dir(const char *path)
{
    char tmp[512];

    snprintf(tmp, sizeof tmp, "%s", path);
    for (char *p = tmp + 1; *p; p++) {
        if (*p == '/') {
            *p = '\0';
            mkdir(tmp, 0777);
            *p = '/';
        }
    }
    mkdir(tmp, 0777);
}

static void test_screen_state(void)
{
    char root[] = "/tmp/palmguard_test_XXXXXX";
    char path[512];

    if (!mkdtemp(root)) {
        printf("mkdtemp failed\n");
        exit(2);
    }

    CHECK(screen_is_off(root) == -1); /* nothing to read */

    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight", root);
    make_dir(path);
    /* brightness alone is the user setting: 0 means "screen on, minimum", so it
       must never be taken for "screen off" - that silently disabled the module */
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight/brightness", root);
    write_file(path, "0\n");
    CHECK(screen_is_off(root) == -1);
    write_file(path, "255\n");
    CHECK(screen_is_off(root) == -1);

    /* actual_brightness is what the panel is really showing */
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight/actual_brightness", root);
    write_file(path, "64\n");
    CHECK(screen_is_off(root) == 0);
    write_file(path, "0\n");
    CHECK(screen_is_off(root) == 1);

    /* no backlight class at all: unknown, which means "do not skip blocking" */
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight/actual_brightness", root);
    unlink(path);
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight/brightness", root);
    unlink(path);
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight", root);
    rmdir(path);
    snprintf(path, sizeof path, "%s/sys/class/backlight", root);
    rmdir(path);
    snprintf(path, sizeof path, "%s/sys/class/graphics/fb0", root);
    make_dir(path);
    snprintf(path, sizeof path, "%s/sys/class/graphics/fb0/blank", root);
    write_file(path, "1\n");
    CHECK(screen_is_off(root) == -1); /* framebuffer blank is a guess, ignore it */

    /* DRM dpms is the authoritative answer and wins over everything else */
    snprintf(path, sizeof path, "%s/sys/class/drm/card0-DSI-1", root);
    make_dir(path);
    snprintf(path, sizeof path, "%s/sys/class/drm/card0-DSI-1/dpms", root);
    write_file(path, "On\n");
    CHECK(screen_is_off(root) == 0);
    write_file(path, "Off\n");
    CHECK(screen_is_off(root) == 1);
    write_file(path, "standby\n");
    CHECK(screen_is_off(root) == 1);
    write_file(path, "garbage\n");
    CHECK(screen_is_off(root) == -1);
}

static void test_pen_class(void)
{
    char root[] = "/tmp/palmguard_test_XXXXXX";
    char why[192];
    char dock[192];
    char path[512];
    struct config cfg;
    struct idev pens[1];

    if (!mkdtemp(root)) {
        printf("mkdtemp failed\n");
        exit(2);
    }
    cfg_defaults(&cfg);
    memset(pens, 0, sizeof pens);

    /* nothing found -> passive EMR pen */
    CHECK(detect_pen_class(root, &cfg, pens, 0, why, sizeof why, dock, sizeof dock) == PENCLASS_EMR);

    /* a paired "S Pen" in the Bluetooth bond database -> battery pen */
    snprintf(path, sizeof path, "%s/data/misc/bluedroid", root);
    make_dir(path);
    snprintf(path, sizeof path, "%s/data/misc/bluedroid/bt_config.conf", root);
    write_file(path,
               "[00:11:22:33:44:55]\n"
               "Name = S Pen\n"
               "DevType = 0x00000500\n");
    CHECK(detect_pen_class(root, &cfg, pens, 0, why, sizeof why, dock, sizeof dock) == PENCLASS_BT);
    CHECK(str_has_ci(why, "bonded"));

    /* config override beats detection */
    snprintf(cfg.pen_type, sizeof cfg.pen_type, "emr");
    CHECK(detect_pen_class(root, &cfg, pens, 0, why, sizeof why, dock, sizeof dock) == PENCLASS_EMR);
    snprintf(cfg.pen_type, sizeof cfg.pen_type, "auto");

    /* a Bluetooth HID stylus input device is enough on its own */
    pens[0].caps.bluetooth = 1;
    snprintf(pens[0].name, sizeof pens[0].name, "S Pen");
    CHECK(detect_pen_class("/nonexistent", &cfg, pens, 1, why, sizeof why, dock, sizeof dock) ==
          PENCLASS_BT);
    pens[0].caps.bluetooth = 0;

    /* pen charger nodes give us both the class and the docked check */
    {
        char root2[] = "/tmp/palmguard_test_XXXXXX";
        char dock2[192];
        char status[512];

        if (!mkdtemp(root2)) {
            printf("mkdtemp failed\n");
            exit(2);
        }
        snprintf(path, sizeof path, "%s/sys/class/power_supply/max77865-pen", root2);
        make_dir(path);
        snprintf(path, sizeof path, "%s/sys/class/power_supply/max77865-pen/name", root2);
        write_file(path, "pen\n");
        snprintf(status, sizeof status, "%s/sys/class/power_supply/max77865-pen/status", root2);
        write_file(status, "Charging\n");

        /* the sysfs root prefix really is honoured */
        CHECK(detect_pen_class("/nonexistent", &cfg, NULL, 0, why, sizeof why, dock2, sizeof dock2) ==
              PENCLASS_EMR);
        CHECK(detect_pen_class(root2, &cfg, NULL, 0, why, sizeof why, dock2, sizeof dock2) ==
              PENCLASS_BT);
        CHECK(dock2[0] != '\0');
        CHECK(pen_docked(dock2) == 1);
        write_file(status, "Discharging\n");
        CHECK(pen_docked(dock2) == 0);
    }
}


/*
 * Pen button gestures and per-app exceptions.
 *
 * Both are timing/parsing logic that cannot be exercised on a device without a
 * pen in hand, and both decide whether something happens at all - so they are
 * pinned down here.
 */
static void test_btn_gestures(void)
{
    struct config c;
    struct btnstate b;

    cfg_defaults(&c);
    /* the button is detected, not configured: -1 means auto */
    CHECK(c.pen_button_code == -1);
    CHECK(c.tap_ms == 250);
    CHECK(c.multi_gap_ms == 350);
    CHECK(c.hold_ms == 600);

    /* a single tap is only known once the double-tap window has passed */
    btn_init(&b);
    CHECK(btn_step(&b, 1, 1000, &c) == BTN_GESTURE_NONE);
    CHECK(btn_step(&b, 0, 1100, &c) == BTN_GESTURE_NONE);
    CHECK(btn_step(&b, -1, 1200, &c) == BTN_GESTURE_NONE); /* still inside the gap */
    CHECK(btn_step(&b, -1, 1500, &c) == BTN_GESTURE_TAP);
    CHECK(btn_step(&b, -1, 1600, &c) == BTN_GESTURE_NONE); /* fires once */

    /* two taps inside the gap */
    btn_init(&b);
    btn_step(&b, 1, 2000, &c);
    CHECK(btn_step(&b, 0, 2080, &c) == BTN_GESTURE_NONE);
    btn_step(&b, 1, 2200, &c);
    CHECK(btn_step(&b, 0, 2260, &c) == BTN_GESTURE_NONE);
    CHECK(btn_step(&b, -1, 2700, &c) == BTN_GESTURE_DOUBLE);

    /* three taps resolve on the third release, without waiting */
    btn_init(&b);
    btn_step(&b, 1, 3000, &c);
    btn_step(&b, 0, 3050, &c);
    btn_step(&b, 1, 3150, &c);
    btn_step(&b, 0, 3200, &c);
    btn_step(&b, 1, 3300, &c);
    CHECK(btn_step(&b, 0, 3350, &c) == BTN_GESTURE_TRIPLE);
    CHECK(btn_step(&b, -1, 3900, &c) == BTN_GESTURE_NONE);

    /* holding fires on the tick, not on the release */
    btn_init(&b);
    btn_step(&b, 1, 4000, &c);
    CHECK(btn_step(&b, -1, 4300, &c) == BTN_GESTURE_NONE);
    CHECK(btn_step(&b, -1, 4650, &c) == BTN_GESTURE_HOLD);
    CHECK(btn_step(&b, 0, 4700, &c) == BTN_GESTURE_NONE); /* release after hold */
    CHECK(btn_step(&b, -1, 5200, &c) == BTN_GESTURE_NONE); /* and no tap follows */

    /* a press released later than hold_ms is a hold, never a tap */
    btn_init(&b);
    btn_step(&b, 1, 6000, &c);
    CHECK(btn_step(&b, 0, 6700, &c) == BTN_GESTURE_HOLD);

    /* a release without a press does nothing (stale key state after a grab) */
    btn_init(&b);
    CHECK(btn_step(&b, 0, 7000, &c) == BTN_GESTURE_NONE);

    /* two taps too far apart are two separate taps */
    btn_init(&b);
    btn_step(&b, 1, 8000, &c);
    btn_step(&b, 0, 8050, &c);
    CHECK(btn_step(&b, -1, 8500, &c) == BTN_GESTURE_TAP);
    btn_step(&b, 1, 8600, &c);
    btn_step(&b, 0, 8650, &c);
    CHECK(btn_step(&b, -1, 9100, &c) == BTN_GESTURE_TAP);

    /* the gesture names are what the broadcast carries */
    CHECK(!strcmp(btn_gesture_name(BTN_GESTURE_TAP), "tap"));
    CHECK(!strcmp(btn_gesture_name(BTN_GESTURE_DOUBLE), "double"));
    CHECK(!strcmp(btn_gesture_name(BTN_GESTURE_TRIPLE), "triple"));
    CHECK(!strcmp(btn_gesture_name(BTN_GESTURE_HOLD), "hold"));
    CHECK(!strcmp(btn_gesture_name(BTN_GESTURE_NONE), "none"));
}

static void test_btn_config(void)
{
    struct config c;

    cfg_defaults(&c);
    CHECK(cfg_apply(&c, "pen_button_code", "auto") == 0);
    CHECK(c.pen_button_code == -1);
    CHECK(cfg_apply(&c, "pen_button_code", "0x14b") == 0);
    CHECK(c.pen_button_code == 0x14b);
    CHECK(cfg_apply(&c, "pen_button_code", "331") == 0);
    CHECK(c.pen_button_code == 331);
    CHECK(cfg_apply(&c, "pen_button_code", "off") == 0);
    CHECK(c.pen_button_code == 0);
    CHECK(cfg_apply(&c, "pen_button_code", "0") == 0);
    CHECK(c.pen_button_code == 0);
    CHECK(cfg_apply(&c, "pen_button_code", "999999") == 0); /* out of range */
    CHECK(c.pen_button_code == 0);

    CHECK(cfg_apply(&c, "tap_ms", "300") == 0);
    CHECK(c.tap_ms == 300);
    CHECK(cfg_apply(&c, "tap_ms", "1") == 0); /* nonsense falls back */
    CHECK(c.tap_ms == 250);
    CHECK(cfg_apply(&c, "multi_gap_ms", "400") == 0);
    CHECK(c.multi_gap_ms == 400);
    CHECK(cfg_apply(&c, "multi_gap_ms", "99999") == 0);
    CHECK(c.multi_gap_ms == 350);
    CHECK(cfg_apply(&c, "hold_ms", "800") == 0);
    CHECK(c.hold_ms == 800);
    CHECK(cfg_apply(&c, "hold_ms", "10") == 0);
    CHECK(c.hold_ms == 600);
}

/*
 * The pen button is worked out from what the pen sends, so these rules decide
 * whether the pen button works at all on a pen the module has never seen. A tool
 * key (tip down, eraser, in range) must never be mistaken for a press, or every
 * stroke would fire an action.
 */
static void test_pen_swipes(void)
{
    struct swipe_state s;
    struct config c;
    struct btnstate b;

    swipe_reset(&s);
    swipe_button(&s, 1, 1);
    CHECK(s.active);
    CHECK(swipe_feed(&s, ABS_X, 500, 70, 70) == SWIPE_NONE); /* one axis only */
    CHECK(swipe_feed(&s, ABS_Y, 500, 70, 70) == SWIPE_NONE); /* just arrived */
    CHECK(swipe_feed(&s, ABS_X, 400, 70, 70) == SWIPE_LEFT);
    s.moved = 1;
    CHECK(swipe_name(SWIPE_LEFT) != NULL);
    CHECK(swipe_feed(&s, ABS_X, 700, 70, 70) == SWIPE_NONE); /* one per press */
    swipe_button(&s, 0, 1);
    CHECK(!s.active);

    swipe_button(&s, 1, 1);
    CHECK(swipe_feed(&s, ABS_X, 500, 70, 70) == SWIPE_NONE);
    CHECK(swipe_feed(&s, ABS_Y, 500, 70, 70) == SWIPE_NONE);
    CHECK(swipe_feed(&s, ABS_Y, 650, 70, 70) == SWIPE_DOWN);
    swipe_button(&s, 0, 1);

    swipe_button(&s, 1, 1);
    CHECK(swipe_feed(&s, ABS_Y, 500, 70, 70) == SWIPE_NONE);
    CHECK(swipe_feed(&s, ABS_X, 500, 70, 70) == SWIPE_NONE);
    CHECK(swipe_feed(&s, ABS_Y, 350, 70, 70) == SWIPE_UP);
    swipe_button(&s, 0, 1);

    swipe_button(&s, 1, 1);
    CHECK(swipe_feed(&s, ABS_X, 500, 70, 70) == SWIPE_NONE);
    CHECK(swipe_feed(&s, ABS_Y, 500, 70, 70) == SWIPE_NONE);
    CHECK(swipe_feed(&s, ABS_X, 700, 70, 70) == SWIPE_RIGHT);
    swipe_button(&s, 0, 1);

    /* half-distance movement prevents a long press from also firing */
    cfg_defaults(&c);
    btn_init(&b);
    CHECK(btn_step(&b, 1, 1000, &c) == BTN_GESTURE_NONE);
    b.suppress = 1;
    CHECK(btn_step(&b, -1, 2000, &c) == BTN_GESTURE_NONE);
    CHECK(btn_step(&b, 0, 2100, &c) == BTN_GESTURE_NONE);
    CHECK(!b.suppress);

    swipe_button(&s, 1, 0);
    CHECK(!s.active);
    cfg_defaults(&c);
    CHECK(c.pen_swipes == 1);
    CHECK(c.swipe_distance_pct == 7);
    CHECK(cfg_apply(&c, "pen_swipes", "0") == 0);
    CHECK(!c.pen_swipes);
    CHECK(cfg_apply(&c, "swipe_distance_pct", "1000") == 0);
    CHECK(c.swipe_distance_pct == 7);
    CHECK(cfg_apply(&c, "swipe_distance_pct", "12") == 0);
    CHECK(c.swipe_distance_pct == 12);
}

static void test_btn_discovery(void)
{
    struct config c;

    cfg_defaults(&c);
    g.cfg = c;
    g_button_code = 0;

    /* tool keys are state, not a button */
    CHECK(is_tool_key(BTN_TOOL_PEN));
    CHECK(is_tool_key(BTN_TOOL_RUBBER));
    CHECK(is_tool_key(BTN_TOUCH));
    CHECK(!is_tool_key(BTN_STYLUS));
    CHECK(!is_tool_key(BTN_STYLUS2));

    /* auto mode accepts the known stylus buttons even before anything is learnt */
    CHECK(pen_button_wanted(BTN_STYLUS));
    CHECK(pen_button_wanted(BTN_STYLUS2));

    /* a pen whose button is neither would otherwise need calibration: the first
     * non-tool key it sends is adopted */
    g_button_code = 0;
    note_pen_key(BTN_TOOL_PEN);
    CHECK(g_button_code == 0); /* still nothing */
    note_pen_key(0x2f0); /* a vendor button code */
    CHECK(g_button_code == 0x2f0);
    CHECK(pen_button_wanted(0x2f0));

    /* and a second code does not replace the first */
    note_pen_key(0x2f1);
    CHECK(g_button_code == 0x2f0);

    /* an explicit code in config.conf means exactly that code, nothing else */
    cfg_defaults(&c);
    cfg_apply(&c, "pen_button_code", "0x14c");
    g.cfg = c;
    CHECK(pen_button_wanted(BTN_STYLUS2));
    CHECK(!pen_button_wanted(BTN_STYLUS));

    /* off means the button does nothing at all */
    cfg_defaults(&c);
    cfg_apply(&c, "pen_button_code", "off");
    g.cfg = c;
    CHECK(!pen_button_wanted(BTN_STYLUS));
    CHECK(!pen_button_wanted(BTN_STYLUS2));
    CHECK(!pen_button_wanted(0x2f0));

    cfg_defaults(&c);
    g.cfg = c;
    g_button_code = 0;
}

static void test_exclude_matches(void)
{
    CHECK(exclude_matches("com.android.chrome", "com.android.chrome") == 1);
    CHECK(exclude_matches("com.android.chrome", "com.android.chromex") == 0);
    CHECK(exclude_matches("com.android.chromex", "com.android.chrome") == 0);
    CHECK(exclude_matches("org.one\ncom.two", "com.two") == 1);
    CHECK(exclude_matches("org.one, com.two", "com.two") == 1);
    CHECK(exclude_matches("org.one;com.two", "org.one") == 1);
    CHECK(exclude_matches("", "com.two") == 0);
    CHECK(exclude_matches("org.one", "") == 0);
    CHECK(exclude_matches("  \n  \t org.one \n ", "org.one") == 1);
    CHECK(exclude_matches("com.a,com.ab", "com.ab") == 1);
}

static void write_test_file(const char *dir, const char *name, const char *text)
{
    char path[320];
    FILE *fp;

    snprintf(path, sizeof path, "%s/%s", dir, name);
    fp = fopen(path, "w");
    CHECK(fp != NULL);
    if (fp) {
        fputs(text, fp);
        fclose(fp);
    }
}

static void test_pen_power(void)
{
    char dir[] = "/tmp/opensung-power-XXXXXX";
    char path[320];
    struct pen_power pp;

    CHECK(mkdtemp(dir) != NULL);
    pen_power_read(dir, &pp);
    CHECK(pp.battery == -1);
    CHECK(pp.charging == 0);
    CHECK(pp.docked == 0);
    CHECK(pp.name[0] != '\0');

    write_test_file(dir, "capacity", "62\n");
    write_test_file(dir, "status", "Charging\n");
    pen_power_read(dir, &pp);
    CHECK(pp.battery == 62);
    CHECK(pp.charging == 1);
    CHECK(pp.docked == 1);

    write_test_file(dir, "capacity", "10\n");
    write_test_file(dir, "status", "Discharging\n");
    pen_power_read(dir, &pp);
    CHECK(pp.battery == 10);
    CHECK(pp.charging == 0);
    CHECK(pp.docked == 0);

    snprintf(path, sizeof path, "%s/capacity", dir);
    unlink(path);
    write_test_file(dir, "charge_now", "1500\n");
    write_test_file(dir, "charge_full", "4000\n");
    write_test_file(dir, "status", "Full\n");
    pen_power_read(dir, &pp);
    CHECK(pp.battery == 37);
    CHECK(pp.charging == 0);
    CHECK(pp.docked == 1);

    write_test_file(dir, "capacity", "101\n");
    snprintf(path, sizeof path, "%s/status", dir);
    unlink(path);
    pen_power_read(dir, &pp);
    CHECK(pp.battery == 37);
    CHECK(pp.docked == 0);

    snprintf(path, sizeof path, "%s/charge_now", dir);
    unlink(path);
    snprintf(path, sizeof path, "%s/charge_full", dir);
    unlink(path);
    rmdir(dir);
}

int main(void)
{
    test_decode();
    test_config();
    test_classify();
    test_classify_wide();
    test_penstate_tool_keys();
    test_penstate_activity_fallback();
    test_penstate_stale();
    test_filter_plan();
    test_multipen();
    test_app_ping();
    test_reasons();
    test_tool_from_keybits();
    test_stale_tool_release();
    test_hover_idle_window();
    test_hover_idle_config();
    test_status_file();
    test_swallow_counter();
    test_update_state_flow();
    test_block_step();
    test_screen_state();
    test_pen_class();
    test_btn_gestures();
    test_btn_config();
    test_pen_swipes();
    test_btn_discovery();
    test_exclude_matches();
    test_pen_power();

    printf("%d checks, %d failures\n", g_checks, g_failures);
    return g_failures ? 1 : 0;
}
