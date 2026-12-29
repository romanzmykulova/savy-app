#!/usr/bin/env python3
"""What rings, where a tap leads, answering in a notice, files. usage: notices.py <apk>"""
import binascii, json, re, struct, sys, time, zlib
from phone import *
from other import Other, clean

room = {}
# The two keep one talk from round to round: what is counted is said in words of this round.
now = f"{int(time.time()) % 100000}"
reachable()


def png(red, green, blue, w=600, h=400):
    line = b"\0" + bytes((red, green, blue)) * w
    part = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", binascii.crc32(kind + data))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(line * h)) + part(b"IEND", b"")


def standing():
    """Our notices as the phone has them, by their tag. The bundle is not one."""
    out = {}
    for piece in shell("dumpsys notification --noredact").split("NotificationRecord(")[1:]:
        if f"pkg={APP}" not in piece[:300]: continue
        tag = re.search(r"tag=(\S+ \S+)", piece)
        if tag and tag.group(1) not in out and " id=" in piece[:300]: out[tag.group(1)] = piece[:6000]
    return {t: p for t, p in out.items() if "room/" in t or "crm-" in t}


def rings(*texts, seconds=20):
    """Seconds until one of these words stands in a notice; None = they never came."""
    began = time.time()
    while time.time() - began < seconds:
        stands = shell("dumpsys notification --noredact").split("Notification List:")[-1].split("\n  mArchive")[0]
        if any(text in stands for text in texts): return round(time.time() - began, 1)
        time.sleep(0.3)
    return None


def shade(): shell("cmd statusbar expand-notifications"); time.sleep(2)
def unshade(): shell("cmd statusbar collapse"); time.sleep(1)
def ended():
    home(); shell(f"am kill {APP}"); time.sleep(2)
    assert not shell(f"pidof {APP}").strip(), "the process lives on"
def in_room(name): return has("write") and seen_on(name)


@step("installs, signs in, is asked and lets it ring")
def _():
    install(sys.argv[1]); let_in(); launch(); find(tag="address"); signs_in(); find(tag="asks"); picture("01-asked"); audit("list with the question")
    tap(tag="yes"); time.sleep(2); picture("02-android-asks"); tap(tag="com.android.permissioncontroller:id/permission_allow_button"); time.sleep(2); gone(tag="asks"); picture("03-list")
    tap(tag="companies"); tap(tag="bell"); find(tag="try", seconds=40); time.sleep(2); picture("04-table"); audit("the table")


@step("tries a notice from the table")
def _():
    tap(tag="try"); took = rings("It works", "Funguje", seconds=25); shade(); picture("05-tried"); assert took is not None; tap(contains="Clear all"); time.sleep(2); unshade(); assert not standing(), list(standing()); return f"after {took} s"


@step("a direct message, the app in the background, its process ended, five each")
def _():
    other = room["other"] = Other(); me = other.person("Marcus Vega"); room["me"] = me
    room["direct"] = other.ask("POST", "rooms", {"name": "", "topic": "", "open": False, "project_id": 0, "people": [me], "message": None})["id"]
    # Signing in went through a browser: for the next three minutes the CRM waits 6 s whether a page shows the message.
    home(); time.sleep(200); took = {"background": [], "ended": []}
    for how in took:
        for i in range(5):
            (home if how == "background" else ended)(); other.say(room["direct"], f"Ring {how} {i}"); took[how].append(rings(f"Ring {how} {i}"))
    shade(); picture("06-one-notice-that-grew"); unshade(); n = [t for t in standing() if f"room/{room['direct']}/" in t]
    assert len(n) == 1, f"one talk, one notice: {list(standing())}"; assert all(t is not None and t <= 3 for all_ in took.values() for t in all_), took
    return str(took)


@step("a tap leads into the room, the message is there, the notice is gone")
def _():
    ended(); room["other"].say(room["direct"], "Tap this one"); assert rings("Tap this one") is not None; time.sleep(4)
    shade(); picture("07-shade"); began = time.time(); tap(contains="Tap this one"); find(tag="write"); took = time.time() - began; time.sleep(2); picture("08-landed")
    # Many new ones: the room opens where they begin, and ↓ leads to the end.
    if not seen_on("Tap this one"): find(contains="Ring background 0"); tap(contains="To the newest"); time.sleep(3)
    find(contains="Tap this one", seconds=10)
    assert not standing(), list(standing()); time.sleep(3)
    return f"{took:.1f} s, uiautomator's own time in it"


@step("silent while the room is open, rings while another place is")
def _():
    other = room["other"]; other.say(room["direct"], "You see me here"); find(contains="You see me here", seconds=20); time.sleep(4); assert not standing(), list(standing())
    to_list(); other.say(room["direct"], "Now you do not"); assert rings("Now you do not") is not None; shade(); picture("09-over-the-list"); unshade()


