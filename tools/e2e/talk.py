#!/usr/bin/env python3
"""A talk with an AI colleague on a real Android: microphone, speaker, a locked screen, flight mode, a call from outside, the notice. The voice service is
played by between.py on this machine, for the demo has no AI. usage: talk.py <apk>"""
import json, os, re, subprocess, sys, time, urllib.request
from phone import *
from other import HOST, Other, clean

now = f"{int(time.time()) % 100000}"; reachable(); mgr = Other(); ME = mgr.person("Marcus Vega"); NAME = f"Trial talk {now}"


def note(said):
    print("NOTE", clean(said), flush=True)
    with open(f"{OUT}/notes.txt", "a") as out: out.write(clean(said) + "\n")
def led(what, body=None): return json.loads(urllib.request.urlopen(urllib.request.Request(f"http://127.0.0.1:8090/{what}", None if body is None else json.dumps(body).encode()), timeout=10).read())
def run(c): return subprocess.run(c, shell=True, capture_output=True, text=True, timeout=300)
def node(tag): return next((n for n in nodes() if n.get("resource-id") == tag), None)
def says():
    """The words of the call's line, or of the note that stands in its place. The line itself has no id: a screen reader hears it as one sentence."""
    n = node("call")
    if n is None: n = node("call-note")
    return "" if n is None else " ".join(t for m in n.iter("node") for t in (m.get("content-desc"), m.get("text")) if t)
def calm(): shell("cmd connectivity airplane-mode disable"); shell("cmd statusbar collapse"); shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard")
def part(name):
    """A step that leaves nothing of itself to the next one."""
    def run(f):
        def whole():
            calm(); time.sleep(1)
            try: return f()
            finally: calm()
        step(name)(whole)
    return run
def until(what, yes, seconds=20):
    end = time.time() + seconds
    while not yes():
        assert time.time() < end, f"never: {what}; {says()}; {({k: v for k, v in led('state').items() if k in ('began', 'ended', 'frames', 'up', 'lines')})}"
        time.sleep(0.5)
def frames(seconds=4): led("count"); time.sleep(seconds); return led("state")["frames"] / seconds
def heard(): p = led("state")["played"]; return (p[-1][2] if p else 0), len(p)
def held():
    power = shell("dumpsys power").split("Wake Lock Log")[0]; services = shell(f"dumpsys activity services {APP}"); audio = shell("dumpsys audio")
    return {"service": "CallService" in services, "locks": sorted({m for m in re.findall(r"savy:\w+", power)}), "mode": (re.search(r"(?i)actual mode\s*[:=]\s*(\S+)", audio) or ["", "?"])[1],
            "microphone": "running" in shell(f"cmd appops get {APP} RECORD_AUDIO"), "notice": "im.savy.app|7|" in shell("dumpsys notification --noredact")}
def nothing_left(): time.sleep(4); h = held(); assert not h["service"] and not h["locks"] and not h["microphone"] and not h["notice"], h; return h
def allow():
    for t in ("permission_allow_foreground_only_button", "permission_allow_button"):
        n = node("com.android.permissioncontroller:id/" + t)
        if n is not None: shell("input tap %d %d" % middle(n)); time.sleep(2)
def talk():
    """From the room's box to a call that is on."""
    if node("talk-to") is None: launch(); to_list(); open_room(NAME); hide_keyboard()
    led("set", {"ended": "bye", "rows": []}); tap(tag="talk-to"); time.sleep(2.5); n = next((n for n in nodes() if n.get("text") == "Anna"), None); assert n is not None, texts()[:20]
    shell("input tap %d %d" % middle(n)); time.sleep(2.5); allow(); until("the call", lambda: led("state")["up"] and node("call") is not None, 25)
def hangs(): tap(tag="hang"); until("bye", lambda: led("state")["ended"] == "bye", 10)
def speak(seconds, ask=""): led(f"speak?s={seconds}" + (f"&ask={ask}" if ask else ""), {})


