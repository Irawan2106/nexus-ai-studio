extends Node3D
## NEXUS office spike — procedural low-poly diorama.
## Spike scope: static geometry + colored agent capsules + night lighting.
## Real version will receive agent positions/status via AppPlugin signals.

const FLOOR_SIZE := 18.0
const DESK_COL := Color(0.16, 0.12, 0.09)
const WOOD_COL := Color(0.28, 0.17, 0.09)
const SCREEN_COL := Color(0.15, 0.55, 0.9)
const SERVER_COL := Color(0.08, 0.09, 0.11)

var agents: Array[Node3D] = []
var agent_phase: Array[float] = []

func _ready() -> void:
	_build_environment()
	_build_floor()
	_build_office()
	_build_agents()
	var cam := Camera3D.new()
	cam.position = Vector3(0, 9.5, 10.5)
	cam.rotation_degrees = Vector3(-42, 0, 0)
	cam.fov = 45.0
	add_child(cam)
	cam.current = true
	# gentle camera drift for life
	cam.pivot_offset = Vector3.ZERO

func _process(delta: float) -> void:
	var t := Time.get_ticks_msec() / 1000.0
	for i in range(agents.size()):
		var a: Node3D = agents[i]
		# idle bob + tiny sway
		a.position.y = 0.55 + sin(t * 2.0 + agent_phase[i]) * 0.03
		a.rotation.y = sin(t * 0.7 + agent_phase[i]) * 0.15

# ---------- helpers ----------

func _mat(col: Color, emission := Color(0,0,0), emit_energy := 0.0) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = col
	m.roughness = 0.85
	if emit_energy > 0.0:
		m.emission_enabled = true
		m.emission = emission
		m.emission_energy_multiplier = emit_energy
	return m

func _box(parent: Node3D, size: Vector3, pos: Vector3, col: Color,
		emit := Color(0,0,0), emit_energy := 0.0) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	var bm := BoxMesh.new()
	bm.size = size
	mi.mesh = bm
	mi.material_override = _mat(col, emit, emit_energy)
	mi.position = pos
	parent.add_child(mi)
	return mi

# ---------- scene ----------

func _build_environment() -> void:
	var env := WorldEnvironment.new()
	var e := Environment.new()
	e.background_mode = Environment.BG_COLOR
	e.background_color = Color(0.02, 0.03, 0.05)
	e.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	e.ambient_light_color = Color(0.35, 0.4, 0.55)
	e.ambient_light_energy = 0.5
	e.tonemap_mode = Environment.TONE_MAPPER_FILMIC
	e.glow_enabled = true
	e.glow_intensity = 0.4
	e.glow_bloom = 0.1
	env.environment = e
	add_child(env)

	# key light — warm, like office lamps
	var sun := DirectionalLight3D.new()
	sun.light_color = Color(1.0, 0.85, 0.7)
	sun.light_energy = 0.7
	sun.rotation_degrees = Vector3(-55, -30, 0)
	sun.shadow_enabled = true
	add_child(sun)

	# cool fill from opposite side
	var fill := DirectionalLight3D.new()
	fill.light_color = Color(0.4, 0.55, 0.9)
	fill.light_energy = 0.35
	fill.rotation_degrees = Vector3(-40, 150, 0)
	add_child(fill)

func _build_floor() -> void:
	var floor_mi := MeshInstance3D.new()
	var pm := PlaneMesh.new()
	pm.size = Vector2(FLOOR_SIZE, FLOOR_SIZE)
	floor_mi.mesh = pm
	var fm := _mat(WOOD_COL)
	fm.uv1_scale = Vector3(6, 6, 1)  # plank-ish tiling
	floor_mi.material_override = fm
	add_child(floor_mi)

	# subtle grid lines via thin dark boxes every 2 units
	for i in range(-4, 5):
		_box(self, Vector3(FLOOR_SIZE, 0.01, 0.03), Vector3(0, 0.005, i * 2.0),
			Color(0.12, 0.08, 0.05))
		_box(self, Vector3(0.03, 0.01, FLOOR_SIZE), Vector3(i * 2.0, 0.005, 0),
			Color(0.12, 0.08, 0.05))

