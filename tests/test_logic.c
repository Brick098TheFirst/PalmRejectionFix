/*
 * Host-side tests for palmguard's decision logic.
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
#include "../src/palmguard.c"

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
    CHECK(cfg_apply(&c, "pen_node", "/dev/input/event4") == 0);
    CHECK(!strcmp(c.pen_node, "/dev/input/event4"));
    CHECK(cfg_apply(&c, "pen_node", "auto") == 0);
    CHECK(c.pen_node[0] == '\0');
    CHECK(cfg_apply(&c, "bogus_key", "1") == -1);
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

static void test_penstate_tool_keys(void)
{
    struct penstate s;
    struct pevent e;

    penstate_init(&s, 1000, 400);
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
    penstate_init(&s, 1000, 400);
    CHECK(penstate_update(&s, 1000, 400, 8000) == 0);

    e = ev_abs(ABS_X, 900);
    penstate_feed(&s, &e, 2000);
    CHECK(penstate_update(&s, 2050, 400, 8000) == 1);
    CHECK(penstate_update(&s, 2399, 400, 8000) == 1);
    CHECK(penstate_update(&s, 2401, 400, 8000) == 0);
}

static void test_penstate_stale(void)
{
    struct penstate s;
    struct pevent e;

    penstate_init(&s, 1000, 400);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 1000, 400, 8000) == 1);
    /* driver lost the "pen left" report: the safety timeout releases it */
    CHECK(penstate_update(&s, 9001, 400, 8000) == 0);

    /* but never while the tip is down */
    penstate_init(&s, 1000, 400);
    e = ev_key(BTN_TOOL_PEN, 1);
    penstate_feed(&s, &e, 1000);
    e = ev_key(BTN_TOUCH, 1);
    penstate_feed(&s, &e, 1000);
    CHECK(penstate_update(&s, 9001, 400, 8000) == 1);

    /* stale_release_ms = 0 disables the timeout */
    penstate_init(&s, 1000, 400);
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
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight/brightness", root);
    write_file(path, "255\n");
    CHECK(screen_is_off(root) == 0);

    write_file(path, "0\n");
    CHECK(screen_is_off(root) == 1);

    /* actual_brightness wins over brightness when both exist */
    write_file(path, "0\n");
    snprintf(path, sizeof path, "%s/sys/class/backlight/panel0-backlight/actual_brightness", root);
    write_file(path, "64\n");
    CHECK(screen_is_off(root) == 0);

    /* fb0/blank fallback when there is no backlight class */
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
    CHECK(screen_is_off(root) == 1);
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

int main(void)
{
    test_decode();
    test_config();
    test_classify();
    test_penstate_tool_keys();
    test_penstate_activity_fallback();
    test_penstate_stale();
    test_block_step();
    test_screen_state();
    test_pen_class();

    printf("%d checks, %d failures\n", g_checks, g_failures);
    return g_failures ? 1 : 0;
}
