#!/usr/bin/env python3
"""The app as a person uses it, beyond steps.py and notices.py: permission, several notices, files, reading, restart. usage: person.py <apk>"""
import io, json, re, sys, threading, time, zipfile
from phone import *
from other import Other, clean

PERMIT = "android.permission.POST_NOTIFICATIONS"
now = f"{int(time.time()) % 100000}"
room, long = {}, {}
BEGAN = time.time()
reachable()


def fill():
    """120 messages by a third person into a room Marcus has muted: nothing of it rings."""
    try:
        third = Other("sales"); mine = Other("worker"); me = third.person("Marcus Vega")
        rid = third.room(f"Trial talk {now}", [me]); mine.ask("PUT", f"rooms/{rid}/mine", {"muted": True})
        for i in range(1, 121): last = third.say(rid, f"Line {i:03d}")
        mine.ask("POST", f"rooms/{rid}/read", {"to": last})
        long.update(third=third, id=rid, name=f"Trial talk {now}")
    except Exception as e: long["error"] = str(e)


filler = threading.Thread(target=fill, daemon=True)


def calm():
    """Whatever a red step left behind goes."""
    shell("cmd statusbar collapse"); shell("cmd connectivity airplane-mode disable"); shell("settings put system font_scale 1.0"); shell("cmd uimode night no")
    hide_keyboard()


def part(name):
    def run(f):
        def whole():
            if time.time() - BEGAN > 60 * 60: raise AssertionError("NOT RUN: no time left")
            calm(); return f()
        step(name)(whole)
    return run


def note(said):
    print("NOTE", clean(said), flush=True)
    with open(f"{OUT}/notes.txt", "a") as out: out.write(clean(said) + "\n")


def dump(label): note(f"[{label}] {texts()}")
def standing():
    """Our notices as the phone has them, by their tag. The bundle is not one."""
    out = []
    for piece in shell("dumpsys notification --noredact").split("\n  mArchive")[0].split("NotificationRecord(")[1:]:
        if f"pkg={APP}" not in piece[:300]: continue
        tag = re.search(r"tag=(\S+ \S+)", piece)
        if tag and tag.group(1) not in out and " id=1 " in piece[:300]: out.append(tag.group(1))
    return out


def rings(text, seconds=30):
    began = time.time()
    while time.time() - began < seconds:
        if text in shell("dumpsys notification --noredact").split("Notification List:")[-1].split("\n  mArchive")[0]: return round(time.time() - began, 1)
        time.sleep(0.5)
    return None


def shade(): shell("cmd statusbar expand-notifications"); time.sleep(2.5)
def unshade(): shell("cmd statusbar collapse"); time.sleep(1)
def ended(): home(); shell(f"am kill {APP}"); time.sleep(2)
def tapn(n): shell("input tap %d %d" % middle(n)); time.sleep(1)
def words_of(n): return (n.get("text", ""), n.get("content-desc", ""))
def holding(text): return next((n for n in nodes() if any(text in t for t in words_of(n))), None)
def exact(*words): return [n for n in nodes() if any(t in words for t in words_of(n))]


def clear_shade():
    shade()
    for _ in range(3):
        b = exact("Clear all", "CLEAR ALL", "Vymazat vše", "Smazat vše")
        if b: tapn(b[0]); break
        swipe(540, 1900, 540, 600, 300)
    time.sleep(1); unshade()


def expand(times=4):
    for _ in range(times):
        b = exact("Expand", "Rozbalit")
        if not b: return
        tapn(b[0]); time.sleep(1)


def open_reply(text):
    """The notice with these words, its Reply in sight and pressed."""
    shade()
    for i in range(5):
        at = holding(text); replies = exact("Reply", "REPLY", "Odpovědět", "ODPOVĚDĚT")
        if at is not None:
            under = [r for r in replies if middle(r)[1] > middle(at)[1]]
            if under:
                tapn(min(under, key=lambda r: middle(r)[1])); time.sleep(2)
                if any("EditText" in n.get("class", "") for n in nodes()): return
                continue
            y = middle(at)[1]; swipe(540, y, 540, y + 450, 300)
        else: expand(1); swipe(540, 1500, 540, 900, 300)
    raise AssertionError(f"no Reply under '{text}': {texts()}")


