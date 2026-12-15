"""Builds the three wheelchairs of Dry Run as GLB files, to the dimensions in core/Chair.kt.

Run:  blender --background --factory-startup --python tools/models/chair.py -- app/src/main/assets/models

Blender is Z up and the chair faces +Y here; the glTF exporter turns that into Y up, facing -Z, which is
"ahead" on the PICO Stage. The origin is the floor point halfway between the drive wheels. Every part
that moves (drive wheels, castor forks, castor wheels) is its own object with its origin on its axis.
"""

import math
import sys
from pathlib import Path

import bmesh
import bpy
from mathutils import Matrix, Vector

OUT = Path(sys.argv[sys.argv.index("--") + 1] if "--" in sys.argv else "models").resolve()

# Metres. Keep in step with core/src/main/kotlin/.../Chair.kt.
CHAIRS = {
    "standard": dict(width=0.66, length=1.07, rear=0.305, seat=0.485, handle=0.915, wheel=0.305, castor=0.10),
    "transit": dict(width=0.57, length=1.00, rear=0.20, seat=0.48, handle=0.93, wheel=0.155, castor=0.10),
    "powered": dict(width=0.64, length=1.12, rear=0.42, seat=0.52, handle=1.00, wheel=0.175, castor=0.11),
}


def srgb(h):
    c = [int(h[i : i + 2], 16) / 255 for i in (0, 2, 4)]
    return [x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c] + [1]


def material(name, colour, metal, rough, coat=0.0):
    m = bpy.data.materials.get(name)
    if m:
        return m
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = srgb(colour)
    b.inputs["Metallic"].default_value = metal
    b.inputs["Roughness"].default_value = rough
    return m


def mats():
    return dict(
        paint=material("paint", "FF5436", 0.25, 0.28),
        steel=material("steel", "D6DADF", 1.0, 0.22),
        rubber=material("rubber", "1B1D20", 0.0, 0.85),
        cloth=material("cloth", "23303B", 0.0, 0.92),
        piping=material("piping", "F2F4F5", 0.0, 0.6),
        grip=material("grip", "2B2E33", 0.0, 0.7),
        shell=material("shell", "EDF0F2", 0.05, 0.35),
    )


def link(name, mesh, mat, parent, at=(0, 0, 0)):
    o = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(o)
    o.data.materials.append(mat)
    o.parent = parent
    o.location = at
    return o


def smooth(mesh, angle=40):
    for p in mesh.polygons:
        p.use_smooth = True
    mesh.set_sharp_from_angle(angle=math.radians(angle))


def rounded(points, radius, steps=6):
    """Replaces each inner corner of a polyline by an arc."""
    pts = [Vector(p) for p in points]
    out = [pts[0]]
    for a, b, c in zip(pts, pts[1:], pts[2:]):
        u, v = (a - b), (c - b)
        r = min(radius, u.length * 0.45, v.length * 0.45)
        p, q = b + u.normalized() * r, b + v.normalized() * r
        for i in range(steps + 1):
            t = i / steps
            out.append(p.lerp(b, t).lerp(b.lerp(q, t), t))
    out.append(pts[-1])
    return out


def tube(points, r, sides=12, radius=0.04, cap=True):
    """A bent tube through [points], swept with parallel transport so it never twists."""
    path = rounded(points, radius) if len(points) > 2 else [Vector(p) for p in points]
    bm = bmesh.new()
    t0 = (path[1] - path[0]).normalized()
    n = t0.orthogonal().normalized()
    rings = []
    for i, p in enumerate(path):
        if i == 0:
            t = t0
        elif i == len(path) - 1:
            t = (path[-1] - path[-2]).normalized()
        else:
            t = ((path[i + 1] - p).normalized() + (p - path[i - 1]).normalized()).normalized()
        n = (n - t * n.dot(t)).normalized()
        b = t.cross(n)
        rings.append([bm.verts.new(p + (n * math.cos(k) + b * math.sin(k)) * r)
                      for k in (2 * math.pi * s / sides for s in range(sides))])
    for a, b in zip(rings, rings[1:]):
        for s in range(sides):
            bm.faces.new((a[s], a[(s + 1) % sides], b[(s + 1) % sides], b[s]))
    if cap:
        bm.faces.new(list(reversed(rings[0])))
        bm.faces.new(rings[-1])
    return bm


