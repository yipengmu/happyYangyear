#!/usr/bin/env python3
"""Emulator-only live camera/layout/capture regression. Uses an upright single-face JPEG.

Adds one temporary work, removes its photos/caches, and restores the original selection.
Real VIDEO face detection and face-region pixels are checked separately by LocalVerification.
"""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ADB = str(Path(os.environ.get('ANDROID_HOME', str(Path.home() / 'Library/Android/sdk'))) / 'platform-tools/adb')
DEVICE, FIXTURE = sys.argv[1:3]
if not DEVICE.startswith('emulator-'):
    raise SystemExit('This test only operates on emulators.')


def adb(*args, data=None):
    return subprocess.check_output([ADB, '-s', DEVICE, *args], input=data)


def shell(*args):
    return adb('shell', *args).decode()


def read_state():
    return json.loads(adb('exec-out', 'run-as', 'com.happyyangyear', 'cat', 'files/activity/activity.json'))


def write(path, data):
    return adb('exec-in', 'run-as', 'com.happyyangyear', 'sh', '-c', 'cat > ' + path, data=data)


def save_state(state):
    write('files/activity/activity.json', json.dumps(state, ensure_ascii=False).encode())


def find(value, attr='text'):
    dumped = shell('uiautomator', 'dump', '/sdcard/yang-live-ui.xml')
    if 'dumped to' not in dumped:
        return None
    nodes = ET.fromstring(shell('cat', '/sdcard/yang-live-ui.xml'))
    return next((n for n in nodes.iter('node') if n.get(attr) == value), None)


def wait(value, attr='text'):
    for _ in range(12):
        n = find(value, attr)
        if n is not None:
            return n
        time.sleep(.3)
    raise AssertionError('UI did not show ' + value)