def send_reply():
    n = next((n for n in nodes() if "remote_input_send" in n.get("resource-id", "") or n.get("content-desc") in ("Send", "Odeslat")), None)
    if n is not None: tapn(n)
    else: shell("input keyevent KEYCODE_ENTER")
    time.sleep(3)


def focus_write():
    tap(tag="write"); time.sleep(2)
    if find(tag="write").get("focused") != "true": note(f"the box did not take the focus at the first tap: {texts()[:8]}"); picture("unfocused"); tap(tag="write"); time.sleep(2)


def inp(text): shell("input text '" + text.replace(" ", "%s") + "'"); time.sleep(0.8)


def tap_notice(text):
    shade()
    # A closed bundle draws its talks without buttons, and a tap on it opens the list: it is opened first.
    if not exact("Reply", "Odpovědět"): expand(1)
    picture(f"tap-{text.split()[0].lower()}")
    for i in range(4):
        n = holding(text)
        if n is None: expand(1); swipe(540, 1500, 540, 900, 300); continue
        tapn(n); time.sleep(3)
        if APP + "/" in focused(): return i + 1
    raise AssertionError(f"a tap on '{text}' did not lead into the app: {texts()}")


def title():
    n = next((n for n in nodes() if n.get("resource-id") == "title"), None)
    return n.get("text") if n is not None else None


def messages(rid): return room["other"].read(rid)


def mine(rid, starts):
    end = time.time() + 25
    while True:
        got = [m for m in messages(rid) if m.get("md", "").startswith(starts)]
        if got or time.time() > end: return got
        time.sleep(1)


def make(label):
    o = room["other"]; name = f"Trial {label} {now}"; return name, o.room(name, [room["me"]])


def goto(name):
    if APP not in focused(): launch()
    if title() != name: open_room(name)
    time.sleep(2)


def permission():
    return "granted=true" in next((l for l in shell(f"dumpsys package {APP}").splitlines() if PERMIT + ":" in l and "granted=" in l), "")


def press_let():
    tap(tag="let-ring"); time.sleep(3)
    ids = [n.get("resource-id") for n in nodes() if "permission_" in n.get("resource-id", "")]
    return ids, focused()


def bell_screen():
    to_list(); tap(tag="companies"); tap(tag="bell"); find(tag="notices", seconds=40); time.sleep(3)


def ring_log(label):
    lines = [l for l in adb("logcat", "-d", "-v", "time").splitlines() if re.search(r"SavyPush|UnifiedPush|unifiedpush|im\.savy\.app.*(push|Push)|c2dm|NotificationService.*im\.savy", l)]
    with open(f"{OUT}/ringlog.txt", "a") as f: f.write(clean(f"== {label}\n" + "\n".join(lines[-60:]) + "\n"))


def keyboard_up(): return "mInputShown=true" in shell("dumpsys input_method")


def fresh(answer):
    """The phone as new for the app and the browser; signs in; answers the question with [answer] ('yes' or 'no')."""
    shell(f"pm clear {APP}"); shell("pm clear com.android.chrome"); shell("pm grant com.android.chrome android.permission.POST_NOTIFICATIONS")
    let_in(); launch(); find(tag="address"); signs_in(); find(tag="asks", seconds=30); time.sleep(2)
    note(f"signed in ({answer}): keyboard over the list {keyboard_up()}"); picture(f"0-signed-in-{int(time.time()) % 100000}")
    tap(tag=answer); time.sleep(2)
    if answer == "yes": tap(tag="com.android.permissioncontroller:id/permission_allow_button"); time.sleep(8)


