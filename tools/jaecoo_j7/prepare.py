"""Build the local J7 preview from the supplied Sketchfab export and original wheel."""

from collections import defaultdict
from copy import deepcopy
from hashlib import sha256
from pathlib import Path
import json
import struct
import sys

import numpy as np
from PIL import Image
from scipy.spatial import ConvexHull

from glb import SOURCE, components, parts, read_glb
from optics import add_beam, add_masks, add_rear_masks, texture
from wheel import WHEEL_MATERIALS, build_wheel

SOURCE_SHA256 = "18cfe812d16a2c9e456d0a09e28f275289509ee6515a38315c8b3a43277710e9"
# Sketchfab world uses centimetres under a redundant 0.01 transform. The app
# convention is metres, front +X, up +Y and driver side -Z.
ROTATE = np.array([[0,0,-1], [0,1,0], [1,0,0]])
DOOR_PIVOTS = {
    "Door_FL_Pivot": (1.053,.72,-.839),
    "Door_FR_Pivot": (1.053,.72,.839),
    "Door_RL_Pivot": (.010,.72,-.837),
    "Door_RR_Pivot": (.010,.72,.837),
}
PIVOTS = {
    **DOOR_PIVOTS,
    "Trunk_Pivot": (-1.409,1.580,0),
    "Sunroof_Glass": (.256,1.640,0),
    "Sunshade_Panel": (-1.092,1.566,0),
}
MESH_NAMES = [
    "BodyPaint", "CabinSurfaces", "ExteriorOpticsAndBrakes", "SeatBelts",
    "CabinTrim", "CabinFloor", "Headliner", "LeatherTrim", "GlossBlackTrim",
    "ExteriorAndCabinPlastic", "BrushedMetal", "BrightMetalAndBrakes",
    "PanoramicGlass", "MirrorGlass", "DoorAndCargoTrim", "FrontLampCovers",
    "WindowGlass", "ReplacedRim", "DoorSwitches", "InteriorPlastic",
    "DoorUpholstery", "SteeringWheel", "RightTires", "SeatUpholstery",
    "WindowSurrounds", "RearReflectorAndBuckles", "CabinPlastics",
    "AdditionalGlossTrim", "InteriorAmbientLighting", "LeftTires", "ReplacedRim",
    "ReplacedMachinedFaces", "ReplacedCenterCaps",
]

# Indices are source-component IDs in this exact GLB. Welded position adjacency
# reconnects UV seams while retaining source normals, material UVs and triangles.
LEFT_FRONT = {
    0:{20,22,23,24,27}, 8:{25,26,29,30,31,32,33,34,35},
    9:{238,249,254,257,276,286,289,290,291,292,298,304,306,313},
    13:{2}, 14:{25,27}, 19:{162,173,175,176}, 27:{35},
}
RIGHT_FRONT = {
    0:{0,5,7,8}, 8:{0,1,2,3,4,9,10,11,12},
    9:{6,8,9,10,18,26,27,30,32,33,34,37,38,41,46,53},
    13:{0}, 14:{1,5}, 19:{0,4,7,10}, 27:{6},
}
LEFT_REAR = {
    0:{18,21,26}, 9:{229,237,263,278,287,288,297,299,300},
    14:{24,26}, 19:{172,174,178,179}, 27:{34,39},
}
RIGHT_REAR = {
    0:{1,4,9}, 9:{2,3,11,16,28,29,35,36,48},
    14:{0,4}, 19:{1,5,6,8}, 27:{4,8},
}
DOORS = {
    "FL":LEFT_FRONT, "FR":RIGHT_FRONT, "RL":LEFT_REAR, "RR":RIGHT_REAR,
}
WINDOWS = {0:"FR",1:"RR",6:"RL",7:"FL"}
# Only the hatch portions of the transverse rear bar are in the moving group.
HATCH = {0:{13,14,15}, 1:{18,23,39}, 8:{15,18,20}, 9:{106}, 14:{10,11}, 16:{4}}
LIGHTS = {
    0:("MirrorTurn_R","Door_FR_Pivot"), 32:("MirrorTurn_L","Door_FL_Pivot"),
    8:("FrontDrl_R",None), 21:("FrontDrl_L",None),
    9:("RearOuter_R",None), 22:("RearOuter_L",None), 12:("TailBar","Trunk_Pivot"),
    10:("HighBeam_R",None), 27:("HighBeam_L",None),
    11:("LowBeam_R",None), 28:("LowBeam_L",None),
    13:("FrontFog_R",None), 20:("FrontFog_L",None),
    14:("ThirdBrake","Trunk_Pivot"), 16:("RearFog",None),
    18:("PlateLight_R","Trunk_Pivot"), 19:("PlateLight_L","Trunk_Pivot"),
}


