"""Builds the hospital bed of Dry Run as a GLB file, to the dimensions in core/CareBed.kt, and renders the card's
picture of it.

Run:  blender --background --factory-startup --python tools/models/bed.py -- app/src/main/assets/models app/src/main/res/drawable-nodpi

Blender is Z up and the foot of the bed points to +Y here; the glTF exporter turns that into Y up, foot at -Z, which is
"ahead" on the PICO Stage. The origin is the floor point under the middle of the bed.
"""

import math
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import Matrix, Vector

sys.argv, args = sys.argv[: sys.argv.index("--")] + ["--", "unused"], sys.argv[sys.argv.index("--") + 1 :]
MODELS, PICTURES = Path(args[0]).resolve(), Path(args[1]).resolve()

# Metres. Keep in step with core/src/main/kotlin/.../CareBed.kt.
WIDTH, LENGTH, BOARD = 0.91, 2.24, 0.95
DECK = 0.46
MATTRESS = 0.14
W, L = WIDTH / 2, LENGTH / 2


def srgb(h):
    c = [int(h[i : i + 2], 16) / 255 for i in (0, 2, 4)]
    return [x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c] + [1]


def material(name, colour, metal, rough):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = srgb(colour)
    b.inputs["Metallic"].default_value = metal
    b.inputs["Roughness"].default_value = rough
    return m


def box(w, d, h, bevel, segs=3, at=(0, 0, 0), turn=None):
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1, matrix=Matrix.Diagonal((w, d, h, 1)))
    if bevel:
        bmesh.ops.bevel(bm, geom=bm.edges[:], offset=bevel, segments=segs, profile=0.6, affect="EDGES")
    bm.transform(Matrix.Translation(at) @ (turn or Matrix.Identity(4)))
    return bm


def soft(w, d, h, bevel, at, bulge=0.0, cuts=10, waves=None):
    """A cushion: its top rises towards the middle, and [waves] displaces it like cloth."""
    bm = box(w, d, h, bevel, 5)
    bmesh.ops.subdivide_edges(bm, edges=[e for e in bm.edges if e.calc_length() > min(w, d) * 0.3], cuts=cuts, use_grid_fill=True)
    for v in bm.verts:
        fx, fy = 1 - (2 * v.co.x / w) ** 2, 1 - (2 * v.co.y / d) ** 2
        if v.co.z > 0:
            v.co.z += bulge * max(0, fx) ** 0.6 * max(0, fy) ** 0.6
            if waves:
                v.co.z += waves(v.co.x, v.co.y) * min(1, max(0, fx) * 3) * min(1, max(0, fy) * 3)
    bm.transform(Matrix.Translation(at))
    return bm


def tube(points, r, sides=12, radius=0.05):
    pts = [Vector(p) for p in points]
    path = [pts[0]]
    for a, b, c in zip(pts, pts[1:], pts[2:]):
        u, v = a - b, c - b
        k = min(radius, u.length * 0.45, v.length * 0.45)
        p, q = b + u.normalized() * k, b + v.normalized() * k
        path += [p.lerp(b, t).lerp(b.lerp(q, t), t) for t in (i / 6 for i in range(7))]
    path.append(pts[-1])
    bm = bmesh.new()
    t0 = (path[1] - path[0]).normalized()
    n = t0.orthogonal().normalized()
    rings = []
    for i, p in enumerate(path):
        t = t0 if i == 0 else (path[-1] - path[-2]).normalized() if i == len(path) - 1 else ((path[i + 1] - p).normalized() + (p - path[i - 1]).normalized()).normalized()
        n = (n - t * n.dot(t)).normalized()
        b = t.cross(n)
        rings.append([bm.verts.new(p + (n * math.cos(k) + b * math.sin(k)) * r) for k in (2 * math.pi * s / sides for s in range(sides))])
    for a, b in zip(rings, rings[1:]):
        for s in range(sides):
            bm.faces.new((a[s], a[(s + 1) % sides], b[(s + 1) % sides], b[s]))
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])
    return bm


def disc(r, w, at, seg=28):
    """A cylinder along X."""
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=seg, radius1=r, radius2=r, depth=w, matrix=Matrix.Rotation(math.pi / 2, 4, "Y"))
    bm.transform(Matrix.Translation(at))
    return bm


