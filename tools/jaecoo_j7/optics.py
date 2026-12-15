"""Painted and emissive regions aligned to the source exterior UV atlas."""

from io import BytesIO

import numpy as np
from PIL import Image, ImageDraw


def png(image):
    data = BytesIO()
    image.save(data, format="PNG", optimize=True)
    return data.getvalue()


def texture(asset, name, image):
    doc = asset.doc
    source = len(doc["images"])
    doc["images"].append({
        "name":name, "mimeType":"image/png", "bufferView":asset.view(png(image)),
    })
    index = len(doc["textures"])
    doc["textures"].append({"name":name,"source":source,"sampler":0})
    return {"index":index}


def add_masks(asset):
    # Atlas positions are measured from the original 1024-square UV layout.
    # Design in normalized atlas coordinates to retain mip alignment.
    mask = Image.new("RGB",(1024,1024))
    paint = ImageDraw.Draw(mask)
    for left,right,top,bottom in ((.018,.294,.756,.818),(.315,.591,.758,.819)):
        width = right-left
        height = bottom-top
        def rect(x0,y0,x1,y1):
            paint.rounded_rectangle(tuple(round(c*1023) for c in
                (left+x0*width,top+y0*height,left+x1*width,top+y1*height)),radius=2,fill="white")
        rect(.32,.22,.68,.78)
        for start in (.06,.72):
            for dx,dy in ((0,.22),(.13,.22),(.065,.55),(.195,.55)):
                rect(start+dx,dy,start+dx+.064,dy+.20)
    drl = texture(asset,"J7_Front_LED_Mask",mask)
    return drl


def add_beam(asset, fog):
    tag = "Fog" if fog else "Head"
    material = asset.material(f"Mat_Pool_{tag}Beam",[.92,.96,1.0],0,.62,lamp=True)
    asset.materials[material].update(alphaMode="BLEND",doubleSided=True)
    # Soft trapezoid rendered with a single alpha-gradient material. The
    # projected footprint never affects vehicle/camera bounds in the app.
    pos, color, indices = [], [], []
    for side in (-1,1):
        start = len(pos)
        for x,width,intensity in ((2.29,.10,0),(2.65,.17,.24),(3.08,.31,.18),(3.58,.49,0)) if fog else (
                (2.30,.10,0),(2.81,.23,.25),(3.47,.34,.17),(4.54,.63,0)):
            center = side * (.61 + .15*(x-2.3))
            for w,f in ((-1,0),(-.48,1),(.48,1),(1,0)):
                pos.append((x,-.064 if fog else -.066,center+w*width))
                color.append((1,1,1,intensity*f))
        for row in range(3):
            for column in range(3):
                a = start+4*row+column
                indices.extend([(a,a+1,a+5),(a,a+5,a+4)])
    p = np.asarray(pos)
    attrs = {"POSITION":p,"NORMAL":np.tile((0,1,0),(len(pos),1)),"COLOR_0":np.asarray(color)}
    asset.mesh(f"Pool_{tag}Beam",[asset.primitive(attrs,np.asarray(indices),material)],parent="J7")


def add_rear_masks(asset):
    masks = {}
    # Overlay only clear pixels within each outer combination lamp. The
    # original textured lens continues to supply the off appearance.
    for name, boxes in {
        "RearTurn": [(55,804,96,814),(280,801,321,811)],
        "Reverse": [(62,791,94,800),(280,789,314,798)],
    }.items():
        image = Image.new("RGBA",(1024,1024))
        draw = ImageDraw.Draw(image)
        for box in boxes:
            draw.rounded_rectangle(tuple(round(p*1024/900) for p in box),radius=2,fill="white")
        masks[name] = texture(asset,"J7_"+name+"_Mask",image)
    return masks
