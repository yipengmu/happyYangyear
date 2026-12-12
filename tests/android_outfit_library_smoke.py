#!/usr/bin/env python3
"""Real emulator wardrobe flow. Keeps existing work and exercises explicit selections."""
from android_import_smoke import shell, tree, node, tap, state, current, screenshot
import re
import time


def card(name):
    for _ in range(5):
        found = next((n for n in tree().iter('node')
                      if n.get('content-desc', '').startswith(name + '，')), None)
        if found is not None:
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', found.get('bounds')))
            shell('input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
            time.sleep(.7)
            return
        shell('input', 'swipe', '540', '1500', '540', '750', '250')
    raise AssertionError('Missing image card: ' + name)


def main():
    shell('am', 'force-stop', 'com.happyyangyear')
    shell('am', 'start', '-n', 'com.happyyangyear/.MainActivity')
    time.sleep(1)
    before = state()
    tap('挑一件新衣', scroll=True)
    assert node('小羊的新衣橱') is not None
    assert node('8 套主题新衣 · 点图片试试看') is not None
    assert any(n.get('class') == 'android.widget.GridView' for n in tree().iter('node'))
    screenshot('outfit-library-grid.png')
    card('小恐龙探险家')
    assert node('就穿这件新衣') is not None
    screenshot('outfit-library-preview.png')
    tap('再看看')
    tap('返回')
    assert state() == before, 'browse and preview cancellation must not mutate work'
    print('PASS image grid and preview cancellation preserve complete saved state', flush=True)
    tap('挑一件新衣', scroll=True)
    card('星际小宇航员')
    tap('就穿这件新衣')
    chosen = current()
    worn = next(o for o in chosen['outfits'] if o['id'] == chosen['selectedOutfit'])
    assert worn['templateId'] == 'space' and worn['path'] == 'art/outfits/space.png'
    assert worn['rig']['lx'] != .397, 'use template-owned anchors'
    old = before['participants'][before['current']]
    if old['selectedPhoto']:
        assert len(state()['participants']) == len(before['participants']) + 1
        assert state()['participants'][:-1] == before['participants']
    tap('挑一件新衣', scroll=True)
    assert any(n.get('content-desc') == '星际小宇航员，正在穿' for n in tree().iter('node'))
    tap('我的新衣')
    card('星际小宇航员')
    tap('再看看')
    tap('返回')
    assert current() == chosen
    tap('挑一件新衣', scroll=True)
    card('星际小宇航员')
    tap('就穿这件新衣')
    assert current() == chosen, 'reselecting a template must not create duplicate outfits'
    tap('挑一件新衣', scroll=True)
    card('勇气小超人')
    tap('就穿这件新衣')
    assert next(o for o in current()['outfits'] if o['id'] == current()['selectedOutfit'])['templateId'] == 'hero'
    final = current()
    screenshot('outfit-library-worn.png')
    shell('am', 'force-stop', 'com.happyyangyear')
    shell('am', 'start', '-n', 'com.happyyangyear/.MainActivity')
    time.sleep(1)
    assert current() == final
    print('PASS selection, prior-work preservation, selected badge, saved images, deduplication, scrolling and restart', flush=True)


if __name__ == '__main__':
    main()
