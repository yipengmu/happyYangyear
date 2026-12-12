#!/usr/bin/env python3
"""Emulator-only winter opening, wear, reset and restart; never clears app data."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from android_import_smoke import shell, tap, state, current, screenshot


def tree():
    # Use an isolated dump file and tolerate a briefly unavailable automation service.
    for _ in range(5):
        try:
            shell("uiautomator", "dump", "/sdcard/yang-winter-ui.xml")
            return ET.fromstring(shell("cat", "/sdcard/yang-winter-ui.xml"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(.7)
    raise AssertionError("Winter UI automation service unavailable; run with exclusive emulator access")


def described(prefix):
    return next((n for n in tree().iter("node")
                 if n.get("content-desc", "").startswith(prefix)), None)


def wait_for(prefix):
    for _ in range(8):
        found = described(prefix)
        if found is not None:
            return found
        time.sleep(.5)
    raise AssertionError("Missing accessible state: " + prefix)


def click(n):
    assert n is not None, "Missing accessible control"
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(.5)


def main():
    shell("am", "force-stop", "com.happyyangyear")
    shell("am", "start", "-W", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(1)
    before = state()
    click(wait_for("可怜小羊羔，"))
    for original in before["participants"]:
        retained = next(p for p in state()["participants"] if p["id"] == original["id"])
        for group in ("outfits", "photos", "ideas"):
            assert retained[group] == original[group], "Reset must retain " + group
        if original["selectedPhoto"]:
            assert retained == original, "Completed work must remain unchanged"
    assert current()["selectedOutfit"] == ""
    wait_for("雪地里等待新衣的白毛小羊")
    screenshot("winter-opening.png")
    opening = state()
    click(wait_for("可怜小羊羔，"))
    assert state() == opening, "Repeated reset must be idempotent"
    tap("挑一件新衣")
    click(wait_for("小恐龙探险家，"))
    tap("就穿这件新衣")
    assert current()["selectedOutfit"]
    wait_for("穿着所选新衣的小羊")
    screenshot("winter-dressed-newyear.png")
    outfits = current()["outfits"]
    click(wait_for("可怜小羊羔，"))
    assert current()["outfits"] == outfits and current()["selectedOutfit"] == ""
    shell("am", "force-stop", "com.happyyangyear")
    shell("am", "start", "-W", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(1)
    assert current()["selectedOutfit"] == ""
    wait_for("雪地里等待新衣的白毛小羊")
    screenshot("winter-reset-restarted.png")
    print("PASS winter opening, wear-to-newyear, reset retention, repeated reset and restart")


if __name__ == "__main__":
    main()
