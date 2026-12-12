#!/usr/bin/env python3
"""Opt-in UI smoke on an emulator only; leaves a clearly named rehearsal record.

Requires a running emulator with the debug APK installed. Never clears app data.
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
ADB = str(SDK / "platform-tools/adb")
DEVICE = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
if not DEVICE.startswith("emulator-"):
    raise SystemExit("UI smoke is restricted to emulators; test Huawei manually.")

def adb(*args, binary=False):
    return subprocess.check_output([ADB, "-s", DEVICE, *args], text=not binary)

def shell(*args):
    return adb("shell", *args)

def tree():
    for _ in range(3):
        shell("rm", "-f", "/sdcard/yang-ui.xml")
        shell("uiautomator", "dump", "/sdcard/yang-ui.xml")
        try:
            return ET.fromstring(shell("cat", "/sdcard/yang-ui.xml"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(.5)
    raise AssertionError("Could not read a fresh accessibility tree")

def node(text):
    return next((n for n in tree().iter("node") if n.get("text") == text), None)

def photo_node():
    return next((n for n in tree().iter("node")
                 if n.get("content-desc") == "笑脸照片，点击更换"), None)

def camera_active():
    dump = shell("dumpsys", "media.camera")
    active = dump.split("Active Camera Clients:", 1)[1].split("Allowed user IDs:", 1)[0]
    return "com.happyyangyear" in active

def tap_node(n):
    coords = list(map(int, re.findall(r"\d+", n.get("bounds"))))
    shell("input", "tap", str((coords[0]+coords[2])//2), str((coords[1]+coords[3])//2))
    time.sleep(.45)

def tap(text, scroll=False):
    for _ in range(6 if scroll else 1):
        n = node(text)
        if n is not None:
            tap_node(n)
            return
        shell("input", "swipe", "540", "1900", "540", "900", "350")
    raise AssertionError("UI text not found: " + text)

def screenshot(name):
    (ROOT/"artifacts"/name).write_bytes(adb("exec-out", "screencap", "-p", binary=True))

def state():
    return json.loads(shell("run-as", "com.happyyangyear", "cat", "files/activity/activity.json"))

shell("pm", "grant", "com.happyyangyear", "android.permission.CAMERA")
shell("am", "force-stop", "com.happyyangyear")
shell("am", "start", "-n", "com.happyyangyear/.MainActivity")
time.sleep(1)
assert node("换一位") is None
home = tree()
assert [n.get("text") for n in home.iter("node") if n.get("class") == "android.widget.Button"] == ["相册选花纹", "挑一件新衣"]
assert not any(n.get("class") == "android.widget.EditText" for n in home.iter("node"))
screenshot("mobile-workshop.png")
tap("挑一件新衣", scroll=True)
previous = state()
previous_selection = previous["participants"][previous["current"]]["selectedOutfit"]
for _ in range(5):
    sample = next((n for n in tree().iter("node") if n.get("content-desc", "").startswith("星星翅膀，")), None)
    if sample is not None:
        tap_node(sample)
        break
    shell("input", "swipe", "540", "1500", "540", "750", "250")
else:
    raise AssertionError("Missing star-wings image template")
tap("就穿这件新衣")
for _ in range(40):
    data = state()
    person = data["participants"][data["current"]]
    if person["selectedOutfit"] and next(o for o in person["outfits"] if o["id"] == person["selectedOutfit"])["path"] == "art/sheep-blue.png":
        break
    time.sleep(.25)
else:
    raise AssertionError("Sample outfit selection did not persist")
selected = next(o for o in person["outfits"] if o["id"] == person["selectedOutfit"])
assert selected["path"] == "art/sheep-blue.png"
tap("02  一起大笑")
time.sleep(2)
if photo_node() is not None:
    tap_node(photo_node())
    tap("重新拍照")
    time.sleep(2)
visible = " ".join(n.get("text", "") for n in tree().iter("node"))
assert all(word not in visible for word in ("横屏", "排练", "P95", "USB", "标定", "本地"))
# Rotation must stay portrait when the system is asked to rotate.
shell("settings", "put", "system", "accelerometer_rotation", "0")
shell("settings", "put", "system", "user_rotation", "1")
time.sleep(1)
assert tree().get("rotation") == "0"
shell("settings", "put", "system", "user_rotation", "0")
screenshot("mobile-camera.png")
before_photos = len(person["photos"])
tap("拍下笑脸", scroll=True)
time.sleep(2)
assert node("我的新年作品") is not None, "capture must open collection automatically"
assert photo_node() is None
assert not camera_active()
tap("02  一起大笑")
assert photo_node() is not None
assert node("小羊，跟着我笑") is not None
assert node("喜欢这张笑脸吗？") is None
assert not camera_active(), "camera must close after successful capture"
person = state()["participants"][data["current"]]
photo = next(p for p in person["photos"] if p["id"] == person["selectedPhoto"])
assert photo["outfitId"] == selected["id"]
assert len(person["photos"]) == before_photos + 1
assert photo["front"] is True
screenshot("mobile-smile-pip.png")
tap_node(photo_node())
assert node("要更换这张笑脸照片吗？") is not None
screenshot("mobile-smile-retake-confirm.png")
tap("保留照片")
assert photo_node() is not None and not camera_active()
assert state()["participants"][data["current"]]["selectedPhoto"] == photo["id"]
tap_node(photo_node())
tap("重新拍照")
time.sleep(2)
assert photo_node() is None and camera_active()
assert state()["participants"][data["current"]]["selectedPhoto"] == photo["id"]
# Make the app-private media folder read-only to exercise an actual JPEG save failure.
try:
    shell("run-as", "com.happyyangyear", "chmod", "500", "files/activity")
    tap("拍下笑脸")
    time.sleep(2)
    failed = state()["participants"][data["current"]]
    assert failed["selectedPhoto"] == photo["id"]
    assert len(failed["photos"]) == before_photos + 1
    assert node("拍下笑脸").get("enabled") == "true"
finally:
    shell("run-as", "com.happyyangyear", "chmod", "700", "files/activity")
tap("更多")
tap("保留原照片")
assert photo_node() is not None and not camera_active()
tap_node(photo_node())
tap("重新拍照")
time.sleep(2)
tap("拍下笑脸")
time.sleep(2)
replacement = state()["participants"][data["current"]]
assert replacement["selectedPhoto"] != photo["id"]
assert any(p["id"] == photo["id"] for p in replacement["photos"])
assert len(replacement["photos"]) == before_photos + 2
photo = next(p for p in replacement["photos"] if p["id"] == replacement["selectedPhoto"])
assert node("我的新年作品") is not None, "retake must open collection automatically"
screenshot("mobile-album.png")
shell("am", "force-stop", "com.happyyangyear")
shell("am", "start", "-n", "com.happyyangyear/.MainActivity")
time.sleep(1)
assert state()["participants"][data["current"]]["selectedOutfit"] == selected["id"]
assert state()["participants"][data["current"]]["selectedPhoto"] == photo["id"]
tap("02  一起大笑")
assert photo_node() is not None and not camera_active()
print("PASS portrait lock, automatic front camera, capture-to-photo, camera release, retake confirmation/cancel, original retention, replacement, album and restart persistence")
