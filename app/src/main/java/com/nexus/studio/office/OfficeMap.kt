package com.nexus.studio.office

/**
 * Static office layout: tile grid, rooms, walls, doors, furniture and desk
 * slots. All coordinates are in TILES (16px each in world space).
 *
 * Grid is 48x32. Four columns of rooms (x 1-10 / 13-22 / 25-34 / 37-46)
 * separated by vertical corridors (x 11-12, 23-24, 35-36); horizontal
 * corridors at y 10-11 and y 21-22 connect everything. Room rects INCLUDE
 * their wall ring; the floor is the rect shrunk by one tile.
 *
 * Layout (10 rooms + open CENTRAL HALL):
 *   row 1 (y1-9)   : EXECUTIVE | DEV STUDIO | ENGINEERING | RESEARCH
 *   row 2 (y12-20) : ASSISTANT | MEETING  | TASK CONTROL | BREAK ROOM
 *   row 3 (y23-31) : ANALYSIS   | SERVER   | CENTRAL HALL (open, x25-46)
 */
object OfficeMap {

    const val TILE = 16
    const val W = 48
    const val H = 32
    const val VOID = 0
    const val FLOOR = 1
    const val WALL = 2
    const val DOOR = 3

    data class Room(
        val id: String, val name: String,
        val x: Int, val y: Int, val w: Int, val h: Int,
        val floor: Int, val floorAlt: Int, val accent: Int,
        val wall: Int = 0xFF141B2B.toInt(),
    ) {
        val innerX get() = x + 1
        val innerY get() = y + 1
        val innerW get() = w - 2
        val innerH get() = h - 2
        val cx get() = x + w / 2
        val cy get() = y + h / 2
    }