@step("a mention in a thread: another notice, a tap lands in the thread and back leads to the room")
def _():
    other = room["other"]; name = room["name"] = f"Trial {int(time.time()) % 100000}"; r = room["id"] = other.room(name, [room["me"]]); time.sleep(3)
    first = room["first"] = other.say(r, "Shall we plan"); home(); other.say(r, f"@[Marcus Vega](user:{room['me']}) in the thread", root=first)
    assert rings("in the thread") is not None; time.sleep(3); shade(); picture("10-two-talks"); tags = list(standing())
    tap(contains="in the thread"); find(tag="write"); time.sleep(3); picture("11-thread"); assert seen_on("Thread"), texts(); back(); assert in_room(name), texts(); picture("12-its-room"); return str(tags)


@step("answers in the notice, the process ended")
def _():
    other = room["other"]; ended(); other.say(room["direct"], "Answer me here"); assert rings("Answer me here") is not None; time.sleep(2); shade()
    if not seen_on("Reply"): swipe(540, 500, 540, 900, 300)
    picture("13-reply"); tap(contains="Reply"); time.sleep(1.5); shell(f"input text 'From%sthe%snotice%s{now}'"); time.sleep(1); picture("14-written"); shell("input keyevent KEYCODE_ENTER"); time.sleep(1)
    if not other.waits_for(room["direct"], f"From the notice {now}", 4):
        n = next((n for n in nodes() if "send" in (n.get("content-desc", "") + n.get("resource-id", "")).lower()), None); assert n is not None, texts(); shell("input tap %d %d" % middle(n))
    got = other.waits_for(room["direct"], f"From the notice {now}", 20); picture("15-answered"); unshade(); assert len(got) == 1, got


@step("answers in the notice without a network; it goes once there is one, nobody opens the app")
def _():
    other = room["other"]; home(); other.say(room["direct"], "And without a net"); assert rings("And without a net") is not None; time.sleep(3); shell("cmd connectivity airplane-mode enable"); time.sleep(3)
    try:
        shade()
        if not seen_on("Reply"): swipe(540, 500, 540, 900, 300)
        tap(contains="Reply"); time.sleep(1.5); shell(f"input text 'Written%swithout%sa%snet%s{now}'"); time.sleep(1)
        n = next((n for n in nodes() if "send" in (n.get("content-desc", "") + n.get("resource-id", "")).lower()), None)
        if n is not None: shell("input tap %d %d" % middle(n))
        else: shell("input keyevent KEYCODE_ENTER")
        time.sleep(12); unshade(); assert not [m for m in other.read(room["direct"]) if m.get("md") == f"Written without a net {now}"]; shell(f"am kill {APP}")
    finally: shell("cmd connectivity airplane-mode disable")
    began = time.time(); got = other.waits_for(room["direct"], f"Written without a net {now}", 120); assert len(got) == 1, got; return f"{time.time() - began:.0f} s after the network came back"


@step("marks as read in the notice, and the web knows")
def _():
    other = room["other"]; web = room["web"] = Other("worker"); home(); other.say(room["direct"], "Just mark me"); assert rings("Just mark me") is not None; time.sleep(3); shade()
    if not seen_on("Mark as read"): swipe(540, 500, 540, 900, 300)
    tap(contains="Mark as read"); time.sleep(5); picture("16-marked"); unshade(); mine = next(r for r in web.ask("GET", "rooms")["rooms"] if r["id"] == room["direct"])
    assert not mine["unread"], mine; assert not standing(), list(standing())


@step("read on the web: the notice goes when the app is opened")
def _():
    home(); last = room["other"].say(room["direct"], "Read elsewhere"); assert rings("Read elsewhere") is not None; room["web"].ask("POST", f"rooms/{room['direct']}/read", {"to": last}); launch(); time.sleep(6)
    assert not standing(), list(standing())


@step("switched off in the table it is silent, on again it rings")
def _():
    to_list(); tap(tag="companies"); tap(tag="bell"); find(tag="room_direct-app", seconds=20); tap(tag="room_direct-app"); time.sleep(3); picture("17-off"); home()
    room["other"].say(room["direct"], "Nobody hears this"); assert rings("Nobody hears this", seconds=10) is None
    launch(); find(tag="room_direct-app"); tap(tag="room_direct-app"); time.sleep(3); picture("18-on"); home(); room["other"].say(room["direct"], "And this one yes"); assert rings("And this one yes") is not None


@step("a picture and a file come: seen, opened")
def _():
    other = room["other"]; to_list(); open_room(room["name"]); one = other.upload("field.png", "image/png", png(22, 163, 74)); two = other.upload("notes.txt", "text/plain", b"Bring the ladders.\n")
    other.say(room["id"], "", files=[one]); other.say(room["id"], "Two at once", files=[other.upload("sky.png", "image/png", png(37, 99, 235, 400, 900)), two]); find(tag="picture", seconds=25); time.sleep(4); picture("19-files"); audit("room with files")
    tap(tag="picture"); time.sleep(4); picture("20-opened"); where = focused(); assert APP + "/" not in where, where; back()
    return where


