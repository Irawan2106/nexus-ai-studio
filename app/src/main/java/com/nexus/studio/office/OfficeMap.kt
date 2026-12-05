package com.nexus.studio.office

/**
 * Static office layout: tile grid, rooms, walls, doors, furniture and desk
 * slots. All coordinates are in TILES (16px each in world space).
 *
 * Grid is 48x32. Three columns of rooms (x 1-14 / 17-30 / 33-46) separated by
 * vertical corridors (x 15-16, 31-32); horizontal corridors at y 10-11 and
 * y 21-22 connect everything. Room rects INCLUDE their wall ring; the floor
 * is the rect shrunk by one tile.
 *
 * Layout (7 rooms + open plaza):
 *   row 1 (y1-9)   : EXECUTIVE | DEVELOPMENT | ENGINEERING
 *   row 2 (y12-20) : RESEARCH   | MEETING     | BREAK ROOM
 *   row 3 (y23-31) : AGENT FLOOR (bullpen) + open TASK PLAZA (x17-46, no walls)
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
        Room("exec", "EXECUTIVE", 1, 1, 14, 9,
            floor = 0xFF0D1622.toInt(), floorAlt = 0xFF101C2C.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("dev", "DEVELOPMENT", 17, 1, 14, 9,
            floor = 0xFF0B1420.toInt(), floorAlt = 0xFF0F1B2A.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("lab", "ENGINEERING", 33, 1, 14, 9,
            floor = 0xFF120F1E.toInt(), floorAlt = 0xFF181430.toInt(), accent = 0xFFA78BFA.toInt()),
        Room("research", "RESEARCH", 1, 12, 14, 9,
            floor = 0xFF100E1C.toInt(), floorAlt = 0xFF161230.toInt(), accent = 0xFFA78BFA.toInt()),
        Room("meeting", "MEETING", 17, 12, 14, 9,
            floor = 0xFF0C1524.toInt(), floorAlt = 0xFF11203A.toInt(), accent = 0xFF60A5FA.toInt()),
        Room("break", "BREAK ROOM", 33, 12, 14, 9,
            floor = 0xFF141210.toInt(), floorAlt = 0xFF1C1813.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("bullpen", "AGENT FLOOR", 1, 23, 14, 9,
            floor = 0xFF0D1220.toInt(), floorAlt = 0xFF131A2E.toInt(), accent = 0xFF94A3B8.toInt()),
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
        intArrayOf(15, 1, 16, 31),   // vertical A
        intArrayOf(31, 1, 32, 31),   // vertical B
        intArrayOf(17, 23, 46, 31),  // TASK PLAZA — open floor, no walls
    )

    /** Door specs: (roomId, side N/S/E/W, offset along edge). */
    private val doors = listOf(
        Triple("exec", 'S', 6), Triple("exec", 'E', 3),
        Triple("dev", 'S', 6), Triple("dev", 'W', 3), Triple("dev", 'E', 3),
        Triple("lab", 'S', 5), Triple("lab", 'W', 3), Triple("lab", 'E', 3),
        Triple("research", 'N', 6), Triple("research", 'S', 6), Triple("research", 'E', 4),
        Triple("meeting", 'N', 6), Triple("meeting", 'S', 6),
        Triple("meeting", 'W', 4), Triple("meeting", 'E', 4),
        Triple("break", 'N', 6), Triple("break", 'S', 5),
        Triple("break", 'W', 4), Triple("break", 'E', 4),
        Triple("bullpen", 'N', 6), Triple("bullpen", 'E', 4),
    )

    init { build() }

    fun idx(x: Int, y: Int) = y * W + x
    fun inBounds(x: Int, y: Int) = x in 0 until W && y in 0 until H
    fun tileAt(x: Int, y: Int) = if (inBounds(x, y)) tile[idx(x, y)] else VOID
    fun roomAt(x: Int, y: Int): Room? = rooms.firstOrNull {
        x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h
    }

    /** True for the open plaza floor (no Room, but walkable floor). */
    fun isPlaza(x: Int, y: Int) = x in 17 until W && y in 23 until H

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
        // ---------- EXECUTIVE (x1-14, y1-9; inner x2-13, y2-8) ----------
        furn(FurnKind.DESK, 4, 2, 5, 2, "exec", variant = 3)   // big executive desk
        furn(FurnKind.CHAIR, 6, 4, 1, 1, "exec", blocking = false)
        deskSlots += DeskSlot("exec", 6, 4, 6, 3)
        furn(FurnKind.HOLO, 6, 1, 3, 1, "exec", blocking = false)   // on north wall
        furn(FurnKind.SCREEN, 12, 4, 1, 2, "exec", blocking = false) // task board on wall
        furn(FurnKind.NEON, 3, 8, 8, 1, "exec", blocking = false)
        furn(FurnKind.PLANT, 2, 7, 1, 1, "exec")
        furn(FurnKind.PLANT, 12, 7, 1, 1, "exec")
        furn(FurnKind.RUG, 5, 6, 4, 2, "exec", blocking = false)
        furn(FurnKind.WHITEBOARD, 10, 2, 2, 1, "exec", blocking = false)

        // ---------- DEVELOPMENT (x17-30, y1-9; inner x18-29, y2-8) ----------
        desk("dev", 19, 2, 3, 20, 3)
        desk("dev", 23, 2, 3, 24, 3)
        desk("dev", 27, 2, 3, 28, 3)
        furn(FurnKind.SHELF, 18, 6, 3, 1, "dev")
        furn(FurnKind.SERVER, 28, 5, 2, 2, "dev")
        furn(FurnKind.NEON, 18, 8, 11, 1, "dev", blocking = false)
        furn(FurnKind.PLANT, 29, 7, 1, 1, "dev")
        furn(FurnKind.LOCKER, 18, 4, 1, 2, "dev")

        // ---------- ENGINEERING (x33-46, y1-9; inner x34-45, y2-8) ----------
        desk("lab", 37, 2, 2, 38, 3)
        furn(FurnKind.SCREEN, 44, 3, 1, 2, "lab", blocking = false) // build monitor wall
        furn(FurnKind.WHITEBOARD, 34, 4, 2, 1, "lab", blocking = false) // arch board
        furn(FurnKind.SERVER, 34, 6, 2, 2, "lab")
        furn(FurnKind.DESK, 42, 5, 2, 1, "lab", 1)
        furn(FurnKind.CHAIR, 42, 6, 1, 1, "lab", blocking = false)
        deskSlots += DeskSlot("lab", 42, 6, 43, 5)
        furn(FurnKind.PLANT, 44, 7, 1, 1, "lab")
        furn(FurnKind.NEON, 34, 8, 11, 1, "lab", blocking = false)

        // ---------- RESEARCH (x1-14, y12-20; inner x2-13, y13-19) ----------
        desk("research", 3, 14, 2, 4, 15)
        furn(FurnKind.SCREEN, 4, 12, 4, 1, "research", blocking = false) // wall screen
        furn(FurnKind.SHELF, 2, 17, 2, 2, "research")
        furn(FurnKind.SHELF, 10, 17, 2, 2, "research")
        furn(FurnKind.WHITEBOARD, 2, 15, 2, 1, "research", blocking = false)
        furn(FurnKind.PLANT, 12, 18, 1, 1, "research")
        furn(FurnKind.NEON, 2, 19, 11, 1, "research", blocking = false)

        // ---------- MEETING (x17-30, y12-20; inner x18-29, y13-19) ----------
        furn(FurnKind.TABLE, 20, 16, 6, 2, "meeting")
        listOf(21, 23, 25).forEach { furn(FurnKind.CHAIR, it, 15, 1, 1, "meeting", blocking = false) }
        listOf(21, 23, 25).forEach { furn(FurnKind.CHAIR, it, 18, 1, 1, "meeting", blocking = false) }
        furn(FurnKind.SCREEN, 20, 12, 6, 1, "meeting", blocking = false) // presentation screen on wall
        furn(FurnKind.PLANT, 18, 14, 1, 1, "meeting")
        furn(FurnKind.PLANT, 29, 14, 1, 1, "meeting")
        furn(FurnKind.RUG, 20, 15, 6, 3, "meeting", blocking = false)

        // ---------- BREAK ROOM (x33-46, y12-20; inner x34-45, y13-19) ----------
        furn(FurnKind.SOFA, 35, 17, 3, 1, "break")
        furn(FurnKind.SOFA, 35, 18, 1, 1, "break", variant = 1) // sofa end
        furn(FurnKind.COFFEE, 43, 14, 1, 1, "break")
        furn(FurnKind.TABLE, 39, 17, 2, 1, "break")
        furn(FurnKind.CHAIR, 39, 18, 1, 1, "break", blocking = false)
        furn(FurnKind.CHAIR, 41, 18, 1, 1, "break", blocking = false)
        furn(FurnKind.PLANT, 34, 14, 1, 1, "break")
        furn(FurnKind.PLANT, 45, 18, 1, 1, "break")
        furn(FurnKind.RUG, 37, 16, 5, 3, "break", blocking = false)
        furn(FurnKind.NEON, 34, 19, 11, 1, "break", blocking = false)

        // ---------- AGENT FLOOR / BULLPEN (x1-14, y23-31; inner x2-13, y24-30) ----------
        desk("bullpen", 3, 25, 1, 4, 26)
        desk("bullpen", 8, 25, 1, 9, 26)
        desk("bullpen", 3, 28, 1, 4, 29)
        desk("bullpen", 8, 28, 1, 9, 29)
        furn(FurnKind.SHELF, 2, 30, 4, 1, "bullpen")
        furn(FurnKind.PLANT, 12, 30, 1, 1, "bullpen")
        furn(FurnKind.NEON, 2, 24, 11, 1, "bullpen", blocking = false)

        // ---------- TASK PLAZA (open floor x17-46, y23-31) ----------
        furn(FurnKind.BOARD, 29, 24, 5, 1, "plaza", blocking = true)  // central task board
        furn(FurnKind.SOFA, 19, 28, 3, 1, "plaza")
        furn(FurnKind.SOFA, 19, 29, 1, 1, "plaza", variant = 1)
        furn(FurnKind.COFFEE, 23, 27, 1, 1, "plaza")
        furn(FurnKind.TABLE, 26, 27, 2, 1, "plaza")
        furn(FurnKind.CHAIR, 26, 28, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 27, 28, 1, 1, "plaza", blocking = false)
        furn(FurnKind.PLANT, 18, 24, 1, 1, "plaza")
        furn(FurnKind.PLANT, 45, 24, 1, 1, "plaza")
        furn(FurnKind.PLANT, 18, 30, 1, 1, "plaza")
        furn(FurnKind.PLANT, 45, 30, 1, 1, "plaza")
        furn(FurnKind.RUG, 24, 26, 10, 4, "plaza", blocking = false)
        furn(FurnKind.HOLO, 35, 26, 3, 1, "plaza", blocking = false)  // holo table
        furn(FurnKind.NEON, 20, 31, 8, 1, "plaza", blocking = false)
        furn(FurnKind.NEON, 36, 31, 8, 1, "plaza", blocking = false)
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

    /** Pick a desk slot for an agent: archetype home room first, else bullpen. */
    fun slotFor(roomId: String, ordinal: Int): DeskSlot? {
        val slots = deskSlots.filter { it.room == roomId }
        if (slots.isNotEmpty()) return slots[ordinal % slots.size]
        val bp = deskSlots.filter { it.room == "bullpen" }
        return bp.getOrNull(ordinal % bp.size.coerceAtLeast(1))
    }

    /** Deterministic per-agent spawn tile inside a room (near its door). */
    fun spawnTile(roomId: String, agentId: Long): Pair<Int, Int> {
        val r = roomById[roomId] ?: return 24 to 11
        // door-side spawn: bottom-center of room interior
        val x = (r.innerX + r.innerW / 2 + (agentId % 3).toInt() - 1).coerceIn(r.innerX, r.innerX + r.innerW - 1)
        val y = (r.innerY + r.innerH - 1).coerceIn(r.innerY, r.innerY + r.innerH - 1)
        val p = if (walkable(x, y)) x to y else r.cx to r.cy
        return nearestWalkable(p.first, p.second)
    }

    /** Idle wander spots inside a room (few fixed tiles). */
    fun idleSpots(roomId: String): List<Pair<Int, Int>> {
        val r = roomById[roomId] ?: return listOf(24 to 11)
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
                21 to 15, 23 to 15, 25 to 15, 21 to 18, 23 to 18, 25 to 18)
            "break" -> out += breakSeats + listOf(39 to 18, 41 to 18)
            "plaza" -> out += listOf(26 to 28, 27 to 28, 20 to 27, 21 to 27)
        }
        return out
    }

    /** Break-room tiles agents walk to when celebrating (in front of sofa). */
    val breakSeats = listOf(36 to 16, 37 to 16, 38 to 16, 39 to 16, 40 to 16)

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

    /** Candidate tiles per idle activity (all verified walkable). */
    fun actSpots(act: IdleAct): List<Pair<Int, Int>> = when (act) {
        IdleAct.COFFEE -> listOf(
            42 to 14, 44 to 14, 43 to 15,          // break room machine
            22 to 27, 24 to 27, 23 to 26)          // plaza machine
        IdleAct.SLEEP -> listOf(
            36 to 16, 37 to 16, 38 to 16, 40 to 16, // break sofa front
            20 to 27, 21 to 27)                     // plaza sofa front
        IdleAct.GAME -> listOf(
            4 to 26, 9 to 26, 4 to 29, 9 to 29,     // bullpen desk chairs
            26 to 28, 27 to 28,                     // plaza table chairs
            42 to 6)                                // lab desk chair
        IdleAct.READ -> listOf(
            4 to 18, 11 to 19,                      // research shelves
            19 to 7,                                // dev shelf
            6 to 30,                                // bullpen shelf
            36 to 7)                                // lab server side
        IdleAct.STRETCH -> listOf(
            25 to 29, 31 to 29, 36 to 28, 30 to 27, // plaza rug
            7 to 5,                                 // exec center
            7 to 16,                                // research center
            39 to 16,                               // break rug
            27 to 15)                               // meeting
        IdleAct.CHAT -> listOf(
            25 to 28, 28 to 28,                     // plaza pair
            22 to 15, 24 to 15,                     // meeting pair
            38 to 16, 40 to 16)                     // break pair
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
        // corridor + plaza lights (neutral warm)
        val warm = 0xFFFBBF24.toInt()
        listOf(8 to 10.5f, 24 to 10.5f, 40 to 10.5f,
               8 to 21.5f, 24 to 21.5f, 40 to 21.5f,
               15.5f to 16f, 31.5f to 16f,
               22 to 27f, 34 to 27f, 30 to 30f).forEach { (x, y) ->
            out += Light(x.toFloat(), y, 7f, warm)
        }
        out
    }

    /** Task-board gather tiles (south of the plaza board kiosk). */
    val boardGather = listOf(30 to 26, 31 to 26, 32 to 26, 33 to 26)

    /** Board kiosk anchor for drawing connector lines (plaza center). */
    val boardPos = 31.5f to 24.5f
}
