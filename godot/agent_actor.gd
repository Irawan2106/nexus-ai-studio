extends Node3D
## One office agent: VRM model + procedural pose driven by the Kotlin
## office simulation (positions/status/activities arrive via office_state.json).

const CHARACTERS := [
	"res://characters/AvatarSample_A.vrm",
	"res://characters/AvatarSample_B.vrm",
	"res://characters/AvatarSample_C.vrm",
]
const TS := 0.5
const MAP_W := 40
const MAP_H := 72

const STATUS_COL = {
	"WORKING": Color(0.22, 0.84, 1.0), "CODING": Color(0.22, 0.84, 1.0),
	"THINKING": Color(0.49, 0.63, 1.0), "PLANNING": Color(0.49, 0.63, 1.0),
	"RECEIVING_TASK": Color(0.49, 0.63, 1.0), "RESEARCHING": Color(0.49, 0.63, 1.0),
	"REVIEWING": Color(0.69, 0.55, 1.0), "WAITING_FOR_APPROVAL": Color(0.69, 0.55, 1.0),
	"COMMUNICATING": Color(0.69, 0.55, 1.0),
	"COMPLETED": Color(0.24, 0.86, 0.59), "FAILED": Color(1.0, 0.42, 0.48),
	"IDLE": Color(0.6, 0.65, 0.75), "OFFLINE": Color(0.35, 0.38, 0.45),
}
const ACT_TEXT = {
	"COFFEE": "ngopi", "SLEEP": "tidur", "GAME": "main game",
	"READ": "baca-buku", "STRETCH": "stretch", "CHAT": "ngobrol",
	"PHONE": "hp-an", "NONE": "",
}
const THINK_STATUSES := ["PLANNING", "THINKING", "REVIEWING", "WAITING_FOR_APPROVAL"]
const BUSY := ["RECEIVING_TASK", "PLANNING", "THINKING", "WORKING", "CODING",
	"RESEARCHING", "COMMUNICATING", "REVIEWING", "WAITING_FOR_APPROVAL"]
const ROLES := ["thighL","shinL","thighR","shinR","armL","foreL","armR","foreR",
	"hips","spine","chest","neck","head"]

var agent_id := 0
var agent_name := ""
var status := "IDLE"
var act := "NONE"
var moving := false
var sit := false
var talk := false
var dir := 0

# render state
var cur_pos := Vector3.ZERO
var from_pos := Vector3.ZERO
var to_pos := Vector3.ZERO
var lerp_t := 1.0
var yaw := 0.0
var phase := 0.0
var t := 0.0
var seat_damp := 0.0
var initialized := false

var model: Node3D
var skel: Skeleton3D
var bones := {}                 # role -> bone index
var cur_rot := {}               # bone idx -> Quaternion (damped)
var name_label: Label3D
var act_label: Label3D

static func spawn(agent_id_: int, name_: String):
	var a = load("res://agent_actor.gd").new()
	a.agent_id = agent_id_
	a.agent_name = name_
	a.name = "agent_%d" % agent_id_
	return a

func _ready() -> void:
	visible = false
	var ps: PackedScene = load(CHARACTERS[agent_id % CHARACTERS.size()])
	if ps == null:
		push_error("VRM load failed for agent %d" % agent_id)
		return
	model = ps.instantiate()
	model.scale = Vector3.ONE * 0.55
	add_child(model)
	skel = _find_skeleton(model)
	if skel:
		_setup_bones()
	name_label = _mk_label(1.02, 56)
	name_label.text = agent_name
	act_label = _mk_label(0.86, 32)
	_refresh_label()

func _mk_label(y: float, fs: int) -> Label3D:
	var l := Label3D.new()
	l.position = Vector3(0, y, 0)
	l.billboard = BaseMaterial3D.BILLBOARD_ENABLED
	l.pixel_size = 0.011
	l.font_size = fs
	l.outline_size = 8
	l.modulate = Color.WHITE
	l.no_depth_test = true
	add_child(l)
	return l

