#!/usr/bin/env python3
"""Emulator-only local-folder and sequential-work smoke. Never clears existing data."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ADB = str(Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk"))) / "platform-tools/adb")
DEVICE = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
if not DEVICE.startswith("emulator-"):
    raise SystemExit("Local import smoke is restricted to emulators.")


def adb(*args, binary=False):
    return subprocess.check_output([ADB, "-s", DEVICE, *args], text=not binary)


def shell(*args):
    return adb("shell", *args)


def tree():
    for _ in range(3):
        shell("rm", "-f", "/sdcard/yang-import-ui.xml")
        shell("uiautomator", "dump", "/sdcard/yang-import-ui.xml")
        try:
            return ET.fromstring(shell("cat", "/sdcard/yang-import-ui.xml"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(.5)
    raise AssertionError("No fresh accessibility tree")


def node(text):
    return next((n for n in tree().iter("node") if n.get("text") == text), None)


def tap(text, scroll=False):
    for _ in range(6 if scroll else 1):
        found = node(text)
        if found is not None:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", found.get("bounds")))
            shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(.5)
            return
        shell("input", "swipe", "540", "1950", "540", "900", "200")
    raise AssertionError("Missing UI: " + text)


def state():
    return json.loads(shell("run-as", "com.happyyangyear", "cat", "files/activity/activity.json"))


def current():
    data = state()
    return data["participants"][data["current"]]


def screenshot(name):
    (ROOT / "artifacts" / name).write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def pick_folder():
    tap("挑一件新衣", scroll=True)
    tap("从文件夹导入新衣")
    if node("YangImportSmoke") is None:
        tap("Documents")
        tap("YangImportSmoke")
    elif node("Documents") is not None:
        tap("YangImportSmoke")
    tap("USE THIS FOLDER")
    if node("ALLOW") is not None:
        tap("ALLOW")
    assert node("导入 4 张新衣图片？") is not None


def wait_import():
    for _ in range(15):
        if node("导入完成") is not None:
            return
        time.sleep(.4)
    raise AssertionError("Import did not finish")


def main():
    folder = "/sdcard/Documents/YangImportSmoke"
    shell("mkdir", "-p", folder)
    for source, name in [("app/src/main/assets/art/sheep-red.png", "01-red.png"),
                         ("app/src/main/assets/art/sheep-blue.png", "02-blue.png"),
                         ("app/src/main/assets/art/sheep-red.png", "03-duplicate.png"),
                         ("README.md", "04-broken.png"), ("README.md", "ignore.txt")]:
        adb("push", str(ROOT / source), folder + "/" + name)
    shell("am", "force-stop", "com.google.android.documentsui")
    shell("am", "force-stop", "com.happyyangyear")
    shell("am", "start", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(1)
    visible = " ".join(n.get("text", "") for n in tree().iter("node"))
    assert all(word not in visible for word in ("换一位", "小小设计师", "生成我的新衣"))
    before = state()
    pick_folder()
    tap("取消")
    assert state() == before
    print("PASS folder cancellation creates no empty work", flush=True)
    pick_folder()
    tap("开始导入")
    wait_import()
    first = current()
    old = before["participants"][before["current"]]
    added = len(first["outfits"]) - (0 if old["selectedPhoto"] else len(old["outfits"]))
    assert 0 <= added <= 2
    assert node(f"新增 {added} 张，重复 {3 - added} 张，无法读取 1 张。") is not None
    if old["selectedPhoto"]:
        assert len(state()["participants"]) == len(before["participants"]) + 1
        assert state()["participants"][:-1] == before["participants"]
    else:
        assert len(state()["participants"]) == len(before["participants"])
    assert first["selectedOutfit"] == ("" if old["selectedPhoto"] else old["selectedOutfit"])
    tap("稍后挑选")
    pick_folder()
    tap("开始导入")
    wait_import()
    assert node("新增 0 张，重复 3 张，无法读取 1 张。") is not None
    assert current() == first
    tap("挑选新衣")
    for _ in range(8):
        labels = [n.get("text", "") for n in tree().iter("node")]
        match = next((t for t in labels if "01-red.png" in t), None)
        if match:
            tap(match)
            break
        shell("input", "swipe", "540", "1500", "540", "750", "250")
    else:
        raise AssertionError("Imported image card is missing")
    tap("就穿这件新衣")
    first = current()
    outfit = next(o for o in first["outfits"] if o["id"] == first["selectedOutfit"])
    assert outfit["source"] == "import" and outfit["name"] == "01-red.png"
    shell("run-as", "com.happyyangyear", "test", "-s", "files/activity/" + outfit["path"])
    shell("test", "-s", folder + "/01-red.png")
    screenshot("local-import-workshop.png")
    print("PASS real system-folder batch import, duplicate/corrupt reporting and explicit outfit selection", flush=True)
    shell("pm", "grant", "com.happyyangyear", "android.permission.CAMERA")
    tap("02  一起大笑")
    time.sleep(2)
    tap("拍下笑脸", scroll=True)
    time.sleep(2)
    if node("就选这张") is not None:
        tap("就选这张")
    assert current()["selectedPhoto"]
    completed = current()
    photo = next(p for p in completed["photos"] if p["id"] == completed["selectedPhoto"])
    assert photo["outfitId"] == outfit["id"] and photo["captureDate"]
    tap("03  作品收集")
    for _ in range(3):
        shell("input", "swipe", "540", "800", "540", "1900", "200")
    for _ in range(16):
        grouped = [n.get("text", "") for n in tree().iter("node")]
        if any(t.startswith(photo["captureDate"] + " · ") and t.endswith(" 份作品") for t in grouped):
            break
        shell("input", "swipe", "540", "1600", "540", "1200", "600")
    else:
        raise AssertionError("Missing capture-day group")
    screenshot("local-import-daily-album.png")
    assert node("制作新年纪念照") is None
    count = len(state()["participants"])
    tap("01  想象工坊")
    pick_folder()
    tap("开始导入")
    wait_import()
    assert len(state()["participants"]) == count + 1
    assert current()["selectedPhoto"] == "" and current()["selectedOutfit"] == ""
    assert next(p for p in state()["participants"] if p["id"] == completed["id"]) == completed
    tap("稍后挑选")
    second = current()
    shell("am", "force-stop", "com.happyyangyear")
    shell("am", "start", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(1)
    assert current() == second
    print("PASS camera ownership, capture-day group, automatic next work, prior-work preservation and restart", flush=True)


if __name__ == "__main__":
    main()