@step("sends a photo and a file, with words and alone")
def _():
    import base64
    with open("/tmp/sun.png", "wb") as f: f.write(png(234, 179, 8))
    with open("/tmp/list.txt", "w") as f: f.write("crates\n")
    adb("push", "/tmp/sun.png", "/sdcard/Pictures/sun.png"); adb("push", "/tmp/list.txt", "/sdcard/Download/list.txt"); shell("content call --uri content://media --method scan_volume --arg external_primary"); time.sleep(3)
    other = room["other"]
    if not has("write"): to_list(); open_room(room["name"])
    tap(tag="attach"); picture("21-ways"); audit("ways to a file"); tap(contains="Photos"); time.sleep(4); picture("22-photos")
    n = next((n for n in nodes() if "photo taken" in n.get("content-desc", "").lower() or "media item" in n.get("content-desc", "").lower()), None); assert n is not None, texts(); shell("input tap %d %d" % middle(n)); time.sleep(2)
    add = next((n for n in nodes() if re.match(r"(Add|Done|Select)", n.get("text", ""))), None)
    if add is not None: shell("input tap %d %d" % middle(add)); time.sleep(2)
    find(tag="chosen"); picture("23-chosen"); say("The sun"); got = other.waits_for(room["id"], "The sun", 40); assert len(got) == 1 and len(got[0]["files"]) == 1, got; time.sleep(4); picture("24-sent"); gone(tag="chosen")
    tap(tag="attach"); tap(contains="File"); time.sleep(4); picture("25-documents")
    if not seen_on("list.txt"): tap(contains="Show roots"); time.sleep(1); tap(contains="Downloads"); time.sleep(2)
    tap(contains="list.txt"); find(tag="chosen"); tap(tag="send"); end = time.time() + 40
    while time.time() < end and not any(f["name"] == "list.txt" for m in other.read(room["id"]) for f in m["files"]): time.sleep(1)
    alone = [m for m in other.read(room["id"]) if any(f["name"] == "list.txt" for f in m["files"])]; assert len(alone) == 1, alone; time.sleep(3); picture("26-both-sent"); return str(got[0]["files"][0])[:200]


@step("a photo chosen without a network waits, outlives the process and goes once")
def _():
    other = room["other"]; shell("cmd connectivity airplane-mode enable"); time.sleep(3)
    try:
        tap(tag="attach"); tap(contains="Photos"); time.sleep(4); n = next((n for n in nodes() if "photo taken" in n.get("content-desc", "").lower() or "media item" in n.get("content-desc", "").lower()), None); assert n is not None, texts(); shell("input tap %d %d" % middle(n)); time.sleep(2)
        add = next((n for n in nodes() if re.match(r"(Add|Done|Select)", n.get("text", ""))), None)
        if add is not None: shell("input tap %d %d" % middle(add)); time.sleep(2)
        find(tag="chosen"); home(); shell(f"am kill {APP}"); time.sleep(2); launch(); time.sleep(3); find(tag="chosen"); picture("27-still-chosen"); say("Late sun"); time.sleep(3); picture("28-waits"); home(); shell(f"am kill {APP}")
    finally: shell("cmd connectivity airplane-mode disable")
    got = other.waits_for(room["id"], "Late sun", 120); assert len(got) == 1 and len(got[0]["files"]) == 1, got; launch(); time.sleep(5); picture("29-went")


@step("signed out: nothing rings and nothing stands")
def _():
    to_list(); home(); room["other"].say(room["direct"], "The last one"); assert rings("The last one") is not None; time.sleep(8); launch(); to_list(); tap(tag="companies"); tap(contains="Sign out"); find(contains="are lost"); shell("input tap %d %d" % middle([n for n in nodes() if n.get("text") == "Sign out"][-1])); find(tag="address"); time.sleep(3)
    assert not standing(), list(standing()); room["other"].say(room["direct"], "You are gone"); assert rings("You are gone", seconds=10) is None
    left = shell(f"find /data/data/{APP}/files/savy -type f").split(); assert not [f for f in left if "room" in f or "rings" in f or "/out/" in f], left; return str(left)


@step("no crash")
def _():
    log = adb("logcat", "-d", "-v", "time")
    with open(f"{OUT}/app.log", "w") as f: f.write(clean("\n".join(l for l in log.splitlines() if re.search(r"SavyPush|AndroidRuntime|im\.savy\.app", l))[-200000:]))
    assert "FATAL EXCEPTION" not in log or APP not in log.split("FATAL EXCEPTION", 1)[1][:400], log.split("FATAL EXCEPTION", 1)[1][:1500]
    return f"unnamed {unnamed}, small {small}"


done()