class Asset:
    def __init__(self, source, binary):
        self.materials = deepcopy(source["materials"])
        self.doc = {
            "asset": deepcopy(source["asset"]), "scene": 0, "scenes":[{"nodes":[0]}],
            "extensionsUsed":["KHR_materials_clearcoat"],
            "nodes":[{"name":"J7","children":[]}], "meshes":[], "materials":self.materials,
            "samplers":deepcopy(source["samplers"]), "textures":deepcopy(source["textures"]), "images":deepcopy(source["images"]),
            "bufferViews":[], "accessors":[], "animations":[],
        }
        self.doc["asset"]["extras"]["modifications"] = (
            "MapControl local preview: wheel, articulation, optics, paint, plates and compression."
        )
        self.data = bytearray()
        self.names = {"J7":0}
        for image, original in zip(self.doc["images"], source["images"]):
            view = source["bufferViews"][original["bufferView"]]
            offset = view.get("byteOffset",0)
            image["bufferView"] = self.view(binary[offset:offset+view["byteLength"]])
        for material in self.materials:
            ext = material.pop("extensions",{})
            if "KHR_materials_clearcoat" in ext:
                material["extensions"] = {"KHR_materials_clearcoat":ext["KHR_materials_clearcoat"]}
        self.materials[0]["name"] = "Mat_Body_Paint"
        self.materials[0]["extensions"] = {"KHR_materials_clearcoat":{
            "clearcoatFactor":.93,"clearcoatRoughnessFactor":.10}}
        self.materials[0]["pbrMetallicRoughness"].pop("metallicRoughnessTexture",None)
        self.materials[2].pop("emissiveTexture",None)
        self.materials[2].pop("emissiveFactor",None)
        self.materials[22]["pbrMetallicRoughness"].update(metallicFactor=0,roughnessFactor=.81)
        self.materials[22]["pbrMetallicRoughness"].pop("metallicRoughnessTexture",None)
        for index, name, rgba in (
            (12,"Roof_Glass",[.016,.022,.027,.32]),
            (15,"Front_Lamp_Lens",[.040,.048,.052,.24]),
            (16,"Window_Glass",[.034,.046,.050,.25]),
        ):
            self.materials[index]["name"] = name
            self.materials[index]["pbrMetallicRoughness"]["baseColorFactor"] = rgba
        self.drl_mask = add_masks(self)
        self.rear_masks = add_rear_masks(self)
        for name, position in PIVOTS.items():
            self.node(name, position=position)

    def view(self, data):
        offset = len(self.data)
        self.data.extend(data)
        self.data.extend(bytes(-len(data)%4))
        result = len(self.doc["bufferViews"])
        self.doc["bufferViews"].append({"buffer":0,"byteOffset":offset,"byteLength":len(data)})
        return result

    def accessor(self, data, bounds=False):
        index = len(self.doc["accessors"])
        signed = data.dtype.kind == "f"
        size = data.shape[1]
        a = {
            "bufferView":self.view(data.tobytes()), "componentType":5126 if signed else (5123 if data.dtype.itemsize==2 else 5125),
            "count":len(data), "type":("SCALAR","VEC2","VEC3","VEC4")[size-1],
        }
        if bounds:
            a.update(min=data.min(0).tolist(),max=data.max(0).tolist())
        self.doc["accessors"].append(a)
        return index

    def node(self, name, parent="J7", position=None, mesh=None, rotation=None):
        index = len(self.doc["nodes"])
        node = {"name":name}
        if position is not None:
            node["translation"] = list(position)
        if mesh is not None:
            node["mesh"] = mesh
        if rotation is not None:
            node["rotation"] = list(rotation)
        self.doc["nodes"][self.names[parent]].setdefault("children",[]).append(index)
        self.doc["nodes"].append(node)
        self.names[name] = index
        return index

    def material(self, name, color=None, metallic=0, roughness=.4, *, copy=None, lamp=False):
        for index, mat in enumerate(self.materials):
            if mat["name"] == name:
                return index
        material = deepcopy(self.materials[copy]) if copy is not None else {
            "pbrMetallicRoughness":{"baseColorFactor":[*color,1],"metallicFactor":metallic,"roughnessFactor":roughness},
        }
        material["name"] = name
        if lamp:
            material["emissiveFactor"] = [.0001]*3
        self.materials.append(material)
        return len(self.materials)-1

    def used_attributes(self, attrs, material):
        m = self.materials[material]
        textures = [v for values in (m,m["pbrMetallicRoughness"]) for k,v in values.items()
                    if k.endswith("Texture")]
        wanted = {"POSITION","NORMAL","COLOR_0"}
        wanted.update("TEXCOORD_"+str(t.get("texCoord",0)) for t in textures)
        if "normalTexture" in m:
            wanted.add("TANGENT")
        return {k: v for k,v in attrs.items() if k in wanted}

    def primitive(self, attrs, faces, material):
        attrs = self.used_attributes(attrs,material)
        indices, mapped = np.unique(faces, return_inverse=True)
        dtype = "<u2" if len(indices) <= 65536 else "<u4"
        # glTF source occasionally contains zero-area UV seams. Retain the source
        # topology except index-degenerate triangles.
        mapped = mapped.reshape(-1,3)
        mapped = mapped[np.all(mapped != np.roll(mapped,1,axis=1), axis=1)]
        return {
            "attributes":{name:self.accessor(a[indices].astype("<f4"),name=="POSITION") for name,a in attrs.items()},
            "indices":self.accessor(mapped.reshape(-1,1).astype(dtype)), "material":material,
        }

    def mesh(self, name, primitives, *, parent=None):
        index = len(self.doc["meshes"])
        self.doc["meshes"].append({"name":name,"primitives":list(primitives)})
        if parent is not None:
            self.node(name,parent,mesh=index)
        return index

    def animation(self, name, channels, times=(0.,1.)):
        animation = {"name":name,"samplers":[],"channels":[]}
        time = self.accessor(np.asarray(times,dtype="<f4")[:,None],True)
        for node, kind, samples in channels:
            animation["channels"].append({"sampler":len(animation["samplers"]),
                                          "target":{"node":self.names[node],"path":kind}})
            animation["samplers"].append({"input":time,"interpolation":"LINEAR",
                                          "output":self.accessor(np.asarray(samples,dtype="<f4"))})
        self.doc["animations"].append(animation)

    def write(self, output):
        self.doc["buffers"] = [{"byteLength":len(self.data)}]
        chunk = json.dumps(self.doc,separators=(",",":")).encode()
        chunk += b" " * (-len(chunk)%4)
        output.parent.mkdir(parents=True,exist_ok=True)
        with output.open("wb") as f:
            f.write(struct.pack("<4sII I4s",b"glTF",2,28+len(chunk)+len(self.data),len(chunk),b"JSON"))
            f.write(chunk)
            f.write(struct.pack("<I4s",len(self.data),b"BIN\x00"))
            f.write(self.data)