    val rooms = listOf(
        Room("exec", "EXECUTIVE", 1, 1, 10, 9,
            floor = 0xFF0D1622.toInt(), floorAlt = 0xFF101C2C.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("dev", "DEV STUDIO", 13, 1, 10, 9,
            floor = 0xFF0B1420.toInt(), floorAlt = 0xFF0F1B2A.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("eng", "ENGINEERING", 25, 1, 10, 9,
            floor = 0xFF120F1E.toInt(), floorAlt = 0xFF181430.toInt(), accent = 0xFFF97316.toInt()),
        Room("research", "RESEARCH", 37, 1, 10, 9,
            floor = 0xFF100E1C.toInt(), floorAlt = 0xFF161230.toInt(), accent = 0xFFA78BFA.toInt()),
        Room("assistant", "ASSISTANT", 1, 12, 10, 9,
            floor = 0xFF0B1A16.toInt(), floorAlt = 0xFF10251E.toInt(), accent = 0xFF34D399.toInt()),
        Room("meeting", "MEETING", 13, 12, 10, 9,
            floor = 0xFF0C1524.toInt(), floorAlt = 0xFF11203A.toInt(), accent = 0xFF60A5FA.toInt()),
        Room("taskctl", "TASK CONTROL", 25, 12, 10, 9,
            floor = 0xFF141126.toInt(), floorAlt = 0xFF1C1834.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("break", "BREAK ROOM", 37, 12, 10, 9,
            floor = 0xFF141210.toInt(), floorAlt = 0xFF1C1813.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("analysis", "ANALYSIS LAB", 1, 23, 10, 9,
            floor = 0xFF130F24.toInt(), floorAlt = 0xFF1B1434.toInt(), accent = 0xFFE879F9.toInt()),
        Room("server", "SERVER ROOM", 13, 23, 10, 9,
            floor = 0xFF0A1018.toInt(), floorAlt = 0xFF0F1824.toInt(), accent = 0xFF22D3EE.toInt()),
    )
    private val roomById = rooms.associateBy { it.id }
    fun room(id: String): Room? = roomById[id]

    /** Tile type grid: VOID/FLOOR/WALL/DOOR. */
    val tile = IntArray(W * H) { VOID }
    /** Tiles agents cannot walk on (walls + furniture footprints). */
    val blocked = BooleanArray(W * H)

    enum class FurnKind {
        DESK, CHAIR, SOFA, COFFEE, PLANT, SHELF, BOARD, TABLE, SCREEN,
        HOLO, SERVER, NEON, RUG, LOCKER, WHITEBOARD
    }

    data class Furniture(
        val kind: FurnKind, val x: Int, val y: Int, val w: Int, val h: Int,
        val room: String, val variant: Int = 0, val blocking: Boolean = true,
    )

    /** Where an agent sits/stands: the chair tile + facing. */
    data class DeskSlot(val room: String, val x: Int, val y: Int, val deskX: Int, val deskY: Int)

    val furniture = mutableListOf<Furniture>()
    val deskSlots = mutableListOf<DeskSlot>()

    /** Corridor floor rects (x0,y0,x1,y1 inclusive). */
    private val corridors = listOf(
        intArrayOf(1, 10, 46, 11),    // top corridor
        intArrayOf(1, 21, 46, 22),   // mid corridor
        intArrayOf(11, 1, 12, 31),   // vertical A
        intArrayOf(23, 1, 24, 31),   // vertical B
        intArrayOf(35, 1, 36, 31),   // vertical C
        intArrayOf(25, 23, 46, 31),  // CENTRAL HALL — open floor, no walls
    )

    /** Door specs: (roomId, side N/S/E/W, offset along edge). */
    private val doors = listOf(
        Triple("exec", 'S', 3), Triple("exec", 'E', 3),
        Triple("dev", 'S', 3), Triple("dev", 'W', 3), Triple("dev", 'E', 3),
        Triple("eng", 'S', 3), Triple("eng", 'W', 3), Triple("eng", 'E', 3),
        Triple("research", 'S', 3), Triple("research", 'W', 3),
        Triple("assistant", 'N', 3), Triple("assistant", 'S', 3), Triple("assistant", 'E', 3),
        Triple("meeting", 'N', 3), Triple("meeting", 'S', 3),
        Triple("meeting", 'W', 3), Triple("meeting", 'E', 3),
        Triple("taskctl", 'N', 3), Triple("taskctl", 'S', 3),
        Triple("taskctl", 'W', 3), Triple("taskctl", 'E', 3),
        Triple("break", 'N', 3), Triple("break", 'S', 3), Triple("break", 'W', 3),
        Triple("analysis", 'N', 3), Triple("analysis", 'E', 3),
        Triple("server", 'N', 3), Triple("server", 'W', 3), Triple("server", 'E', 3),
    )

    init { build() }

    fun idx(x: Int, y: Int) = y * W + x
    fun inBounds(x: Int, y: Int) = x in 0 until W && y in 0 until H
    fun tileAt(x: Int, y: Int) = if (inBounds(x, y)) tile[idx(x, y)] else VOID
    fun roomAt(x: Int, y: Int): Room? = rooms.firstOrNull {
        x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h
    }

    /** True for the open central-hall floor (no Room, but walkable floor). */
    fun isPlaza(x: Int, y: Int) = x in 25 until W && y in 23 until H

    private fun setTile(x: Int, y: Int, t: Int) {
        if (inBounds(x, y)) tile[idx(x, y)] = t
    }

    private fun build() {
        // corridors + plaza first
        for (r in corridors) for (y in r[1]..r[3]) for (x in r[0]..r[2]) setTile(x, y, FLOOR)
        // room walls + floors
        for (room in rooms) {
            for (y in room.y until room.y + room.h) {
                for (x in room.x until room.x + room.w) {
                    val edge = x == room.x || x == room.x + room.w - 1 ||
                        y == room.y || y == room.y + room.h - 1
                    setTile(x, y, if (edge) WALL else FLOOR)
                }
            }
        }
        // carve doors
        for ((id, side, off) in doors) {
            val r = roomById[id] ?: continue
            val (dx, dy) = when (side) {
                'N' -> r.x + 1 + off to r.y
                'S' -> r.x + 1 + off to r.y + r.h - 1
                'W' -> r.x to r.y + 1 + off
                else -> r.x + r.w - 1 to r.y + 1 + off
            }
            setTile(dx, dy, DOOR)
        }
        // cap any floor tile touching the void with a wall (map edges)
        for (y in 0 until H) for (x in 0 until W) {
            if (tile[idx(x, y)] == FLOOR) {
                val nearVoid = listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)
                    .any { (nx, ny) -> !inBounds(nx, ny) || tile[idx(nx, ny)] == VOID }
                if (nearVoid) setTile(x, y, WALL)
            }
        }
        placeFurniture()
    }

    private fun furn(kind: FurnKind, x: Int, y: Int, w: Int, h: Int,
                     room: String, variant: Int = 0, blocking: Boolean = true) {
        furniture += Furniture(kind, x, y, w, h, room, variant, blocking)
        if (blocking) for (yy in y until y + h) for (xx in x until x + w)
            if (inBounds(xx, yy)) blocked[idx(xx, yy)] = true
    }

    private fun desk(room: String, x: Int, y: Int, monitors: Int, slotX: Int, slotY: Int) {
        furn(FurnKind.DESK, x, y, 3, 1, room, monitors)
        furn(FurnKind.CHAIR, slotX, slotY, 1, 1, room, blocking = false)
        deskSlots += DeskSlot(room, slotX, slotY, x + 1, y)
    }

    private fun placeFurniture() {
        // ---------- EXECUTIVE (x1-10, y1-9; inner x2-9, y2-8) ----------
        furn(FurnKind.DESK, 3, 2, 4, 2, "exec", variant = 3)   // big executive desk
        furn(FurnKind.CHAIR, 5, 4, 1, 1, "exec", blocking = false)
        deskSlots += DeskSlot("exec", 5, 4, 5, 3)
        furn(FurnKind.HOLO, 7, 2, 2, 1, "exec", blocking = false)   // strategy holo
        furn(FurnKind.SCREEN, 8, 4, 1, 2, "exec", blocking = false) // CEO monitor wall
        furn(FurnKind.WHITEBOARD, 2, 4, 2, 1, "exec", blocking = false)
        furn(FurnKind.PLANT, 2, 7, 1, 1, "exec")
        furn(FurnKind.PLANT, 9, 7, 1, 1, "exec")
        furn(FurnKind.RUG, 4, 5, 3, 2, "exec", blocking = false)
        furn(FurnKind.NEON, 2, 8, 7, 1, "exec", blocking = false)

        // ---------- DEV STUDIO (x13-22, y1-9; inner x14-21, y2-8) ----------
        desk("dev", 15, 2, 3, 16, 3)
        desk("dev", 19, 2, 3, 20, 3)
        furn(FurnKind.SHELF, 14, 6, 2, 1, "dev")
        furn(FurnKind.SERVER, 20, 5, 2, 2, "dev")
        furn(FurnKind.LOCKER, 14, 4, 1, 2, "dev")
        furn(FurnKind.PLANT, 21, 7, 1, 1, "dev")
        furn(FurnKind.NEON, 14, 8, 7, 1, "dev", blocking = false)

        // ---------- ENGINEERING (x25-34, y1-9; inner x26-33, y2-8) ----------
        desk("eng", 28, 2, 2, 29, 3)
        furn(FurnKind.DESK, 31, 5, 2, 1, "eng", 1)
        furn(FurnKind.CHAIR, 31, 6, 1, 1, "eng", blocking = false)
        deskSlots += DeskSlot("eng", 31, 6, 32, 5)
        furn(FurnKind.SCREEN, 32, 3, 1, 2, "eng", blocking = false) // test monitor wall
        furn(FurnKind.WHITEBOARD, 26, 4, 2, 1, "eng", blocking = false) // arch board
        furn(FurnKind.SERVER, 26, 6, 2, 2, "eng")
        furn(FurnKind.PLANT, 33, 7, 1, 1, "eng")
        furn(FurnKind.NEON, 26, 8, 7, 1, "eng", blocking = false)

        // ---------- RESEARCH (x37-46, y1-9; inner x38-45, y2-8) ----------
        desk("research", 39, 3, 2, 40, 4)
        furn(FurnKind.SCREEN, 41, 2, 3, 1, "research", blocking = false) // wall screen
        furn(FurnKind.SHELF, 38, 6, 2, 2, "research")
        furn(FurnKind.SHELF, 43, 6, 2, 2, "research")
        furn(FurnKind.WHITEBOARD, 38, 4, 2, 1, "research", blocking = false)
        furn(FurnKind.PLANT, 45, 7, 1, 1, "research")
        furn(FurnKind.NEON, 38, 8, 7, 1, "research", blocking = false)

        // ---------- ASSISTANT (x1-10, y12-20; inner x2-9, y13-19) ----------
        desk("assistant", 4, 14, 2, 5, 15)
        desk("assistant", 7, 16, 1, 8, 17)
        furn(FurnKind.SHELF, 2, 17, 2, 1, "assistant")      // doc rack
        furn(FurnKind.WHITEBOARD, 7, 13, 2, 1, "assistant", blocking = false) // notes
        furn(FurnKind.PLANT, 9, 14, 1, 1, "assistant")
        furn(FurnKind.PLANT, 2, 18, 1, 1, "assistant")
        furn(FurnKind.NEON, 2, 19, 7, 1, "assistant", blocking = false)

        // ---------- MEETING (x13-22, y12-20; inner x14-21, y13-19) ----------
        furn(FurnKind.TABLE, 16, 15, 4, 2, "meeting")
        listOf(15, 18, 21).forEach { furn(FurnKind.CHAIR, it, 14, 1, 1, "meeting", blocking = false) }
        listOf(15, 18, 21).forEach { furn(FurnKind.CHAIR, it, 17, 1, 1, "meeting", blocking = false) }
        furn(FurnKind.SCREEN, 16, 13, 4, 1, "meeting", blocking = false) // presentation screen
        furn(FurnKind.PLANT, 14, 14, 1, 1, "meeting")
        furn(FurnKind.PLANT, 21, 18, 1, 1, "meeting")
        furn(FurnKind.RUG, 16, 15, 4, 3, "meeting", blocking = false)
        furn(FurnKind.NEON, 14, 19, 7, 1, "meeting", blocking = false)

        // ---------- TASK CONTROL (x25-34, y12-20; inner x26-33, y13-19) ----------
        furn(FurnKind.BOARD, 28, 13, 5, 1, "taskctl")       // wall task board
        furn(FurnKind.SCREEN, 26, 14, 1, 3, "taskctl", blocking = false)
        furn(FurnKind.SCREEN, 33, 14, 1, 3, "taskctl", blocking = false)
        furn(FurnKind.DESK, 30, 17, 2, 1, "taskctl", 1)
        furn(FurnKind.CHAIR, 30, 18, 1, 1, "taskctl", blocking = false)
        deskSlots += DeskSlot("taskctl", 30, 18, 31, 17)
        furn(FurnKind.HOLO, 28, 16, 3, 1, "taskctl", blocking = false) // status holo
        furn(FurnKind.PLANT, 26, 18, 1, 1, "taskctl")
        furn(FurnKind.PLANT, 33, 18, 1, 1, "taskctl")
        furn(FurnKind.NEON, 26, 19, 7, 1, "taskctl", blocking = false)

        // ---------- BREAK ROOM (x37-46, y12-20; inner x38-45, y13-19) ----------
        furn(FurnKind.SOFA, 39, 17, 3, 1, "break")
        furn(FurnKind.SOFA, 39, 18, 1, 1, "break", variant = 1) // sofa end
        furn(FurnKind.COFFEE, 44, 14, 1, 1, "break")
        furn(FurnKind.TABLE, 42, 17, 2, 1, "break")
        furn(FurnKind.CHAIR, 42, 18, 1, 1, "break", blocking = false)
        furn(FurnKind.CHAIR, 43, 18, 1, 1, "break", blocking = false)
        furn(FurnKind.PLANT, 38, 14, 1, 1, "break")
        furn(FurnKind.PLANT, 45, 18, 1, 1, "break")
        furn(FurnKind.RUG, 39, 16, 4, 3, "break", blocking = false)
        furn(FurnKind.NEON, 38, 19, 7, 1, "break", blocking = false)

        // ---------- ANALYSIS LAB (x1-10, y23-31; inner x2-9, y24-30) ----------
        desk("analysis", 3, 25, 3, 4, 26)
        desk("analysis", 6, 28, 3, 7, 29)
        furn(FurnKind.SHELF, 2, 30, 3, 1, "analysis")     // mini server rack
        furn(FurnKind.SCREEN, 8, 25, 1, 2, "analysis", blocking = false) // dashboard
        furn(FurnKind.WHITEBOARD, 7, 24, 2, 1, "analysis", blocking = false) // diagrams
        furn(FurnKind.PLANT, 9, 30, 1, 1, "analysis")
        furn(FurnKind.NEON, 5, 30, 4, 1, "analysis", blocking = false)

        // ---------- SERVER ROOM (x13-22, y23-31; inner x14-21, y24-30) ----------
        furn(FurnKind.SERVER, 14, 25, 2, 2, "server")
        furn(FurnKind.SERVER, 17, 25, 2, 2, "server")
        furn(FurnKind.SERVER, 20, 26, 1, 2, "server")
        furn(FurnKind.SCREEN, 15, 24, 4, 1, "server", blocking = false) // status board
        desk("server", 19, 29, 1, 20, 30)                 // operator desk
        furn(FurnKind.NEON, 14, 30, 5, 1, "server", blocking = false)

        // ---------- CENTRAL HALL (open floor x25-46, y23-31) ----------
        furn(FurnKind.TABLE, 33, 26, 4, 2, "plaza")
        listOf(34, 36).forEach { furn(FurnKind.CHAIR, it, 25, 1, 1, "plaza", blocking = false) }
        listOf(34, 36).forEach { furn(FurnKind.CHAIR, it, 28, 1, 1, "plaza", blocking = false) }
        furn(FurnKind.SOFA, 28, 29, 3, 1, "plaza")
        furn(FurnKind.SOFA, 28, 30, 1, 1, "plaza", variant = 1)
        furn(FurnKind.COFFEE, 44, 24, 1, 1, "plaza")
        furn(FurnKind.HOLO, 39, 25, 3, 1, "plaza", blocking = false)  // holo table
        furn(FurnKind.PLANT, 25, 24, 1, 1, "plaza")
        furn(FurnKind.PLANT, 45, 24, 1, 1, "plaza")
        furn(FurnKind.PLANT, 25, 30, 1, 1, "plaza")
        furn(FurnKind.PLANT, 45, 30, 1, 1, "plaza")
        furn(FurnKind.RUG, 32, 26, 6, 3, "plaza", blocking = false)
        furn(FurnKind.NEON, 30, 30, 14, 1, "plaza", blocking = false)
    }

    // ================= WALKABILITY =================

    fun walkable(x: Int, y: Int): Boolean {
        if (!inBounds(x, y)) return false
        val t = tile[idx(x, y)]
        if (t == WALL || t == VOID) return false
        if (blocked[idx(x, y)]) return false
        return true
    }

    /** BFS shortest path between two tile coords (4-dir). Returns list of tiles
     *  excluding start, including target; empty if unreachable/same. */
    fun findPath(sx: Int, sy: Int, tx: Int, ty: Int): List<Pair<Int, Int>> {
        if (sx == tx && sy == ty) return emptyList()
        if (!walkable(tx, ty)) return emptyList()
        val prev = IntArray(W * H) { -1 }
        val q = ArrayDeque<Int>()
        val start = idx(sx, sy)
        prev[start] = start
        q.add(start)
        val dirs = intArrayOf(1, -1, W, -W)
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            if (cur == idx(tx, ty)) break
            val cx = cur % W; val cy = cur / W
            for (d in dirs) {
                val nx = cx + (if (d == 1) 1 else if (d == -1) -1 else 0)
                val ny = cy + (if (d == W) 1 else if (d == -W) -1 else 0)
                if (!inBounds(nx, ny)) continue
                val ni = idx(nx, ny)
                if (prev[ni] != -1 || !walkable(nx, ny)) continue
                prev[ni] = cur
                q.add(ni)
            }
        }
        val target = idx(tx, ty)
        if (prev[target] == -1) return emptyList()
        val out = mutableListOf<Pair<Int, Int>>()
        var cur = target
        while (cur != start) {
            out += (cur % W) to (cur / W)
            cur = prev[cur]
        }
        return out.reversed()
    }

    /** Pick a desk slot for an agent: archetype home room first, else plaza. */
    fun slotFor(roomId: String, ordinal: Int): DeskSlot? {
        val slots = deskSlots.filter { it.room == roomId }
        if (slots.isNotEmpty()) return slots[ordinal % slots.size]
        val bp = deskSlots.filter { it.room == "plaza" }
        return bp.getOrNull(ordinal % bp.size.coerceAtLeast(1))
    }

    /** Deterministic per-agent spawn tile inside a room (near its door). */
    fun spawnTile(roomId: String, agentId: Long): Pair<Int, Int> {
        if (roomId == "plaza") {
            val p = plazaSpots().firstOrNull() ?: (30 to 26)
            return nearestWalkable(p.first, p.second)
        }
        val r = roomById[roomId] ?: return 24 to 16
        // door-side spawn: bottom-center of room interior
        val x = (r.innerX + r.innerW / 2 + (agentId % 3).toInt() - 1).coerceIn(r.innerX, r.innerX + r.innerW - 1)
        val y = (r.innerY + r.innerH - 1).coerceIn(r.innerY, r.innerY + r.innerH - 1)
        val p = if (walkable(x, y)) x to y else r.cx to r.cy
        return nearestWalkable(p.first, p.second)
    }

    /** Idle wander spots inside a room (few fixed tiles). */
    fun idleSpots(roomId: String): List<Pair<Int, Int>> {
        if (roomId == "plaza") return plazaSpots()
        val r = roomById[roomId] ?: return listOf(24 to 16)
        val out = mutableListOf<Pair<Int, Int>>()
        for (dx in listOf(2, r.innerW / 2, r.innerW - 3)) {
            for (dy in listOf(2, r.innerH / 2, r.innerH - 3)) {
                val x = r.innerX + dx; val y = r.innerY + dy
                if (walkable(x, y)) out += x to y
            }
        }
        return out.ifEmpty { listOf(r.cx to r.cy) }
    }

    /** Tiles where an agent can plausibly sit (desk chairs, meeting chairs,
     *  sofa fronts, lounge seats) — used for idle "perch" behavior. */
    fun seatSpots(roomId: String): List<Pair<Int, Int>> {
        val out = deskSlots.filter { it.room == roomId }
            .map { it.x to it.y }.toMutableList()
        when (roomId) {
            "meeting" -> out += listOf(
                15 to 14, 18 to 14, 21 to 14, 15 to 17, 18 to 17, 21 to 17)
            "break" -> out += breakSeats + listOf(42 to 18, 43 to 18)
            "plaza" -> out += listOf(34 to 25, 36 to 25, 34 to 28, 36 to 28,
                29 to 28, 30 to 28, 31 to 28)
        }
        return out
    }

    /** Break-room tiles agents walk to when celebrating (in front of sofa). */
    val breakSeats = listOf(39 to 16, 40 to 16, 41 to 16, 42 to 16, 43 to 16)

    /** Nearest walkable tile to (x,y), scanning outward — used for targets. */
    fun nearestWalkable(x: Int, y: Int, maxR: Int = 4): Pair<Int, Int> {
        if (walkable(x, y)) return x to y
        for (r in 1..maxR) for (dy in -r..r) for (dx in -r..r) {
            if (kotlin.math.abs(dx) != r && kotlin.math.abs(dy) != r) continue
            val nx = x + dx; val ny = y + dy
            if (walkable(nx, ny)) return nx to ny
        }
        return x to y
    }

    /** Central-hall wander spots (open floor, verified walkable). */
    private fun plazaSpots(): List<Pair<Int, Int>> {
        val all = listOf(
            27 to 24, 30 to 24, 33 to 24, 36 to 24, 39 to 24, 42 to 24,
            27 to 27, 31 to 27, 35 to 27, 40 to 27, 44 to 27,
            27 to 30, 31 to 30, 35 to 30, 40 to 30, 44 to 30,
        )
        return all.filter { walkable(it.first, it.second) }
            .let { if (it.isEmpty()) listOf(30 to 26) else it }
    }

    /** Candidate tiles per idle activity (all verified walkable). */
    fun actSpots(act: IdleAct): List<Pair<Int, Int>> = when (act) {
        IdleAct.COFFEE -> listOf(
            43 to 15, 44 to 15, 45 to 15,          // break room machine
            43 to 25, 44 to 25, 45 to 25)          // hall machine
        IdleAct.SLEEP -> listOf(
            39 to 16, 40 to 16, 41 to 16, 42 to 16, // break sofa front
            29 to 28, 30 to 28, 31 to 28)           // hall sofa front
        IdleAct.GAME -> listOf(
            4 to 26, 7 to 29,                       // analysis desk chairs
            16 to 3, 20 to 3,                       // dev desk chairs
            29 to 3, 31 to 6,                       // eng desk chairs
            34 to 25, 36 to 25, 34 to 28, 36 to 28) // hall table chairs
        IdleAct.READ -> listOf(
            39 to 8, 44 to 8,                       // research shelves front
            14 to 7,                                // dev shelf front
            3 to 29,                                // analysis shelf front
            15 to 28, 18 to 28)                     // server racks front
        IdleAct.STRETCH -> listOf(
            32 to 28, 37 to 28, 40 to 27,           // hall rug edge
            5 to 6,                                 // exec rug
            17 to 17,                               // meeting rug edge
            42 to 16,                               // break rug edge
            2 to 26)                                // analysis floor
        IdleAct.CHAT -> listOf(
            34 to 25, 36 to 25, 34 to 28, 36 to 28, // hall table pairs
            16 to 14, 18 to 14, 16 to 17, 18 to 17, // meeting pairs
            40 to 16, 42 to 16)                     // break pairs
        IdleAct.PHONE, IdleAct.NONE -> emptyList()
    }

    /** Ceiling light positions (tile coords, radius in tiles, warm color). */
    data class Light(val x: Float, val y: Float, val radius: Float, val color: Int)

    val lights: List<Light> by lazy {
        val out = mutableListOf<Light>()
        for (r in rooms) {
            // two pools per room: center + quarter points for even coverage
            out += Light(r.cx.toFloat() + 0.5f, r.cy.toFloat() + 0.5f,
                r.innerW * 0.62f, r.accent)
            out += Light((r.innerX + r.innerW * 0.25f) + 0.5f,
                (r.innerY + r.innerH * 0.3f) + 0.5f, r.innerW * 0.45f, r.accent)
            out += Light((r.innerX + r.innerW * 0.75f) + 0.5f,
                (r.innerY + r.innerH * 0.7f) + 0.5f, r.innerW * 0.45f, r.accent)
        }
        // corridor + hall lights (neutral warm)
        val warm = 0xFFFBBF24.toInt()
        listOf(6f to 10.5f, 18f to 10.5f, 30f to 10.5f, 42f to 10.5f,
               6f to 21.5f, 18f to 21.5f, 30f to 21.5f, 42f to 21.5f,
               11.5f to 5f, 11.5f to 16f, 11.5f to 27f,
               23.5f to 5f, 23.5f to 16f, 23.5f to 27f,
               35.5f to 5f, 35.5f to 16f, 35.5f to 27f,
               30f to 26f, 40f to 26f, 35f to 29f).forEach { (x, y) ->
            out += Light(x, y, 6f, warm)
        }
        out
    }

    /** Task-board gather tiles (south of the task-control board, y14 row). */
    val boardGather = listOf(28 to 14, 29 to 14, 30 to 14, 31 to 14)

    /** Board anchor for drawing connector lines (taskctl board center). */
    val boardPos = 30.5f to 13.6f
}
