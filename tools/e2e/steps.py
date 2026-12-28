#!/usr/bin/env python3
"""What the phone does in this round; whoever tests writes it anew. usage: steps.py <apk>"""
import json, os, re, statistics, subprocess, sys, time, urllib.parse
import xml.etree.ElementTree as ET
from phone import *

SITE = "https://naukazku.cz"
here = os.path.dirname(os.path.abspath(__file__))
plan = json.load(open(f"{here}/push.json"))


@step("installs and opens")
def _():
    said = adb("install", "-r", sys.argv[1]); assert "Success" in said, said
    launch(); find(tag="address"); picture("01-first")
    times = []
    for _ in range(5):
        shell(f"am force-stop {APP}"); time.sleep(1)
        times.append(int(re.search(r"TotalTime: (\d+)", shell(f"am start -W -n {APP}/.MainActivity")).group(1)))
    return f"cold start {statistics.median(times)} ms (median of {times})"


@step("what is no address is said so")
def _():
    write("address", "nonsense"); tap(tag="continue"); find(tag="said", contains="not an address"); picture("02-no-address")


@step("a site that does not know the app")
def _():
    write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="No CRM that knows this app"); picture("03-not-for-app")


@step("a site without a CRM")
def _():
    write("address", "https://example.com/some/page"); tap(tag="continue"); find(tag="said", contains="There is no CRM at example.com"); picture("04-no-crm")


@step("without a network")
def _():
    shell("svc wifi disable; svc data disable"); time.sleep(4)
    try: write("address", "naukazku.cz"); tap(tag="continue"); find(tag="said", contains="does not answer", seconds=40); picture("05-offline")
    finally: shell("svc wifi enable; svc data enable"); time.sleep(8)


@step("Czech, dark, large letters, on its side")
def _():
    shell(f"cmd locale set-app-locales {APP} --locales cs-CZ"); shell("cmd uimode night yes"); shell("settings put system font_scale 1.5")
    launch(); find(contains="Přidejte svou firmu"); write("address", "naukazku.cz"); tap(tag="continue"); find(tag="said", contains="neodpovídá žádné CRM"); picture("06-czech-dark-large")
    shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3)
    assert "orientation=1" in shell("dumpsys input | grep -m1 -i orientation=1").lower(), "the phone did not turn"
    find(tag="said", contains="neodpovídá žádné CRM"); write("address", "nonsense"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="Tohle není adresa"); picture("07-on-its-side")
    shell("settings put system user_rotation 0; settings put system font_scale 1.0; cmd uimode night no"); shell(f"cmd locale set-app-locales {APP} --locales en-US")


# --- a person who does not do what is expected --------------------------------------------------------------------

def fresh(font="1.0", night="no", locale="en-US", side=0):
    shell(f"am force-stop {APP}")
    shell(f"settings put system font_scale {font}; cmd uimode night {night}; cmd locale set-app-locales {APP} --locales {locale}")
    shell("settings put secure show_ime_with_hard_keyboard 1; settings put system accelerometer_rotation 0; settings put system user_rotation %d" % side)
    time.sleep(1.5); launch(); find(tag="address")


def turn(side): shell(f"settings put system user_rotation {side}"); time.sleep(3)


def box(n): return tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))


def wide():
    a, b, c, d = box(nodes()[0]); return c - a > d - b


def clear(length=80):
    tap(tag="address"); shell("input keyevent KEYCODE_MOVE_END"); shell("input keyevent " + "KEYCODE_DEL " * length); time.sleep(0.5)


def put(text): shell("input text '" + text.replace(" ", "%s") + "'"); time.sleep(0.8)


def by_tag(tag): return next((n for n in nodes() if n.get("resource-id") == tag), None)


def text_of(tag):
    n = by_tag(tag); return None if n is None else n.get("text", "")


def keyboard():
    """The top of the keyboard in pixels; None = no keyboard is up."""
    tops = [int(m.group(1)) for m in re.finditer(r"InsetsSource[^\n]*?(?:type=ime|ITYPE_IME)[^\n]*?frame=\[\d+,(\d+)\]\[[1-9]\d*,\d+\][^\n]*?visible=true", shell("dumpsys window"))]
    return max(tops) if tops and "mInputShown=true" in shell("dumpsys input_method") else None


