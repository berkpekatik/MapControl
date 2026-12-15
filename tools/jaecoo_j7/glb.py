import json
import struct
import sys
from pathlib import Path
import numpy as np
from scipy.sparse import coo_matrix
from scipy.sparse.csgraph import connected_components

SOURCE = Path("tools/jaecoo_j7/source/jaecoo_j7_original.glb")

def read_glb(path):
    data = path.read_bytes()
    length = struct.unpack_from("<I", data, 12)[0]
    return json.loads(data[20:20+length]), memoryview(data)[28+length:]

def read_accessor(doc, binary, index):
    a = doc["accessors"][index]
    v = doc["bufferViews"][a["bufferView"]]
    dtype = np.dtype({5126:"<f4", 5125:"<u4", 5123:"<u2", 5121:"u1"}[a["componentType"]])
    dim = {"SCALAR":1, "VEC2":2, "VEC3":3, "VEC4":4}[a["type"]]
    return np.ndarray((a["count"],dim), dtype, buffer=binary,
                      offset=v.get("byteOffset",0)+a.get("byteOffset",0),
                      strides=(v.get("byteStride", dtype.itemsize*dim), dtype.itemsize))

def parts(doc, binary):
    def walk(i, parent):
        node = doc["nodes"][i]
        world = parent @ np.array(node.get("matrix", np.eye(4).ravel())).reshape((4,4)).T
        if "mesh" in node:
            mesh = node["mesh"]
            for prim in doc["meshes"][mesh]["primitives"]:
                attrs = {k: read_accessor(doc,binary,a) for k,a in prim["attributes"].items()}
                attrs["POSITION"] = attrs["POSITION"] @ world[:3,:3].T + world[:3,3]
                norm = attrs["NORMAL"] @ np.linalg.inv(world[:3,:3])
                attrs["NORMAL"] = norm / np.linalg.norm(norm, axis=1, keepdims=True)
                if "TANGENT" in attrs:
                    tan = attrs["TANGENT"].copy()
                    xyz = tan[:,:3] @ world[:3,:3].T
                    tan[:,:3] = xyz/np.linalg.norm(xyz, axis=1, keepdims=True)
                    attrs["TANGENT"] = tan
                faces = read_accessor(doc,binary,prim["indices"]).reshape(-1,3).astype(np.int32)
                yield mesh,prim["material"],attrs,faces
        for child in node.get("children", []):
            yield from walk(child, world)
    for i in doc["scenes"][doc.get("scene",0)]["nodes"]:
        yield from walk(i, np.eye(4))

def components(vertices, faces):
    _, index = np.unique(np.round(vertices,5), axis=0, return_inverse=True)
    triples = index[faces]
    graph = coo_matrix((np.ones(triples.size), (triples.ravel(), np.roll(triples,1,axis=1).ravel())),
                       shape=(index.max()+1,index.max()+1))
    _, groups = connected_components(graph, directed=False)
    labels = groups[triples[:,0]]
    return [f for f in np.split(np.argsort(labels, kind="stable"), np.flatnonzero(np.diff(np.sort(labels)))+1) if len(f)]

if __name__ == "__main__":
    doc, binary = read_glb(SOURCE)
    selected = set(map(int,sys.argv[1:]))
    for mesh, mat, attrs, faces in parts(doc,binary):
        verts = attrs["POSITION"]
        print(mesh,doc["materials"][mat]["name"],len(verts),len(faces),verts.min(0).round(3),verts.max(0).round(3))
        if mesh in selected:
            for i, group in enumerate(components(verts,faces)):
                v = verts[np.unique(faces[group])]
                if len(group)>=8:
                    print(" ",i,len(group),v.min(0).round(3),v.max(0).round(3))
