#!/usr/bin/env python3
"""What the phone does in this round; whoever tests writes it anew. usage: steps.py <apk>"""
import json, os, re, statistics, subprocess, sys, time
from phone import *
from other import Other, SITE

room = {}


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


@step("installs and opens")
def _():
    said = adb("install", "-r", sys.argv[1]); assert "Success" in said, said
    # The browser's own welcome pages are not ours to try.
    print(adb("root")); time.sleep(3); adb("wait-for-device")
    shell("echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome; pm grant com.android.chrome android.permission.POST_NOTIFICATIONS")
    launch(); find(tag="address"); picture("01-first")


@step("a site without a CRM")
def _():
    write("address", "https://example.com/some/page"); tap(tag="continue"); find(tag="said", contains="There is no CRM at example.com"); picture("02-no-crm")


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


@step("signed out from the web, and in again")
def _():
    tap(tag="companies"); picture("14-companies"); tap(contains="Sign out"); picture("15-sure"); bottom = max((n for n in nodes() if n.get("text") == "Sign out"), key=lambda n: middle(n)[1]); shell("input tap %d %d" % middle(bottom)); find(tag="address"); picture("16-out")
    left = shell(f"find /data/data/{APP}/files -type f"); assert "room" not in left and "unsent" not in left, left


crash = [l for l in adb("logcat", "-d", "-b", "crash").splitlines() if APP in l]
results.append(("FAIL" if crash else "PASS") + f" no crash {crash[:5]}")
with open(f"{OUT}/app.log", "w") as f: f.write("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search(r"AndroidRuntime|im\.savy", l))[-40000:])
with open(f"{OUT}/result.txt", "w") as f: f.write("\n".join(results) + "\n")
done()