def torus(R, r, seg=64, sides=12, squash=1.0):
    """A ring about the X axis."""
    bm = bmesh.new()
    rings = []
    for i in range(seg):
        a = 2 * math.pi * i / seg
        ring = []
        for k in range(sides):
            b = 2 * math.pi * k / sides
            rad = R + r * math.cos(b)
            ring.append(bm.verts.new((r * squash * math.sin(b), rad * math.cos(a), rad * math.sin(a))))
        rings.append(ring)
    for i in range(seg):
        a, b = rings[i], rings[(i + 1) % seg]
        for k in range(sides):
            bm.faces.new((a[k], a[(k + 1) % sides], b[(k + 1) % sides], b[k]))
    return bm


def disc(r, w, seg=32):
    """A cylinder along X, centred on the origin."""
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=seg, radius1=r, radius2=r, depth=w,
                          matrix=Matrix.Rotation(math.pi / 2, 4, "Y"))
    return bm


def cushion(w, d, h, bevel, segs=4, sag=0.0):
    """A box with soft edges, its top dipping in the middle by [sag]."""
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1, matrix=Matrix.Diagonal((w, d, h, 1)))
    bmesh.ops.bevel(bm, geom=bm.edges[:], offset=bevel, segments=segs, profile=0.6, affect="EDGES")
    if sag:
        bmesh.ops.subdivide_edges(bm, edges=[e for e in bm.edges if e.calc_length() > min(w, d) * 0.4],
                                  cuts=8, use_grid_fill=True)
        for v in bm.verts:
            fx, fy = 1 - (2 * v.co.x / w) ** 2, 1 - (2 * v.co.y / d) ** 2
            if v.co.z > 0:
                v.co.z -= sag * max(0, fx) * max(0, fy)
    return bm


def join(name, bms, mat, parent, at=(0, 0, 0), angle=40):
    out = bmesh.new()
    for bm, matrix in bms:
        me = bpy.data.meshes.new("tmp")
        bm.transform(matrix)
        bm.to_mesh(me)
        bm.free()
        out.from_mesh(me)
        bpy.data.meshes.remove(me)
    bmesh.ops.recalc_face_normals(out, faces=out.faces)
    mesh = bpy.data.meshes.new(name)
    out.to_mesh(mesh)
    out.free()
    smooth(mesh, angle)
    return link(name, mesh, mat, parent, at)


I = Matrix.Identity(4)


def T(x, y, z):
    return Matrix.Translation((x, y, z))


def empty(name, parent=None, at=(0, 0, 0)):
    o = bpy.data.objects.new(name, None)
    bpy.context.collection.objects.link(o)
    o.parent = parent
    o.location = at
    return o


