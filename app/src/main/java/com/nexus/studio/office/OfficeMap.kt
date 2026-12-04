package com.nexus.studio.office

/**
 * Static office layout: tile grid, rooms, walls, doors, furniture and desk
 * slots. All coordinates are in TILES (16px each in world space).
 *
 * Grid is 48x32. Three columns of rooms (x 1-14 / 17-30 / 33-46) separated by
 * vertical corridors (x 15-16, 31-32); horizontal corridors at y 10-11 and
 * y 21-22 connect everything. Room rects INCLUDE their wall ring; the floor
 * is the rect shrunk by one tile.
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
        Room("server", "SERVER ROOM", 1, 12, 14, 9,
            floor = 0xFF0A0F18.toInt(), floorAlt = 0xFF0E1522.toInt(), accent = 0xFF34D399.toInt()),
        Room("research", "RESEARCH", 17, 12, 14, 9,
            floor = 0xFF100E1C.toInt(), floorAlt = 0xFF161230.toInt(), accent = 0xFFA78BFA.toInt()),
        Room("archive", "ARCHIVE", 33, 12, 14, 9,
            floor = 0xFF141210.toInt(), floorAlt = 0xFF1B1713.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("meeting", "MEETING ROOM", 1, 23, 14, 9,
            floor = 0xFF0C1524.toInt(), floorAlt = 0xFF11203A.toInt(), accent = 0xFF60A5FA.toInt()),
        Room("break", "BREAK ROOM", 17, 23, 14, 9,
            floor = 0xFF141210.toInt(), floorAlt = 0xFF1C1813.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("bullpen", "AGENT FLOOR", 33, 23, 14, 9,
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
        intArrayOf(1, 10, 46, 11),   // top corridor
        intArrayOf(1, 21, 46, 22),  // mid corridor
        intArrayOf(15, 1, 16, 31),  // vertical A
        intArrayOf(31, 1, 32, 31),  // vertical B
    )

    /** Door specs: (roomId, side N/S/E/W, offset along edge). */
    private val doors = listOf(
        Triple("exec", 'S', 6), Triple("exec", 'E', 3),
        Triple("dev", 'S', 6), Triple("dev", 'W', 3), Triple("dev", 'E', 3),
        Triple("lab", 'S', 5), Triple("lab", 'W', 3),
        Triple("server", 'N', 6), Triple("server", 'S', 6), Triple("server", 'E', 4),
        Triple("research", 'N', 6), Triple("research", 'S', 6),
        Triple("research", 'W', 4), Triple("research", 'E', 4),
        Triple("archive", 'N', 5), Triple("archive", 'S', 5), Triple("archive", 'W', 4),
        Triple("meeting", 'N', 5), Triple("meeting", 'N', 8), Triple("meeting", 'E', 4),
        Triple("break", 'N', 6), Triple("break", 'W', 4), Triple("break", 'E', 4),
        Triple("bullpen", 'N', 5), Triple("bullpen", 'W', 4),
    )

    init { build() }

    fun idx(x: Int, y: Int) = y * W + x
    fun inBounds(x: Int, y: Int) = x in 0 until W && y in 0 until H
    fun tileAt(x: Int, y: Int) = if (inBounds(x, y)) tile[idx(x, y)] else VOID
    fun roomAt(x: Int, y: Int): Room? = rooms.firstOrNull {
        x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h
    }

    private fun setTile(x: Int, y: Int, t: Int) {
        if (inBounds(x, y)) tile[idx(x, y)] = t
    }

    private fun build() {
        // corridors first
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
        // ---------- EXECUTIVE ----------
        furn(FurnKind.DESK, 4, 2, 5, 2, "exec", variant = 3)   // big executive desk
        furn(FurnKind.CHAIR, 6, 4, 1, 1, "exec", blocking = false)
        deskSlots += DeskSlot("exec", 6, 4, 6, 3)
        furn(FurnKind.HOLO, 6, 1, 3, 1, "exec", blocking = false)
        furn(FurnKind.SCREEN, 12, 4, 1, 2, "exec", blocking = false) // wall task board
        furn(FurnKind.NEON, 3, 8, 8, 1, "exec", blocking = false)
        furn(FurnKind.PLANT, 2, 7, 1, 1, "exec")
        furn(FurnKind.PLANT, 12, 7, 1, 1, "exec")
        furn(FurnKind.RUG, 5, 6, 4, 2, "exec", blocking = false)
        furn(FurnKind.WHITEBOARD, 10, 2, 2, 1, "exec", blocking = false)

        // ---------- DEVELOPMENT ----------
        desk("dev", 19, 2, 3, 20, 3)
        desk("dev", 23, 2, 3, 24, 3)
        desk("dev", 27, 2, 3, 28, 3)
        furn(FurnKind.SHELF, 18, 6, 3, 1, "dev")
        furn(FurnKind.SERVER, 28, 5, 2, 2, "dev")
        furn(FurnKind.NEON, 18, 8, 11, 1, "dev", blocking = false)
        furn(FurnKind.PLANT, 29, 7, 1, 1, "dev")
        furn(FurnKind.LOCKER, 18, 4, 1, 2, "dev")

        // ---------- ENGINEERING LAB ----------
        desk("lab", 37, 2, 2, 38, 3)
        furn(FurnKind.SCREEN, 44, 3, 1, 2, "lab", blocking = false) // build monitor wall
        furn(FurnKind.WHITEBOARD, 34, 4, 2, 1, "lab", blocking = false) // arch board
        furn(FurnKind.SERVER, 34, 6, 2, 2, "lab")
        furn(FurnKind.DESK, 42, 5, 2, 1, "lab", 1)
        furn(FurnKind.CHAIR, 42, 6, 1, 1, "lab", blocking = false)
        deskSlots += DeskSlot("lab", 42, 6, 43, 5)
        furn(FurnKind.PLANT, 44, 7, 1, 1, "lab")
        furn(FurnKind.NEON, 34, 8, 11, 1, "lab", blocking = false)

        // ---------- SERVER ROOM ----------
        for (i in 0 until 4) furn(FurnKind.SERVER, 3 + i * 2, 13, 1, 2, "server")
        desk("server", 10, 16, 1, 11, 17)
        furn(FurnKind.NEON, 3, 19, 8, 1, "server", blocking = false)
        furn(FurnKind.PLANT, 12, 18, 1, 1, "server")

        // ---------- RESEARCH ----------
        desk("research", 20, 13, 2, 21, 14)
        furn(FurnKind.SCREEN, 23, 12, 3, 1, "research", blocking = false)
        furn(FurnKind.SHELF, 18, 17, 2, 2, "research")
        furn(FurnKind.SHELF, 27, 17, 2, 2, "research")
        furn(FurnKind.WHITEBOARD, 18, 15, 2, 1, "research", blocking = false)
        furn(FurnKind.PLANT, 29, 18, 1, 1, "research")

        // ---------- ARCHIVE ----------
        furn(FurnKind.SHELF, 34, 13, 3, 2, "archive")
        furn(FurnKind.SHELF, 39, 13, 3, 2, "archive")
        desk("archive", 36, 16, 1, 37, 17)
        furn(FurnKind.PLANT, 44, 18, 1, 1, "archive")
        furn(FurnKind.LOCKER, 34, 18, 1, 2, "archive")

        // ---------- MEETING ROOM ----------
        furn(FurnKind.TABLE, 4, 26, 6, 2, "meeting")
        listOf(5, 7, 9).forEach { furn(FurnKind.CHAIR, it, 25, 1, 1, "meeting", blocking = false) }
        listOf(5, 7, 9).forEach { furn(FurnKind.CHAIR, it, 29, 1, 1, "meeting", blocking = false) }
        furn(FurnKind.SCREEN, 5, 23, 5, 1, "meeting", blocking = false) // presentation screen
        furn(FurnKind.PLANT, 2, 24, 1, 1, "meeting")
        furn(FurnKind.PLANT, 12, 24, 1, 1, "meeting")
        furn(FurnKind.RUG, 4, 25, 6, 4, "meeting", blocking = false)

        // ---------- BREAK ROOM ----------
        furn(FurnKind.SOFA, 18, 27, 3, 1, "break")
        furn(FurnKind.SOFA, 18, 28, 1, 1, "break", variant = 1) // sofa end
        furn(FurnKind.COFFEE, 28, 24, 1, 1, "break")
        furn(FurnKind.TABLE, 22, 27, 2, 1, "break")
        furn(FurnKind.CHAIR, 22, 28, 1, 1, "break", blocking = false)
        furn(FurnKind.CHAIR, 24, 28, 1, 1, "break", blocking = false)
        furn(FurnKind.PLANT, 18, 24, 1, 1, "break")
        furn(FurnKind.PLANT, 29, 30, 1, 1, "break")
        furn(FurnKind.RUG, 20, 26, 5, 3, "break", blocking = false)

        // ---------- AGENT FLOOR (bullpen, generic agents) ----------
        desk("bullpen", 35, 24, 1, 36, 25)
        desk("bullpen", 39, 24, 1, 40, 25)
        desk("bullpen", 43, 24, 2, 44, 25)
        desk("bullpen", 35, 27, 1, 36, 28)
        desk("bullpen", 39, 27, 1, 40, 28)
        desk("bullpen", 43, 27, 1, 44, 28)
        furn(FurnKind.SHELF, 34, 30, 4, 1, "bullpen")
        furn(FurnKind.PLANT, 45, 30, 1, 1, "bullpen")

        // ---------- CENTRAL TASK BOARD (top corridor kiosk) ----------
        // 4-wide board standing on the corridor's north row; agents gather south.
        furn(FurnKind.BOARD, 18, 10, 4, 1, "corridor", blocking = true)
        // gather spots are just floor tiles in front (y=11)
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

    /** Break-room tiles agents walk to when celebrating (near the sofa). */
    val breakSeats = listOf(19 to 26, 20 to 26, 21 to 26, 23 to 26, 24 to 26)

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

    /** Task-board gather tiles (south of the board kiosk). */
    val boardGather = listOf(19 to 11, 20 to 11, 21 to 11, 22 to 11)

    /** Board kiosk anchor for drawing connector lines. */
    val boardPos = 20.5f to 10.5f
}
