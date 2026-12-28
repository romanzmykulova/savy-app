#!/usr/bin/env python3
"""What the phone does in this round; whoever tests writes it anew. usage: steps.py <apk>"""
import json, os, re, statistics, subprocess, sys, time, urllib.parse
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


address = {}


@step("Google gives a push address")
def _():
    print(adb("root")); time.sleep(3); adb("wait-for-device")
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


with open(f"{OUT}/app.log", "w") as f: f.write("\n".join(l for l in adb("logcat", "-d").splitlines() if re.search(r"SavyPush|AndroidRuntime|UnifiedPush|Embedded|im\.savy", l))[-40000:].replace(address.get("endpoint", "\0"), "<address>"))
done()