def drive_wheel(name, root, m, x, R, side, rim):
    """Tyre, rim, hub and crossed spokes; [rim] adds the hand rim a person pushes."""
    hub = empty(name, root, (x, 0, R))
    tr = 0.017 if rim else 0.024
    join(name + "_tyre", [(torus(R - tr, tr, 72, 12), I)], m["rubber"], hub)
    join(name + "_rim", [(torus(R - 2 * tr - 0.006, 0.010, 72, 8, 0.8), I)], m["steel"], hub)
    # The hub of a small wheel stays inside its tyre, or it would stick out past the width of the chair.
    metal = [(disc(0.022, 0.07 if rim else 0.046), I), (disc(0.036, 0.004), T(0.020, 0, 0)), (disc(0.036, 0.004), T(-0.020, 0, 0))]
    n = 28 if rim else 14
    for i in range(n):
        a = 2 * math.pi * i / n
        lean = math.radians(48 if i % 4 < 2 else -48)
        sx = 0.022 if i % 2 else -0.022
        p = (sx, 0.034 * math.cos(a + lean), 0.034 * math.sin(a + lean))
        q = (sx * 0.15, (R - 2 * tr - 0.010) * math.cos(a), (R - 2 * tr - 0.010) * math.sin(a))
        metal.append((tube([p, q], 0.0016, 5, cap=False), I))
    join(name + "_spokes", metal, m["steel"], hub)
    if rim:
        hr = 0.262
        off = side * 0.036
        ring = [(torus(hr, 0.0095, 72, 10), T(off, 0, 0))]
        for i in range(6):
            a = 2 * math.pi * (i + 0.5) / 6
            ring.append((tube([(off, hr * math.cos(a), hr * math.sin(a)),
                               (off * 0.2, (hr - 0.004) * math.cos(a), (hr - 0.004) * math.sin(a))], 0.004, 6), I))
        join(name + "_handrim", ring, m["steel"], hub)
    return hub


def castor(name, root, m, x, y, R, stem_top):
    """A fork that swivels about its stem, with the wheel trailing behind it."""
    trail = 0.045
    fork = empty(name, root, (x, y, 0))
    w = 0.020
    parts = [(tube([(0, 0, stem_top), (0, 0, 2 * R + 0.028)], 0.013, 12), I),
             (disc(0.020, 0.03), T(0, 0, 2 * R + 0.032) @ Matrix.Rotation(math.pi / 2, 4, "Y"))]
    for s in (-1, 1):
        parts.append((tube([(0, 0, 2 * R + 0.022), (s * w, -0.006, 2 * R + 0.016), (s * w, -trail, R)], 0.0065, 8, 0.02), I))
    join(name + "_fork", parts, m["steel"], fork)
    wheel = empty(name + "_wheel", fork, (0, -trail, R))
    join(name + "_wheel_tyre", [(torus(R - 0.014, 0.014, 40, 10, 0.95), I)], m["rubber"], wheel)
    join(name + "_wheel_core", [(disc(R - 0.026, 0.014), I), (disc(0.016, 0.03), I)], m["shell"], wheel)
    return fork