def placement(asset, mesh, group, mat, vertices):
    if mesh in (17,30,31,32) or mesh==11 and group>=135 or mesh==2 and group in (15,17):
        return None
    if mesh == 16 and group in WINDOWS:
        side = WINDOWS[group]
        return f"Glass_{side}", f"Door_{side}_Pivot", mat
    if mesh == 12 and group == 0:
        return "Sliding_Panorama", "Sunroof_Glass", mat
    if mesh == 12:
        return "Fixed_Panorama", "J7", mat
    if mesh == 2 and group in (1,2,3,4,23,24,25,26):
        mat = asset.material("Brake_Caliper_Graphite",[.084,.087,.091],.60,.39)
    if mesh == 2 and group in LIGHTS:
        light, parent = LIGHTS[group]
        mi = asset.material("Mat_J7_"+light,copy=mat,lamp=True)
        if light.startswith("FrontDrl"):
            asset.materials[mi]["emissiveTexture"] = asset.drl_mask
        if light.startswith(("RearOuter","TailBar","ThirdBrake")):
            asset.materials[mi]["emissiveTexture"] = {"index":3}
        return light, parent or "J7", mi
    # Keep the original sculpted housing and use independent black shell and
    # satin pedestal materials as shown in the supplied close-up.
    if mesh == 0 and group in (0,24):
        mat = asset.material("Mirror_Gloss_Cap",[.018,.019,.022],.35,.18)
    if mesh == 0 and group in (8,23):
        mat = asset.material("Mirror_Satin_Stalk",[.35,.37,.39],.72,.29)
    for side, membership in DOORS.items():
        if group in membership.get(mesh,()):
            return MESH_NAMES[mesh], f"Door_{side}_Pivot", mat
    if group in HATCH.get(mesh,()):
        return MESH_NAMES[mesh],"Trunk_Pivot",mat
    lo,hi = vertices.min(0),vertices.max(0)
    if mesh in (1,18,20,28) and (lo[0] > .65 or hi[0] < -.65) and lo[2] >= -1.01 and hi[2] < 1.09:
        side = ("F" if np.mean(vertices[:,2]) > -.045 else "R") + ("L" if lo[0] > 0 else "R")
        return MESH_NAMES[mesh], f"Door_{side}_Pivot",mat
    if mesh in (8,9,10,11,19,25) and lo[2] < -1.6 and hi[2] < -1.53 and lo[1] > .79 and max(abs(lo[0]),abs(hi[0])) < .551:
        return MESH_NAMES[mesh],"Trunk_Pivot",mat
    return MESH_NAMES[mesh],"J7",mat


