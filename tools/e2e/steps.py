#!/usr/bin/env python3
"""What the phone does in this round; whoever tests writes it anew. usage: steps.py <apk>"""
import http.server, json, os, re, statistics, subprocess, sys, threading, time, urllib.request
from urllib.parse import quote
from phone import *
from other import Other, HOST, SITE, clean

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


reachable()
filler = threading.Thread(target=fill, daemon=True); filler.start()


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
    install(sys.argv[1]); let_in()
    launch(); find(tag="address"); picture("01-first")


@step("a site without a CRM")
def _():
    write("address", "https://example.com/some/page"); tap(tag="continue"); find(tag="said", contains="There is no Savy at example.com"); picture("02-no-crm")


@step("the browser closed without an answer, once more, then Do not connect")
def _():
    write("address", HOST); shell("input keyevent KEYCODE_ENTER"); find(contains="Marcus Vega", seconds=150); hide_keyboard()
    for _ in range(4):
        back()
        if APP + "/" in focused(): break
    time.sleep(1); picture("a1-closed-without-answer"); audit("add company, back from the browser"); said = texts()
    hide_keyboard(); tap(tag="continue"); find(contains="Marcus Vega", seconds=150); tap(contains="Marcus Vega"); find(contains="ipojovat", seconds=60); time.sleep(2); picture("a2-question-again")
    tap(contains="Nepřipojovat"); find(contains="You did not connect", seconds=30); time.sleep(1); picture("a3-declined"); audit("declined"); assert not has("rooms")
    return f"after closing: {said}"


@step("signs in through the browser")
def _():
    # A red step before may have left the browser open.
    for _ in range(6):
        if APP + "/" in focused() and has("address"): break
        back() if has("address") is False and APP + "/" not in focused() else launch()
    write("address", HOST); shell("input keyevent KEYCODE_ENTER"); find(contains="Marcus Vega", seconds=150); picture("03-browser"); hide_keyboard()
    tap(contains="Marcus Vega"); find(contains="Savy", seconds=40); time.sleep(4); picture("04-question")
    connect(); find(tag="rooms", seconds=40); picture("05-rooms")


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