def shown(): return "mInputShown=true" in shell("dumpsys input_method")


def turned_to(side, name):
    """Turns, tells what a person sees at once, then puts the keyboard away: (answer in sight, keyboard up, answer behind it)."""
    turn(side); seen, up = text_of("said"), shown(); picture(name); hide_keyboard()
    return seen, up, text_of("said")


def hide_keyboard():
    if "mInputShown=true" in shell("dumpsys input_method"): shell("input keyevent KEYCODE_BACK"); time.sleep(1)


def ours_in_front():
    return any(APP in l for l in shell("dumpsys activity activities").splitlines() if "topResumedActivity" in l or "mResumedActivity" in l)


def crashes(): return [l for l in adb("logcat", "-d", "-b", "crash").splitlines() if APP in l]


def slow(on):
    """No answer comes to the phone's knock: the look takes until the app gives up (10 s an address of the site)."""
    for tool in ("iptables", "ip6tables"): shell(f"{tool} {'-I' if on else '-D'} OUTPUT -p tcp --dport 443 -j DROP")


def look_slowly(address="naukazku.cz"):
    clear(); put(address); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="Looking for the CRM", seconds=8)


def answered(contains, seconds=90):
    began = time.time(); n = find(tag="said", contains=contains, seconds=seconds); return n.get("text"), time.time() - began


@step("turned while it looks")
def _():
    print(adb("root")); time.sleep(3); adb("wait-for-device"); fresh(); seen = []
    slow(True)
    try:
        assert "DROP" in shell("iptables -S OUTPUT"), "the look was not made slow"
        look_slowly(); hide_keyboard(); picture("10-looking")
        def read_after(side):
            turn(side); hide_keyboard(); return text_of("said")
        seen = [read_after(1)]; picture("11-looking-sideways"); assert wide(), "did not turn"
        seen.append(read_after(0)); seen.append(read_after(3)); seen.append(read_after(0))
        said, after = answered("does not answer"); picture("12-after-turns")
        look_slowly(); shell("cmd uimode night yes"); time.sleep(2); picture("13-looking-dark")
        shell(f"cmd locale set-app-locales {APP} --locales cs-CZ"); find(tag="said", contains="Hledám CRM", seconds=8); picture("14-looking-czech")
        said2, after2 = answered("neodpovídá"); 
        # A turn every few seconds: does the look ever finish, or is it begun anew each time?
        fresh(); look_slowly(); hide_keyboard(); began = time.time(); side = 0
        now = "Looking"
        while time.time() < began + 45 and "Looking" in (now or ""): side = 1 - side; turn(side); hide_keyboard(); now = text_of("said")
        turned = f"turning every ~6 s: after {time.time() - began:.0f} s the screen said {now!r}"
    finally:
        slow(False); turn(0)
    assert all("Looking" in (t or "") for t in seen), f"not looking any more at a turn, so the turn proves nothing: {seen}"
    return f"still looking after each of {len(seen)} turns; then {said!r} after {after:.0f} s; dark and Czech while looking, then an answer after {after2:.0f} s; {turned}"


@step("the field is changed while it looks")
def _():
    fresh(); slow(True)
    try:
        look_slowly(); clear(); put("example.com"); b = by_tag("continue"); picture("15-changed-while-looking")
        said, _t = answered("does not answer"); picture("16-changed-answer")
    finally: slow(False)
    return f"field {text_of('address')!r}, Continue while looking enabled={b.get('enabled')}, answer {said!r}"


@step("dark and language switched while an answer stands")
def _():
    fresh(); write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="No CRM that knows"); hide_keyboard()
    picture("20-answer-light"); shell("cmd uimode night yes"); time.sleep(2); find(tag="said", contains="No CRM that knows"); picture("21-answer-dark")
    shell(f"cmd locale set-app-locales {APP} --locales cs-CZ"); time.sleep(2); find(tag="said", contains="neodpovídá žádné CRM"); assert text_of("address") == "naukazku.cz", text_of("address"); picture("22-answer-czech-dark")
    shell(f"cmd locale set-app-locales {APP} --locales sk-SK"); time.sleep(2); find(tag="said", contains="neodpovídá žádné CRM")
    shell(f"cmd locale set-app-locales {APP} --locales de-DE"); time.sleep(2); find(tag="said", contains="No CRM that knows")
    shell("cmd uimode night no"); shell(f"cmd locale set-app-locales {APP} --locales cs-CZ"); time.sleep(2); find(tag="said", contains="neodpovídá žádné CRM"); picture("23-answer-czech-light")
    # The red of a mistake, in both.
    write("address", "nonsense"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="Tohle není adresa"); hide_keyboard(); shell("cmd uimode night yes"); time.sleep(2); find(tag="said", contains="Tohle není adresa"); picture("24-mistake-dark")
    return "the answer stayed and was said anew in cs, sk (Czech), de (English)"


