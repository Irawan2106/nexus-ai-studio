extends RefCounted
## Builds the 3D office diorama from office_map.gd (port of OfficeMap.kt).
## Everything static is merged into two vertex-colored meshes: one opaque,
## one emissive (bucketed per color so each glows its own tint).

const MapData = preload("res://office_map.gd")

const TS := 0.5            # world units per 2D tile
const WALL_H := 1.35
const KIND = MapData.KIND

# palette
const COL = {
	"desk": Color(0.30, 0.20, 0.11), "chair": Color(0.10, 0.10, 0.13),
	"sofa": Color(0.38, 0.28, 0.35), "table": Color(0.30, 0.20, 0.11),
	"shelf": Color(0.22, 0.15, 0.09), "locker": Color(0.16, 0.17, 0.22),
	"server": Color(0.07, 0.08, 0.10), "board": Color(0.08, 0.10, 0.14),
	"screen": Color(0.03, 0.04, 0.06), "holo": Color(0.05, 0.10, 0.14),
	"neon": Color(0.05, 0.05, 0.06), "rug": Color(0.30, 0.26, 0.20),
	"plant_pot": Color(0.25, 0.14, 0.08), "plant": Color(0.16, 0.42, 0.18),
	"tree_trunk": Color(0.28, 0.17, 0.09), "tree": Color(0.13, 0.38, 0.16),
	"coffee": Color(0.55, 0.35, 0.18), "vending": Color(0.35, 0.12, 0.16),
	"fountain": Color(0.25, 0.30, 0.38), "water": Color(0.25, 0.65, 0.95),
	"whiteboard": Color(0.75, 0.78, 0.82), "wall": Color(0.08, 0.09, 0.14),
}
const GLOW = {
	"screen": Color(0.15, 0.55, 0.9), "holo": Color(0.2, 0.7, 1.0),
	"board": Color(0.2, 0.7, 1.0), "water": Color(0.25, 0.65, 0.95),
	"whiteboard": Color(0.85, 0.9, 1.0), "coffee": Color(1.0, 0.6, 0.25),
	"vending": Color(1.0, 0.3, 0.4), "server_led": Color(0.2, 0.9, 0.5),
	"neon": Color(0.4, 0.8, 1.0),
}

static func tile_to_world(tx: float, ty: float) -> Vector3:
	return Vector3(tx * TS - MapData.W * TS * 0.5, 0.0, ty * TS - MapData.H * TS * 0.5)

