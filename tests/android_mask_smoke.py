"""Choose a reference through the simplified gallery entry; preserve older outfit media."""
import time
from android_album_smoke import shell, state, tap, find, screenshot, tree, touch, pick_pattern

shell('input','keyevent','4')
shell('am','force-stop','com.happyyangyear')
shell('am','start','-W','-n','com.happyyangyear/.MainActivity')
time.sleep(.5)
before=state()
candidate=next(p for p in before['participants'] if any(o['source']=='album_pattern' and o['id']==p['selectedOutfit'] for o in p['outfits']))
tap('换一位')
for _ in range(8):
    option=next((n for n in tree().iter('node') if n.get('text','').startswith(candidate['id']+'  ')),None)
    if option is not None:touch(option);break
    shell('input','swipe','540','600','540','1800','300')
else:raise AssertionError('Saved album participant not found')
before=state();owner=before['current'];person=before['participants'][owner]
old=next(o for o in person['outfits'] if o['id']==person['selectedOutfit'])
assert old['source']=='album_pattern','Select a previously saved album outfit before running this emulator-only check'
tap('01  想象工坊')
pick_pattern()
for _ in range(4):
    if find('就穿这件新衣') is not None:break
else:raise AssertionError('Preview failed to load')
assert state()==before
screenshot('android-refined-mask-preview.png')
tap('就穿这件新衣')
for _ in range(40):
    after=state();person=after['participants'][owner]
    if person['selectedOutfit']!=old['id']:break
    time.sleep(.2)
else:raise AssertionError('New mask result did not save')
new=next(o for o in person['outfits'] if o['id']==person['selectedOutfit'])
assert new['maskVersion']==1 and new['baseAsset']==old['baseAsset']
assert any(o['id']==old['id'] for o in person['outfits'])
for path in (old['path'],old['referencePath'],new['path'],new['referencePath']):
    shell('run-as','com.happyyangyear','test','-s','files/activity/'+path)
assert person['photos']==before['participants'][owner]['photos']
tap('02  一起大笑')
assert find('拍下笑脸') is not None or find('开启相机') is not None
shell('am','force-stop','com.happyyangyear')
shell('am','start','-W','-n','com.happyyangyear/.MainActivity')
assert state()['participants'][owner]['selectedOutfit']==new['id']
print('OK: saved reference re-previewed; maskVersion=1; old artwork/reference/photos preserved; same outfit interaction and restart passed.',flush=True)
