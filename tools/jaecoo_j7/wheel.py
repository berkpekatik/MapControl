"""Three-dimensional J7 aero wheel, traced from the supplied OEM reference."""

from collections import defaultdict
from math import cos, hypot, pi, sin

import numpy as np

# Pixel landmarks in the near-face photo. The hub origin and rim radius normalize
# the reference before converting to metres. Geometry is repeated by rotation.
HUB = (545, 700)
PHOTO_RADIUS = 358
RIM_RADIUS = 0.247
GRAPHITE = [
    (414, 413), (412, 398), (431, 383), (493, 381), (506, 391),
    (553, 598), (543, 608), (477, 612), (424, 592), (444, 564),
]
MACHINED = [
    (485, 345), (526, 351), (555, 359), (542, 373), (580, 595),
    (566, 600), (522, 387), (512, 374), (439, 372), (414, 376),
]
INSERT = [(406, 421), (441, 560), (391, 598), (245, 591)]
INLAY = [(494, 404), (499, 403), (533, 582), (528, 583)]


def area(a, b, c):
    return (b[0]-a[0])*(c[1]-a[1]) - (b[1]-a[1])*(c[0]-a[0])


def triangulate(polygon):
    """Ear clipping for the concave spoke and machined edge outlines."""
    indices = list(range(len(polygon)))
    winding = sum(area((0, 0), a, b) for a, b in zip(polygon, polygon[1:] + polygon[:1]))
    if winding < 0:
        indices.reverse()
    while len(indices) > 3:
        for i, b in enumerate(indices):
            a, c = indices[i-1], indices[(i+1) % len(indices)]
            pa, pb, pc = (polygon[j] for j in (a, b, c))
            if area(pa, pb, pc) <= 0:
                continue
            if any(min(area(pa, pb, polygon[j]), area(pb, pc, polygon[j]),
                       area(pc, pa, polygon[j])) >= 0
                   for j in indices if j not in (a, b, c)):
                continue
            yield a, b, c
            indices.pop(i)
            break
        else:
            raise ValueError("Invalid wheel outline")
    yield tuple(indices)


class Wheel:
    def __init__(self):
        self.triangles = defaultdict(list)

    def triangle(self, material, a, b, c):
        self.triangles[material].append((a, b, c))

    def quad(self, material, a, b, c, d):
        self.triangle(material, a, b, c)
        self.triangle(material, a, c, d)

    def ring(self, material, profile, count=100, center=(0, 0), phase=0):
        def point(radius, depth, angle):
            return center[0] + radius*cos(angle), center[1] + radius*sin(angle), depth
        for (r0, d0), (r1, d1) in zip(profile, profile[1:]):
            for i in range(count):
                a = phase + 2*pi*i/count
                b = phase + 2*pi*(i+1)/count
                if r1 == 0:
                    self.triangle(material, point(r0,d0,a), point(r0,d0,b), point(r1,d1,a))
                else:
                    self.quad(material, point(r0,d0,a), point(r0,d0,b), point(r1,d1,b), point(r1,d1,a))

    def insert(self, material, outline, angle, depth, bevel=0):
        scale = RIM_RADIUS / PHOTO_RADIUS
        polygon = [((x-HUB[0])*scale, (HUB[1]-y)*scale) for x,y in outline]
        cx, cy = np.mean(polygon, axis=0)
        ca, sa = cos(angle), sin(angle)

        def vertices(inset, z):
            return [(x*ca-y*sa, x*sa+y*ca, z) for x,y in
                    [(cx+(px-cx)*inset, cy+(py-cy)*inset) for px,py in polygon]]
        face = vertices(0.956 if bevel else 1, depth)
        for a,b,c in triangulate(polygon):
            self.triangle(material, face[a], face[b], face[c])
        if bevel:
            edge = vertices(1, depth-bevel)
            for i in range(len(face)):
                j = (i+1) % len(face)
                self.quad(material, face[j], face[i], edge[i], edge[j])

    def primitives(self):
        for name, triangles in self.triangles.items():
            faces = np.asarray(triangles, dtype=np.float32)
            normals = np.cross(faces[:,1]-faces[:,0], faces[:,2]-faces[:,0])
            normals /= np.linalg.norm(normals, axis=1, keepdims=True)
            positions = faces.reshape(-1,3)
            vertex_normals = normals.repeat(3, axis=0)
            # The continuous circular surfaces share smoothed normals.
            if name in ("Wheel_Barrel", "Wheel_Lip", "Wheel_Cap", "Wheel_Lug"):
                keys = np.concatenate([positions.round(6), (vertex_normals[:,2:3] > .85)], axis=1)
                _, inverse = np.unique(keys, axis=0, return_inverse=True)
                merged = np.zeros((inverse.max()+1,3), dtype=np.float32)
                np.add.at(merged, inverse, vertex_normals)
                merged /= np.linalg.norm(merged, axis=1, keepdims=True)
                vertex_normals = merged[inverse]
            unique, respective = np.unique(np.c_[positions,vertex_normals].round(6), axis=0, return_inverse=True)
            normal = unique[:,3:].copy()
            normal /= np.linalg.norm(normal, axis=1, keepdims=True)
            yield name, {"POSITION":unique[:,:3], "NORMAL":normal}, respective.reshape(-1,3)


