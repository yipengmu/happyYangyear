#!/usr/bin/env python3
"""Pair the debug APK with a USB-only local backend without copying the Ark key."""
import json
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "server"))
from generation_server import device_token


def main():
    sdk = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk")))
    adb = str(sdk / "platform-tools/adb")
    if len(sys.argv) > 1:
        serial = sys.argv[1]
    else:
        devices = subprocess.check_output([adb, "devices"], text=True).splitlines()[1:]
        connected = [line.split()[0] for line in devices if "\tdevice" in line and not line.startswith("emulator-")]
        if len(connected) != 1:
            raise SystemExit("请连接并授权一台 USB 手机，或传入设备序列号。")
        serial = connected[0]
    prefix = [adb, "-s", serial]
    subprocess.run(prefix + ["shell", "run-as", "com.happyyangyear", "true"], check=True)
    subprocess.run(prefix + ["reverse", "tcp:8787", "tcp:8787"], check=True, stdout=subprocess.DEVNULL)
    config = {"baseUrl": "http://127.0.0.1:8787", "token": device_token(ROOT / "server/.state")}
    # The device token travels over stdin, never argv/logs. The provider key is absent.
    command = "run-as com.happyyangyear sh -c 'umask 077; mkdir -p files; cat > files/generation-connection.json.tmp && mv files/generation-connection.json.tmp files/generation-connection.json'"
    subprocess.run(prefix + ["shell", command], input=json.dumps(config).encode(),
                   stdout=subprocess.DEVNULL, check=True)
    print("USB 生图通道已配对；手机只收到本机地址和随机设备凭证，没有收到方舟 Key。")
    subprocess.run(prefix + ["shell", "am", "start", "-n", "com.happyyangyear/.MainActivity"],
                   stdout=subprocess.DEVNULL, check=True)


if __name__ == "__main__":
    main()
