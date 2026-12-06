package com.nexus.studio.office

/**
 * Static office layout: compact 2-room HQ — DEV STUDIO + MEETING ROOM
 * joined by a doorway. All coordinates are in TILES.
 *
 * Office 3D — the campus map was replaced by a small two-room office so the
 * scene can be rendered in real 3D (SceneView/Filament) without heavy assets.
 * Every helper (walkability, BFS pathing, desk slots, seat spots, idle
 * activities) keeps the same API the office logic already used.
 *
 * Legend: '#'=wall ' '=void 'D'=door E=dev studio M=meeting room
 */
object OfficeMap {

    const val TILE = 16
    const val W = 30
    const val H = 16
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

    /** Zone bounds (bounding boxes — real shapes come from the ASCII map). */
    val rooms = listOf(
        Room("dev", "DEV STUDIO", 1, 1, 15, 14,
            floor = 0xFF1D2B2E.toInt(), floorAlt = 0xFF26363B.toInt(), accent = 0xFFFB923C.toInt()),
        Room("meeting", "MEETING ROOM", 15, 1, 14, 14,
            floor = 0xFF1E3325.toInt(), floorAlt = 0xFF27402E.toInt(), accent = 0xFF4ADE80.toInt()),
    )
    private val roomById = rooms.associateBy { it.id }
    fun room(id: String): Room? = roomById[id]

    /** Tile type grid: VOID/FLOOR/WALL/DOOR. */
    val tile = IntArray(W * H) { VOID }
    /** Zone index per tile (-1 = not zone floor: wall/door/void). */
    val zoneGrid = IntArray(W * H) { -1 }
    /** Tiles agents cannot walk on (walls + furniture footprints). */
    val blocked = BooleanArray(W * H)

    private val ascii = listOf(
        "",
        " ############################## ",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#DMMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " #EEEEEEEEEEEEE#MMMMMMMMMMMM#",
        " ############################## ",
        "                              ",
    )

    /** ASCII letter -> zone room id. 'D' handled as DOOR before this. */
    private val zoneLetter = mapOf(
        'E' to "dev", 'M' to "meeting",
    )

    enum class FurnKind {
        DESK, CHAIR, SOFA, COFFEE, PLANT, SHELF, BOARD, TABLE, SCREEN,
        HOLO, SERVER, NEON, RUG, LOCKER, WHITEBOARD,
        TREE, FOUNTAIN, VENDING
    }

    data class Furniture(
        val kind: FurnKind, val x: Int, val y: Int, val w: Int, val h: Int,
        val room: String, val variant: Int = 0, val blocking: Boolean = true,
    )

    /** Where an agent sits/stands: the chair tile + facing. */
    data class DeskSlot(val room: String, val x: Int, val y: Int, val deskX: Int, val deskY: Int)

    val furniture = mutableListOf<Furniture>()
    val deskSlots = mutableListOf<DeskSlot>()

    init { build() }

    fun idx(x: Int, y: Int) = y * W + x
    fun inBounds(x: Int, y: Int) = x in 0 until W && y in 0 until H
    fun tileAt(x: Int, y: Int) = if (inBounds(x, y)) tile[idx(x, y)] else VOID

    private fun setTile(x: Int, y: Int, t: Int, zone: Int = -1) {
        if (inBounds(x, y)) {
            tile[idx(x, y)] = t
            zoneGrid[idx(x, y)] = zone
        }
    }

    private fun build() {
        val roomIndex = rooms.mapIndexed { i, r -> r.id to i }.toMap()
        for (y in ascii.indices) {
            val row = ascii[y].padEnd(W, ' ')
            for (x in 0 until W) {
                when (val c = row[x]) {
                    ' ' -> setTile(x, y, VOID)
                    '#' -> setTile(x, y, WALL)
                    'D' -> setTile(x, y, DOOR)
                    else -> {
                        val rid = zoneLetter[c] ?: continue
                        setTile(x, y, FLOOR, roomIndex.getValue(rid))
                    }
                }
            }
        }
        placeFurniture()
    }

    /** Zone-aware room lookup — accurate for irregular shapes. */
    fun roomAt(x: Int, y: Int): Room? {
        if (!inBounds(x, y)) return null
        val zi = zoneGrid[idx(x, y)]
        return if (zi >= 0) rooms[zi] else null
    }

    /** Room id at a tile (null on walls/doors/void). */
    fun roomIdAt(x: Int, y: Int): String? = roomAt(x, y)?.id