def join(name, parts, mat, parent, angle=40):
    out = bmesh.new()
    for bm in parts:
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        me = bpy.data.meshes.new("tmp")
        bm.to_mesh(me)
        bm.free()
        out.from_mesh(me)
        bpy.data.meshes.remove(me)
    mesh = bpy.data.meshes.new(name)
    out.to_mesh(mesh)
    out.free()
    for p in mesh.polygons:
        p.use_smooth = True
    mesh.set_sharp_from_angle(angle=math.radians(angle))
    o = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(o)
    mesh.materials.append(mat)
    o.parent = parent
    return o


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    steel = material("steel", "E3E7EA", 0.6, 0.35)
    wood = material("wood", "D9A066", 0.0, 0.45)
    rubber = material("rubber", "2B2E33", 0.0, 0.8)
    linen = material("linen", "F6F8F9", 0.0, 0.95)
    blanket = material("blanket", "3F7F93", 0.0, 0.95)
    accent = material("accent", "FF5436", 0.1, 0.4)
    root = bpy.data.objects.new("bed", None)
    bpy.context.collection.objects.link(root)

    # Boards at both ends, the head higher, each with a hand slot.
    boards = []
    for y, top in ((-L + 0.02, BOARD), (L - 0.02, 0.66)):
        low = 0.26
        bar = 0.075
        boards += [
            box(WIDTH - 0.12, 0.024, bar, 0.008, at=(0, y, top - 0.008 - bar / 2)),
            box(WIDTH - 0.12, 0.024, top - bar - 0.053 - low, 0.008, at=(0, y, (low + top - bar - 0.053) / 2)),
            box(0.075, 0.040, top - low, 0.014, at=(-W + 0.0375, y, (low + top) / 2)),
            box(0.075, 0.040, top - low, 0.014, at=(W - 0.0375, y, (low + top) / 2)),
        ]
    join("boards", boards, wood, root)

    # Frame, legs and the scissor lift under the deck.
    metal = []
    for s in (-1, 1):
        x = s * (W - 0.07)
        metal.append(box(0.04, LENGTH - 0.10, 0.05, 0.008, at=(x, 0, DECK - 0.07)))
        metal.append(box(0.035, LENGTH - 0.34, 0.04, 0.008, at=(x * 0.9, 0, 0.165)))
        for y in (-0.62, 0.62):
            metal.append(tube([(x * 0.9, y - 0.28, 0.17), (x * 0.9, y + 0.28, DECK - 0.09)], 0.016))
            metal.append(tube([(x * 0.86, y + 0.28, 0.17), (x * 0.86, y - 0.28, DECK - 0.09)], 0.016))
        for y in (-L + 0.17, L - 0.17):
            metal.append(tube([(x * 0.9, y, 0.17), (x * 0.9, y, 0.115)], 0.017))
    for y in (-L + 0.17, -0.35, 0.35, L - 0.17):
        metal.append(box(WIDTH - 0.17, 0.035, 0.035, 0.006, at=(0, y, 0.165)))
    metal.append(box(WIDTH - 0.06, LENGTH - 0.10, 0.022, 0.006, at=(0, 0, DECK - 0.035)))
    # Side rails, half the length, with their three bars.
    for s in (-1, 1):
        x = s * (W - 0.016)
        for y0, y1 in ((-0.86, 0.10),):
            for z in (0.665, 0.60):
                metal.append(tube([(x, y0, 0.44), (x, y0, z), (x, y1, z), (x, y1, 0.44)], 0.0125, radius=0.06))
            for k in range(1, 5):
                y = y0 + (y1 - y0) * k / 5
                metal.append(tube([(x, y, 0.45), (x, y, 0.60)], 0.008, 8))
    join("frame", metal, steel, root)

    wheels, brakes = [], []
    for s in (-1, 1):
        for y in (-L + 0.17, L - 0.17):
            x = s * (W - 0.07) * 0.9
            wheels += [disc(0.0625, 0.028, (x - 0.018, y, 0.0625)), disc(0.0625, 0.028, (x + 0.018, y, 0.0625))]
            brakes.append(box(0.05, 0.03, 0.014, 0.005, at=(x, y + 0.075, 0.10)))
    join("wheels", wheels, rubber, root)
    join("brakes", brakes, accent, root)

    # Mattress, pillow and a blanket turned down under it.
    mw, ml = WIDTH - 0.075, LENGTH - 0.11
    top = DECK - 0.024 + MATTRESS
    join("mattress", [soft(mw, ml, MATTRESS, 0.035, (0, 0, DECK - 0.024 + MATTRESS / 2), bulge=0.004)], linen, root)
    pillow = soft(0.62, 0.40, 0.09, 0.04, (0, -ml / 2 + 0.25, top + 0.045), bulge=0.055)
    join("pillow", [pillow], linen, root)

    def folds(x, y):
        return 0.006 * math.sin(9 * x + 2.5 * math.sin(3 * y)) + 0.004 * math.sin(13 * y + 4 * x)

    length = ml - 0.62
    join("blanket", [soft(mw + 0.022, length, 0.10, 0.03, (0, ml / 2 - length / 2 + 0.006, top - 0.03), bulge=0.012, cuts=22, waves=folds)], blanket, root)
    join("turndown", [soft(mw + 0.03, 0.20, 0.105, 0.03, (0, ml / 2 - length + 0.08, top - 0.028), bulge=0.014, cuts=14, waves=folds)], linen, root)

    # The hand control on its coiled lead, hung on a rail.
    x = -(W - 0.004)
    join("control", [box(0.018, 0.055, 0.15, 0.008, at=(W - 0.012, -0.20, 0.585))], rubber, root)
    join("buttons", [box(0.006, 0.014, 0.014, 0.003, at=(W - 0.001, -0.20 + dy, 0.62 - dz)) for dy in (-0.012, 0.012) for dz in (0.0, 0.028, 0.056)], accent, root)

    deps = bpy.context.evaluated_depsgraph_get()
    lo, hi, tris = Vector((9, 9, 9)), Vector((-9, -9, -9)), 0
    for o in bpy.context.scene.objects:
        if o.type != "MESH":
            continue
        e = o.evaluated_get(deps).data
        e.calc_loop_triangles()
        tris += len(e.loop_triangles)
        for v in e.vertices:
            p = o.matrix_world @ v.co
            lo, hi = Vector(map(min, lo, p)), Vector(map(max, hi, p))
    print(f"bed: {hi.x - lo.x:.3f} x {hi.y - lo.y:.3f} x {hi.z:.3f} (want {WIDTH} x {LENGTH} x {BOARD}), floor {lo.z:.3f}, {tris} triangles")
    bpy.ops.export_scene.gltf(filepath=str(MODELS / "bed.glb"), export_format="GLB", export_yup=True, export_apply=True, export_animations=False)