def build(kind, d):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    m = mats()
    root = empty("chair_" + kind)
    W, R, S, H = d["width"] / 2, d["wheel"], d["seat"], d["handle"]
    front = d["length"] - d["rear"]
    hand = kind == "standard"
    # The frame sits inboard of the wheels.
    fx = W - (0.105 if hand else 0.075 if kind == "transit" else 0.09)
    tr = 0.0125
    rail = S - 0.035
    back_y = -0.045 if hand else -0.075 if kind == "transit" else -0.20
    knee_y = front - 0.36
    cy = front - 0.40

    drive = W - 0.045 if hand else W - 0.026
    for s, n in ((-1, "wheel_left"), (1, "wheel_right")):
        drive_wheel(n, root, m, s * drive, R, s, hand)
    for s, n in ((-1, "castor_left"), (1, "castor_right")):
        castor(n, root, m, s * (fx - 0.005), cy, d["castor"], 0.33 if kind != "powered" else 0.30)

    frame, steel, cloth, grip, pipe, shell = [], [], [], [], [], []
    for s in (-1, 1):
        x = s * fx
        # One bent tube: push handle, back post, down to the axle.
        frame.append((tube([(x, back_y - 0.115, H), (x, back_y - 0.01, H), (x, back_y, rail), (x, back_y, R * 0.62 if hand else 0.20)], tr), I))
        # Seat rail that turns down into the footrest hanger.
        frame.append((tube([(x, back_y, rail), (x, knee_y, rail), (x * 0.94, knee_y + 0.155, 0.17)], tr, radius=0.07), I))
        # Lower rail and the front upright that carries the castor.
        frame.append((tube([(x, back_y, 0.24), (x, cy, 0.24)], tr), I))
        frame.append((tube([(x, cy, rail), (x, cy, 0.235)], tr), I))
        frame.append((tube([(x, 0, 0.24), (x, 0, rail)], tr) if hand else tube([(x, 0.02, 0.2), (x, 0.02, rail)], tr), I))
        # Armrest.
        ah = S + 0.235
        frame.append((tube([(x, back_y, ah - 0.06), (x, back_y + 0.05, ah), (x, knee_y - 0.06, ah), (x, knee_y - 0.02, rail)], 0.010, radius=0.05), I))
        pad_len = knee_y - back_y - 0.15
        grip.append((cushion(0.052, pad_len, 0.030, 0.012), T(x, back_y + 0.08 + pad_len / 2, ah + 0.021)))
        shell.append((cushion(0.006, knee_y - back_y - 0.11, 0.165, 0.0028, 2), T(x - s * 0.013, (knee_y + back_y) / 2, S + 0.11)))
        # Handle grip.
        grip.append((tube([(x, back_y - 0.125, H), (x, back_y - 0.028, H)], 0.0175, 14), I))
        # Footrest: hanger, plate and heel loop.
        steel.append((tube([(x * 0.94, knee_y + 0.15, 0.178), (x * 0.90, knee_y + 0.185, 0.115)], 0.0095), I))
        plate = cushion(fx * 0.80, 0.165, 0.014, 0.005, 3)
        shell.append((plate, T(s * fx * 0.50, front - 0.0825, 0.105) @ Matrix.Rotation(math.radians(-6), 4, "X")))
        grip.append((tube([(s * fx * 0.14, front - 0.155, 0.118), (s * fx * 0.5, front - 0.185, 0.165), (s * fx * 0.86, front - 0.155, 0.118)], 0.006, 8, 0.05), I))
        # Brake lever.
        if hand:
            steel.append((tube([(s * (fx + 0.022), 0.335, rail - 0.02), (s * (fx + 0.030), 0.385, rail + 0.10)], 0.006), I))
            grip.append((tube([(s * (fx + 0.029), 0.375, rail + 0.075), (s * (fx + 0.031), 0.390, rail + 0.115)], 0.010), I))
    # Axle and the folding cross under the seat.
    steel.append((tube([(-drive, 0, R), (drive, 0, R)], 0.011), I))
    if kind != "powered":
        for a, b in ((-1, 1), (1, -1)):
            steel.append((tube([(a * fx, 0.16 + 0.012 * a, 0.245), (b * fx, 0.16 + 0.012 * a, rail - 0.012)], 0.010), I))

    seat_d = knee_y - back_y - 0.03
    cloth.append((cushion(2 * fx - 0.028, seat_d, 0.062, 0.022, 5, 0.014), T(0, back_y + 0.02 + seat_d / 2, S)))
    back_h = H - S - 0.075
    tilt = Matrix.Rotation(math.radians(90 + 2), 4, "X")
    cloth.append((cushion(2 * fx - 0.010, back_h, 0.036, 0.015, 5, 0.012), T(0, back_y + 0.014, S + 0.055 + back_h / 2) @ tilt))
    z = H - 0.028
    pipe.append((tube([(-fx + 0.02, back_y + 0.012, z), (fx - 0.02, back_y + 0.012, z)], 0.0055, 8), I))
    pipe.append((tube([(-fx + 0.03, back_y + seat_d + 0.012, S + 0.018), (fx - 0.03, back_y + seat_d + 0.012, S + 0.018)], 0.0045, 8), I))

    if kind == "powered":
        # The two wheels that keep it from tipping back over a doorstep are its rearmost point.
        for s in (-1, 1):
            x = s * fx * 0.62
            frame.append((tube([(x, -0.16, 0.25), (x, -0.30, 0.20), (x, -0.375, 0.085)], 0.011, radius=0.05), I))
            grip.append((disc(0.045, 0.024), T(x, -0.375, 0.085)))
        # Battery body, motors and a joystick on the right armrest.
        shell.append((cushion(2 * fx - 0.07, 0.46, 0.20, 0.045, 6), T(0, 0.02, 0.265)))
        grip.append((cushion(2 * fx - 0.06, 0.34, 0.05, 0.02, 4), T(0, 0.02, 0.155)))
        frame.append((cushion(2 * fx - 0.06, 0.05, 0.035, 0.015, 4), T(0, 0.262, 0.30)))
        jy = knee_y - 0.02
        shell.append((cushion(0.062, 0.12, 0.045, 0.016, 4), T(fx, jy, S + 0.262)))
        grip.append((tube([(fx, jy + 0.012, S + 0.28), (fx, jy + 0.012, S + 0.325)], 0.008), I))
        grip.append((cushion(0.032, 0.032, 0.024, 0.011, 4), T(fx, jy + 0.012, S + 0.333)))

    for name, parts, mat in (("frame", frame, "paint"), ("fittings", steel, "steel"), ("upholstery", cloth, "cloth"),
                             ("grips", grip, "grip"), ("piping", pipe, "piping"), ("panels", shell, "shell")):
        join(name, parts, m[mat], root)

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
            lo = Vector(map(min, lo, p))
            hi = Vector(map(max, hi, p))
    print(f"{kind}: width {hi.x - lo.x:.3f} (want {d['width']}), behind axle {-lo.y:.3f} (want {d['rear']}), "
          f"ahead {hi.y:.3f} (want {front:.3f}), height {hi.z:.3f} (want {H}), {tris} triangles")
    OUT.mkdir(parents=True, exist_ok=True)
    bpy.ops.export_scene.gltf(filepath=str(OUT / f"chair_{kind}.glb"), export_format="GLB", export_yup=True,
                              export_apply=True, export_animations=False)