def probe(label):
    o = room["other"]
    if "direct" not in room: room["direct"] = o.ask("POST", "rooms", {"name": "", "topic": "", "open": False, "project_id": 0, "people": [room["me"]], "message": None})["id"]
    clear_shade(); launch(); time.sleep(3); bell_screen(); out = {"bell says": [t for t in texts() if "ring" in t.lower()]}
    if has("try"): tap(tag="try"); out["try"] = rings("Takhle bude zvonit", 30); picture(f"{label}-tried")
    home(); o.say(room["direct"], f"{label} one {now}"); out["direct"] = rings(f"{label} one {now}", 40)
    shell(f"am force-stop {APP}"); launch(); time.sleep(20); home(); o.say(room["direct"], f"{label} two {now}"); out["after a new start"] = rings(f"{label} two {now}", 30)
    pushes = [l for l in adb("logcat", "-d", "-v", "time").splitlines() if "c2dm.intent.RECEIVE" in l and APP in l]
    shade(); picture(f"{label}-shade"); unshade(); note(f"{label}: {out}; pushes Google handed the app so far in this log: {len(pushes)}")
    room["rings"] = out["direct"] is not None
    return out


@part("A: allowed at the question, early")
def _():
    install(sys.argv[1]); room["other"] = Other(); room["me"] = room["other"].person("Marcus Vega"); filler.start()
    fresh("yes"); out = probe("A-question"); assert out["direct"] is not None, out; return str(out)


def refuse_twice_then_settings():
    bell_screen()
    for turn in (1, 2):
        tap(tag="let-ring"); time.sleep(3)
        deny = next(n for n in nodes() if n.get("resource-id", "").endswith(("permission_deny_button", "permission_deny_and_dont_ask_again_button"))); tapn(deny); time.sleep(3)
    tap(tag="let-ring"); time.sleep(4); sw = next((n for n in nodes() if n.get("checkable") == "true"), None); assert sw is not None, texts(); tapn(sw); time.sleep(2); picture("B-settings-on"); back(); time.sleep(10); picture("B-back")
    assert permission()


@part("B: Not now, refused twice, allowed in Android's settings")
def _():
    fresh("no"); refuse_twice_then_settings(); out = probe("B-settings"); assert out["direct"] is not None or out["after a new start"] is not None, out; return str(out)


@part("C: the way out a person would try: sign out, sign in again")
def _():
    to_list(); tap(tag="companies"); tap(contains="Sign out"); find(contains="are lost"); tapn(exact("Sign out")[-1]); find(tag="address"); signs_in(); time.sleep(10); picture("C-in-again")
    out = probe("C-again"); assert out["direct"] is not None, out; return str(out)


@part("D: Not now, later Let it ring from the bell and Allow, no refusal")
def _():
    fresh("no"); bell_screen(); tap(tag="let-ring"); time.sleep(3); tap(tag="com.android.permissioncontroller:id/permission_allow_button"); time.sleep(10); picture("D-allowed")
    out = probe("D-bell"); assert out["direct"] is not None or out["after a new start"] is not None, out; return str(out)


def ringing():
    if not room.get("rings"): fresh("yes"); room["rings"] = True


def three(word):
    o = room["other"]
    o.say(room["direct"], f"Direct {word} {now}"); o.say(room["mname"][1], f"@[Marcus Vega](user:{room['me']}) mention {word} {now}")
    o.say(room["tname"][1], f"Thread {word} {now}", root=room["root"])
    for t in (f"Direct {word} {now}", f"mention {word} {now}", f"Thread {word} {now}"): assert rings(t, 40) is not None, f"never rang: {t}; standing {standing()}"
    time.sleep(3)


@part("three talks ring at once: the bundle, each tapped")
def _():
    ringing(); o = room["other"]; room["mname"] = make("mention"); room["tname"] = make("thread"); time.sleep(2)
    room["root"] = o.say(room["tname"][1], "Root of the thread"); time.sleep(3)
    to_list(); open_room(room["tname"][0]); tap(tag="reply"); find(tag="write"); focus_write(); inp("I follow"); tap(tag="send"); time.sleep(3)
    note(f"the thread has: {[m.get('md') for m in o.ask('GET', 'rooms/%d/threads/%d' % (room['tname'][1], room['root'])).get('messages', [])]}"); picture("T-thread")
    ended(); clear_shade(); three("one"); tags = standing(); shade(); picture("17-bundle-closed"); dump("bundle closed"); expand(); picture("18-bundle-open"); dump("bundle open"); unshade()
    went = []
    for i, (text, where) in enumerate((("Direct one", None), ("mention one", room["mname"][0]), ("Thread one", "Thread"))):
        ended(); taps = tap_notice(f"{text} {now}"); time.sleep(4); picture(f"19-tapped-{i}"); went.append((text, title(), taps, f"left {len(standing())}", "message seen" if seen_on(f"{text} {now}") else "message NOT seen"))
    assert len(tags) == 3 and went[1][1] == room["mname"][0] and went[2][1] == "Thread" and all(w[4] == "message seen" for w in went), (tags, went)
    return f"{tags}; {went}"