@step("00 installs, signs in, the talk's stand-in between")
def _():
    global room; install(sys.argv[1]); room = mgr.room(NAME, [ME]); mgr.say(room, "We plan the garden opening on Friday"); let_in(); launch(); find(tag="address"); signs_in(); time.sleep(4)
    if has("asks"): tap(tag="yes"); time.sleep(2); allow()
    shell(f"am force-stop {APP}")
    r = run("""set -e; cd /tmp; python3 -m venv /tmp/between; /tmp/between/bin/pip install -q aiohttp
      openssl req -x509 -newkey rsa:2048 -nodes -days 5 -subj '/CN=Played CA' -keyout ca.key -out ca.pem -addext basicConstraints=critical,CA:TRUE 2>/dev/null
      openssl req -newkey rsa:2048 -nodes -subj '/CN=%s' -keyout s.key -out s.csr 2>/dev/null; printf 'subjectAltName=DNS:%s\nbasicConstraints=CA:FALSE' > s.ext
      openssl x509 -req -in s.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 5 -extfile s.ext -out s.pem 2>/dev/null; openssl x509 -subject_hash_old -noout -in ca.pem""" % (HOST, HOST))
    assert r.returncode == 0, r.stderr[-600:]; mark = r.stdout.split()[-1]
    subprocess.Popen(["sudo", "/tmp/between/bin/python", os.path.join(os.path.dirname(os.path.abspath(__file__)), "between.py"), "/tmp/s.pem", "/tmp/s.key"], stdout=open("/tmp/between.log", "w"), stderr=subprocess.STDOUT); time.sleep(4)
    assert "up" in open("/tmp/between.log").read(), open("/tmp/between.log").read()[-600:]
    adb("root"); time.sleep(2); adb("wait-for-device"); adb("push", "/tmp/ca.pem", f"/data/local/tmp/{mark}.0")
    open("/tmp/hosts", "w").write(f"127.0.0.1 localhost\n::1 ip6-localhost\n10.0.2.2 {HOST}\n"); adb("push", "/tmp/hosts", "/data/local/tmp/hosts")
    open("/tmp/trust.sh", "w").write(f"""set -e
S=/system/etc/security/cacerts; A=/apex/com.android.conscrypt/cacerts; T=/data/local/tmp/certs; rm -rf $T; mkdir $T; cp $A/* $T/ 2>/dev/null || cp $S/* $T/
mount -t tmpfs tmpfs $S; cp $T/* $S/; cp /data/local/tmp/{mark}.0 $S/; chown root:root $S/*; chmod 644 $S/*; chcon u:object_r:system_file:s0 $S/*
chcon u:object_r:system_file:s0 /data/local/tmp/hosts; chmod 644 /data/local/tmp/hosts; mount -o bind /data/local/tmp/hosts /system/etc/hosts
[ -d $A ] && mount --bind $S $A; for p in $(pidof zygote64) $(pidof zygote); do nsenter --mount=/proc/$p/ns/mnt -- /bin/mount --bind $S $A; done; echo trusted
"""); adb("push", "/tmp/trust.sh", "/data/local/tmp/trust.sh"); said = shell("sh /data/local/tmp/trust.sh 2>&1"); assert "trusted" in said, said[-400:]
    people = mgr.ask("GET", "rooms")["people"].values(); anna = next((p["id"] for p in people if p["name"] == "Anna"), 0); led("set", {"room": room, "agent": anna}); launch(); find(tag="rooms", seconds=40); time.sleep(5); note(f"anna {anna}; {texts()[:12]}")


@part("01 a talk: the microphone's sound goes out, the voice comes out")
def _():
    global rate; open_room(NAME); hide_keyboard(); time.sleep(3); picture("room"); talk(); time.sleep(2); picture("listens"); rate = frames(); note(f"frames a second {rate}; {held()}"); assert 23 <= rate <= 27, rate
    led("count"); began = time.time(); speak(6); until("speaking", lambda: "Speaking" in says(), 8); picture("speaks"); until("all heard", lambda: heard()[0] >= 5900, 15); ms, n = heard(); took = time.time() - began
    note(f"heard {ms} ms of 6000 in {took:.1f} s, told {n} times"); assert 5900 <= ms <= 6100 and took > 5.5, (ms, took)


@part("02 interrupted, muted, the way of the sound, a value")
def _():
    led("count"); speak(10); until("speaking", lambda: "Speaking" in says(), 8); time.sleep(2); tap(tag="interrupt"); until("cut", lambda: any("stop" in str(x[1]) for x in led("state")["said"]), 5); ms, _ = heard(); note(f"cut after {ms} ms"); assert 1000 < ms < 6000, ms; time.sleep(2); picture("cut")
    tap(tag="call-mute"); time.sleep(1); r = frames(); picture("muted"); assert r == 0, r; tap(tag="call-mute"); time.sleep(1); r = frames(); assert r > 20, r
    for _ in range(2):
        if node("sound") is None: note("one way of the sound alone"); break
        tap(tag="sound"); time.sleep(2); note("sound " + str(next((n.get("content-desc") for n in nodes() if n.get("resource-id") == "sound"), "")))
    speak(2, "Kc%2024%20000"); time.sleep(4); picture("value"); tap(tag="yes"); until("yes", lambda: any('"answer"' in str(x[1]) for x in led("state")["said"]), 5)


