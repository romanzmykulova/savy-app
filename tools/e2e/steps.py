#!/usr/bin/env python3
"""What the phone does in this round; whoever tests writes it anew. usage: steps.py <apk>"""
import http.server, json, os, re, statistics, subprocess, sys, threading, time, urllib.request
from urllib.parse import quote
from phone import *
from other import Other, SITE

room = {}
long = {"ids": []}


def fill():
    """A talk of 120 messages by a third person (thirty a minute is all a person may); Marcus has read ten of them, on the web."""
    try:
        third = Other("sales"); long["name"] = f"Trial long {int(time.time()) % 100000}"
        long["id"] = third.room(long["name"], [third.person("Marcus Vega")])
        for i in range(1, 121):
            long["ids"].append(third.say(long["id"], f"Line {i:03d}"))
            if i == 10: Other("worker").ask("POST", f"rooms/{long['id']}/read", {"to": long["ids"][-1]})
        long["third"] = third
    except Exception as e: long["error"] = str(e)


def reachable(minutes=6):
    """Without the demo nothing here says anything about the app."""
    end = time.time() + minutes * 60
    while True:
        try: urllib.request.urlopen(f"{SITE}/wp-json/crm/v1/app/hello", timeout=20).read(); return
        except Exception as e:
            print("the demo does not answer this machine:", e, flush=True)
            if time.time() > end:
                with open(f"{OUT}/result.txt", "w") as out: out.write(f"FAIL the demo does not answer this machine, nothing was tried: {e}\n")
                raise SystemExit(1)
            time.sleep(15)