@part("one swiped away, the others stay; a tap on the bundle's head")
def _():
    ended(); clear_shade(); three("two"); shade(); expand(); n = holding(f"mention two {now}"); assert n is not None, texts(); y = middle(n)[1]
    picture("20-before-swipe"); swipe(150, y, 1060, y, 250); time.sleep(2); picture("21-after-swipe"); left = standing(); dump("after swipe")
    head = exact("Savy"); said = "no head of the bundle found"
    if head:
        tapn(head[0]); time.sleep(4); picture("22-bundle-head-tapped"); said = f"head tapped: app in front {APP + '/' in focused()}, list {has('rooms')}, notices left {len(standing())}"
    unshade()
    assert len(left) == 2 and not any(f"/{room['mname'][1]}/" in t for t in left), (left, said)
    return f"left {left}; {said}"


def open_all():
    for _ in range(4):
        b = exact("Expand", "Rozbalit")
        if not b: break
        tapn(b[0]); time.sleep(3)
    time.sleep(3)


def mine_of(rid, starts): return mine(rid, starts)


@part("a reply of 500 letters, and Reply twice in a row")
def _():
    ringing(); o = room["other"]; rid = room["direct"]; ended(); clear_shade(); o.say(rid, f"Answer at length {now}"); assert rings(f"Answer at length {now}", 40) is not None; time.sleep(3)
    long_ = (f"five {now} " + "abcde fghij " * 50)[:499] + "Z"
    open_reply(f"Answer at length {now}"); inp(long_); picture("31-500-written"); send_reply(); picture("32-500-sent"); two = mine_of(rid, f"five {now}")
    note(f"500 letters arrived: {[len(m['md']) for m in two]}, equal {[m['md'] == long_ for m in two]}")
    time.sleep(3); open_all(); picture("33-after-500-open")
    r = exact("Reply", "REPLY"); assert r, texts(); tapn(r[0]); inp(f"second {now}"); picture("34-second-written"); send_reply(); picture("35-second-sent"); three_ = mine_of(rid, f"second {now}"); unshade()
    assert len(two) == 1 and two[0]["md"] == long_ and len(three_) == 1, (len(two), len(three_))
    return "both arrived once, 500 letters unchanged"




@part("taken out of the room, then a reply: where are the words?")
def _():
    ringing(); o = room["other"]; name, rid = make("removed"); time.sleep(2); ended(); clear_shade()
    o.say(rid, f"@[Marcus Vega](user:{room['me']}) Before removed {now}"); assert rings(f"Before removed {now}", 40) is not None; time.sleep(3)
    o.ask("DELETE", f"rooms/{rid}/people/{room['me']}"); time.sleep(8); open_reply(f"Before removed {now}"); inp(f"Lost words {now}"); send_reply(); time.sleep(12); open_all(); picture("36-notice-not-sent"); unshade()
    launch(); time.sleep(6); picture("37-app-opened"); dump("removed: app opened"); to_list(); time.sleep(8); picture("38-list"); listed = seen_on(name); said = texts()[:12]
    shade(); open_all(); picture("39-shade-after"); b = holding(f"Before removed {now}"); tapped = "no notice left"
    if b is not None: tapn(b); time.sleep(6); picture("40-notice-tapped"); tapped = str(texts()[:14])
    else: unshade()
    note(f"removed: listed {listed}; list {said}; tap on the notice: {tapped}")
    assert listed, f"the room is not in the list; tap on the notice leads to: {tapped}"
    return f"listed, tap: {tapped}"


