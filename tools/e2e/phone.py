"""An Android emulator used as a person uses a phone: what is on the screen, a tap, typing, a picture. Steps: steps.py."""
import os, re, subprocess, time
import xml.etree.ElementTree as ET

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


def nodes():
    for _ in range(10):
        shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml", binary=True).decode(errors="replace")
        if "<hierarchy" in xml:
            found = list(ET.fromstring(xml[xml.index("<?xml"):]).iter("node"))
            stuck = next((n for n in found if "isn't responding" in n.get("text", "")), None)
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
    tap(tag=tag); shell("input keyevent KEYCODE_MOVE_END"); shell("input keyevent " + "KEYCODE_DEL " * 60)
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
        print(results[-1], f"({time.time() - began:.0f} s)", flush=True)
        with open(f"{OUT}/result.txt", "w") as out: out.write("\n".join(results) + "\n")
    return run


def done(): raise SystemExit(any(r.startswith("FAIL") for r in results))