    /** The doorway strip counts as open floor for inspect purposes. */
    fun isPlaza(x: Int, y: Int): Boolean = tileAt(x, y) == DOOR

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
        // ---------- DEV STUDIO (x2..14, y2..13) ----------
        desk("dev", 3, 2, 2, 4, 3)
        desk("dev", 7, 2, 2, 8, 3)
        desk("dev", 11, 2, 2, 12, 3)
        desk("dev", 3, 6, 2, 4, 7)
        desk("dev", 8, 6, 1, 9, 7)
        furn(FurnKind.SHELF, 2, 4, 1, 2, "dev")
        furn(FurnKind.VENDING, 2, 7, 1, 1, "dev")
        furn(FurnKind.LOCKER, 2, 10, 1, 2, "dev")
        furn(FurnKind.SERVER, 13, 10, 1, 2, "dev")
        furn(FurnKind.SOFA, 10, 10, 2, 1, "dev")
        furn(FurnKind.WHITEBOARD, 5, 12, 4, 1, "dev", blocking = false)
        furn(FurnKind.BOARD, 11, 12, 3, 1, "dev", blocking = false)
        furn(FurnKind.RUG, 4, 8, 6, 2, "dev", blocking = false)
        furn(FurnKind.NEON, 3, 13, 11, 1, "dev", blocking = false)
        furn(FurnKind.PLANT, 2, 13, 1, 1, "dev")
        furn(FurnKind.PLANT, 14, 13, 1, 1, "dev")
        furn(FurnKind.PLANT, 14, 2, 1, 1, "dev")

        // ---------- MEETING ROOM (x16..27, y2..13) ----------
        furn(FurnKind.SCREEN, 18, 2, 6, 1, "meeting", blocking = false)
        furn(FurnKind.WHITEBOARD, 25, 2, 2, 1, "meeting", blocking = false)
        furn(FurnKind.TABLE, 20, 6, 4, 2, "meeting")
        // chairs around the meeting table
        listOf(19 to 6, 19 to 7, 24 to 6, 24 to 7,
               21 to 5, 22 to 5, 21 to 8, 22 to 8).forEach {
            furn(FurnKind.CHAIR, it.first, it.second, 1, 1, "meeting", blocking = false)
        }
        // side desks give meeting-home agents a workstation when busy
        desk("meeting", 17, 10, 1, 18, 11)
        desk("meeting", 22, 10, 1, 23, 11)
        furn(FurnKind.HOLO, 26, 11, 1, 1, "meeting", blocking = false)
        furn(FurnKind.SOFA, 16, 12, 3, 1, "meeting")
        furn(FurnKind.COFFEE, 26, 12, 1, 1, "meeting")
        furn(FurnKind.VENDING, 27, 12, 1, 1, "meeting")
        furn(FurnKind.SHELF, 27, 4, 1, 2, "meeting")
        furn(FurnKind.RUG, 19, 5, 6, 3, "meeting", blocking = false)
        furn(FurnKind.NEON, 17, 13, 10, 1, "meeting", blocking = false)
        furn(FurnKind.PLANT, 16, 2, 1, 1, "meeting")
        furn(FurnKind.PLANT, 27, 13, 1, 1, "meeting")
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

    /** Pick a desk slot for an agent: archetype home room first, else any desk. */
    fun slotFor(roomId: String, ordinal: Int): DeskSlot? {
        val slots = deskSlots.filter { it.room == roomId }
        if (slots.isNotEmpty()) return slots[ordinal % slots.size]
        return deskSlots.getOrNull(ordinal % deskSlots.size.coerceAtLeast(1))
    }

    /** Deterministic per-agent spawn tile inside a room (near its door). */
    fun spawnTile(roomId: String, agentId: Long): Pair<Int, Int> {
        val r = roomById[roomId] ?: return nearestWalkable(W / 2, H / 2)
        if (r.innerW <= 0 || r.innerH <= 0)
            return nearestWalkable(r.cx, r.cy)
        val x = (r.innerX + r.innerW / 2 + (agentId % 3).toInt() - 1)
            .coerceIn(r.innerX, r.innerX + r.innerW - 1)
        val y = (r.innerY + r.innerH - 1).coerceIn(r.innerY, r.innerY + r.innerH - 1)
        val p = if (walkable(x, y)) x to y else r.cx to r.cy
        return nearestWalkable(p.first, p.second)
    }

    /** Idle wander spots inside a room (few fixed tiles). */
    fun idleSpots(roomId: String): List<Pair<Int, Int>> {
        val r = roomById[roomId] ?: return listOf(nearestWalkable(W / 2, H / 2))
        if (r.innerW <= 0 || r.innerH <= 0)
            return listOf(nearestWalkable(r.cx, r.cy))
        val out = mutableListOf<Pair<Int, Int>>()
        for (dx in listOf(2, r.innerW / 2, r.innerW - 3)) {
            for (dy in listOf(2, r.innerH / 2, r.innerH - 3)) {
                val x = r.innerX + dx; val y = r.innerY + dy
                if (inBounds(x, y) && walkable(x, y)) out += x to y
            }
        }
        return out.ifEmpty { listOf(nearestWalkable(r.cx, r.cy)) }
    }

    /** Tiles where an agent can plausibly sit (desk chairs, meeting chairs,
     *  sofa fronts) — used for idle "perch" behavior. */
    fun seatSpots(roomId: String): List<Pair<Int, Int>> {
        val out = deskSlots.filter { it.room == roomId }
            .map { it.x to it.y }.toMutableList()
        when (roomId) {
            "dev" -> out += listOf(10 to 9, 11 to 9)          // sofa front
            "meeting" -> out += listOf(
                19 to 6, 19 to 7, 24 to 6, 24 to 7,           // table ends
                21 to 5, 22 to 5, 21 to 8, 22 to 8,           // table sides
                16 to 11, 17 to 11, 18 to 11)                 // sofa front
        }
        return out
    }

