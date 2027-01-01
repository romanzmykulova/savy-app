"""An Android emulator used as a person uses a phone: what is on the screen, a tap, typing, a picture. Steps: steps.py."""
import os, re, struct, subprocess, time, urllib.request
import xml.etree.ElementTree as ET

from other import HOST, LINK, SITE, clean

OUT = os.environ.get("OUT", "/tmp/said/android")
APP = "im.savy.app"
os.makedirs(OUT, exist_ok=True)
results = []


def adb(*args, binary=False):
    r = subprocess.run(["adb", *args], capture_output=True, timeout=120)
    return r.stdout if binary else (r.stdout + r.stderr).decode(errors="replace")


def shell(cmd): return adb("shell", cmd)


def picture(name):
    with open(f"{OUT}/{name}.png", "wb") as f: f.write(adb("exec-out", "screencap", "-p", binary=True))


def red_button():
    """The middle of the widest red row of the screen, for a shade whose running clock lets nobody read it; None = no red button there."""
    raw = adb("exec-out", "screencap", binary=True); w, h = struct.unpack("<2I", raw[:8]); px = raw[len(raw) - w * h * 4:]; rows = []
    for y in range(0, h, 4):
        line = px[y * w * 4:(y + 1) * w * 4]; xs = [x for x in range(0, w, 4) if line[x * 4] > 190 and line[x * 4 + 1] < 80 and line[x * 4 + 2] < 80]
        if len(xs) > 30: rows.append((y, (xs[0] + xs[-1]) // 2))
    return (rows[len(rows) // 2][1], rows[len(rows) // 2][0]) if len(rows) > 5 else None


def nodes():
    for _ in range(10):
        # A screen that never rests cannot be read: then there is no file, never the one of the screen before.
        shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml", binary=True).decode(errors="replace")
        if "<hierarchy" in xml:
            found = list(ET.fromstring(xml[xml.index("<?xml"):]).iter("node"))
            stuck = next((n for n in found if "isn't responding" in n.get("text", "")), None)
            # The browser's offer to translate covers the page from whoever reads the screen.
            offer = [n for n in found if n.get("package") == "com.android.chrome"]
            if any(n.get("text") == "Czech" for n in offer) and any(n.get("text") == "English" for n in offer):
                shut = next((n for n in offer if n.get("content-desc") == "Close"), None)
                if shut is not None: shell("input tap %d %d" % middle(shut)); time.sleep(1); continue
            if stuck is None: return found
            assert not stuck.get("text").startswith("Savy"), stuck.get("text")
            wait = next((n for n in found if n.get("text") == "Wait"), None)
            if wait is not None: shell("input tap %d %d" % middle(wait))
        time.sleep(0.5)
    return []


def middle(n):
    a, b, c, d = map(int, re.findall(r"-?\d+", n.get("bounds")))
    return (a + c) // 2, (b + d) // 2


def find(tag=None, contains=None, seconds=20):
    end = time.time() + seconds
    while True:
        for n in nodes():
            if tag is not None and n.get("resource-id") != tag: continue
            if contains is not None and contains not in n.get("text", "") and contains not in n.get("content-desc", ""): continue
            return n
        if time.time() > end: raise AssertionError(f"not on the screen: {tag or contains}")
        time.sleep(0.3)


def tap(**how):
    shell("input tap %d %d" % middle(find(**how))); time.sleep(0.5)


def write(tag, text):
    """Into an empty or a full field: what stood there goes."""
    tap(tag=tag); time.sleep(0.5); shell("input keycombination 113 29"); shell("input keyevent KEYCODE_DEL"); shell("input keyevent KEYCODE_MOVE_END"); shell("input keyevent " + "KEYCODE_DEL " * 60); time.sleep(0.5)
    shell("input text '" + text.replace(" ", "%s") + "'"); time.sleep(0.5)


def launch(): print(shell(f"am start -W -n {APP}/.MainActivity")); time.sleep(1)


def step(name):
    def run(f):
        began = time.time()
        try: said = f() or ""; results.append(f"PASS {name} {said}")
        except Exception as e:
            picture(f"FAILED-{len(results):02d}")
            seen = [t for n in nodes() for t in (n.get("text"), n.get("content-desc")) if t]
            results.append(f"FAIL {name}: {type(e).__name__} {e} | on the screen: {seen[:20]}")
        print(clean(results[-1]), f"({time.time() - began:.0f} s)", flush=True)
        with open(f"{OUT}/result.txt", "w") as out: out.write(clean("\n".join(results) + "\n"))
    return run


def texts(found=None): return [t for n in (nodes() if found is None else found) for t in (n.get("text"), n.get("content-desc")) if t]


def bounds(n): return tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))


unnamed, small, audited = {}, {}, []


def audit(screen):
    """What a screen reader would find: every control has words of its own or of its parts. Fingers want 48 dp."""
    found = [n for n in nodes() if n.get("package") == APP]; audited.append(screen)
    with open(f"{OUT}/talkback.txt", "a") as out: out.write(f"== {screen}: {texts(found)}\n")
    edge = next((bounds(n)[1] for n in found if n.get("resource-id") in ("messages", "rooms")), 0)
    for n in found:
        if n.get("clickable") != "true" and n.get("checkable") != "true": continue
        said = [t for m in n.iter("node") for t in (m.get("text"), m.get("content-desc")) if t]
        a, b, c, d = bounds(n)
        # A row cut off by the edge shows nothing yet.
        if not said and (d - b <= 24 or edge and b < edge < d): continue
        if not said: unnamed.setdefault(screen, []).append(n.get("bounds"))
        elif min(c - a, d - b) < 126 and "scroll" not in n.get("class", "").lower(): small[said[0][:30]] = f"{round((c - a) / 2.625)}x{round((d - b) / 2.625)} dp"


def hide_keyboard():
    if "mInputShown=true" in shell("dumpsys input_method"): shell("input keyevent KEYCODE_BACK"); time.sleep(1)


def gone(tag=None, contains=None, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        if not any((tag is not None and n.get("resource-id") == tag) or (contains is not None and contains in n.get("text", "")) for n in nodes()): return
        time.sleep(0.5)
    raise AssertionError(f"still on the screen: {tag or contains}")


def count(text): return sum(n.get("text") == text for n in nodes())
def say(text): tap(tag="write"); shell("input text '" + text.replace(" ", "%s") + "'"); time.sleep(0.5); tap(tag="send")


def back(): shell("input keyevent KEYCODE_BACK"); time.sleep(1)
def home(): shell("input keyevent KEYCODE_HOME"); time.sleep(1.5)
def let_go():
    """Ends the app's process as the phone does when it needs room. It lets go of an app only some time after it left the screen."""
    was = shell(f"pidof {APP}").strip(); home(); there = was
    for _ in range(20):
        shell(f"am kill {APP}"); time.sleep(2); there = shell(f"pidof {APP}").strip()
        if there != was or not was: return
    raise AssertionError(f"the process lives on: {was}")
def front(): home(); launch(); time.sleep(2)
def has(tag): return any(n.get("resource-id") == tag for n in nodes())
def seen_on(contains): return any(contains in t for t in texts())
def focused(): return next((l.strip() for l in shell("dumpsys window").splitlines() if "mCurrentFocus" in l), "")


def to_list():
    for _ in range(7):
        if APP not in focused(): launch()
        if has("rooms"): return
        back()
    raise AssertionError("no way back to the rooms")


def swipe(a, b, c, d, ms=600): shell(f"input swipe {a} {b} {c} {d} {ms}"); time.sleep(0.8)


def size():
    w, h = map(int, re.findall(r"(\d+)x(\d+)", shell("wm size"))[-1])
    return (h, w) if shell("settings get system user_rotation").strip() in ("1", "3") else (w, h)


def older(): w, h = size(); swipe(w // 2, int(h * 0.35), w // 2, int(h * 0.68), 900)


def open_room(name):
    to_list()
    # To the top, however far down the list stands: it keeps its place.
    w, h = size(); was = None
    for _ in range(15):
        now = [n.get("text") for n in nodes() if n.get("text")]
        if now == was: break
        was = now; swipe(w // 2, int(h * 0.4), w // 2, int(h * 0.85), 150)
    for _ in range(12):
        # A row half under the bar still tells of its name up there: what is pressed there is the bar.
        found = nodes(); top = next((bounds(n)[1] for n in found if n.get("resource-id") == "rooms"), 0)
        n = next((n for n in found if n.get("text") == name and middle(n)[1] > top + 10), None)
        if n is not None: shell("input tap %d %d" % middle(n)); time.sleep(1.5); return
        swipe(w // 2, int(h * 0.75), w // 2, int(h * 0.4))
    raise AssertionError(f"no room in the list: {name}")


def field(): return find(tag="write")
def typed():
    n = field(); return " ".join(t for m in n.iter("node") for t in [m.get("text")] if t)
def type_in(text): tap(tag="write"); shell("input text '" + text.replace(" ", "%s") + "'"); time.sleep(0.8)
def clear_field(): tap(tag="write"); shell("input keyevent KEYCODE_MOVE_END"); shell("input keyevent " + "KEYCODE_DEL " * 80); time.sleep(0.5); hide_keyboard()
def turn(to): shell("settings put system accelerometer_rotation 0"); shell(f"wm user-rotation lock {to}"); shell(f"settings put system user_rotation {to}"); time.sleep(3)
def upright():
    """The phone held upright, and seen to be: a picture is taller than wide."""
    turn(0)
    for again in range(40):
        if again % 10 == 9: turn(0)
        png = adb("exec-out", "screencap", "-p", binary=True); w, h = int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")
        if h > w: return
        time.sleep(1)
    raise AssertionError(f"still sideways: {w}x{h}")
def to_end():
    if seen_on("To the newest message"): tap(contains="To the newest message")


def who_asks():
    """This machine's public address and the time: with them the demo's server can say whether it was turned away. GitHub's, for one round; not a secret."""
    try: ip = re.search(r"^ip=(\S+)", urllib.request.urlopen("https://www.cloudflare.com/cdn-cgi/trace", timeout=10).read().decode(), re.M).group(1)
    except Exception as e: ip = f"unknown ({e})"
    return f"asked from {ip} until {time.strftime('%Y-%m-%d %H:%M:%S', time.gmtime())} UTC"


def reachable(minutes=6):
    """Without the demo nothing here says anything about the app."""
    if not LINK.startswith(SITE + "/"):
        with open(f"{OUT}/result.txt", "w") as out: out.write("FAIL the secret CRM_DEMO_LINK is not there or leads elsewhere, nothing was tried\n")
        raise SystemExit(1)
    end = time.time() + minutes * 60
    while True:
        try: urllib.request.urlopen(f"{SITE}/wp-json/crm/v1/app/hello", timeout=20).read(); return
        except Exception as e:
            print("the demo does not answer this machine:", e, flush=True)
            if time.time() > end:
                with open(f"{OUT}/result.txt", "w") as out: out.write(f"FAIL the demo does not answer this machine, nothing was tried: {e}; {who_asks()}\n")
                raise SystemExit(1)
            time.sleep(15)


def install(apk):
    said = adb("install", "-r", apk); assert "Success" in said, said
    # The browser's own welcome pages are not ours to try.
    print(adb("root")); time.sleep(3); adb("wait-for-device")
    shell("echo 'chrome --disable-fre --no-default-browser-check --no-first-run --disable-features=Translate' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome; pm grant com.android.chrome android.permission.POST_NOTIFICATIONS")


def let_in():
    """The phone's browser gets the demo's link once. No picture is taken before its address left the bar."""
    assert LINK.startswith(SITE + "/"), "CRM_DEMO_LINK is not there"
    subprocess.run(["adb", "shell", f"am start -W -a android.intent.action.VIEW -d '{LINK}' com.android.chrome"], capture_output=True, timeout=60)
    try: find(contains="Marcus Vega", seconds=150)
    # A picture of a red step would show the bar.
    except Exception: shell("am force-stop com.android.chrome"); home(); raise AssertionError("the demo's link did not lead in") from None
    subprocess.run(["adb", "shell", f"am start -W -a android.intent.action.VIEW -d {SITE}/sign-in/ com.android.chrome"], capture_output=True, timeout=60); time.sleep(4); home()


def connect(seconds=30):
    """The button of the CRM's page, not the page, whose title begins with the same word."""
    end = time.time() + seconds
    while time.time() < end:
        n = next((n for n in nodes() if n.get("text") in ("Připojit", "Connect") and "Button" in n.get("class", "")), None)
        if n is not None: shell("input tap %d %d" % middle(n)); time.sleep(0.5); return
        # The browser tells a screen reader of its buttons late now and then: a key wakes it.
        shell("input keyevent KEYCODE_TAB"); time.sleep(1.5)
    # In sight, but never told of: it stands in the upper third between these two lines.
    above = next((bounds(n) for n in nodes() if (n.get("text") or "").startswith(("Nezačali jste", "Did you not"))), None); below = next((bounds(n) for n in nodes() if (n.get("text") or "").startswith(("Telefon kdykoli", "Sign the phone out"))), None)
    if above and below:
        shell("input tap %d %d" % ((above[0] + above[2]) // 2, above[3] + (below[1] - above[3]) * 32 // 100)); time.sleep(3)
        if not any((n.get("text") or "").startswith(("Telefon kdykoli", "Sign the phone out")) for n in nodes()): print("connect: pressed by its place"); return
    raise AssertionError("no button to connect")


def signs_in():
    """The demo's Marcus, through the browser."""
    write("address", HOST); shell("input keyevent KEYCODE_ENTER"); find(contains="Marcus Vega", seconds=150); hide_keyboard()
    tap(contains="Marcus Vega"); find(contains="Savy", seconds=40); time.sleep(4)
    connect(); find(tag="rooms", seconds=40)


def done(): raise SystemExit(any(r.startswith("FAIL") for r in results))