@step("an answer stands, the phone is turned")
def _():
    out = []
    for closed, name in ((False, "kbd-open"), (True, "kbd-closed")):
        fresh(); clear(); put("naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="No CRM that knows")
        if closed: hide_keyboard()
        before = shown(); turn(1); assert wide(), "did not turn"
        out.append(f"keyboard up before {before}: sideways keyboard up {shown()}, answer in sight {bool(text_of('said'))}"); picture(f"24b-turned-{name}")
        turn(0); out.append(f"upright again keyboard up {shown()}, answer in sight {bool(text_of('said'))}"); picture(f"24c-back-{name}")
    return "; ".join(out)


@step("very long addresses")
def _():
    fresh(); long = ".".join(["a" * 60] * 3) + ".example.com"
    clear(); put(long); picture("25-long-typed"); shell("input keyevent KEYCODE_ENTER"); said, _t = answered("does not answer", 40); hide_keyboard(); picture("26-long-answer")
    turned_to(1, "27-long-sideways"); find(tag="said", contains="does not answer"); picture("27b-long-sideways-scrolled"); turn(0); hide_keyboard()
    longer = "https://naukazku.cz/" + "very-long-page-name-" * 14 + "?q=" + "x" * 80
    clear(len(long) + 10); put(longer); shell("input keyevent KEYCODE_ENTER"); said2, _t = answered("No CRM that knows", 40); hide_keyboard(); picture("28-long-path")
    clear(len(longer) + 10); put("b" * 70 + ".example.com"); shell("input keyevent KEYCODE_ENTER"); said3, _t = answered("not an address")
    return f"host of {len(long)} letters: {said[-60:]!r}; link of {len(longer)} letters: {said2[:70]!r}; a part of 70 letters: {said3!r}"


@step("a pasted link of a page")
def _():
    fresh(); link = "  https://NaukaZKu.cz/my-tasks/?task=12&view=board#note  "
    clear(); put(link); shell("input keycombination 113 29"); shell("input keycombination 113 52"); time.sleep(0.5)
    assert "my-tasks" not in (text_of("address") or ""), "the cut did not work"
    shell("input keyevent KEYCODE_PASTE"); time.sleep(0.8); stands = text_of("address"); assert "my-tasks" in stands, f"nothing pasted: {stands!r}"; picture("29-pasted")
    tap(tag="continue"); said, _t = answered("No CRM that knows", 40); assert " at naukazku.cz." in said, said; picture("30-pasted-answer")
    seen = {}
    for typed in ("naukazku.cz.", "http://naukazku.cz", "info@naukazku.cz", "naukazku.cz:99999", "naukazku .cz", "localhost"):
        clear(); put(typed); shell("input keyevent KEYCODE_ENTER"); time.sleep(5); seen[typed] = (text_of("said") or "")[:45]
    return f"field {stands!r} -> naukazku.cz; also {seen}"


@step("a double tap on Continue")
def _():
    fresh(); clear(); put("naukazku.cz"); x, y = middle(find(tag="continue"))
    shell("logcat -c -b crash"); shell(f"input tap {x} {y}; input tap {x} {y}"); said, _t = answered("No CRM that knows", 40); picture("31-double-tap")
    shell("logcat -c"); slow(True)
    try:
        fresh(); clear(); put("naukazku.cz"); hide_keyboard(); x, y = middle(find(tag="continue")); shell(f"input tap {x} {y}; input tap {x} {y}; input tap {x} {y}")
        find(tag="said", contains="Looking", seconds=8); off = by_tag("continue").get("enabled"); answered("does not answer")
    finally: slow(False)
    assert not crashes(), crashes()[:5]
    return f"one answer, no crash; Continue while looking enabled={off}"


@step("an empty field")
def _():
    fresh(); b = find(tag="continue"); assert b.get("enabled") == "false", "Continue is on at an empty field"; picture("32-empty")
    tap(tag="continue"); assert not text_of("said"), text_of("said")
    clear(); put("   "); assert find(tag="continue").get("enabled") == "false", "Continue is on at spaces"
    clear(); put("n"); assert find(tag="continue").get("enabled") == "true"; clear(); assert find(tag="continue").get("enabled") == "false"
    shell("input keyevent KEYCODE_ENTER"); time.sleep(1.5); picture("33-empty-go")
    return f"off at nothing and at spaces; the keyboard's Go on the empty field said {text_of('said')!r}"


@step("the keyboard covers neither the field nor the button")
def _():
    out = []; bad = []
    for name, font, locale, side in (("upright", "1.0", "en-US", 0), ("sideways", "1.0", "en-US", 1), ("big-upright", "2.0", "cs-CZ", 0), ("big-sideways", "2.0", "cs-CZ", 1)):
        fresh(font=font, locale=locale)
        if side: turn(side); assert wide(), f"{name}: did not turn"
        tap(tag="address"); time.sleep(2)
        def look(when):
            top = keyboard(); picture(f"4-kbd-{name}-{when}")
            if top is None: (out if when == "answer" else bad).append(f"{name} {when}: no keyboard seen"); return
            for tag in ("address", "continue", "said"):
                n = by_tag(tag)
                if tag == "said" and when != "answer": continue
                # Sideways the keyboard leaves room for the field alone, and has a Go of its own; an answer must be in sight.
                if (tag == "continue" and (side or when == "answer")) or (tag == "address" and when == "answer"): continue
                if n is None: bad.append(f"{name} {when}: {tag} not in sight"); continue
                a, b, c, d = box(n); out.append(f"{name} {when} {tag} {b}-{d} kbd {top}")
                if d > top or d - b < 40: bad.append(f"{name} {when}: {tag} {b}-{d}, keyboard from {top}")
        look("focus"); put("nonsense"); look("typed"); shell("input keyevent KEYCODE_ENTER"); time.sleep(2); look("answer")
    print("\n".join(out))
    with open(f"{OUT}/keyboard.txt", "w") as f: f.write("\n".join(out + bad) + "\n")
    assert not bad, "; ".join(bad)
    return "in all four"


@step("back, home, and opening again")
def _():
    def now(): return f"field {text_of('address')!r}, said {(text_of('said') or '')[:30]!r}"
    def answer_up():
        fresh(); write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="No CRM that knows"); hide_keyboard()
    answer_up(); shell("input keyevent KEYCODE_HOME"); time.sleep(2); launch(); find(tag="address"); home = now(); assert "No CRM" in (text_of("said") or ""), f"home lost the answer: {home}"
    shell("input keyevent KEYCODE_HOME"); time.sleep(2); shell(f"am kill {APP}"); time.sleep(2); gone = not shell(f"pidof {APP}").strip(); launch(); find(tag="address"); revived = now()
    answer_up(); shell("input keyevent KEYCODE_BACK"); time.sleep(2); left = not ours_in_front(); picture("50-after-back"); launch(); find(tag="address"); back = now(); picture("51-again")
    slow(True)
    try:
        fresh(); look_slowly(); hide_keyboard(); shell("input keyevent KEYCODE_BACK"); time.sleep(2); left2 = not ours_in_front(); launch(); find(tag="address"); back2 = now()
        if "Looking" in back2: answered("does not answer")
        fresh(); look_slowly(); shell("input keyevent KEYCODE_HOME"); time.sleep(2); shell(f"am kill {APP}"); time.sleep(2); gone2 = not shell(f"pidof {APP}").strip(); launch(); find(tag="address"); at_return = now()
        answered("does not answer"); picture("52-killed-while-looking")
    finally: slow(False)
    assert left and left2, "back did not leave the app"
    return f"home: {home}; process ended ({gone}): {revived}; back: {back}; back while looking: {back2}; ended while looking ({gone2}): {at_return}, then an answer"