def append_source(asset, doc, binary):
    wheel_positions = []
    parent_primitives = defaultdict(list)
    batches = defaultdict(list)
    for mesh, mat, attrs, faces in parts(doc,binary):
        source_positions = attrs["POSITION"].copy()
        attrs["POSITION"] = (source_positions*100) @ ROTATE
        attrs["NORMAL"] = attrs["NORMAL"] @ ROTATE
        if "TANGENT" in attrs:
            attrs["TANGENT"][:,:3] = attrs["TANGENT"][:,:3] @ ROTATE
        renderables = defaultdict(list)
        for group, selection in enumerate(components(source_positions, faces)):
            indices = np.unique(faces[selection])
            source = source_positions[indices]*100
            if mesh in (22,29):
                p = attrs["POSITION"][indices].copy()
                low,high = p.min(0),p.max(0)
                hub = (low+high)*.5
                outer = high[2] if hub[2]>0 else low[2]
                p[:,:2] = hub[:2] + (p[:,:2]-hub[:2]) * ((.4826+.235)/2)/((high[1]-low[1])/2)
                p[:,2] = outer + (p[:,2]-outer)*.235/(high[2]-low[2])
                attrs["POSITION"][indices] = p
                wheel_positions.append((hub[0],hub[1],outer))
            where = placement(asset,mesh,group,mat,source)
            if where is None:
                continue
            if mesh==0 and where[1]=="J7" and group in (3,6):
                # The painted roof and welded body shared one source component.
                # Split only the crown above the fixed black pillar/rail trim.
                triangle_y = source_positions[faces[selection],1]*100
                triangle_z = source_positions[faces[selection],2]*100
                choose = (triangle_y.min(1)>1.555)&(triangle_z.max(1)<.56)&(triangle_z.min(1)>-1.43)
                roof = asset.material("Mat_J7_Roof_Paint",copy=0)
                if choose.any():
                    renderables[("Roof_Paint","J7",roof)].append(selection[choose])
                selection = selection[~choose]
            if len(selection):
                renderables[where].append(selection)
        for (name,parent,material),groups in renderables.items():
            selected = faces[np.concatenate(groups)]
            local_attrs = dict(attrs)
            if parent in PIVOTS:
                local_attrs["POSITION"] = attrs["POSITION"] - PIVOTS[parent]
            unique_name = name if name.startswith("Glass_") else f"{parent}_{name}_{mesh}"
            source_surface = name in MESH_NAMES and name not in ("PanoramicGlass","WindowGlass")
            if source_surface:
                needed = asset.used_attributes(local_attrs,material)
                used, remapped = np.unique(selected,return_inverse=True)
                batches[parent,material,tuple(needed)].append((
                    {k:v[used] for k,v in needed.items()}, remapped.reshape(-1,3),
                ))
            else:
                asset.mesh(unique_name,[asset.primitive(local_attrs,selected,material)],parent=parent)
            if name.startswith("RearOuter_"):
                side = name[-1]
                for signal, tex in asset.rear_masks.items():
                    surface = asset.material(f"Mat_J7_{signal}_{side}",[.05,.05,.05],0,.4,lamp=True)
                    m = asset.materials[surface]
                    m.update(alphaMode="BLEND",doubleSided=True,emissiveTexture=tex)
                    m["pbrMetallicRoughness"].update(baseColorFactor=[.05,.05,.05,0],baseColorTexture=tex)
                    offset_attrs = dict(local_attrs)
                    offset_attrs["POSITION"] = local_attrs["POSITION"].copy()
                    offset_attrs["POSITION"][:,0] -= .0012 if signal == "RearTurn" else .0018
                    asset.mesh(f"{signal}_{side}",[asset.primitive(offset_attrs,selected,surface)],parent=parent)
            if name.startswith("Glass_") or name == "Sliding_Panorama":
                points = local_attrs["POSITION"][np.unique(selected)]
                axes = [0,1] if name.startswith("Glass_") else [0,2]
                outline = points[ConvexHull(points[:,axes]).vertices]
                asset.doc["nodes"][asset.names[unique_name]]["extras"] = {
                    "tapOutline":outline.astype(np.float32).ravel().tolist(),
                }
    for (parent,material,attributes), prims in batches.items():
        packed = {k:np.concatenate([attrs[k] for attrs,_ in prims]) for k in attributes}
        counts = [len(a["POSITION"]) for a,_ in prims]
        offsets = np.cumsum([0,*counts[:-1]])
        faces = np.concatenate([f+offset for (_,f),offset in zip(prims,offsets)])
        parent_primitives[parent].append(asset.primitive(packed,faces,material))
    for parent, primitives in parent_primitives.items():
        asset.mesh(f"{parent}_Surfaces",primitives,parent=parent)
    return wheel_positions


