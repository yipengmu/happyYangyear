"""Build material-aware masks from versioned SVG guides and original asset pixels.

Run: uv run --with pillow --with numpy --with opencv-python-headless python tools/build_outfit_masks.py
Guides define part membership; source alpha/material colors supply the actual edge.
"""
from pathlib import Path
import xml.etree.ElementTree as ET
import hashlib
import json
import cv2
import numpy as np
from PIL import Image

ROOT=Path(__file__).resolve().parents[1]
ART=ROOT/'app/src/main/assets/art'
OUT=ART/'masks'
OUT.mkdir(exist_ok=True)
manifest={}
def ramp(x,lo,hi):return np.clip((x-lo)/(hi-lo),0,1)
for name in ('white','red','blue'):
    source=ART/f'sheep-{name}.png'
    image=np.array(Image.open(source).convert('RGBA'))
    rgb=image[:,:,:3].astype(np.float32)/255
    alpha=image[:,:,3].astype(np.float32)/255
    height,width=alpha.shape
    guide=ET.parse(ROOT/f'tools/mask-guides/sheep-{name}.svg').getroot()
    points=guide.find('{http://www.w3.org/2000/svg}polygon').attrib['points']
    points=np.array([list(map(float,p.split(','))) for p in points.split()],np.float32)
    points*=np.array([width/1199,height/1312],np.float32)
    region=np.zeros((height,width),np.uint8)
    cv2.fillPoly(region,[points.astype(np.int32)],255)
    lum=cv2.cvtColor(rgb,cv2.COLOR_RGB2GRAY)
    hsv=cv2.cvtColor(rgb,cv2.COLOR_RGB2HSV)
    if name=='white':
        material=ramp(lum,.49,.61) # cream wool, not the brown hooves
    elif name=='red':
        material=ramp(rgb[:,:,0]/np.maximum(rgb[:,:,1],.01),1.7,2.12)*ramp(hsv[:,:,1],.38,.55)*(1-ramp(hsv[:,:,0],18,23))
    else:
        material=ramp(hsv[:,:,0],195,220)*(1-ramp(hsv[:,:,0],275,290))*ramp(hsv[:,:,1],.12,.25)
    allowed=(region>0)&(alpha>.88)&(material>.45)
    if name!='white':
        # Close fabric-grain pinholes without replacing the larger embroidery/trim regions.
        allowed=cv2.morphologyEx(allowed.astype(np.uint8),cv2.MORPH_CLOSE,
            cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(9,9))).astype(bool)
        allowed&=(region>0)&(alpha>.88)
    # Keep a narrow original-material rim. Feather inward, never into protected parts.
    distance=cv2.distanceTransform(allowed.astype(np.uint8),cv2.DIST_L2,5)
    matte=ramp(distance,2,6)
    mask=np.rint(matte*255).astype(np.uint8)
    rgba_mask=Image.new('RGBA',(width,height),(255,255,255,0))
    rgba_mask.putalpha(Image.fromarray(mask));rgba_mask.save(OUT/f'sheep-{name}-mask.png')
    smooth=cv2.GaussianBlur(lum,(0,0),7)
    shade=np.clip(lum/np.maximum(smooth,.03)*.9,.64,1)
    Image.fromarray(np.rint(shade*255).astype(np.uint8)).save(OUT/f'sheep-{name}-shade.png')
    manifest[name]={'source_sha256':hashlib.sha256(source.read_bytes()).hexdigest(),'size':[width,height],
                    'mask_pixels':int((mask>0).sum()),'method':'svg-part-guide + source-alpha/material + inward-feather'}
    if name=='white':assert mask[990,335]>200, 'Regression: body side must be covered'
    assert np.all(mask[alpha<.88]==0)
    assert not np.any(mask[:500]),'Head must stay protected'
    assert not np.any(mask[1200:]),'Feet must stay protected'
(OUT/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
print(json.dumps(manifest,indent=2))