func _find_skeleton(n: Node) -> Skeleton3D:
	if n is Skeleton3D: return n
	for c in n.get_children():
		var r := _find_skeleton(c)
		if r: return r
	return null

func _setup_bones() -> void:
	var map := {
		"thighL": "J_Bip_L_UpperLeg", "shinL": "J_Bip_L_LowerLeg",
		"thighR": "J_Bip_R_UpperLeg", "shinR": "J_Bip_R_LowerLeg",
		"armL": "J_Bip_L_UpperArm", "foreL": "J_Bip_L_LowerArm",
		"armR": "J_Bip_R_UpperArm", "foreR": "J_Bip_R_LowerArm",
		"hips": "J_Bip_C_Hips", "spine": "J_Bip_C_Spine",
		"chest": "J_Bip_C_Chest", "neck": "J_Bip_C_Neck",
		"head": "J_Bip_C_Head",
	}
	for role in map:
		var i: int = skel.find_bone(map[role])
		if i >= 0:
			bones[role] = i
			cur_rot[i] = skel.get_bone_pose_rotation(i)

func _refresh_label() -> void:
	var col: Color = STATUS_COL.get(status, STATUS_COL.IDLE)
	name_label.modulate = col
	var sub := ""
	if act != "NONE" and status == "IDLE": sub = ACT_TEXT.get(act, "")
	elif status != "IDLE" and status != "OFFLINE": sub = status.to_lower()
	act_label.text = sub
	act_label.modulate = col.darkened(0.15)

# ---------- state update from Kotlin snapshot ----------

func set_snapshot(d: Dictionary, _now: float) -> void:
	var nx: float = d.get("x", 20.0)
	var ny: float = d.get("y", 36.0)
	to_pos = Vector3(nx * TS - MAP_W * TS * 0.5, 0.0, ny * TS - MAP_H * TS * 0.5)
	if not initialized:
		initialized = true
		visible = true
		cur_pos = to_pos
		from_pos = to_pos
		position = cur_pos
	else:
		from_pos = cur_pos
	lerp_t = 0.0
	var nstatus: String = d.get("status", "IDLE")
	var nact: String = d.get("act", "NONE")
	var nsit: bool = d.get("sit", false) or d.get("perch", false)
	var ndir: int = d.get("dir", 0)
	if nstatus != status or nact != act:
		status = nstatus; act = nact
		_refresh_label()
	moving = d.get("moving", false)
	sit = nsit
	talk = d.get("talk", false)
	dir = ndir

func _process(delta: float) -> void:
	t += delta
	# position lerp (snapshots arrive ~3x/sec)
	if lerp_t < 1.0:
		lerp_t = minf(lerp_t + delta / 0.3, 1.0)
		var k := lerp_t * lerp_t * (3.0 - 2.0 * lerp_t)
		cur_pos = from_pos.lerp(to_pos, k)
	else:
		cur_pos = to_pos
	position = cur_pos

	# facing
	var target_yaw := float(dir) * PI * 0.5
	yaw += wrapf(target_yaw - yaw, -PI, PI) * minf(1.0, delta * 8.0)
	if model:
		model.rotation.y = yaw

	if moving:
		phase += delta * 9.0

	# ---- pose selection (mirrors the 2D pickPose priorities) ----
	var p := _pose(delta)

	# ---- apply damped bone rotations ----
	if skel:
		for role in bones:
			var idx: int = bones[role]
			var target := Basis.from_euler(p[role]).get_rotation_quaternion()
			cur_rot[idx] = cur_rot[idx].slerp(target, minf(1.0, delta * 9.0))
			skel.set_bone_pose_rotation(idx, cur_rot[idx])

	# root offsets for jump / walk bob
	var bob := 0.0
	if moving and lerp_t < 1.0:
		bob += absf(cos(phase)) * 0.025
	if status == "COMPLETED":
		bob += absf(sin(t * 5.5)) * 0.16
	position.y = cur_pos.y + bob