    /** Break-room tiles agents walk to when celebrating (sofa fronts). */
    val breakSeats = listOf(16 to 11, 17 to 11, 18 to 11, 19 to 11, 20 to 11)

    /** True for walkable-type tiles (floor or door), ignoring furniture. */
    fun isOpenTile(x: Int, y: Int): Boolean {
        if (!inBounds(x, y)) return false
        val t = tile[idx(x, y)]
        return t == FLOOR || t == DOOR
    }

    /** Which way a seated/standing agent at (x,y) should face: toward the
     *  nearest furniture piece. Returns 0=front(S) 1=right(E) 2=back(N)
     *  3=left(W), or -1 when nothing is nearby (keep current facing). */
    fun faceDir(x: Int, y: Int): Int {
        var best: Furniture? = null; var bestD = Float.MAX_VALUE
        for (f in furniture) {
            if (!f.blocking) continue
            val fx = f.x + f.w / 2f; val fy = f.y + f.h / 2f
            val dx = fx - (x + 0.5f); val dy = fy - (y + 0.5f)
            val d = dx * dx + dy * dy
            if (d < bestD && d < 9f) { bestD = d; best = f }
        }
        val f = best ?: return -1
        val dx = (f.x + f.w / 2f) - (x + 0.5f)
        val dy = (f.y + f.h / 2f) - (y + 0.5f)
        return if (kotlin.math.abs(dx) > kotlin.math.abs(dy))
            (if (dx > 0) 1 else 3) else (if (dy > 0) 0 else 2)
    }

    /** Nearest walkable tile to (x,y), scanning outward — used for targets. */
    fun nearestWalkable(x: Int, y: Int, maxR: Int = 6): Pair<Int, Int> {
        if (walkable(x, y)) return x to y
        for (r in 1..maxR) for (dy in -r..r) for (dx in -r..r) {
            if (kotlin.math.abs(dx) != r && kotlin.math.abs(dy) != r) continue
            val nx = x + dx; val ny = y + dy
            if (walkable(nx, ny)) return nx to ny
        }
        return x to y
    }

    /** Candidate tiles per idle activity (targets are snapped via
     *  nearestWalkable by the view model, so approximate spots are fine). */
    fun actSpots(act: IdleAct): List<Pair<Int, Int>> = when (act) {
        IdleAct.COFFEE -> listOf(
            26 to 11,                                // meeting coffee machine
            3 to 8, 2 to 8)                          // dev vending machine
        IdleAct.SLEEP -> listOf(
            10 to 9, 11 to 9,                        // dev sofa front
            16 to 11, 17 to 11, 18 to 11)            // meeting sofa front
        IdleAct.GAME -> listOf(
            4 to 3, 8 to 3, 12 to 3,                 // dev desk chairs (top row)
            4 to 7, 9 to 7,                          // dev desk chairs (bottom row)
            18 to 11, 23 to 11,                      // meeting desk chairs
            21 to 5, 22 to 5)                        // meeting table north
        IdleAct.READ -> listOf(
            3 to 4, 3 to 5,                          // dev shelf front
            26 to 4, 26 to 5)                        // meeting shelf front
        IdleAct.STRETCH -> listOf(
            7 to 10, 12 to 10,                       // dev open floor
            20 to 10, 25 to 10)                      // meeting open floor
        IdleAct.CHAT -> listOf(
            21 to 5, 22 to 5,                        // meeting table north pair
            21 to 8, 22 to 8,                        // meeting table south pair
            17 to 11, 18 to 11,                      // meeting sofa pair
            10 to 11, 11 to 11,                      // dev board gather pair
            7 to 9, 8 to 9)                          // dev rug pair
        IdleAct.PHONE, IdleAct.NONE -> emptyList()
    }

    /** Warm accent lights per zone — the 3D scene turns these into real
     *  point lights; kept for parity with the old renderer. */
    data class Light(val x: Float, val y: Float, val radius: Float, val color: Int)

    val lights: List<Light> by lazy {
        listOf(
            Light(7.5f, 7.5f, 8f, 0xFFFB923C.toInt()),     // dev studio
            Light(4.5f, 4.0f, 5f, 0xFFFB923C.toInt()),
            Light(11.5f, 10.0f, 5f, 0xFFFB923C.toInt()),
            Light(21.5f, 7.5f, 8f, 0xFF4ADE80.toInt()),    // meeting room
            Light(18.0f, 4.0f, 5f, 0xFF4ADE80.toInt()),
            Light(25.0f, 10.0f, 5f, 0xFF4ADE80.toInt()),
            Light(15.0f, 7.5f, 4f, 0xFFFBBF24.toInt()),    // doorway
        )
    }

    /** Command-board gather tiles (in front of the dev task board). */
    val boardGather = listOf(11 to 11, 12 to 11, 10 to 11)

    /** Board anchor for connectors + the live plan board. */
    val boardPos = 12.0f to 11.6f
}