def build_wheel():
    w = Wheel()
    # The front lip intersects the bead. The inset wheel face sits aft of that edge.
    w.ring("Wheel_Barrel", [(0.242,-.125),(.247,-.008),(.243,-.002),(.236,-.002),
                            (.230,-.022),(.198,-.032),(.145,-.045),(.055,-.047)])
    w.ring("Wheel_Lip", [(.247,-.008),(.248,-.005),(.247,0),(.241,.001),(.238,-.003)])
    w.ring("Wheel_Barrel", [(.110,-.046),(.108,-.015),(.086,-.013),(.067,-.016),(.039,-.015)])
    w.ring("Wheel_Cap", [(.039,-.016),(.037,-.010),(.033,-.008),(0,-.008)], 40)
    for j in range(5):
        a = j * 2*pi/5
        w.insert("Wheel_Insert", INSERT, a, -.025, .003)
        # Parallel grooves clipped to the insert perimeter. The lines retain
        # the same pitch from the inner corner to the outside edge.
        for y in range(438,589,8):
            ends = []
            for (x0,y0),(x1,y1) in zip(INSERT,INSERT[1:]+INSERT[:1]):
                if min(y0,y1) <= y < max(y0,y1):
                    ends.append(x0+(x1-x0)*(y-y0)/(y1-y0))
            if len(ends) == 2 and abs(ends[0]-ends[1]) > 8:
                p,q = sorted(ends)
                w.insert("Wheel_Insert_Ribs",[(p+4,y),(q-4,y),(q-4,y+1.6),(p+4,y+1.6)],a,-.0245)
        w.insert("Wheel_Spoke", GRAPHITE, a, -.009, .006)
        w.insert("Wheel_Lip", MACHINED, a, -.006, .003)
        w.insert("Wheel_Lip", INLAY, a, -.0087)
        x, y = .052*cos(a+.93), .052*sin(a+.93)
        w.ring("Wheel_Lug", [(.016,-.015),(.013,-.011),(.011,-.013)], 16, (x,y))
        w.ring("Wheel_Cap", [(.0105,-.014),(.0105,-.008),(.0085,-.005),(0,-.005)],
               6, (x,y), .42)
    # A drawn monoline mark, independent of all source geometry and textures.
    mark = [
        [[(0,0),(0,1),(.75,1),(.75,0),(.5,-.15),(.07,-.15)]],
        [[(0,-.15),(0,.77),(.14,1),(.62,1),(.75,.77),(.75,-.15)],[(0,.35),(.75,.35)]],
        [[(.75,1),(0,1),(0,-.15),(.75,-.15)],[(0,.42),(.62,.42)]],
        [[(.75,1),(.13,1),(0,.86),(0,0),(.13,-.15),(.75,-.15)]],
        [[(.13,1),(.63,1),(.75,.86),(.75,0),(.63,-.15),(.13,-.15),(0,0),(0,.86),(.13,1)]],
        [[(.13,1),(.63,1),(.75,.86),(.75,0),(.63,-.15),(.13,-.15),(0,0),(0,.86),(.13,1)]],
    ]
    for j, letter in enumerate(mark):
        for stroke in letter:
            for (x0,y0),(x1,y1) in zip(stroke,stroke[1:]):
                length = hypot(x1-x0,y1-y0)
                u, v = (y0-y1)*.075/length, (x1-x0)*.075/length
                def p(x,y):
                    return ((x+j*.99-2.85)*.0067, (y-.42)*.0067, -.0078)
                w.quad("Wheel_Lip",p(x0-u,y0-v),p(x1-u,y1-v),p(x1+u,y1+v),p(x0+u,y0+v))
    return w


WHEEL_MATERIALS = {
    "Wheel_Barrel": ([.016,.018,.022], .55, .30),
    "Wheel_Lip": ([.73,.75,.76], .78, .21),
    "Wheel_Cap": ([.024,.026,.030], .48, .24),
    "Wheel_Lug": ([.115,.121,.128], .77, .26),
    "Wheel_Insert": ([.034,.041,.046], .31, .46),
    "Wheel_Insert_Ribs": ([.040,.048,.054], .36, .42),
    "Wheel_Spoke": ([.085,.089,.093], .56, .31),
}