@part("03 the screen locked for a minute, Home: it goes on")
def _():
    shell("input keyevent KEYCODE_SLEEP"); time.sleep(20); r = frames(); led("count"); speak(4); time.sleep(8); ms, _ = heard(); time.sleep(28); again = frames(); note(f"locked: frames {r} then {again}, heard {ms}; {held()}")
    shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard"); time.sleep(2); picture("unlocked"); assert r > 20 and again > 20 and ms > 3800, (r, again, ms)
    home(); time.sleep(3); r = frames(); shell("cmd statusbar expand-notifications"); time.sleep(2); picture("shade"); shell("cmd statusbar collapse"); assert r > 20, r; launch(); time.sleep(2)


@part("04 ten seconds without a network, then a minute")
def _():
    if node("call") is None: talk()
    lines = led("state")["lines"]; shell("cmd connectivity airplane-mode enable"); until("no connection", lambda: "No connection" in says(), 40); picture("lost"); shell("cmd connectivity airplane-mode disable")
    until("on again", lambda: led("state")["lines"] > lines and led("state")["up"], 40); time.sleep(1); r = frames(); assert r > 20, r; picture("on-again"); back(); time.sleep(1); picture("bar"); tap(tag="call-bar"); time.sleep(1)
    shell("cmd connectivity airplane-mode enable"); until("dropped", lambda: "dropped" in says(), 100); picture("dropped"); note(f"dropped: {held()}"); shell("cmd connectivity airplane-mode disable"); time.sleep(12); tap(tag="call-mend"); until("again", lambda: led("state")["up"], 25); time.sleep(2); picture("again")


@part("05 a call from outside holds it")
def _():
    launch(); time.sleep(2)
    if not led("state")["up"]: talk()
    print(run("adb emu gsm call 5551234").stdout); time.sleep(5); picture("rings"); print(run("adb emu gsm accept 5551234").stdout); shell("input keyevent KEYCODE_CALL"); time.sleep(5); launch(); time.sleep(2); r = frames(3); picture("held"); note(f"held: frames {r}; {says()}")
    print(run("adb emu gsm cancel 5551234").stdout); time.sleep(6); picture("after-it")
    if node("call-mend") is not None: tap(tag="call-mend"); time.sleep(3)
    back_ = frames(); note(f"after it: frames {back_}; {says()}"); assert back_ > 20, back_


@part("06 hung up in the notice: nothing is left")
def _():
    launch(); time.sleep(2)
    if not led("state")["up"]: talk()
    home(); shell("cmd statusbar expand-notifications"); time.sleep(2); n = next((n for n in nodes() if "hang up" in (n.get("text") + n.get("content-desc")).lower()), None); picture("notice"); assert n is not None, texts()[:40]
    shell("input tap %d %d" % middle(n)); until("bye", lambda: led("state")["ended"] == "bye", 10); shell("cmd statusbar collapse"); note(f"after: {nothing_left()}"); launch(); time.sleep(2); picture("ended")


@part("07 hung up at once, Czech, large letters, sideways")
def _():
    launch(); to_list(); open_room(NAME); hide_keyboard(); talk(); hangs(); nothing_left()
    shell("settings put system font_scale 2.0"); shell(f"cmd locale set-app-locales {APP} --locales cs"); time.sleep(3); launch(); time.sleep(2); to_list(); open_room(NAME); hide_keyboard(); talk(); time.sleep(1); picture("cs-listens"); speak(4); time.sleep(2); picture("cs-speaks"); turn(1); time.sleep(3); picture("cs-sideways"); audit("cs sideways"); upright(); hangs()
    shell("settings put system font_scale 1.0"); shell(f"cmd locale set-app-locales {APP} --locales en-US"); nothing_left()


crash = adb("logcat", "-b", "crash", "-d"); note(f"crashes of ours: {crash.count(APP)}"); open(f"{OUT}/crash.txt", "w").write(clean(crash[-12000:])); open(f"{OUT}/app.log", "w").write(clean("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search("SavyVoice|SavyCalls|AndroidRuntime", l))[-12000:])); open(f"{OUT}/between.txt", "w").write(clean(open("/tmp/between.log").read()[-6000:]))
done()
