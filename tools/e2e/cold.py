"""How long the app takes to open, beside the version people have now: both on this one machine, for no two are equally quick."""
import re, statistics, sys, time, urllib.request
from phone import *

reachable()


def opened(times=7):
    took = []
    for _ in range(times + 1):
        shell(f"am force-stop {APP}"); time.sleep(1.5); took.append(int(re.search(r"TotalTime: (\d+)", shell(f"am start -W -n {APP}/.MainActivity")).group(1))); time.sleep(1)
    # The first one warms the machine up.
    return f"{statistics.median(took[1:]):.0f} ms {sorted(took[1:])}"


def tried(name, apk, first):
    @step(name)
    def _():
        if first: install(apk); let_in()
        else: adb("uninstall", APP); said = adb("install", apk); assert "Success" in said, said
        launch(); find(tag="address"); said = [f"first screen {opened()}"]
        find(tag="address"); signs_in(); time.sleep(4); picture(f"{name}-list"); said.append(f"list {opened()}"); find(tag="rooms")
        # The emulator begins without the phone's animations; a phone in a pocket has them.
        for what in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): shell(f"settings put global {what} 1")
        said.append(f"list, with the phone's animations {opened()}")
        for what in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): shell(f"settings put global {what} 0")
        return "; ".join(said)


newest = "/tmp/newest.apk"; urllib.request.urlretrieve("https://savy.im/app/savy.apk", newest)
tried("published", newest, True); tried("this one", sys.argv[1], False)
done()
