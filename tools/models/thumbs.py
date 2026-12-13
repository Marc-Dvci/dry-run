"""Renders the card's picture of each chair from the app's own models, all from the same camera, so their
sizes compare at a glance.

Run:  blender --background --factory-startup --python tools/models/thumbs.py -- app/src/main/assets/models app/src/main/res/drawable-nodpi
"""

import math
import sys
from pathlib import Path

import bpy
from mathutils import Vector

args = sys.argv[sys.argv.index("--") + 1 :]
MODELS, OUT = Path(args[0]).resolve(), Path(args[1]).resolve()
OUT.mkdir(parents=True, exist_ok=True)


def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 64
    scene.cycles.use_denoising = True
    scene.cycles.device = "CPU"
    scene.render.threads_mode = "FIXED"
    scene.render.threads = 4
    scene.render.film_transparent = True
    scene.render.resolution_x = 560
    scene.render.resolution_y = 440
    # One crop for all three, so a bigger chair still looks bigger.
    scene.render.use_border = True
    scene.render.use_crop_to_border = True
    scene.render.border_min_x, scene.render.border_max_x = 0.16, 0.83
    scene.render.border_min_y, scene.render.border_max_y = 0.045, 0.985
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("world")
    world.use_nodes = True
    world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.55, 0.6, 0.63, 1)
    world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.9
    scene.world = world
    return scene


def light(name, kind, energy, at, size=1.0):
    data = bpy.data.lights.new(name, kind)
    data.energy = energy
    if kind == "AREA":
        data.size = size
    o = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(o)
    o.location = at
    o.rotation_euler = (Vector((0, 0.2, 0.5)) - Vector(at)).to_track_quat("-Z", "Y").to_euler()


def camera(scene):
    data = bpy.data.cameras.new("camera")
    data.lens = 82
    cam = bpy.data.objects.new("camera", data)
    bpy.context.collection.objects.link(cam)
    # Three quarters from the front left, a little above the seat: the footrests, a drive wheel and the back show.
    cam.location = (-2.55, 3.05, 1.75)
    target = Vector((0.0, 0.2, 0.47))
    cam.rotation_euler = (target - cam.location).to_track_quat("-Z", "Y").to_euler()
    scene.camera = cam


for glb in sorted(MODELS.glob("chair_*.glb")):
    scene = reset()
    bpy.ops.import_scene.gltf(filepath=str(glb))
    camera(scene)
    light("key", "AREA", 260, (-2.0, 2.4, 3.0), size=2.5)
    light("rim", "AREA", 160, (2.2, -1.8, 2.2), size=2.0)
    scene.render.filepath = str(OUT / f"{glb.stem}.png")
    bpy.ops.render.render(write_still=True)
    print("rendered", scene.render.filepath)
