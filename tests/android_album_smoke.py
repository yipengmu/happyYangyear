#!/usr/bin/env python3
"""Emulator-only album -> reference preview -> confirmed outfit verification.

Seed /sdcard/Pictures/SheepTest/album-pattern.png with a project-owned pattern first.
The test selects the newest photo; it does not open any other gallery media.
"""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk")))
DEVICE = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
if not DEVICE.startswith("emulator-"):
    raise SystemExit("Album smoke is restricted to emulators.")
ADB = [str(SDK / "platform-tools/adb"), "-s", DEVICE]

def shell(*args):
    return subprocess.check_output(ADB + ["shell", *args], text=True)

def tree():
    for _ in range(3):
        shell("rm", "-f", "/sdcard/yang-album-ui.xml")
        shell("uiautomator", "dump", "/sdcard/yang-album-ui.xml")
        try:
            return ET.fromstring(shell("cat", "/sdcard/yang-album-ui.xml"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(.5)
    raise AssertionError("No fresh UI tree")

def find(text):
    return next((n for n in tree().iter("node") if n.get("text") == text), None)

def touch(n):
    left, top, right, bottom = map(int, re.findall(r"\d+", n.get("bounds")))
    shell("input", "tap", str((left+right)//2), str((top+bottom)//2))
    time.sleep(.4)

def tap(text, scroll=False):
    for _ in range(6 if scroll else 1):
        n = find(text)
        if n is not None:
            touch(n)
            return
        shell("input", "swipe", "540", "1900", "540", "900", "350")
    raise AssertionError("Missing UI: " + text)

def state():
    return json.loads(shell("run-as", "com.happyyangyear", "cat", "files/activity/activity.json"))

def refs():
    return {f for f in shell("run-as", "com.happyyangyear", "ls", "files/activity").splitlines()
            if f.startswith("reference-")}

def screenshot(name):
    (ROOT/"artifacts"/name).write_bytes(subprocess.check_output(ADB+["exec-out", "screencap", "-p"]))

def pick_pattern():
    shell("touch", "/sdcard/Pictures/SheepTest/album-pattern.png")
    shell("am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d",
          "file:///sdcard/Pictures/SheepTest/album-pattern.png")
    tap("相册选花纹", scroll=True)
    photo = next(n for n in tree().iter("node") if n.get("content-desc", "").startswith("Photo taken on"))
    touch(photo)
    done = find("Done")
    if done is not None:
        touch(done)
    assert find("就穿这件新衣") is not None

def main():
    shell("am", "start", "-W", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(.5)
    before = state()
    owner = before["current"]
    if find("取消，不换衣") is None:
        tap("01  想象工坊")
        pick_pattern()
    pending = refs()
    tap("取消，不换衣")
    assert state() == before
    assert len(refs()) == len(pending)-1
    print("PASS cancel preserves previous outfit and removes temporary reference", flush=True)

    pick_pattern()
    assert state() == before
    tap("重复作为花纹")
    tap("重复作为花纹")
    screenshot("android-album-pattern-preview.png")
    tap("就穿这件新衣")
    for _ in range(40):
        after=state()
        if after["participants"][owner]["selectedOutfit"] != before["participants"][owner]["selectedOutfit"]:
            break
        time.sleep(.2)
    else:
        raise AssertionError("Confirmed outfit was not persisted within 8 seconds")
    person = after["participants"][owner]
    outfit = next(o for o in person["outfits"] if o["id"] == person["selectedOutfit"])
    assert outfit["source"] == "album_pattern" and outfit["repeatPattern"] is True
    assert outfit["renderMethod"] == "local_pattern"
    assert outfit["baseAsset"] and outfit["rig"]
    assert outfit["referencePath"] in refs()
    assert len(person["outfits"]) == len(before["participants"][owner]["outfits"])+1
    assert person["creationDate"] == before["participants"][owner]["creationDate"]
    assert person["photos"] == before["participants"][owner]["photos"]
    assert all(after["participants"][i] == p for i,p in enumerate(before["participants"]) if i != owner)
    shell("run-as", "com.happyyangyear", "test", "-s", "files/activity/"+outfit["path"])
    print("PASS reference and new outfit saved, original versions/photos/dates and other children preserved", flush=True)

    tap("02  一起大笑")
    assert find("拍下笑脸") is not None or find("开启相机") is not None
    assert find("标定眼睛和嘴巴，启用表情") is None
    screenshot("android-album-pattern-interaction.png")
    shell("am", "force-stop", "com.happyyangyear")
    shell("am", "start", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(.7)
    assert state()["participants"][owner]["selectedOutfit"] == outfit["id"]
    print("PASS same-outfit interaction and restart recovery", flush=True)
    print("OK album reference workflow", flush=True)

if __name__ == "__main__":
    main()