def preview(path):
    """Renders the last chair built, to look at it."""
    s = bpy.context.scene
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    s.collection.objects.link(cam)
    cam.location = (1.5, 1.9, 1.25)
    cam.rotation_euler = (Vector((0, 0.17, 0.45)) - cam.location).to_track_quat("-Z", "Y").to_euler()
    cam.data.lens = 60
    s.camera = cam
    for loc, e, size in (((2, 2, 3), 140, 2), ((-3, 0.5, 2), 70, 3), ((0, -3, 2.5), 90, 2)):
        light = bpy.data.objects.new("l", bpy.data.lights.new("l", "AREA"))
        light.data.energy, light.data.size = e, size
        light.location = loc
        light.rotation_euler = (Vector((0, 0, 0.4)) - light.location).to_track_quat("-Z", "Y").to_euler()
        s.collection.objects.link(light)
    s.world = bpy.data.worlds.new("w")
    s.world.use_nodes = True
    s.world.node_tree.nodes["Background"].inputs[0].default_value = (0.75, 0.80, 0.84, 1)
    s.world.node_tree.nodes["Background"].inputs[1].default_value = 0.6
    s.render.engine = "BLENDER_EEVEE" if "BLENDER_EEVEE" in {i.identifier for i in s.render.bl_rna.properties["engine"].enum_items} else "BLENDER_EEVEE_NEXT"
    s.view_settings.view_transform = "Standard"
    s.render.resolution_x, s.render.resolution_y = 900, 900
    s.render.filepath = path
    bpy.ops.render.render(write_still=True)


for kind, dims in CHAIRS.items():
    build(kind, dims)
    if "--preview" in sys.argv:
        preview(str(Path(sys.argv[sys.argv.index("--preview") + 1]) / f"{kind}.png"))