def panel(asset, name, material, corners, parent="J7", uvs=False):
    p = np.array(corners,dtype=np.float32)
    normal = np.cross(p[1]-p[0],p[2]-p[0])
    normal /= np.linalg.norm(normal)
    attrs = {"POSITION":p - np.asarray(PIVOTS.get(parent,(0,0,0))),
             "NORMAL":np.tile(normal,(4,1))}
    if uvs:
        attrs["TEXCOORD_0"] = np.array([[0,1],[1,1],[1,0],[0,0]],dtype=np.float32)
    return asset.mesh(name,[asset.primitive(attrs,np.array([[0,1,2],[0,2,3]]),material)],parent=parent)


def finish(asset, positions):
    wheel = asset.mesh("J7_Oem_Aero_Wheel",[
        asset.primitive(a,f,asset.material(n,*WHEEL_MATERIALS[n])) for n,a,f in build_wheel().primitives()
    ])
    assert len(positions)==4
    for front,up,side in positions:
        name = ("F" if front>0 else "R")+("L" if side<0 else "R")
        rot = (0,1,0,0) if side<0 else None
        asset.node("Wheel_"+name,position=(front,up,side-.002*np.sign(side)),mesh=wheel,rotation=rot)

    dark = asset.material("Sunshade_Fabric",[.084,.087,.090],0,.85)
    asset.materials[dark]["doubleSided"] = True
    panel(asset,"Sunshade_Cloth",dark,[(-1.092,1.566,.393),(.253,1.572,.393),(.253,1.572,-.393),
          (-1.092,1.566,-.393)],"Sunshade_Panel")
    plate = asset.material("NumberPlate",[.93,.93,.93],0,.55)
    # Keep the UV stream through compression. ModelPreparation replaces this
    # placeholder with the current license plate bitmap before gltfio loads it.
    asset.materials[plate]["pbrMetallicRoughness"]["baseColorTexture"] = texture(
        asset,"Plate_Placeholder",Image.new("RGB",(4,1),(43,46,49)))
    panel(asset,"Plate_Front",plate,[(2.416,.445,.260),(2.416,.445,-.260),(2.416,.555,-.260),
          (2.416,.555,.260)],uvs=True)
    panel(asset,"Plate_Rear",plate,[(-2.025,.913,-.260),(-2.025,.913,.260),(-2.025,1.023,.260),
          (-2.025,1.023,-.260)],"Trunk_Pivot",True)

    for side,pivot in DOOR_PIVOTS.items():
        tag = side.removeprefix("Door_").removesuffix("_Pivot")
        angle = np.radians(-62 if tag.endswith("L") else 62)
        name = ("front" if tag.startswith("F") else "rear") + ("_left" if tag.endswith("L") else "_right")
        asset.animation(name+"_door_open",[(side,"rotation",[(0,0,0,1),(0,np.sin(angle/2),0,np.cos(angle/2))])])
    trunk_supports(asset)
    showroom_platform(asset)
    add_beam(asset, False)
    add_beam(asset, True)


