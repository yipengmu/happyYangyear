"""Cold-launch the installed app and ensure its activity survives startup."""
import os
import subprocess
import sys
import time

adb = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
serial = sys.argv[1]
def run(*args):
    return subprocess.run([adb, "-s", serial, *args], text=True, capture_output=True)

for attempt in range(3):
    run("shell", "am", "force-stop", "com.happyyangyear")
    launch = run("shell", "am", "start", "-W", "-n", "com.happyyangyear/.MainActivity")
    time.sleep(3)
    pid = run("shell", "pidof", "com.happyyangyear").stdout.strip()
    activities = run("shell", "dumpsys", "activity", "activities").stdout
    resumed = any("com.happyyangyear/.MainActivity" in line and "ResumedActivity" in line for line in activities.splitlines())
    if launch.returncode or not pid or not resumed:
        print(f"FAIL cold launch {attempt+1}: pid={pid!r}, resumed={resumed}")
        print(launch.stdout)
        crash = run("logcat", "-d", "-b", "crash", "-t", "70").stdout
        print(crash)
        sys.exit(1)
    print(f"PASS cold launch {attempt+1}: pid={pid}, MainActivity resumed")