@part("long, many lines and Markdown, the notice opened wide, and the room")
def _():
    ringing(); o = room["other"]; rid = room["direct"]
    for k, v, probe_ in (("long", "Longword " + "and then some more of the sentence " * 17 + "END-OF-LONG", "Longword"), ("lines", "\n".join(f"Row {i:02d} of many" for i in range(1, 16)), "Row 01"), ("markdown", "**bold** and _slanted_ and *starred*, [the plan](https://example.com/plan), `code = 1`", "starred")):
        to_list(); ended(); clear_shade(); o.say(rid, v); assert rings(probe_, 40) is not None, k; time.sleep(3); shade(); open_all(); picture(f"41-{k}-wide"); dump(f"wide {k}"); unshade()
    launch(); time.sleep(3); to_list(); tap(contains="Avery Chen"); time.sleep(3); to_end(); time.sleep(3); picture("42-the-room")
    return "pictured"


@part("Czech: the app begun after a notice started the process, and begun alone")
def _():
    ringing(); o = room["other"]; out = []
    try:
        to_list(); shell(f"cmd locale set-app-locales {APP} --user 0 --locales cs-CZ"); time.sleep(3); ended()
        o.say(room["direct"], f"Česky {now}"); assert rings(f"Česky {now}", 40) is not None; time.sleep(3); launch(); time.sleep(6); picture("43-cs-after-push"); out.append(("after a push", texts()[:8]))
        home(); shell(f"am force-stop {APP}"); time.sleep(2); launch(); time.sleep(6); picture("44-cs-begun-alone"); out.append(("begun alone", texts()[:8]))
    finally: shell(f"cmd locale set-app-locales {APP} --user 0 --locales en-US")
    note(str(out)); return str(out)


def numbers():
    got = sorted((bounds(n)[1], int(m.group(1))) for n in nodes() if (m := re.fullmatch(r"Line (\d{3})", n.get("text", ""))))
    return {i: y for y, i in got}


def open_long():
    filler.join(400); assert "third" in long, long.get("error", "still filling")
    to_list(); open_room(long["name"]); time.sleep(5)
    if seen_on("To the newest message"): tap(contains="To the newest message"); time.sleep(2)


def up_to(line):
    for _ in range(40):
        seen = numbers()
        if seen and min(seen) <= line: break
        older()
    time.sleep(3)


def killed_and_back(label, wait=8):
    before = numbers(); picture(f"{label}-before"); ended(); assert not shell(f"pidof {APP}").strip(); launch(); time.sleep(wait); after = numbers(); picture(f"{label}-after")
    same = before.keys() == after.keys() and all(abs(before[i] - after[i]) < 6 for i in before)
    return same, f"{label}: before {min(before, default=0)}..{max(before, default=0)}, after {min(after, default=0)}..{max(after, default=0)}, same {same}"


@part("reading in the middle, three times; beyond the phone's keep in flight mode")
def _():
    out = []
    for i, line in enumerate((58, 62, 75)):
        open_long(); up_to(line); same, said = killed_and_back(f"58-middle-{i}"); out.append(said)
    open_long(); up_to(45); shell("cmd connectivity airplane-mode enable"); time.sleep(3); same, said = killed_and_back("59-flight"); out.append(said); older(); older(); time.sleep(2); picture("59-flight-older"); shell("cmd connectivity airplane-mode disable"); time.sleep(20); picture("60-online-again"); out.append(f"network back: {sorted(numbers())[:1]}..{sorted(numbers())[-1:]}")
    note(str(out)); assert all("same True" in s for s in out[:3]), out
    return str(out)


@step("no crash")
def _():
    log = adb("logcat", "-d", "-b", "crash"); mine_ = [l for l in log.splitlines() if APP in l]
    with open(f"{OUT}/app.log", "w") as f: f.write(clean("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search(r"SavyPush|AndroidRuntime|im\.savy\.app", l))[-150000:]))
    assert not mine_, mine_[:5]
    return "none in the crash buffer"


done()