@step("the largest letters, upright and sideways")
def _():
    said = []
    for locale, word, bad in (("en-US", "No CRM that knows", "not an address"), ("cs-CZ", "neodpovídá žádné CRM", "Tohle není adresa")):
        lang = locale[:2]; fresh(font="2.0", locale=locale); picture(f"60-big-{lang}-empty")
        write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains=word, seconds=40); hide_keyboard(); picture(f"61-big-{lang}-answer")
        for side, name in ((0, "upright"), (1, "sideways")):
            turn(side); find(tag="said", contains=word); picture(f"62-big-{lang}-{name}-as-is")
            for i in range(3): shell("input swipe 500 300 500 2000 200" if not wide() else "input swipe 1200 200 1200 1000 200")
            time.sleep(1); picture(f"63-big-{lang}-{name}-top")
            for i in range(3): shell("input swipe 500 1900 500 400 200" if not wide() else "input swipe 1200 900 1200 150 200")
            time.sleep(1); picture(f"64-big-{lang}-{name}-bottom")
            said.append(f"{lang} {name}: at the bottom in sight {[n.get('resource-id') for n in nodes() if n.get('resource-id') in ('address', 'continue', 'said')]}")
    turn(0); return "; ".join(said)


def tree(title):
    shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1"); xml = adb("exec-out", "cat", "/sdcard/ui.xml", binary=True).decode(errors="replace")
    lines = [f"--- {title}"]
    def walk(n, depth):
        keys = ("resource-id", "text", "content-desc", "hint", "class", "clickable", "focusable", "enabled", "focused", "bounds")
        if n.tag == "node" and n.get("package") == APP: lines.append("  " * depth + " ".join(f"{k}={n.get(k)!r}" for k in keys if n.get(k) not in (None, "", "false")))
        for c in n: walk(c, depth + 1)
    walk(ET.fromstring(xml[xml.index("<?xml"):]), 0)
    with open(f"{OUT}/a11y.txt", "a") as f: f.write("\n".join(lines) + "\n")
    return lines