def showroom_platform(asset):
    """A fixed satin platform under the closed-body footprint."""
    offset = .18
    profile = [
        (2.55,1.20,.49,-.095),
        (2.59,1.24,.50,-.061),
        (2.58,1.23,.50,-.031),
        (2.55,1.20,.49,-.013),
    ]
    vertices = []
    for length,width,radius,y in profile:
        for corner in range(4):
            for i in range(10):
                angle = (corner+i/9)*np.pi/2
                x = np.sign(np.cos((corner+.5)*np.pi/2))*(length-radius)+radius*np.cos(angle)
                z = np.sign(np.sin((corner+.5)*np.pi/2))*(width-radius)+radius*np.sin(angle)
                vertices.append((offset+x,y,z))
    ring_size = len(vertices)//len(profile)
    faces = []
    for k in range(len(profile)-1):
        for i in range(ring_size):
            a = k*ring_size+i
            b = k*ring_size+(i+1)%ring_size
            faces.extend(((a,a+ring_size,b),(b,a+ring_size,b+ring_size)))
    top = (len(profile)-1)*ring_size
    vertices.append((offset,profile[-1][-1],0))
    for i in range(ring_size):
        faces.append((len(vertices)-1,top+(i+1)%ring_size,top+i))
    xyz = np.asarray(vertices)[np.asarray(faces)]
    normals = np.cross(xyz[:,1]-xyz[:,0],xyz[:,2]-xyz[:,0])
    normals /= np.linalg.norm(normals,axis=1,keepdims=True)
    attrs = {"POSITION":xyz.reshape(-1,3),"NORMAL":normals.repeat(3,axis=0)}
    material = asset.material("Display_Platform",[.035,.038,.044],.19,.52)
    asset.mesh("Display_Platform",[asset.primitive(attrs,np.arange(len(xyz)*3).reshape(-1,3),material)],parent="J7")


def trunk_supports(asset):
    from wheel import Wheel

    times = np.linspace(0,1,17)
    angles = times*np.radians(-65)
    hinge = np.asarray(PIVOTS["Trunk_Pivot"])
    rotation = np.c_[np.zeros((len(times),2)), np.sin(angles/2), np.cos(angles/2)]
    channels = [("Trunk_Pivot","rotation",rotation)]
    housing = asset.material("Trunk_Lift_Housing",[.041,.043,.046],.26,.37)
    shaft = asset.material("Trunk_Lift_Shaft",[.47,.49,.50],.72,.30)

    def cylinder(name, radius, length, material):
        shape = Wheel()
        shape.ring(name,[(radius,0),(radius,length),(0,length)],12)
        _, attrs, faces = next(shape.primitives())
        attrs["POSITION"] = attrs["POSITION"][:,[0,2,1]]
        attrs["NORMAL"] = attrs["NORMAL"][:,[0,2,1]]
        return asset.mesh(name,[asset.primitive(attrs,faces[:,[0,2,1]],material)])

    tube = cylinder("Lift_Housing",.013,.223,housing)
    rod = cylinder("Lift_Shaft",.0076,.306,shaft)
    for side, sign in (("L",-1),("R",1)):
        a = np.array([-1.826,1.112,sign*.542])
        b = np.array([-1.686,1.458,sign*.541])
        delta = b-hinge
        endpoints = np.c_[hinge[0]+delta[0]*np.cos(angles)-delta[1]*np.sin(angles),
                          hinge[1]+delta[0]*np.sin(angles)+delta[1]*np.cos(angles),
                          np.full(len(times),b[2])]
        relative = endpoints-a
        lengths = np.linalg.norm(relative,axis=1)
        axes = relative/lengths[:,None]
        quaternions = np.c_[axes[:,2], np.zeros(len(times)), -axes[:,0], 1+axes[:,1]]
        quaternions /= np.linalg.norm(quaternions,axis=1)[:,None]
        base = "Trunk_Support_"+side
        moving = "Trunk_Shaft_"+side
        translations = np.c_[np.zeros(len(times)), lengths-.306, np.zeros(len(times))]
        asset.node(base,position=a,rotation=quaternions[0],mesh=tube)
        asset.node(moving,parent=base,position=translations[0],mesh=rod)
        channels.extend([(base,"rotation",quaternions),(moving,"translation",translations)])
    asset.animation("trunk_open",channels,times)


def main():
    source = Path(sys.argv[1]) if len(sys.argv)>1 else SOURCE
    target = Path(sys.argv[2]) if len(sys.argv)>2 else Path("reports/jaecoo_j7/jaecoo_j7_preview.glb")
    if sha256(source.read_bytes()).hexdigest() != SOURCE_SHA256:
        raise ValueError("Component mapping is specific to the supplied J7 source file")
    doc,binary = read_glb(source)
    asset = Asset(doc,binary)
    finish(asset,append_source(asset,doc,binary))
    asset.write(target)


if __name__ == "__main__":
    main()
