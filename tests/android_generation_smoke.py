#!/usr/bin/env python3
"""Emulator-only end-to-end test. Returns labeled MOCK fixtures; never calls Ark."""
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import threading
import time
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "server"))
from generation_server import Jobs, http_server

SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk")))
ADB = str(SDK / "platform-tools/adb")
DEVICE = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
if not DEVICE.startswith("emulator-"):
    raise SystemExit("This mock test is restricted to emulators.")


def adb(*args, data=None, binary=False):
    result = subprocess.run([ADB, "-s", DEVICE, *args], input=data,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    return result.stdout if binary else result.stdout.decode()


def shell(*args): return adb("shell", *args)


def tree():
    shell("uiautomator", "dump", "/sdcard/yang-generation-ui.xml")
    return ET.fromstring(shell("cat", "/sdcard/yang-generation-ui.xml"))


def tap_node(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(.5)


def tap(text, scroll=False):
    for _ in range(12 if scroll else 1):
        found = next((n for n in tree().iter("node") if n.get("text") == text), None)
        if found is not None:
            tap_node(found); return
        shell("input", "swipe", "540", "1900", "540", "850", "250")
    raise AssertionError("Missing UI: " + text)


def state(): return json.loads(shell("run-as", "com.happyyangyear", "cat", "files/activity/activity.json"))


def current():
    value = state(); return value["participants"][value["current"]]


def wait_result(kind, previous):
    for _ in range(40):
        matching = [j for j in state().get("generationJobs", []) if j["kind"] == kind and j["id"] not in previous]
        if matching:
            job = matching[-1]
            if job["status"] == "done": return job
            if job["status"] in ("failed", "unknown", "connection_error"):
                raise AssertionError("Mock job failed: " + job.get("message", ""))
        time.sleep(.5)
    raise AssertionError("Mock result timeout")


def main():
    shell("input", "keyevent", "4")
    shell("am", "force-stop", "com.happyyangyear")
    shell("am", "start", "-n", "com.happyyangyear/.MainActivity"); time.sleep(1)
    before = state()
    empty = next((p for p in before["participants"] if not p["draft"] and not p["outfits"] and not p["photos"]), None)
    if empty is None: raise SystemExit("No empty emulator participant; test will not overwrite a record.")
    original_connection = None
    try: original_connection = adb("exec-out", "run-as", "com.happyyangyear", "cat", "files/generation-connection.json", binary=True)
    except subprocess.CalledProcessError: pass
    calls = []
    fixture = (ROOT / "app/src/main/assets/art/sheep-blue.png").read_bytes()

    def gateway(model, request):
        calls.append((model, request))
        time.sleep(1)
        return fixture

    with tempfile.TemporaryDirectory(prefix="sheep-usb-mock-") as directory:
        jobs = Jobs(Path(directory), "TEST-MOCK-Lite", "TEST-MOCK-4.0", {"TEST-MOCK-Lite": 1, "TEST-MOCK-4.0": 10}, gateway)
        server = http_server(jobs, 0)
        worker = threading.Thread(target=server.serve_forever, daemon=True); worker.start()
        write_config = "run-as com.happyyangyear sh -c 'umask 077; cat > files/generation-connection.json'"
        try:
            adb("reverse", "tcp:8787", "tcp:" + str(server.server_address[1]))
            config = {"baseUrl": "http://127.0.0.1:8787", "token": jobs.token}
            adb("shell", write_config, data=json.dumps(config).encode())
            tap("换一位")
            tap(empty["id"] + "  第 " + str(int(empty["id"])) + " 位小小设计师  · 待拍照", scroll=True)
            tap("01  想象工坊")
            edit = next((n for n in tree().iter("node") if n.get("class") == "android.widget.EditText"), None)
            if edit is None:
                shell("input", "swipe", "540", "1900", "540", "850", "250")
                edit = next(n for n in tree().iter("node") if n.get("class") == "android.widget.EditText")
            tap_node(edit); shell("input", "text", "USB_MOCK_strawberry_wings")
            shell("input", "keyevent", "4")
            known = {j["id"] for j in state().get("generationJobs", [])}
            tap("生成我的新衣", scroll=True)
            job = wait_result("outfit", known)
            assert job["owner"] == empty["id"] and job["model"] == "TEST-MOCK-Lite"
            assert current()["selectedOutfit"] == ""
            tap("就穿这件", scroll=True); tap("就穿这件")
            person = current(); selected = next(o for o in person["outfits"] if o["id"] == person["selectedOutfit"])
            assert selected["source"] == "seedream" and selected["ideaId"] == job["ideaId"]
            print("PASS real APK -> USB HTTP -> persisted mock task -> explicit outfit selection")
            # Verify regeneration consumes backup only after local primary cap, not on errors.
            (ROOT / "artifacts/mobile-workshop.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
            assert len(current()["ideas"]) == 1
            tap("生成我的新衣", scroll=True)
            second = wait_result("outfit", known | {job["id"]})
            assert second["model"] == "TEST-MOCK-4.0"
            assert current()["selectedOutfit"] == selected["id"]
            print("PASS Lite first, then configured 4.0, no automatic outfit replacement")
            shell("am", "force-stop", "com.happyyangyear")
            shell("am", "start", "-n", "com.happyyangyear/.MainActivity"); time.sleep(1)
            assert current()["selectedOutfit"] == selected["id"]
            tap("02  一起大笑")
            shell("pm", "grant", "com.happyyangyear", "android.permission.CAMERA")
            tap("01  想象工坊"); tap("02  一起大笑"); time.sleep(2)
            (ROOT / "artifacts/mobile-camera.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
            visible = " ".join(n.get("text", "") for n in tree().iter("node"))
            assert all(word not in visible for word in ("横屏", "排练", "P95", "USB", "标定"))
            tap("拍下笑脸", scroll=True); time.sleep(2); tap("就选这张")
            assert current()["selectedPhoto"]
            tap("03  作品收集")
            (ROOT / "artifacts/mobile-album.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
            previous = {j["id"] for j in state().get("generationJobs", [])}
            tap("制作新年纪念照", scroll=True); tap("开始制作")
            portrait = wait_result("portrait", previous)
            assert len(calls[-1][1]["images"]) == 2
            tap("查看纪念照", scroll=True); tap("确认为纪念照")
            assert current()["selectedPortrait"] == portrait["id"]
            tap("保存纪念照", scroll=True); time.sleep(2)
            names = shell("run-as", "com.happyyangyear", "ls", "cache/exports").splitlines()
            name = sorted(n for n in names if n.startswith("yang-card-"))[-1]
            image = adb("exec-out", "run-as", "com.happyyangyear", "cat", "cache/exports/" + name, binary=True)
            assert image.startswith(b"\xff\xd8")
            (ROOT / "artifacts/usb-mock-card.jpg").write_bytes(image)
            shell("input", "keyevent", "4")
            print("PASS two-reference portrait flow, explicit confirmation and framed JPEG export (MOCK image)")
            assert len(calls) == 3
            for p in state()["participants"]:
                if p["id"] != empty["id"]:
                    assert p == next(old for old in before["participants"] if old["id"] == p["id"])
            print("PASS no other participant changed; no cloud API or provider key used")
        finally:
            if original_connection is not None: adb("shell", write_config, data=original_connection)
            else: shell("run-as", "com.happyyangyear", "rm", "-f", "files/generation-connection.json")
            adb("reverse", "--remove", "tcp:8787")
            server.shutdown(); server.server_close(); worker.join(); jobs.close()
    print("OK USB mock smoke; clearly labeled rehearsal record retained on emulator.")


if __name__ == "__main__": main()
