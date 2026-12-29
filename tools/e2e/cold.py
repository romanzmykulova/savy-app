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
        shell(f"cmd package compile -m speed-profile -f {APP}"); said.append(f"list, compiled as a phone does it at night {opened()}"); return "; ".join(said)


newest = "/tmp/newest.apk"; urllib.request.urlretrieve("https://savy.im/app/savy.apk", newest)
tried("published", newest, True); tried("this one", sys.argv[1], False)
done()