@step("the look: pages slide, the way back follows the finger, what a press on a message offers")
def _():
    upright(); to_list(); picture("L1-list"); w, h = size(); name = room["name"]; said = []
    row = next(n for n in nodes() if n.get("text") == name)
    # Slow, or no picture of a screen would catch it.
    shell("settings put global animator_duration_scale 8"); shell("input tap %d %d" % middle(row)); picture("L2-slides-in"); picture("L3-slides-in"); time.sleep(3)
    shell("settings put global animator_duration_scale 1"); find(tag="messages"); picture("L4-room"); assert not has("rooms"), "two pages at once"
    # Taken half the way back and let go near the edge it came from: the room stays.
    held = subprocess.Popen(["adb", "shell", f"input motionevent DOWN 3 {h // 2}; for x in 40 90 160 260 380 500 620; do input motionevent MOVE $x {h // 2}; done; sleep 4; for x in 400 200 60 5; do input motionevent MOVE $x {h // 2}; done; input motionevent UP 5 {h // 2}"])
    time.sleep(2.5); picture("L5-held-half-way"); held.wait(); time.sleep(1.5); assert has("write"), texts(); said.append("let go: the room is still there")
    swipe(3, h // 2, w * 2 // 3, h // 2, 300); time.sleep(1); assert has("rooms"), texts(); said.append("pulled: the list")
    open_room(name); hide_keyboard(); a, b = middle(next(n for n in nodes() if n.get("text") == "Hello from the phone"))
    shell(f"input swipe {a} {b} {a} {b} 900"); time.sleep(1.5); picture("L6-pressed"); assert seen_on("Copy the text"), texts(); audit("a message pressed"); tap(contains="Copy the text"); time.sleep(1); assert has("write"), texts()
    return "; ".join(said)


@step("a few new ones: the room opens at the newest; the list keeps its place; a quick second tap is no second step")
def _():
    # Rooms enough for a list that moves: a demo made anew has none of earlier rounds.
    other = room["other"]
    for i in range(5): trial(f"Trial more {i} {int(time.time()) % 100000}")
    name = f"Trial few {int(time.time()) % 100000}"; r = trial(name)
    for i in range(16): other.say(r, f"Old number {i}")
    to_list(); time.sleep(5); open_room(name); time.sleep(2); picture("M1-never-opened"); assert seen_on("Old number 15"), texts(); back()
    for i in range(3): other.say(r, f"Few and new {i}")
    time.sleep(6); open_room(name); time.sleep(2); picture("M2-three-new"); assert seen_on("Few and new 2") and not seen_on("To the newest message"), texts(); to_list()
    w, h = size(); swipe(w // 2, int(h * .75), w // 2, int(h * .35)); time.sleep(1)
    names = lambda: [t for t in texts() if t.startswith("Trial")]
    was = names(); row = [n for n in nodes() if n.get("text", "").startswith("Trial")][3]; shell("input tap %d %d" % middle(row)); time.sleep(1.5); assert has("write"), texts(); back(); assert names()[:4] == was[:4], (was, names())
    x, y = middle(row); shell(f"input tap {x} {y}; sleep 0.12; input tap {x} {y}"); time.sleep(2); assert has("write") and not seen_on("Thread"), texts(); open_room(room["name"]); return "all three"


@step("flight mode and back loses and doubles nothing")
def _():
    other = room["other"]; to_list(); open_room(room["name"]); shell("svc wifi disable; svc data disable"); time.sleep(4)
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
        let_go(); launch(); time.sleep(3)
    kept = {"turned": "half written words" in a, "turned back": "half written words" in b, "home and back": "half written words" in c}
    killed(); picture("b3-killed-in-room"); title = find(tag="title").get("text"); kept["room after the process ended"] = title == room["name"]; kept["draft after the process ended, room"] = "half written words" in typed()
    clear_field(); open_thread(); find(contains="In the thread"); type_in("thread draft"); hide_keyboard(); picture("b4-thread-typed"); killed(); picture("b4-killed-in-thread"); audit("thread")
    kept["thread after the process ended"] = seen_on("In the thread"); kept["draft after the process ended, thread"] = "thread draft" in typed()
    clear_field(); back(); kept["back to the room"] = find(tag="title").get("text") == room["name"]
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


@step("a finger drawn to the right leads back, from the middle of the page; a short one and one to the left do not")
def _():
    to_list(); open_room(room["name"]); hide_keyboard(); w, h = size(); y = int(h * 0.45)
    swipe(int(w * 0.35), y, int(w * 0.5), y, 700); time.sleep(1); assert has("write"), "a short one left the room"
    swipe(int(w * 0.8), y, int(w * 0.3), y, 300); time.sleep(1); assert has("write"), "one to the left did something"
    swipe(int(w * 0.35), int(h * 0.7), int(w * 0.4), int(h * 0.3), 300); time.sleep(1); assert has("write"), "scrolling left the room"
    swipe(int(w * 0.3), y, int(w * 0.9), y, 300); time.sleep(1.5); assert has("rooms"), texts()[:12]; picture("s1-swiped-back")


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
    # Far above what the phone keeps of a room: the same lines stand there after the process ended.
    for _ in range(14): older()
    time.sleep(2); before, ys = numbers(); picture("f8-far-up-before"); let_go()
    launch(); time.sleep(8); after, ys2 = numbers(); picture("f9-far-up-after"); assert before and before[0] < 60, before; assert before == after and all(abs(ys[i] - ys2[i]) < 6 for i in ys), ("another place after the process ended", before, after)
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
        value = " ".join(texts()); audit("add by link"); assert HOST in value and has("address"), value
        said.append("good link: address in the field, nothing connected by itself")
        hide_keyboard(); back(); time.sleep(1); said.append(f"back from it: rooms {has('rooms')}")
    finally: server.shutdown(); shell("am force-stop com.android.chrome") 
    return "; ".join(said)


@step("the same company added twice")
def _():
    upright(); to_list(); tap(tag="companies"); tap(tag="another"); write("address", HOST); shell("input keyevent KEYCODE_ENTER")
    end = time.time() + 60
    while time.time() < end and not seen_on("ipojit"):
        if seen_on("Log in as Worker"): tap(contains="Marcus Vega")
        time.sleep(1)
    picture("j1-question"); connect(); find(tag="rooms", seconds=40); time.sleep(3); picture("j2-rooms"); tap(tag="companies"); time.sleep(1); picture("j3-companies")
    n = sum(t == "Sign out" for t in texts()); assert n == 1, f"{n} companies"; back(); return "one company"


@step("forty times to the organizations and back, by tap and key, the list pushed about between: no press is lost, no page stands still")
def _():
    upright(); to_list(); w, h = size(); lost, slow, places = [], [], set()
    for i in range(40):
        if i % 4 in (1, 2): swipe(w // 2, int(h * .75), w // 2, int(h * (.4 + i / 200)), 200)
        if i % 4 == 3: swipe(w // 2, int(h * .4), w // 2, int(h * .75), 200)
        if i % 10 == 5: turn(0)
        # By turns where a finger goes, and where a screen reader says the middle is: a row under the bar takes a piece of it there.
        n = find(tag="companies"); places.add(n.get("bounds")); x, y = middle(n) if i % 2 else (w // 2, 240); shell(f"input tap {x} {y}"); began = time.time()
        while not has("another"):
            if time.time() - began > 8: lost.append(i); picture(f"N-lost-{i}"); break
        slow.append(round(time.time() - began, 1))
        if i not in lost: shell("input keyevent KEYCODE_BACK"); find(tag="rooms", seconds=10)
    assert not lost, (lost, sorted(places)); return f"the bar for a screen reader: {sorted(places)}; seen after {statistics.median(slow)} s, the slowest {max(slow)} s (two looks at the screen take that long)"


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
    picture("k3-question"); connect(); find(tag="title", seconds=40)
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
with open(f"{OUT}/app.log", "w") as f: f.write(clean("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search(r"AndroidRuntime|im\.savy\.app", l))[-40000:]))
with open(f"{OUT}/result.txt", "w") as f: f.write(clean("\n".join(results) + "\n"))
done()
