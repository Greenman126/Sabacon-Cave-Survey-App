#!/usr/bin/env python3
"""Times the app on a running Android (an emulator or a device seen by adb).

  measure.py <surveys folder> <name>=<apk> [<name>=<apk> ...] [--shots <folder>]

Each APK is installed over the one before, as a person updates it, and used the same way: started cold, a survey
opened, the list flung, the plot dragged, the sketch drawn on and moved. For each step it prints how long the
app's own thread took for a frame (the part that code can change; drawing on an emulator says little), and how
long the slowest frame was, which is what a tap on a button waits for.
"""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

APP = "cavesurvey.app"

def adb(*a, out=True):
    r = subprocess.run(["adb", *a], capture_output=True)
    return r.stdout.decode(errors="replace") if out else r.stdout

def sh(c): return adb("shell", c)

def screen():
    for _ in range(6):
        sh("uiautomator dump /sdcard/ui.xml")
        x = adb("exec-out", "cat", "/sdcard/ui.xml")
        try: return list(ET.fromstring(x[x.index("<?xml"):x.rindex(">") + 1]).iter("node"))
        except (ValueError, ET.ParseError): time.sleep(1)
    return []

def find(name):
    """The middle of what shows [name], as its words or its description."""
    for n in screen():
        if name in (n.get("text"), n.get("content-desc")):
            l, t, r, b = map(int, re.findall(r"-?\d+", n.get("bounds")))
            return (l + r) // 2, (t + b) // 2
    return None

def frames():
    """Milliseconds the app's thread worked on each frame since the last reset."""
    out, head = [], None
    for line in sh(f"dumpsys gfxinfo {APP} framestats").splitlines():
        if line.startswith("Flags,"): head = line.strip(",").split(","); continue
        if head and re.match(r"^\d+,", line):
            v = dict(zip(head, line.strip(",").split(",")))
            try: out.append((int(v["SyncQueued"]) - int(v["HandleInputStart"])) / 1e6)
            except (KeyError, ValueError): pass
        elif head and not line.strip(): head = None
    return [f for f in out if 0 <= f < 20000]

def step(build, name, act, wait=1.5):
    sh(f"dumpsys gfxinfo {APP} reset")
    act(); time.sleep(wait)
    f = sorted(frames())
    if not f: print(f"SPEED {build:12} {name:28} no frames"); return
    print(f"SPEED {build:12} {name:28} frames {len(f):4}  middle {f[len(f)//2]:7.1f}  slow tenth {f[int(len(f)*.9)]:7.1f}  slowest {f[-1]:7.1f} ms", flush=True)

def main():
    args = sys.argv[1:]
    shots = None
    if "--shots" in args: i = args.index("--shots"); shots = args[i + 1]; del args[i:i + 2]
    surveys, apks = args[0], [a.split("=", 1) for a in args[1:]]
    w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
    def tap(p): sh(f"input tap {p[0]} {p[1]}")
    def drag(x1, y1, x2, y2, ms): sh(f"input swipe {int(x1*w)} {int(y1*h)} {int(x2*w)} {int(y2*h)} {ms}")
    def flings():
        for k in range(6): drag(.5, .7 if k % 2 else .35, .5, .35 if k % 2 else .7, 120); time.sleep(.5)
    def drags():
        for k in range(4): drag(.3, .4, .7, .6, 700); drag(.7, .6, .3, .4, 700)
    sh("mkdir -p /sdcard/Documents/CaveSurvey"); adb("push", surveys + "/.", "/sdcard/Documents/CaveSurvey/")
    for build, apk in apks:
        compiled = apk.endswith("+compiled"); apk = apk.replace("+compiled", "")
        said = adb("install", "-r", apk); print(f"{build}: install {said.strip()}")
        sh(f"appops set {APP} MANAGE_EXTERNAL_STORAGE allow")
        if compiled:  # As Android does by itself on a charger, usually the first night.
            sh(f"am start -W -n {APP}/.MainActivity"); time.sleep(15); sh(f"am force-stop {APP}")
            print(f"{build}: compile {sh(f'cmd package compile -m speed-profile -f {APP}').strip()}")
        times = []
        for _ in range(6):
            sh(f"am force-stop {APP}"); time.sleep(1)
            m = re.search(r"TotalTime: (\d+)", sh(f"am start -W -n {APP}/.MainActivity")); times.append(int(m.group(1)) if m else -1)
            time.sleep(3)
        print(f"SPEED {build:12} cold start, first frame        {sorted(times)[len(times)//2]} ms {times}", flush=True)
        def go(name, label, wait=3):
            p = find(name)
            if p is None: print(f"SPEED {build:12} {label}: {name} isn't on the screen: {[n.get('text') or n.get('content-desc') for n in screen() if n.get('text') or n.get('content-desc')][:40]}"); return
            step(build, label, lambda: tap(p), wait)
            if shots: open(f"{shots}/{build}-{label.replace(' ', '-')}.png", "wb").write(adb("exec-out", "screencap", "-p", out=False))
        go("Speed test", "open the survey")
        step(build, "fling the list", flings)
        go("Plot", "to the plot"); step(build, "drag the plot", drags)
        go("Sketch", "to the sketch"); step(build, "draw on the sketch", drags)
        go("Move", "pick Move", 1); step(build, "move the sketch", drags)
        go("Shots", "back to the shots"); go("Plot", "to the plot again"); go("Sketch", "to the sketch again"); go("Stats", "to the stats"); go("Shots", "to the shots again")
        print("crash:", sh(f"logcat -d -b crash | tail -25").strip() or "none")

main()