static func _rgb(v: int) -> Color:
	return Color8((v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF)

# ---------- mesh builder: colored boxes merged into one ArrayMesh ----------
class MB:
	var st := SurfaceTool.new()
	func _init() -> void:
		st.begin(Mesh.PRIMITIVE_TRIANGLES)

	func quad(p: Array, n: Vector3, c: Color) -> void:
		var tris := [[0,1,2],[0,2,3]]
		for t in tris:
			for i in t:
				st.set_normal(n)
				st.set_color(c)
				st.set_uv(Vector2.ZERO)
				st.add_vertex(p[i])

	func box(c: Vector3, s: Vector3, col: Color) -> void:
		var x := c.x - s.x*0.5; var y := c.y - s.y*0.5; var z := c.z - s.z*0.5
		var X := c.x + s.x*0.5; var Y := c.y + s.y*0.5; var Z := c.z + s.z*0.5
		quad([Vector3(x,y,z),Vector3(X,y,z),Vector3(X,Y,z),Vector3(x,Y,z)], Vector3(0,0,-1), col)
		quad([Vector3(X,y,Z),Vector3(x,y,Z),Vector3(x,Y,Z),Vector3(X,Y,Z)], Vector3(0,0,1), col)
		quad([Vector3(x,y,Z),Vector3(x,y,z),Vector3(x,Y,z),Vector3(x,Y,Z)], Vector3(-1,0,0), col)
		quad([Vector3(X,y,z),Vector3(X,y,Z),Vector3(X,Y,Z),Vector3(X,Y,z)], Vector3(1,0,0), col)
		quad([Vector3(x,Y,z),Vector3(X,Y,z),Vector3(X,Y,Z),Vector3(x,Y,Z)], Vector3(0,1,0), col)
		quad([Vector3(x,y,Z),Vector3(X,y,Z),Vector3(X,y,z),Vector3(x,y,z)], Vector3(0,-1,0), col)

	func commit() -> ArrayMesh:
		return st.commit()

static func _solid_mat() -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.vertex_color_use_as_albedo = true
	m.roughness = 0.9
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	return m

static func _glow_mat(col: Color) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.vertex_color_use_as_albedo = true
	m.emission_enabled = true
	m.emission = col
	m.emission_energy_multiplier = 1.8
	m.roughness = 0.6
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	return m

static func glow_box(glows: Dictionary, c: Vector3, s: Vector3, col: Color) -> void:
	if not glows.has(col):
		glows[col] = MB.new()
	glows[col].box(c, s, Color.WHITE)

## Build everything under `parent`.
static func build(parent: Node3D) -> void:
	var solid := MB.new()
	var glows := {}   # Color -> MB

	var floor_col := {}
	for r in MapData.ROOMS:
		floor_col[r.id] = [_rgb(r.floor), _rgb(r.floorAlt)]
	var atrium: Array = floor_col.get("plaza", [Color(0.3,0.3,0.25), Color(0.35,0.35,0.3)])
	floor_col["door"] = atrium

	var letter_zone := {
		"E":"exec","V":"dev","G":"eng","R":"research","M":"meeting","A":"lounge",
		"S":"server","B":"break","O":"obs","P":"display","Y":"garden",
	}

	# --- tile grid: floors + walls (zone from the ASCII letter, like Kotlin) ---
	for y in MapData.H:
		var row: String = MapData.ASCII[y]
		for x in MapData.W:
			var ch := row.substr(x, 1)
			var w := tile_to_world(x + 0.5, y + 0.5)
			if ch == "#":
				solid.box(w + Vector3(0, WALL_H*0.5, 0), Vector3(TS, WALL_H, TS), COL.wall)
			elif ch == " ":
				continue
			else:
				var zid := "plaza" if ch == "." else letter_zone.get(ch, "plaza")
				var cols: Array = floor_col.get(zid, atrium)
				var c: Color = cols[(x + y) % 2]
				if ch == "D": c = atrium[0]
				solid.box(w + Vector3(0, 0.01, 0), Vector3(TS*0.995, 0.02, TS*0.995), c)

	# --- furniture ---
	var accent_of := {}
	for r in MapData.ROOMS: accent_of[r.id] = _rgb(r.accent)
	var krev := {}
	for k in MapData.KIND: krev[MapData.KIND[k]] = k

	for f in MapData.FURN:
		var kind := str(krev[int(f[0])])
		var fx: int = f[1]; var fy: int = f[2]
		var fw: int = f[3]; var fh: int = f[4]; var room: String = f[5]
		var variant: int = f[6]
		var cx := (fx + fw * 0.5) * TS - MapData.W * TS * 0.5
		var cz := (fy + fh * 0.5) * TS - MapData.H * TS * 0.5
		var c := Vector3(cx, 0, cz)
		var sx := fw * TS; var sz := fh * TS
		var acc: Color = accent_of.get(room, Color(0.4,0.6,1.0))
		match kind:
			"DESK":
				solid.box(c + Vector3(0, 0.72, 0), Vector3(sx*0.96, 0.1, sz*0.96), COL.desk)
				for lx in [-sx*0.4, sx*0.4]:
					for lz in [-sz*0.35, sz*0.35]:
						solid.box(c + Vector3(lx, 0.36, lz), Vector3(0.07, 0.72, 0.07), COL.server)
				var mon := Vector3(c.x - sx*0.13, 0, c.z - sz*0.32)
				solid.box(mon + Vector3(0, 1.0, 0), Vector3(0.6, 0.4, 0.06), COL.screen)
				solid.box(mon + Vector3(0, 0.78, 0), Vector3(0.08, 0.26, 0.08), COL.server)
				glow_box(glows, mon + Vector3(0, 1.0, 0.035), Vector3(0.5, 0.3, 0.02), GLOW.screen)
			"CHAIR":
				solid.box(c + Vector3(0, 0.42, 0), Vector3(sx*0.7, 0.07, sz*0.7), COL.chair)
				solid.box(c + Vector3(0, 0.75, -sz*0.32), Vector3(sx*0.7, 0.6, 0.07), COL.chair)
				solid.box(c + Vector3(0, 0.22, 0), Vector3(0.08, 0.44, 0.08), COL.chair)
			"SOFA":
				var col: Color = COL.sofa if variant == 0 else Color(0.30, 0.24, 0.30)
				solid.box(c + Vector3(0, 0.32, 0), Vector3(sx*0.95, 0.5, sz*0.9), col)
				solid.box(c + Vector3(0, 0.68, -sz*0.38), Vector3(sx*0.95, 0.55, 0.14), col)
			"TABLE":
				solid.box(c + Vector3(0, 0.72, 0), Vector3(sx*0.95, 0.1, sz*0.9), COL.table)
				for lx in [-sx*0.38, sx*0.38]:
					for lz in [-sz*0.3, sz*0.3]:
						solid.box(c + Vector3(lx, 0.36, lz), Vector3(0.07, 0.72, 0.07), COL.server)
			"SHELF", "LOCKER":
				solid.box(c + Vector3(0, 0.85, 0), Vector3(sx*0.9, 1.7, sz*0.9), COL.shelf)
				for s in range(3):
					solid.box(c + Vector3(0, 0.35 + s*0.45, sz*0.46), Vector3(sx*0.8, 0.04, 0.02), COL.desk)
			"SERVER":
				solid.box(c + Vector3(0, 0.9, 0), Vector3(sx*0.92, 1.8, sz*0.92), COL.server)
				for r in range(4):
					glow_box(glows, c + Vector3(0, 0.45 + r*0.32, sz*0.47), Vector3(sx*0.7, 0.06, 0.02), GLOW.server_led)
			"BOARD":
				solid.box(c + Vector3(0, 1.0, 0), Vector3(sx*0.95, 1.7, 0.12), COL.board)
				glow_box(glows, c + Vector3(0, 1.0, 0.07), Vector3(sx*0.85, 1.5, 0.02), GLOW.board)
			"SCREEN":
				solid.box(c + Vector3(0, 0.5, 0), Vector3(0.08, 1.0, 0.08), COL.server)
				solid.box(c + Vector3(0, 1.35, 0), Vector3(sx*0.9, minf(sz*3.0, 1.2), 0.08), COL.screen)
				glow_box(glows, c + Vector3(0, 1.35, 0.05), Vector3(sx*0.8, minf(sz*3.0, 1.1) - 0.08, 0.02), GLOW.screen)
			"HOLO":
				solid.box(c + Vector3(0, 0.4, 0), Vector3(0.08, 0.8, 0.08), COL.server)
				glow_box(glows, c + Vector3(0, 1.5, 0), Vector3(sx*0.8, 0.7, 0.05), GLOW.holo)
			"NEON":
				glow_box(glows, c + Vector3(0, 0.06, 0), Vector3(sx*0.98, 0.05, maxf(sz*0.5, 0.08)), GLOW.neon)
			"RUG":
				solid.box(c + Vector3(0, 0.02, 0), Vector3(sx*0.98, 0.03, sz*0.98), acc.darkened(0.25))
			"PLANT":
				solid.box(c + Vector3(0, 0.18, 0), Vector3(0.3, 0.36, 0.3), COL.plant_pot)
				solid.box(c + Vector3(0, 0.55, 0), Vector3(0.42, 0.45, 0.42), COL.plant)
				solid.box(c + Vector3(0, 0.85, 0), Vector3(0.3, 0.25, 0.3), COL.plant.lightened(0.1))
			"TREE":
				solid.box(c + Vector3(0, 0.5, 0), Vector3(0.28, 1.0, 0.28), COL.tree_trunk)
				solid.box(c + Vector3(0, 1.5, 0), Vector3(sx*0.85, 1.0, sz*0.85), COL.tree)
				solid.box(c + Vector3(0, 2.2, 0), Vector3(sx*0.6, 0.7, sz*0.6), COL.tree.lightened(0.12))
			"COFFEE", "VENDING":
				var bc: Color = COL.coffee if kind == "COFFEE" else COL.vending
				solid.box(c + Vector3(0, 0.55, 0), Vector3(sx*0.85, 1.1, sz*0.85), bc)
				var gc: Color = GLOW.coffee if kind == "COFFEE" else GLOW.vending
				glow_box(glows, c + Vector3(0, 0.85, sz*0.44), Vector3(sx*0.6, 0.35, 0.02), gc)
			"FOUNTAIN":
				solid.box(c + Vector3(0, 0.22, 0), Vector3(sx*0.95, 0.44, sz*0.95), COL.fountain)
				glow_box(glows, c + Vector3(0, 0.4, 0), Vector3(sx*0.8, 0.06, sz*0.8), GLOW.water)
			"WHITEBOARD":
				solid.box(c + Vector3(0, 0.95, 0), Vector3(sx*0.95, 0.85, 0.08), COL.whiteboard)
				glow_box(glows, c + Vector3(0, 0.95, 0.045), Vector3(sx*0.88, 0.75, 0.02), GLOW.whiteboard)

	# --- commit meshes ---
	var mi := MeshInstance3D.new()
	mi.mesh = solid.commit()
	mi.material_override = _solid_mat()
	parent.add_child(mi)

	for col in glows:
		var gmi := MeshInstance3D.new()
		gmi.mesh = glows[col].commit()
		gmi.material_override = _glow_mat(col)
		parent.add_child(gmi)

	# ground plane far below
	var ground := MeshInstance3D.new()
	var pm := PlaneMesh.new()
	pm.size = Vector2(120, 140)
	ground.mesh = pm
	var gm := StandardMaterial3D.new()
	gm.albedo_color = Color(0.015, 0.02, 0.035)
	ground.material_override = gm
	ground.position = Vector3(0, -0.08, 0)
	parent.add_child(ground)