reachable()
filler = threading.Thread(target=fill, daemon=True); filler.start()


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
    w, h = size()
    for _ in range(3): swipe(w // 2, int(h * 0.35), w // 2, int(h * 0.8), 200)
    for _ in range(12):
        n = next((n for n in nodes() if n.get("text") == name), None)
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
    for _ in range(20):
        png = adb("exec-out", "screencap", "-p", binary=True); w, h = int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")
        if h > w: return
        time.sleep(1)
    raise AssertionError(f"still sideways: {w}x{h}")
def to_end():
    if seen_on("To the newest message"): tap(contains="To the newest message")


def trial(name, people=("Marcus Vega",)):
    other = room.get("other") or Other(); room["other"] = other
    return other.room(name, [other.person(p) for p in people])


def open_thread():
    """The link to a thread, however far up it stands."""
    for _ in range(10):
        if has("thread"): tap(tag="thread"); time.sleep(1); return
        older()
    raise AssertionError("no link to a thread")


def numbers():
    """The numbers of the long talk that are on the screen, top to bottom, with where they stand."""
    got = [(bounds(n)[1], int(m.group(1))) for n in nodes() if (m := re.fullmatch(r"Line (\d{3})", n.get("text", "")))]
    return [i for _, i in sorted(got)], {i: y for y, i in got}


@step("installs and opens")
def _():
    said = adb("install", "-r", sys.argv[1]); assert "Success" in said, said
    # The browser's own welcome pages are not ours to try.
    print(adb("root")); time.sleep(3); adb("wait-for-device")
    shell("echo 'chrome --disable-fre --no-default-browser-check --no-first-run --disable-features=Translate' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome; pm grant com.android.chrome android.permission.POST_NOTIFICATIONS")
    launch(); find(tag="address"); picture("01-first")


@step("a site without a CRM")
def _():
    write("address", "https://example.com/some/page"); tap(tag="continue"); find(tag="said", contains="There is no CRM at example.com"); picture("02-no-crm")


@step("the browser closed without an answer, once more, then Do not connect")
def _():
    write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(contains="Marcus Vega", seconds=60); hide_keyboard()
    for _ in range(4):
        back()
        if APP + "/" in focused(): break
    time.sleep(1); picture("a1-closed-without-answer"); audit("add company, back from the browser"); said = texts()
    hide_keyboard(); tap(tag="continue"); find(contains="Marcus Vega", seconds=40); tap(contains="Marcus Vega"); find(contains="ipojovat", seconds=40); time.sleep(2); picture("a2-question-again")
    tap(contains="Nepřipojovat"); find(contains="You did not connect", seconds=30); time.sleep(1); picture("a3-declined"); audit("declined"); assert not has("rooms")
    return f"after closing: {said}"


@step("signs in through the browser")
def _():
    write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER"); find(contains="Marcus Vega", seconds=60); picture("03-browser"); hide_keyboard()
    tap(contains="Marcus Vega"); find(contains="Savy", seconds=40); time.sleep(4); picture("04-question")
    tap(contains="ipojit" if any("ipojit" in n.get("text", "") for n in nodes()) else "Connect"); find(tag="rooms", seconds=40); picture("05-rooms")


@step("a colleague makes a room, and it comes by itself")
def _():
    other = room["other"] = Other(); name = f"Trial {int(time.time()) % 100000}"; room["name"] = name; room["id"] = other.room(name, [other.person("Marcus Vega")])
    room["first"] = other.say(room["id"], "Hello from the **web**, see https://example.com/plan"); began = time.time(); find(contains=name, seconds=30); picture("06-new-room"); return f"after {time.time() - began:.1f} s"


@step("two people talk without a reload")
def _():
    other = room["other"]; tap(contains=room["name"]); find(contains="Hello from the web"); picture("07-room")
    say("Hello from the phone"); assert count("Hello from the phone") >= 1, "my own message is not there at once"; got = other.waits_for(room["id"], "Hello from the phone"); assert len(got) == 1, got
    took = []
    for i in range(3): other.say(room["id"], f"Answer number {i}"); began = time.time(); find(contains=f"Answer number {i}", seconds=20); took.append(round(time.time() - began, 1))
    hide_keyboard(); picture("08-talk"); return f"an answer is on the screen after {took} s (the demo has no live stream: asked every 4 s)"


@step("a thread")
def _():
    root = room["other"].say(room["id"], "Shall we make a thread"); room["other"].say(room["id"], "In the thread", root); find(contains="1 reply"); tap(contains="1 reply"); find(contains="In the thread"); say("Me too in the thread")
    end = time.time() + 20
    while time.time() < end and not any(m["replies"] and m["replies"]["count"] == 2 for m in room["other"].read(room["id"]) if m["id"] == root): time.sleep(1)
    hide_keyboard(); picture("09-thread"); shell("input keyevent KEYCODE_BACK"); find(contains="2 replies"); picture("10-back-in-the-room")


@step("flight mode and back loses and doubles nothing")
def _():
    other = room["other"]; shell("svc wifi disable; svc data disable"); time.sleep(4)
    try:
        for i in range(3): say(f"Written in flight {i}")
        hide_keyboard(); picture("11-in-flight"); other.say(room["id"], "Said while you were away")
        # The process ends too: what was written is on the phone.
        shell("input keyevent KEYCODE_HOME"); time.sleep(1); shell(f"am force-stop {APP}"); launch(); tap(contains=room["name"]); find(contains="Written in flight 2"); find(tag="line"); picture("12-in-flight-begun-anew")
    finally: shell("svc wifi enable; svc data enable")
    find(contains="Said while you were away", seconds=60)
    for i in range(3): got = other.waits_for(room["id"], f"Written in flight {i}", 60); assert len(got) == 1, (i, len(got))
    order = [m["md"] for m in other.read(room["id"]) if m["md"].startswith("Written")]; assert order == [f"Written in flight {i}" for i in range(3)], order
    time.sleep(5); picture("13-landed"); shown = [count(f"Written in flight {i}") for i in range(3)]; assert shown == [1, 1, 1], shown


@step("opened cold")
def _():
    times = []
    for _ in range(5):
        shell(f"am force-stop {APP}"); time.sleep(1); times.append(int(re.search(r"TotalTime: (\d+)", shell(f"am start -W -n {APP}/.MainActivity")).group(1)))
    find(tag="rooms"); return f"{statistics.median(times)} ms (median of {times})"


@step("text in the box: turned, home and back, the process ended in a room and in a thread")
def _():
    other = room["other"]; upright(); open_room(room["name"]); type_in("half written words"); picture("b1-typed")
    turn(1); picture("b2-typed-sideways"); a = typed(); upright(); b = typed(); home(); launch(); c = typed(); hide_keyboard()
    def killed():
        was = shell(f"pidof {APP}").strip(); home(); shell(f"am kill {APP}"); time.sleep(2); gone_ = shell(f"pidof {APP}").strip(); assert gone_ != was, ("not ended", was, gone_); launch(); time.sleep(3)
    kept = {"turned": "half written words" in a, "turned back": "half written words" in b, "home and back": "half written words" in c}
    killed(); picture("b3-killed-in-room"); title = find(tag="title").get("text"); kept["room after the process ended"] = title == room["name"]; kept["draft after the process ended, room"] = "half written words" in typed()
    clear_field(); open_thread(); find(contains="In the thread"); type_in("thread draft"); hide_keyboard(); picture("b4-thread-typed"); killed(); picture("b4-killed-in-thread"); audit("thread")
    kept["thread after the process ended"] = seen_on("In the thread"); kept["draft after the process ended, thread"] = "thread draft" in typed()
    clear_field(); back(); kept["back to the room"] = find(tag="title").get("text") == room["name"]
    to_end(); older(); older(); time.sleep(2); before = texts(); picture("b6-read-up-before"); killed(); after = texts(); picture("b7-read-up-after"); kept["place in the room after the process ended"] = before == after
    assert all(kept.values()), f"lost: {[k for k, v in kept.items() if not v]}; kept: {[k for k, v in kept.items() if v]}"
    return str(kept)


@step("several messages arrive at once while the end is being read")
def _():
    other = room["other"]; upright(); open_room(room["name"]); to_end(); time.sleep(6); got = {}
    for n in (4, 2):
        to_end(); time.sleep(5); assert not seen_on("To the newest message")
        for i in range(n): other.say(room["id"], f"Burst of {n} number {i}")
        time.sleep(10); got[n] = seen_on(f"Burst of {n} number {n - 1}"); picture(f"b8-burst-{n}")
    to_end(); assert all(got.values()), f"the newest is in sight after a burst of: {got}"
    return str(got)


@step("the back key from everywhere")
def _():
    way = []
    open_room(room["name"]); audit("room"); type_in("x"); back(); assert has("messages"), "back with the keyboard up left the room"; way.append("keyboard>room")
    clear_field(); open_thread(); find(contains="In the thread"); back(); assert has("messages") and not seen_on("In the thread"); way.append("thread>room")
    back(); assert has("rooms"); way.append("room>list")
    tap(tag="companies"); find(tag="another"); audit("companies"); tap(contains="Sign out"); find(contains="are lost"); audit("sign-out dialog"); back(); assert has("another"); way.append("dialog>companies")
    tap(tag="another"); find(tag="address"); hide_keyboard(); audit("add another"); picture("b5-add-another"); back()
    if not has("another"): back()
    assert has("another"), texts(); way.append("add>companies"); back(); assert has("rooms"); way.append("companies>list")
    back(); time.sleep(1); assert APP not in focused(), focused(); way.append("list>out of the app"); launch(); find(tag="rooms")
    return ", ".join(way)


@step("an edited and a deleted message while the room is open")
def _():
    other = room["other"]; upright(); open_room(room["name"]); to_end(); a = other.say(room["id"], "This will be edited"); b = other.say(room["id"], "This will be deleted"); time.sleep(8); to_end(); find(contains="This will be deleted"); picture("c1-before")
    other.ask("PATCH", f"room_messages/{a}", {"text": "Now it says something else"}); began = time.time(); find(contains="Now it says something else", seconds=30); t1 = time.time() - began
    other.ask("DELETE", f"room_messages/{b}"); gone(contains="This will be deleted", seconds=30); time.sleep(1); picture("c2-after"); audit("room with deleted")
    assert seen_on("edited") and not seen_on("This will be edited"), texts()
    said = seen_on("The message was deleted."); back(); open_room(room["name"]); time.sleep(5); picture("c3-reopened")
    assert not seen_on("This will be deleted") and seen_on("Now it says something else")
    return f"edit seen after {t1:.1f} s; 'deleted' line: {said}, after reopening: {seen_on('The message was deleted.')}"


@step("markdown")
def _():
    other = room["other"]; room["md"] = name = f"Trial md {int(time.time()) % 100000}"; rid = room["mdid"] = trial(name)
    other.say(rid, "| Item | Count | A note that is rather long |\n|---|---|---|\n| Paper | 12 | Ordered on Monday, comes next week to the back door |\n| Ink | 3 | none |")
    other.say(rid, "```\n" + "abcdefghi=" * 20 + "\n```")
    other.say(rid, "- first\n  - inside the first\n    - deeper still\n- second\n\n1. one\n2. two")
    other.say(rid, "See [the plan](https://example.com/plan) and https://example.com/a/very/long/address/that/goes/on?and=on&more=1234567890")
    other.say(rid, f"@[Marcus Vega](user:{other.person('Marcus Vega')}) will you look?")
    other.say(rid, "🎉"); other.say(rid, "Lopadotemachoselachogaleo" + "x" * 274)
    open_room(name); find(contains="xxxx", seconds=30); time.sleep(2); picture("d1-md-end"); audit("markdown")
    older(); picture("d2-md-middle"); older(); older(); picture("d3-md-top")
    moved = {}
    for what, has_ in (("code", "abcdefghi="), ("table", "Paper")):
        n = next(n for n in nodes() if has_ in n.get("text", "")); was = n.get("bounds"); y = middle(n)[1]; picture(f"d4-{what}-before")
        for ms in (200, 800):
            swipe(850, y, 250, y, ms); picture(f"d5-{what}-swiped-{ms}")
        now = next((n.get("bounds") for n in nodes() if has_ in n.get("text", "")), "gone"); moved[what] = (was, now)
    assert all(a != b for a, b in moved.values()), f"sideways swipe moved nothing: {moved}"
    return str(moved)


@step("unread in two rooms: dot, number, and opening ends it, on the web too")
def _():
    other = room["other"]; web = Other("worker"); open_room(room["name"]); back(); open_room(room["md"]); back(); to_list(); time.sleep(3)
    other.say(room["id"], "Just news"); other.say(room["mdid"], f"@[Marcus Vega](user:{other.person('Marcus Vega')}) this one is for you"); began = time.time()
    find(contains="1 message for you", seconds=30); find(contains="unread", seconds=30); t = time.time() - began; time.sleep(1); picture("e1-unread"); audit("list with unread")
    tap(tag="companies"); picture("e2-companies-unread"); back()
    def mark(name):
        all_ = nodes(); row = next(n for n in all_ if n.get("clickable") == "true" and any(m.get("text") == name for m in n.iter("node")))
        return [m.get("content-desc") for m in row.iter("node") if m.get("content-desc") in ("unread", "1 message for you")]
    before = (mark(room["name"]), mark(room["md"])); assert before == (["unread"], ["1 message for you"]), before
    open_room(room["name"]); time.sleep(3); back(); open_room(room["md"]); time.sleep(3); picture("e3-opened-unread"); back(); time.sleep(6); to_list(); picture("e4-read")
    after = (mark(room["name"]), mark(room["md"])); assert after == ([], []), after
    on_web = {r["id"]: (r["unread"], r["calls"]) for r in web.ask("GET", "rooms")["rooms"] if r["id"] in (room["id"], room["mdid"])}
    assert all(v == (False, 0) for v in on_web.values()), on_web
    return f"shown after {t:.1f} s; on the web afterwards {on_web}"


@step("many unread: the room opens where the new ones begin")
def _():
    filler.join(400); assert "third" in long, long.get("error", "still filling")
    open_room(long["name"]); time.sleep(8); picture("f1-opens-at"); seen, _ = numbers(); line = seen_on("New")
    assert line, f'the new ones begin out of sight: {seen}'
    return f"read up to Line 010 of 120; the room opened showing {seen[:1]}..{seen[-1:]}, 'New' line in sight: {line}"


@step("a long talk: up to the first, nothing missing or twice, no jump")
def _():
    back(); open_room(long["name"]); time.sleep(4)
    if seen_on("To the newest message"): tap(contains="To the newest message")
    find(contains="Line 120"); picture("f2-long-end")
    all_, last, odd, stuck = set(), None, [], 0
    for i in range(45):
        seen, _ = numbers()
        if seen:
            if seen != list(range(seen[0], seen[0] + len(seen))): odd.append(("not one after another", seen))
            if last and (seen[0] > last[0] or seen[-1] < last[0] - 1): odd.append(("jump", (last[0], last[-1]), (seen[0], seen[-1])))
            stuck = stuck + 1 if seen == last else 0; all_ |= set(seen); last = seen
        if 1 in all_ or stuck > 4: break
        if i == 8: picture("f3-long-middle")
        older()
    time.sleep(1); picture("f4-long-first"); missing = sorted(set(range(1, 121)) - all_)
    assert not missing and not odd, f"missing {missing[:30]} odd {odd[:5]}"
    return "all 120 seen in order"


@step("reading further up while a new one arrives, and the way down")
def _():
    w, h = size()
    for _ in range(3): swipe(w // 2, int(h * 0.68), w // 2, int(h * 0.35), 900)
    time.sleep(2); before, ys = numbers(); picture("f5-up-before"); long["third"].say(long["id"], "Fresh arrival"); time.sleep(9); after, ys2 = numbers(); picture("f6-up-after")
    assert before == after and ys == ys2, ("moved", before, after)
    find(contains="To the newest message"); audit("long talk, further up"); tap(contains="To the newest message"); find(contains="Fresh arrival"); time.sleep(1); picture("f7-down")
    assert not seen_on("To the newest message")


@step("largest letters, upright and sideways, with the keyboard")
def _():
    said = []
    try:
        shell("settings put system font_scale 2.0"); time.sleep(3)
        for way, r in (("up", 0), ("side", 1)):
            turn(r); to_list(); hide_keyboard(); picture(f"g1-{way}-rooms"); audit(f"rooms 2.0 {way}")
            open_room(long["name"]); time.sleep(3); picture(f"g2-{way}-room")
            tap(tag="write"); time.sleep(1.5); picture(f"g3-{way}-keyboard"); said.append(f"{way}: newest in sight with keyboard {seen_on('Fresh arrival')}, field {field().get('bounds')}")
            shell("input text 'words%sthat%sgo%son%sand%son%sfor%sa%slong%swhile%sso%sthat%sthe%sbox%sgrows'"); time.sleep(1); picture(f"g4-{way}-typed")
            said.append(f"newest after typing {seen_on('Fresh arrival')}, send {has('send')}"); clear_field(); back()
            open_room(room["md"]); time.sleep(3); picture(f"g5-{way}-markdown"); older(); picture(f"g6-{way}-markdown-up"); back()
            tap(tag="companies"); picture(f"g7-{way}-companies"); tap(contains="Sign out"); picture(f"g8-{way}-dialog"); back(); back()
    finally: shell("settings put system font_scale 1.0"); upright()
    assert all("False" not in s.split("field")[0] for s in said), said
    return "; ".join(said)


@step("Czech and the person's colours: kitten mixed, kitten dark, flora light, as the phone")
def _():
    upright(); web = Other("worker"); was = web.ask("GET", "app/me")["colours"]; room["was"] = was
    def wear(palette, mode): web.ask("PATCH", "me/prefs", {"colours": {"palette": palette, "mode": mode}}); front()
    def shots(n, thread=False):
        to_list(); time.sleep(1); picture(f"{n}-rooms")
        if thread:
            w, h = size()
            for _ in range(3): swipe(w // 2, int(h * 0.8), w // 2, int(h * 0.3), 300)
            picture(f"{n}-rooms-older")
        open_room(room["name"]); time.sleep(3); picture(f"{n}-room"); type_in("Ahoj"); picture(f"{n}-writing"); clear_field()
        if thread: open_thread(); time.sleep(3); picture(f"{n}-thread"); back()
        back()
    try:
        shell(f"cmd locale set-app-locales {APP} --user 0 --locales cs-CZ"); time.sleep(3)
        wear("kitten", "mixed"); shots("h1-kitten-mixed", True); audit("Czech rooms")
        tap(tag="companies"); picture("h1-kitten-mixed-companies"); audit("Czech companies"); tap(contains="Odhlásit"); picture("h1-kitten-mixed-dialog"); back(); tap(tag="another"); hide_keyboard(); picture("h1-kitten-mixed-add"); audit("Czech add"); back()
        if not has("another"): back()
        back()
        open_room(room["md"]); time.sleep(3); picture("h1-kitten-mixed-markdown"); back()
        wear("kitten", "dark"); shots("h2-kitten-dark")
        wear("flora", "light"); shots("h3-flora-light")
        wear("ember", "dark"); shots("h4-ember-dark")
        shell("cmd uimode night no"); tap(tag="companies"); tap(contains="podle telefonu"); time.sleep(2); picture("h5-asphone-light-switch"); back(); shots("h5-asphone-light")
        shell("cmd uimode night yes"); time.sleep(3); shots("h6-asphone-dark")
        tap(tag="companies"); tap(contains="podle telefonu"); time.sleep(1); back()
    finally:
        shell("cmd uimode night no"); web.ask("PATCH", "me/prefs", {"colours": {"palette": was["palette"], "mode": was["mode"]}}); shell(f"cmd locale set-app-locales {APP} --user 0 --locales en-US"); front()
    return f"Marcus had and has again {was['palette']} {was['mode']}"


@step("links of ours from the browser")
def _():
    good = "im.savy.app:/add?address=" + quote(SITE, safe="")
    links = [good, "im.savy.app:/add?address=%3Cnonsense%3E%20%25", "im.savy.app:/connected?code=x&state=y&iss=" + quote(SITE, safe="")]
    page = "".join(f'<p><a style="font-size:40px" href="{l}">link {i}</a></p>' for i, l in enumerate(links)).encode()
    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self): self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(b'<meta name="viewport" content="width=device-width">' + page)
        def log_message(self, *a): pass
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 8765), Page); threading.Thread(target=server.serve_forever, daemon=True).start()
    def follow(i):
        shell(f"am start -a android.intent.action.VIEW -d http://10.0.2.2:8765/{i} com.android.chrome"); find(contains=f"link {i}", seconds=30); tap(contains=f"link {i}"); time.sleep(3)
        if APP not in focused():
            picture(f"i0-browser-{i}")
            for label in ("Continue", "Open"):
                if any(n.get("text") == label for n in nodes()): tap(contains=label); time.sleep(2)
        return APP in focused()
    said = []
    try:
        upright(); to_list()
        for i in (1, 2):
            came = follow(i); picture(f"i{i}-after-nonsense"); 
            if not came: launch()
            time.sleep(2); said.append(f"link {i}: app came forward {came}, still on rooms {has('rooms')}"); assert has("rooms"), (i, texts())
        came = follow(0); time.sleep(2); picture("i3-add-link"); assert came, "the good link did not open the app"
        value = " ".join(texts()); audit("add by link"); assert "naukazku.cz" in value and has("address"), value
        said.append("good link: address in the field, nothing connected by itself")
        hide_keyboard(); back(); time.sleep(1); said.append(f"back from it: rooms {has('rooms')}")
    finally: server.shutdown(); shell("am force-stop com.android.chrome") 
    return "; ".join(said)