def tap(value, scroll=False):
    for _ in range(6 if scroll else 3):
        n = find(value)
        if n is not None:
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
            shell('input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
            time.sleep(.4)
            return
        if scroll:
            shell('input', 'swipe', '540', '1900', '540', '900', '250')
        else:
            time.sleep(.3)
    raise AssertionError('Cannot tap ' + value)


def camera_active():
    dump = shell('dumpsys', 'media.camera')
    active = dump.split('Active Camera Clients:', 1)[1].split('Allowed user IDs:', 1)[0]
    return 'com.happyyangyear' in active


def wait_camera(active):
    deadline = time.monotonic() + 8
    while time.monotonic() < deadline:
        if camera_active() == active:
            return
        time.sleep(.2)
    raise AssertionError('Camera active state did not become ' + str(active))


def screenshot(name):
    (ROOT / 'artifacts' / name).write_bytes(adb('exec-out', 'screencap', '-p'))


def assert_compact(primary, secondary):
    shell('uiautomator', 'dump', '/sdcard/yang-live-ui.xml')
    nodes = list(ET.fromstring(shell('cat', '/sdcard/yang-live-ui.xml')).iter('node'))
    node = lambda value: next(n for n in nodes if n.get('text') == value)
    bounds = lambda n: list(map(int, re.findall(r'\d+', n.get('bounds'))))
    left, right = bounds(node(primary)), bounds(node(secondary))
    nav = bounds(node('02  一起大笑'))
    assert left[1] == right[1] and left[2] <= right[0], 'actions share one row'
    assert left[3] <= nav[1] and right[3] <= nav[1], 'both actions visible above navigation'
    scene = bounds(next(n for n in nodes if n.get('content-desc') == '小羊互动预览'))
    assert abs((scene[3] - scene[1]) / (scene[2] - scene[0]) - 1.2) < .01, 'preview stays 5:6'
    assert not any(n.get('text') == '拍照笑脸' for n in nodes), 'legacy mode removed'
    assert not any(n.get('class') == 'android.widget.ScrollView' and n.get('scrollable') == 'true'
                   for n in nodes), 'normal font / phone viewport fits without scrolling'


def current_work():
    return next(w for w in read_state()['participants'] if w['id'] == work_id)


def restart(wait_for_ui=True):
    shell('am', 'force-stop', 'com.happyyangyear')
    shell('am', 'start', '-n', 'com.happyyangyear/.MainActivity')
    if wait_for_ui:
        wait('02  一起大笑')
        time.sleep(.8)


shell('am', 'force-stop', 'com.happyyangyear')
initial = read_state()
previous_id = initial['participants'][initial['current']]['id']
work_id = 'live-smoke-' + uuid.uuid4().hex
photo_path = 'smile-' + work_id + '.jpg'
write('files/activity/' + photo_path, Path(FIXTURE).read_bytes())
work = {
    'id': work_id, 'nickname': '', 'creationDate': '2026-12-10', 'draft': '', 'ideas': [],
    'outfits': [{'id': 'sample', 'source': 'sample', 'path': 'art/sheep-blue.png',
                 'rig': {'lx': .397, 'ly': .294, 'rx': .605, 'ry': .294, 'mx': .5, 'my': .35}}],
    'photos': [{'id': 'original', 'path': photo_path, 'outfitId': 'sample', 'front': True,
                'createdAt': int(time.time()*1000), 'captureDate': '2026-12-10'}],
    'selectedOutfit': 'sample', 'selectedPhoto': 'original'
}
initial['participants'].append(work)
initial['current'] = len(initial['participants']) - 1
save_state(initial)
try:
    shell('pm', 'grant', 'com.happyyangyear', 'android.permission.CAMERA')
    restart()
    tap('02  一起大笑')
    wait('笑脸已合好，点击小照片可以更换')
    assert not camera_active()
    board = wait('主预览看板', 'content-desc').get('bounds')
    screenshot('shared-board-interaction.png')
    tap('01  想象工坊')
    assert wait('主预览看板', 'content-desc').get('bounds') == board, 'workshop board matches interaction'
    screenshot('shared-board-workshop.png')
    tap('03  作品收集')
    wait('保存 / 分享相框图片')
    assert wait('主预览看板', 'content-desc').get('bounds') == board, 'album board matches interaction'
    screenshot('shared-board-album.png')
    tap('02  一起大笑')
    wait('笑脸已合好，点击小照片可以更换')
    assert_compact('去看我的作品 →', '再拍一张')
    tap('再拍一张')
    tap('重新拍照')
    wait('前置相机取景', 'content-desc')
    assert camera_active()
    assert current_work()['selectedPhoto'] == 'original'
    assert_compact('拍下笑脸', '切换镜头')
    assert find('实时换脸的小羊', 'content-desc') is None, 'emulated room has no human face'
    screenshot('live-face-step2-camera.png')
    if os.environ.get('YANG_LAYOUT_ONLY') == '1':
        print('PASS identical 5:6 boards across all tabs; live controls visible without scrolling')
        raise SystemExit(0)
    tap('切换镜头')
    wait('后置相机取景', 'content-desc')
    tap('切换镜头')
    wait('前置相机取景', 'content-desc')
    tap('更多')
    tap('保留原照片')
    wait('笑脸已合好，点击小照片可以更换')
    assert not camera_active() and current_work()['selectedPhoto'] == 'original'
    screenshot('live-face-step2-photo.png')
    tap('再拍一张')
    tap('重新拍照')
    wait('前置相机取景', 'content-desc')
    shell('input', 'keyevent', 'HOME')
    wait_camera(False)
    shell('am', 'start', '-n', 'com.happyyangyear/.MainActivity')
    wait('前置相机取景', 'content-desc')
    assert camera_active()
    tap('01  想象工坊')
    assert not camera_active(), 'leaving Step2 must release camera'
    tap('02  一起大笑')
    wait('前置相机取景', 'content-desc')
    tap('拍下笑脸')
    wait('我的新年作品')
    assert find('笑脸照片，点击更换', 'content-desc') is None
    tap('02  一起大笑')
    wait('笑脸照片，点击更换', 'content-desc')
    assert not camera_active(), 'capture must freeze the photo and release camera'
    updated = current_work()
    assert updated['selectedPhoto'] != 'original'
    assert any(p['id'] == 'original' for p in updated['photos'])
    assert len(updated['photos']) == 2
    shot = next(p for p in updated['photos'] if p['id'] == updated['selectedPhoto'])
    assert shot['front'] and shot['outfitId'] == 'sample'
    restart()
    tap('02  一起大笑')
    wait('笑脸照片，点击更换', 'content-desc')
    assert not camera_active() and current_work()['selectedPhoto'] == shot['id']
    assert_compact('去看我的作品 →', '再拍一张')
    print('PASS live-only camera; identical 5:6 board bounds across all tabs; single-row actions fit without scrolling; front/rear switch; previous smile retention; background/tab camera release; capture freeze and restart persistence')
finally:
    shell('am', 'force-stop', 'com.happyyangyear')
    latest = read_state()
    removed = next((w for w in latest['participants'] if w['id'] == work_id), work)
    latest['participants'] = [w for w in latest['participants'] if w['id'] != work_id]
    latest['current'] = next((i for i, w in enumerate(latest['participants']) if w['id'] == previous_id), 0)
    save_state(latest)
    for photo in removed['photos']:
        shell('run-as', 'com.happyyangyear', 'rm', '-f', 'files/activity/' + photo['path'])
    shell('run-as', 'com.happyyangyear', 'rm', '-rf', 'cache/newyear-artwork')
    restart(wait_for_ui=False)