def picture():
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 64
    scene.cycles.use_denoising = True
    scene.cycles.device = "CPU"
    scene.render.threads_mode = "FIXED"
    scene.render.threads = 4
    scene.render.film_transparent = True
    scene.render.resolution_x, scene.render.resolution_y = 560, 400
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("world")
    world.use_nodes = True
    world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.55, 0.6, 0.63, 1)
    world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.9
    scene.world = world
    for energy, at, size in ((250, (-2.4, 2.6, 3.2), 2.5), (150, (2.6, -2.0, 2.4), 2.0)):
        data = bpy.data.lights.new("light", "AREA")
        data.energy, data.size = energy, size
        o = bpy.data.objects.new("light", data)
        scene.collection.objects.link(o)
        o.location = at
        o.rotation_euler = (Vector((0, 0, 0.5)) - Vector(at)).to_track_quat("-Z", "Y").to_euler()
    data = bpy.data.cameras.new("camera")
    data.lens = 70
    cam = bpy.data.objects.new("camera", data)
    scene.collection.objects.link(cam)
    cam.location = (3.6, 3.0, 2.3)
    cam.rotation_euler = (Vector((0.0, 0.0, 0.42)) - cam.location).to_track_quat("-Z", "Y").to_euler()
    scene.camera = cam
    scene.render.filepath = str(PICTURES / "bed.png")
    bpy.ops.render.render(write_still=True)


build()
picture()