func _build_office() -> void:
	# two rows of desks — 4 per row, like the real map zones
	for row in range(2):
		for col in range(4):
			var x := (col - 1.5) * 3.4
			var z := (row - 0.5) * 5.5 - 1.0
			_build_desk(Vector3(x, 0, z))
	# server racks along the back wall
	for i in range(4):
		_build_server_rack(Vector3(-6.0 + i * 1.2, 0, -7.6))
	# meeting table center-back
	_box(self, Vector3(4.5, 0.12, 1.6), Vector3(0, 0.75, -6.5), DESK_COL)
	_box(self, Vector3(0.3, 0.75, 0.3), Vector3(-1.8, 0.375, -6.5), SERVER_COL)
	_box(self, Vector3(0.3, 0.75, 0.3), Vector3(1.8, 0.375, -6.5), SERVER_COL)
	# holo board above meeting table — emissive panel
	_box(self, Vector3(3.6, 2.2, 0.08), Vector3(0, 2.6, -7.45),
		Color(0.05, 0.1, 0.14), Color(0.2, 0.7, 1.0), 0.9)

func _build_desk(p: Vector3) -> void:
	# desktop
	_box(self, Vector3(1.9, 0.1, 0.95), p + Vector3(0, 0.72, 0), DESK_COL)
	# legs
	for sx in [-0.8, 0.8]:
		for sz in [-0.35, 0.35]:
			_box(self, Vector3(0.09, 0.72, 0.09),
				p + Vector3(sx, 0.36, sz), SERVER_COL)
	# monitor — emissive screen, the "lit workstation" cue
	_box(self, Vector3(0.65, 0.45, 0.06), p + Vector3(-0.4, 1.05, -0.28),
		Color(0.03, 0.04, 0.06), SCREEN_COL, 1.6)
	_box(self, Vector3(0.08, 0.3, 0.08), p + Vector3(-0.4, 0.85, -0.28), SERVER_COL)
	# warm desk lamp glow point
	var lamp := OmniLight3D.new()
	lamp.light_color = Color(1.0, 0.75, 0.45)
	lamp.light_energy = 0.55
	lamp.omni_range = 3.5
	lamp.position = p + Vector3(0.7, 1.3, 0.2)
	add_child(lamp)

func _build_server_rack(p: Vector3) -> void:
	_box(self, Vector3(0.9, 2.0, 0.7), p + Vector3(0, 1.0, 0), SERVER_COL)
	# LED dots — emissive small boxes on the front face
	for r in range(5):
		for c in range(2):
			var on := (r * 7 + c * 3 + int(p.x * 10)) % 3 != 0
			_box(self, Vector3(0.12, 0.08, 0.02),
				p + Vector3(-0.25 + c * 0.5, 0.4 + r * 0.32, 0.36),
				Color(0.1, 0.1, 0.1),
				Color(0.2, 0.9, 0.5) if on else Color(0.4, 0.1, 0.1),
				1.8 if on else 0.8)

func _build_agents() -> void:
	# 7 agent slots at desks — capsule bodies + head sphere, distinct colors
	var cols := [
		Color(0.85, 0.85, 0.9),  # Gemini — silver/suit
		Color(1.0, 0.55, 0.15),  # Devin — orange hoodie
		Color(0.6, 0.35, 0.95),  # OpenCode — purple
		Color(1.0, 0.35, 0.7),   # Kilo — pink idol
		Color(0.55, 0.45, 0.3),  # Hermes — earth tone
		Color(0.3, 0.5, 0.9),    # Groq — blue lab
		Color(0.7, 0.85, 0.3),   # generic — green
	]
	for row in range(2):
		for col in range(4):
			var idx := row * 4 + col
			if idx >= cols.size():
				break
			var x := (col - 1.5) * 3.4 + 0.9   # beside each desk
			var z := (row - 0.5) * 5.5 - 1.0 + 0.4
			var ag := _make_agent(cols[idx], idx)
			ag.position = Vector3(x, 0.55, z)
			add_child(ag)
			agents.append(ag)
			agent_phase.append(idx * 1.7)

func _make_agent(col: Color, idx: int) -> Node3D:
	var root := Node3D.new()
	# body capsule
	var body := MeshInstance3D.new()
	var cap := CapsuleMesh.new()
	cap.radius = 0.22
	cap.height = 0.6
	body.mesh = cap
	body.material_override = _mat(col)
	body.position.y = 0.35
	root.add_child(body)
	# head sphere
	var head := MeshInstance3D.new()
	var sm := SphereMesh.new()
	sm.radius = 0.2
	sm.height = 0.4
	head.mesh = sm
	var skin := Color(1.0, 0.85, 0.7)
	head.material_override = _mat(skin)
	head.position.y = 0.78
	root.add_child(head)
	# hair cap — slightly bigger flattened sphere on top, agent-colored darker
	var hair := MeshInstance3D.new()
	var hm := SphereMesh.new()
	hm.radius = 0.21
	hm.height = 0.3
	hair.mesh = hm
	hair.material_override = _mat(col.darkened(0.35))
	hair.position.y = 0.88
	hair.scale = Vector3(1.0, 0.7, 1.0)
	root.add_child(hair)
	return root
