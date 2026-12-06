extends Node3D
## NEXUS office — 3D diorama driven by the Kotlin office simulation.
## OfficeViewModel writes actor snapshots to user://office_state.json;
## this scene polls it and animates VRM agents procedurally.

const World = preload("res://office_world.gd")
const Actor = preload("res://agent_actor.gd")

const STATE_FILES := [
	"user://office_state.json",
	"/data/user/0/com.nexus.studio/files/office_state.json",
	"/data/data/com.nexus.studio/files/office_state.json",
]
const POLL_SEC := 0.3

var actors := {}          # agent_id -> actor Node3D
var poll_t := 0.0
var cam: Camera3D

func _ready() -> void:
	Engine.max_fps = 30
	var vp := get_viewport()
	vp.scaling_3d_scale = 0.75
	_build_environment()
	World.build(self)
	cam = Camera3D.new()
	# portrait map is 20 x 36 world units; frame it from the south, tilted down
	cam.position = Vector3(0, 21.0, 23.5)
	cam.rotation_degrees = Vector3(-42, 0, 0)
	cam.fov = 46.0
	add_child(cam)
	cam.current = true
	_poll_state()

func _process(delta: float) -> void:
	poll_t += delta
	if poll_t >= POLL_SEC:
		poll_t = 0.0
		_poll_state()

func _poll_state() -> void:
	var f: FileAccess = null
	for path in STATE_FILES:
		if FileAccess.file_exists(path):
			f = FileAccess.open(path, FileAccess.READ)
			if f != null:
				break
	if f == null:
		return
	var txt := f.get_as_text()
	f.close()
	var data = JSON.parse_string(txt)
	if typeof(data) != TYPE_DICTIONARY:
		return
	var list: Array = data.get("agents", [])
	var now := Time.get_ticks_msec() / 1000.0
	var seen := {}
	for d in list:
		if typeof(d) != TYPE_DICTIONARY:
			continue
		var id: int = int(d.get("id", 0))
		seen[id] = true
		var a = actors.get(id)
		if a == null:
			a = Actor.spawn(id, str(d.get("name", "AGENT %d" % id)))
			add_child(a)
			actors[id] = a
		a.set_snapshot(d, now)
	# drop agents that left
	for id in actors.keys():
		if not seen.has(id):
			actors[id].queue_free()
			actors.erase(id)

func _build_environment() -> void:
	var env := WorldEnvironment.new()
	var e := Environment.new()
	e.background_mode = Environment.BG_COLOR
	e.background_color = Color(0.02, 0.03, 0.05)
	e.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	e.ambient_light_color = Color(0.35, 0.4, 0.55)
	e.ambient_light_energy = 0.55
	e.tonemap_mode = Environment.TONE_MAPPER_FILMIC
	env.environment = e
	add_child(env)

	# key light — warm, like office lamps
	var sun := DirectionalLight3D.new()
	sun.light_color = Color(1.0, 0.85, 0.7)
	sun.light_energy = 0.75
	sun.rotation_degrees = Vector3(-55, -30, 0)
	add_child(sun)

	# cool fill from opposite side
	var fill := DirectionalLight3D.new()
	fill.light_color = Color(0.4, 0.55, 0.9)
	fill.light_energy = 0.35
	fill.rotation_degrees = Vector3(-40, 150, 0)
	add_child(fill)
