"""How long the app takes to open and how evenly it draws, beside the version people have now: both on this one machine, for no two are equally quick."""
import re, statistics, sys, time, urllib.request
from phone import *
from other import Other

reachable()


def opened(times=7):
    took = []
    for _ in range(times + 1):
        shell(f"am force-stop {APP}"); time.sleep(1.5); took.append(int(re.search(r"TotalTime: (\d+)", shell(f"am start -W -n {APP}/.MainActivity")).group(1))); time.sleep(1)
    # The first one warms the machine up.
    return f"{statistics.median(took[1:]):.0f} ms {sorted(took[1:])}"


def drawn():
    said = shell(f"dumpsys gfxinfo {APP}"); of = lambda rx: (re.search(rx, said) or [None, "?"])[1]
    return f"{of(r'Total frames rendered: ([0-9]+)')} frames, janky {of(r'Janky frames: [0-9]+ .([0-9.]+%)')}, p50 {of(r'50th percentile: ([0-9]+ms)')}, p90 {of(r'90th percentile: ([0-9]+ms)')}"


long = {}


def smooth():
    """Ten times into a room and out, then a long talk read up and down: the frames of it, twice."""
    if not long:
        other = Other("sales"); long["name"] = f"Trial smooth {int(time.time()) % 100000}"; r = other.room(long["name"], [other.person("Marcus Vega")])
        for i in range(28): other.say(r, f"Line {i:03d}, with **a few** words more, see [the plan](https://example.com/plan)")
        time.sleep(8)
    to_list(); n = find(contains=long["name"]); x, y = middle(n); w, h = size(); out = []
    for _ in range(2):
        shell(f"dumpsys gfxinfo {APP} reset"); shell(f"for i in 1 2 3 4 5 6 7 8 9 10; do input tap {x} {y}; sleep 1.2; input keyevent 4; sleep 1.2; done"); out.append(f"in and out: {drawn()}")
        shell(f"input tap {x} {y}"); time.sleep(3); shell(f"dumpsys gfxinfo {APP} reset"); a, b = int(h * .3), int(h * .75)
        shell(f"for i in 1 2 3 4 5 6; do input swipe {w // 2} {a} {w // 2} {b} 250; sleep 0.8; done; for i in 1 2 3 4 5 6; do input swipe {w // 2} {b} {w // 2} {a} 250; sleep 0.8; done"); out.append(f"scroll: {drawn()}"); back(); time.sleep(1)
    return " / ".join(out)


def tried(name, apk, first):
    @step(name)
    def _():
        if first: install(apk); let_in()
        else: adb("uninstall", APP); said = adb("install", apk); assert "Success" in said, said
        launch(); find(tag="address"); said = [f"first screen {opened()}"]
        find(tag="address"); signs_in(); time.sleep(4); picture(f"{name}-list"); said.append(f"list {opened()}"); find(tag="rooms")
        # The emulator begins without the phone's animations; a phone in a pocket has them.
        for what in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): shell(f"settings put global {what} 1")
        said.append(f"list, with the phone's animations {opened()}"); find(tag="rooms"); said.append(smooth())
        for what in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): shell(f"settings put global {what} 0")
        return "; ".join(said)


newest = "/tmp/newest.apk"; urllib.request.urlretrieve("https://savy.im/app/savy.apk", newest)
tried("published", newest, True); tried("this one", sys.argv[1], False)
done()