@step("what TalkBack would read")
def _():
    fresh(); tree("first screen")
    clear(); put("naukazku.cz"); hide_keyboard(); x, y = middle(find(tag="continue"))
    heard = subprocess.Popen(["adb", "shell", "timeout 12 uiautomator events"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    time.sleep(3); shell(f"input tap {x} {y}"); events = heard.communicate(timeout=40)[0].decode(errors="replace")
    with open(f"{OUT}/a11y-events.txt", "w") as f: f.write(events)
    find(tag="said", contains="No CRM that knows"); tree("an answer stands")
    write("address", "nonsense"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="not an address"); hide_keyboard(); tree("a mistake")
    mute = [n.get("bounds") for n in nodes() if n.get("package") == APP and (n.get("clickable") == "true" or n.get("focusable") == "true") and not any(m.get("text") or m.get("content-desc") or m.get("hint") for m in n.iter("node"))]
    assert not mute, f"controls without words at {mute}"
    return f"every control has words; {events.count('TYPE_WINDOW_CONTENT_CHANGED')} content events around the answer"


address = {}


# `count` 0 in push.json: a round without notices, for nobody stands ready to send them.
if not plan["count"]: done()

@step("Google gives a push address")
def _():
    print(adb("root")); time.sleep(3); adb("wait-for-device"); fresh()
    shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")
    path = f"/data/data/{APP}/files/push/{urllib.parse.quote(SITE, safe='')}.json"
    for tries in range(1, 6):
        shell(f"am start -n {APP}/.PushTrialActivity --es company {SITE} --es key {plan['key']}")
        for _ in range(20):
            said = shell(f"cat {path}")
            if said.strip().startswith("{"): address.update(json.loads(said)); break
            time.sleep(1)
        if address: break
    assert address, "none after five tries"
    subprocess.run([f"{here}/say.sh", "ci-push", "address.json"], input=json.dumps(address | {"run": os.environ.get("GITHUB_RUN_ID", "")}).encode(), check=True)
    return f"at try {tries}, host {urllib.parse.urlparse(address['endpoint']).hostname}"


def arrived():
    """Every notice of ours as (epoch, tag), from the system's own diary: when Android took it to show it."""
    lines = adb("logcat", "-d", "-b", "events", "-v", "epoch", "-s", "notification_enqueue").splitlines()
    got = {}
    for line in lines:
        m = re.match(r"\s*(\d+\.\d+).*\[.*?" + re.escape(APP) + r",\d+,([^,]*),", line)
        # Android files a heading of its own beside ours (`ranker_group`): that is no notice.
        if m and m.group(2).startswith(SITE): got.setdefault(m.group(2), float(m.group(1)))
    return sorted((t, tag) for tag, t in got.items())


@step("notices arrive with the app closed")
def _():
    assert address, "no push address"
    shell("logcat -G 8M"); shell("input keyevent KEYCODE_HOME"); shell(f"am kill {APP}")
    began = time.time(); killed = 0; dead = []; want = plan["count"]
    while time.time() < began + plan["wait"]:
        got = arrived()
        if len(got) == 1 and not os.path.exists(f"{OUT}/08-notice.png"): shell("cmd statusbar expand-notifications"); time.sleep(1); picture("08-notice"); shell("cmd statusbar collapse")
        # From the middle on the app's process is ended after each: Android has to start it for the next one.
        if len(got) > killed and len(got) >= want // 2: time.sleep(3); shell(f"am kill {APP}"); killed = len(got); time.sleep(1); dead.append(not shell(f"pidof {APP}").strip() and len(arrived()) == killed)
        if len(got) >= want: break
        time.sleep(1)
    here_now = time.time(); there = float(shell("date +%s.%N").strip()); offset = there - (here_now + time.time()) / 2
    json.dump({"arrived": arrived(), "clock_ahead": offset, "cold_from": want // 2 + 1}, open(f"{OUT}/arrived.json", "w"))
    shell("cmd statusbar expand-notifications"); time.sleep(1); picture("09-notices")
    assert len(arrived()) >= want, f"{len(arrived())} of {want}"
    # The last one has no notice after it. True = the process was seen gone and the next notice had not come yet.
    cold = sum(dead[:-1]); assert cold >= want // 2 - 2, f"only {cold} came to an app whose process was seen gone: {dead}"
    return f"{len(arrived())} of {want}, {cold} of them to an app whose process was seen gone"


def standing():
    """The notices of ours that stand now."""
    return [p for p in shell("dumpsys notification --noredact").split("NotificationRecord(")[1:] if f"pkg={APP}" in p.split("\n")[0]]


@step("a tap on a notice opens the app")
def _():
    out = []
    def ours(): return [p for p in standing() if SITE in p.split("\n")[0]]
    def shade(name):
        shell("cmd statusbar expand-notifications"); time.sleep(2); picture(name)
    for n, (how, expand) in enumerate((("one notice out of the opened group, app alive with an answer", True), ("a line of the closed group, process ended", False))):
        shell("cmd statusbar collapse"); time.sleep(1)
        # No force-stop here: it takes the notices with it.
        launch(); write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(tag="said", contains="No CRM that knows"); hide_keyboard()
        shell("input keyevent KEYCODE_HOME"); time.sleep(2)
        if not expand: shell(f"am kill {APP}"); time.sleep(2)
        dead = not shell(f"pidof {APP}").strip(); before = len(ours())
        if not before: out.append(f"{how}: no notice of ours stands any more"); continue
        shade(f"70-shade-{n}")
        if expand:
            count = next((x for x in nodes() if x.get("text") == str(before)), None)
            if count is not None: shell("input tap %d %d" % middle(count)); time.sleep(2); picture(f"71-shade-{n}-opened")
        for i in range(3):
            tap(contains="Takhle bude zvonit"); time.sleep(3)
            if ours_in_front(): break
            picture(f"71-shade-{n}-after-tap-{i}")
        front = ours_in_front(); after = len(ours())
        picture(f"72-from-notice-{n}")
        assert front, f"{how}: a tap did not bring the app"
        out.append(f"{how} (no process before: {dead}): app in front at tap {i + 1}, field {text_of('address')!r}, said {(text_of('said') or '')[:30]!r}, notices {before} -> {after}")
        shade(f"73-shade-{n}-afterwards"); shell("cmd statusbar collapse")
    return "; ".join(out)


with open(f"{OUT}/app.log", "w") as f: f.write("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search(r"SavyPush|AndroidRuntime|UnifiedPush|Embedded|im\.savy", l))[-40000:].replace(address.get("endpoint", "\0"), "<address>"))
done()