@step("the same company added twice")
def _():
    upright(); to_list(); tap(tag="companies"); tap(tag="another"); write("address", "naukazku.cz"); shell("input keyevent KEYCODE_ENTER")
    end = time.time() + 60
    while time.time() < end and not seen_on("ipojit"):
        if seen_on("Log in as Worker"): tap(contains="Marcus Vega")
        time.sleep(1)
    picture("j1-question"); tap(contains="ipojit"); find(tag="rooms", seconds=40); time.sleep(3); picture("j2-rooms"); tap(tag="companies"); time.sleep(1); picture("j3-companies")
    n = sum(t == "Sign out" for t in texts()); assert n == 1, f"{n} companies"; back(); return "one company"


@step("signed out from the web: what the app says, in again, the message arrives once")
def _():
    web = Other("worker"); upright(); open_room(room["name"]); time.sleep(2)
    ours = [s for s in web.ask("GET", "me/second-step")["sessions"] if s["name"].startswith("Savy · sdk")]; assert ours, "no session of the app"
    for s in ours: web.ask("DELETE", f"me/second-step/sessions/{s['id']}")
    began = time.time(); find(contains="signed this phone out", seconds=90); t = time.time() - began; picture("k1-signed-out"); audit("signed out")
    say("Written while signed out"); time.sleep(3); hide_keyboard(); picture("k2-waiting"); audit("signed out, one waits")
    assert not [m for m in room["other"].read(room["id"]) if m.get("md") == "Written while signed out"]
    tap(tag="again"); end = time.time() + 60
    while time.time() < end and not seen_on("ipojit"):
        if seen_on("Log in as Worker"): tap(contains="Marcus Vega")
        time.sleep(1)
    picture("k3-question"); tap(contains="ipojit"); find(tag="title", seconds=40)
    got = room["other"].waits_for(room["id"], "Written while signed out", 60); time.sleep(6); picture("k4-in-again")
    assert len(got) == 1 and count("Written while signed out") == 1 and not seen_on("signed this phone out"), (len(got), texts())
    return f"said after {t:.1f} s; arrived once"


@step("TalkBack: every control has words")
def _():
    assert len(audited) > 10, f"only {audited} were looked at"; assert not unnamed, unnamed
    return f"{len(audited)} screens; under 48 dp: {small}"


@step("signed out in the app, nothing of the company stays")
def _():
    upright(); to_list(); tap(tag="companies"); picture("14-companies"); tap(contains="Sign out"); picture("15-sure"); bottom = max((n for n in nodes() if n.get("text") == "Sign out"), key=lambda n: middle(n)[1]); shell("input tap %d %d" % middle(bottom)); find(tag="address"); picture("16-out")
    left = shell(f"find /data/data/{APP}/files -type f"); assert "room" not in left and "unsent" not in left, left


crash = [l for l in adb("logcat", "-d", "-b", "crash").splitlines() if APP in l]
results.append(("FAIL" if crash else "PASS") + f" no crash {crash[:5]}")
with open(f"{OUT}/app.log", "w") as f: f.write("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search(r"AndroidRuntime|im\.savy", l))[-40000:])
with open(f"{OUT}/result.txt", "w") as f: f.write("\n".join(results) + "\n")
done()