func _new_pose() -> Dictionary:
	var p := {}
	for r in ROLES:
		p[r] = Vector3.ZERO
	return p

static func _add(p: Dictionary, role: String, v: Vector3) -> void:
	p[role] = p[role] + v

func _pose(delta: float) -> Dictionary:
	var p := _new_pose()
	var br := sin(t * 1.7)
	var sw := sin(phase)
	_add(p, "spine", Vector3(br * 0.02, 0, 0))
	_add(p, "head", Vector3(br * 0.015, 0, 0))

	var want_celebrate := status == "COMPLETED"
	var want_fail := status == "FAILED"
	var want_think := status in THINK_STATUSES
	var want_talk := talk or status == "COMMUNICATING" or (status == "IDLE" and act == "CHAT")
	var want_sit := sit and not moving
	var want_sleep := status == "IDLE" and act == "SLEEP" and not moving
	var want_read := status == "IDLE" and act == "READ" and not moving
	var want_coffee := status == "IDLE" and act == "COFFEE" and not moving
	var want_stretch := status == "IDLE" and act == "STRETCH" and not moving
	var want_phone := (status == "IDLE" and (act == "PHONE" or act == "GAME") and not moving)
	var want_type := status in BUSY and not moving

	# seat damping lowers the model toward the chair
	var seat_target := 1.0 if (want_sit or want_sleep or want_read or
		want_coffee or want_phone) else 0.0
	seat_damp = move_toward(seat_damp, seat_target, delta * 4.0)
	if model:
		model.position.y = -0.14 * seat_damp

	if status == "OFFLINE":
		_add(p, "spine", Vector3(br * 0.01, 0, 0))
		_add(p, "armL", Vector3(0.15, 0, 0))
		_add(p, "armR", Vector3(0.15, 0, 0))
	elif want_celebrate:
		_add(p, "armL", Vector3(-2.9, 0, 0))
		_add(p, "armR", Vector3(-2.9, 0, 0))
		_add(p, "foreL", Vector3(-0.4, 0, 0))
		_add(p, "foreR", Vector3(-0.4, 0, 0))
		_add(p, "spine", Vector3(-0.15, 0, 0))
	elif want_fail:
		_add(p, "head", Vector3(0.55 + br * 0.05, 0, 0))
		_add(p, "spine", Vector3(0.18, 0, 0))
		_add(p, "armL", Vector3(0.25, 0, sin(t * 1.2) * 0.06))
		_add(p, "armR", Vector3(0.25, 0, -sin(t * 1.2) * 0.06))
	elif want_think:
		_add(p, "armR", Vector3(-0.75, 0, 0))
		_add(p, "foreR", Vector3(-1.15, 0, 0))
		_add(p, "head", Vector3(0.18, 0, 0.18))
	elif want_talk:
		_add(p, "head", Vector3(sin(t * 2.6) * 0.07, sin(t * 1.3) * 0.12, 0))
		_add(p, "armR", Vector3(-0.5 - sin(t * 3.1) * 0.2, 0, 0))
		_add(p, "foreR", Vector3(-0.7, 0, 0))
	elif want_sleep:
		_sit(p, 1.0)
		_add(p, "head", Vector3(0.75, 0, 0))
		_add(p, "armL", Vector3(0.2, 0, 0))
		_add(p, "armR", Vector3(0.2, 0, 0))
	elif want_sit:
		_sit(p, 1.0)
		if want_type:
			_type(p, t * 11.0)
		else:
			_add(p, "head", Vector3(br * 0.02, 0, 0))
	elif want_read:
		_sit(p, 0.6)
		_add(p, "head", Vector3(0.5, 0, 0))
		_add(p, "armL", Vector3(-0.85, 0, 0))
		_add(p, "armR", Vector3(-0.85, 0, 0))
		_add(p, "foreL", Vector3(-0.55, 0, 0))
		_add(p, "foreR", Vector3(-0.55, 0, 0))
	elif want_coffee:
		_sit(p, 0.4)
		_add(p, "armL", Vector3(-1.0, 0, 0))
		_add(p, "foreL", Vector3(-0.9, 0, 0))
		_add(p, "head", Vector3(0.12, 0, 0))
	elif want_stretch:
		var st := sin(t * 1.1)
		_add(p, "armL", Vector3(-2.7 * absf(st), 0, 0))
		_add(p, "armR", Vector3(-2.7 * absf(st), 0, 0))
		_add(p, "spine", Vector3(0, 0, st * 0.12))
		_add(p, "head", Vector3(-0.2, 0, 0))
	elif want_phone:
		_sit(p, 0.5)
		_add(p, "armL", Vector3(-0.85, 0, 0))
		_add(p, "armR", Vector3(-0.85, 0, 0))
		_add(p, "foreL", Vector3(-0.75, 0, 0))
		_add(p, "foreR", Vector3(-0.75, 0, 0))
		_add(p, "head", Vector3(0.32 if act == "PHONE" else 0.12, 0, 0))
		if act == "GAME":
			_add(p, "foreL", Vector3(0, 0, sin(t * 14.0) * 0.12))
			_add(p, "foreR", Vector3(0, 0, -sin(t * 14.0) * 0.12))
	elif want_type:
		_type(p, t * 11.0)
	elif moving:
		_walk(p, sw, cos(phase))
		_add(p, "spine", Vector3(0.1, 0, 0))
	else:
		_add(p, "spine", Vector3(0, 0, sin(t * 0.9) * 0.02))
		_add(p, "head", Vector3(0, sin(t * 0.7) * 0.06, 0))
	return p

static func _walk(p: Dictionary, sw: float, cw: float) -> void:
	_add(p, "thighL", Vector3(sw * 0.55, 0, 0))
	_add(p, "thighR", Vector3(-sw * 0.55, 0, 0))
	_add(p, "shinL", Vector3(maxf(0.0, -sw) * 0.9, 0, 0))
	_add(p, "shinR", Vector3(maxf(0.0, sw) * 0.9, 0, 0))
	_add(p, "armL", Vector3(-sw * 0.38, 0, 0))
	_add(p, "armR", Vector3(sw * 0.38, 0, 0))
	_add(p, "foreL", Vector3(-0.25, 0, 0))
	_add(p, "foreR", Vector3(-0.25, 0, 0))
	_add(p, "spine", Vector3(0.12, 0, 0))
	_add(p, "head", Vector3(-0.05, 0, 0))

static func _sit(p: Dictionary, k: float) -> void:
	_add(p, "thighL", Vector3(-1.45 * k, 0, 0))
	_add(p, "thighR", Vector3(-1.45 * k, 0, 0))
	_add(p, "shinL", Vector3(1.55 * k, 0, 0))
	_add(p, "shinR", Vector3(1.55 * k, 0, 0))
	_add(p, "spine", Vector3(-0.08 * k, 0, 0))
	_add(p, "armL", Vector3(-0.15 * k, 0, 0))
	_add(p, "armR", Vector3(-0.15 * k, 0, 0))

static func _type(p: Dictionary, ph: float) -> void:
	_add(p, "armL", Vector3(-0.55, 0, 0))
	_add(p, "armR", Vector3(-0.55, 0, 0))
	_add(p, "foreL", Vector3(-0.85, 0, sin(ph) * 0.18))
	_add(p, "foreR", Vector3(-0.85, 0, -sin(ph) * 0.18))
	_add(p, "head", Vector3(0.28, 0, 0))
	_add(p, "spine", Vector3(0.06, 0, 0))
