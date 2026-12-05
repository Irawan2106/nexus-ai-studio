package com.nexus.studio.office

/**
 * Static office layout: organic tile map, zones, walls, doors, furniture
 * and desk slots. All coordinates are in TILES (16px each in world space).
 *
 * The map is authored as ASCII art (56x36) — irregular room shapes, chamfered
 * corners, open-plan wings and connected corridors, not a grid of boxes.
 *
 * Legend: '#'=wall ' '=void '.'=plaza/open floor 'D'=door
 *   E=exec V=dev G=eng R=research M=meeting A=lounge
 *   S=server B=break O=obs P=display(project gallery)
 *
 * Zones (11): EXECUTIVE, DEV STUDIO, RESEARCH, MEETING, COMMAND PLAZA,
 * ENGINEERING, LOUNGE, PROJECT DISPLAY, BREAK ROOM, SERVER ROOM, OBSERVATION.
 * Every '.' tile (open floor + corridors + spine walkways) belongs to the
 * COMMAND PLAZA zone so the whole HQ shares one continuous floor material.
 */
object OfficeMap {

    const val TILE = 16
    const val W = 56
    const val H = 36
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
        Room("exec", "EXECUTIVE", 1, 1, 15, 11,
            floor = 0xFF0D1B2E.toInt(), floorAlt = 0xFF12233A.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("dev", "DEV STUDIO", 17, 1, 17, 12,
            floor = 0xFF0A1A22.toInt(), floorAlt = 0xFF0E2430.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("research", "RESEARCH", 37, 1, 18, 11,
            floor = 0xFF141030.toInt(), floorAlt = 0xFF1C1844.toInt(), accent = 0xFFA78BFA.toInt()),
        Room("meeting", "MEETING", 1, 13, 15, 10,
            floor = 0xFF0D1A33.toInt(), floorAlt = 0xFF12244A.toInt(), accent = 0xFF60A5FA.toInt()),
        Room("plaza", "COMMAND PLAZA", 17, 13, 25, 14,
            floor = 0xFF101528.toInt(), floorAlt = 0xFF161F3D.toInt(), accent = 0xFF818CF8.toInt()),
        Room("eng", "ENGINEERING", 44, 13, 11, 13,
            floor = 0xFF1E1220.toInt(), floorAlt = 0xFF2A1830.toInt(), accent = 0xFFF97316.toInt()),
        Room("lounge", "LOUNGE", 1, 24, 15, 12,
            floor = 0xFF0E201C.toInt(), floorAlt = 0xFF143028.toInt(), accent = 0xFF34D399.toInt()),
        Room("display", "PROJECT DISPLAY", 17, 27, 25, 2,
            floor = 0xFF171226.toInt(), floorAlt = 0xFF1E1836.toInt(), accent = 0xFFE879F9.toInt()),
        Room("break", "BREAK ROOM", 17, 29, 13, 7,
            floor = 0xFF1E1A12.toInt(), floorAlt = 0xFF282114.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("server", "SERVER ROOM", 30, 29, 13, 7,
            floor = 0xFF0A0F18.toInt(), floorAlt = 0xFF0E1622.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("obs", "OBSERVATION", 44, 26, 11, 10,
            floor = 0xFF101820.toInt(), floorAlt = 0xFF16222E.toInt(), accent = 0xFF38BDF8.toInt()),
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
        " #############  .#################...##################",
        " #EEEEEEEEEEEEE .#VVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.#VVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.#VVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEED.#VVVVVVVVVVVVVVVD...DRRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.DVVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.#VVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.#VVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.#VVVVVVVVVVVVVVV#...#RRRRRRRRRRRRRRRR#",
        " #EEEEEEEEEEEEE#.#VVVVVVVVVVVVVVV....#RRRRRRRRRRRRRRRR#",
        " #######D#######.#VVVVVVVVVVVVVVV....########D#######",
        " ................####.........####.....................",
        " #######D#######............................####D#####",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG#",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG#",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG#",
        " #MMMMMMMMMMMMMD............................DGGGGGGGGG#",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG#",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG#",
        " #MMMMMMMMMMMMM#............................#GGGGGGGGG#",
        "   #############............................#GGGGGGGGG#",
        " ...........................................#GGGGGGGGG#",
        " #######D#######............................#GGGGGGGGG#",
        " #AAAAAAAAAAAAA#............................###########",
        " #AAAAAAAAAAAAA#............................###########",
        " #AAAAAAAAAAAAA#.PPPPPPPPPPPPPPPPPPPPPPPPP..#OOOOOOOOO#",
        " #AAAAAAAAAAAAA#.PPPPPPPPPPPPPPPPPPPPPPPPP..#OOOOOOOOO#",
        " #AAAAAAAAAAAAAD.#####D#############D######.#OOOOOOOOO#",
        " #AAAAAAAAAAAAA#.#BBBBBBBBBBB##SSSSSSSSSSS#.DOOOOOOOOO#",
        " #AAAAAAAAAAAAA#.#BBBBBBBBBBB##SSSSSSSSSSS#.#OOOOOOOOO#",
        " #AAAAAAAAAAAAA#.DBBBBBBBBBBB##SSSSSSSSSSSD.#OOOOOOOOO#",
        " #AAAAAAAAAAAAA#.#BBBBBBBBBBB##SSSSSSSSSSS#.#OOOOOOOOO#",
        " #AAAAAAAAAAAAA#.#BBBBBBBBBBB##SSSSSSSSSSS#.#OOOOOOOOO#",
        " #############  .  ######################  .#########",
    )

    /** ASCII letter -> zone room id. '.' handled separately (plaza). */
    private val zoneLetter = mapOf(
        'E' to "exec", 'V' to "dev", 'G' to "eng", 'R' to "research",
        'M' to "meeting", 'A' to "lounge", 'S' to "server", 'B' to "break",
        'O' to "obs", 'P' to "display",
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
        val plazaIdx = roomIndex.getValue("plaza")
        for (y in ascii.indices) {
            val row = ascii[y].padEnd(W, ' ')
            for (x in 0 until W) {
                when (val c = row[x]) {
                    ' ' -> setTile(x, y, VOID)
                    '#' -> setTile(x, y, WALL)
                    'D' -> setTile(x, y, DOOR)
                    '.' -> setTile(x, y, FLOOR, plazaIdx)
                    else -> {
                        val rid = zoneLetter[c] ?: "plaza"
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

    /** True for open-floor tiles (command plaza + corridors + spine). */
    fun isPlaza(x: Int, y: Int): Boolean {
        if (!inBounds(x, y)) return false
        val zi = zoneGrid[idx(x, y)]
        return zi >= 0 && rooms[zi].id == "plaza"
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
        // ---------- EXECUTIVE (interior x2-14, y2-10) ----------
        furn(FurnKind.DESK, 4, 3, 4, 2, "exec", variant = 3)   // big executive desk
        furn(FurnKind.CHAIR, 5, 5, 1, 1, "exec", blocking = false)
        deskSlots += DeskSlot("exec", 5, 5, 5, 4)
        furn(FurnKind.HOLO, 9, 2, 2, 1, "exec", blocking = false)   // strategy holo
        furn(FurnKind.SCREEN, 13, 3, 1, 2, "exec", blocking = false) // CEO monitor wall
        furn(FurnKind.WHITEBOARD, 2, 2, 2, 1, "exec", blocking = false)
        furn(FurnKind.SOFA, 10, 8, 2, 1, "exec")
        furn(FurnKind.PLANT, 2, 9, 1, 1, "exec")
        furn(FurnKind.PLANT, 13, 9, 1, 1, "exec")
        furn(FurnKind.RUG, 5, 6, 3, 2, "exec", blocking = false)
        furn(FurnKind.NEON, 3, 10, 9, 1, "exec", blocking = false)

        // ---------- DEV STUDIO (interior x18-32, y2-11) ----------
        desk("dev", 19, 3, 3, 20, 4)
        desk("dev", 23, 3, 3, 24, 4)
        desk("dev", 19, 7, 3, 20, 8)
        desk("dev", 25, 7, 3, 26, 8)
        furn(FurnKind.SHELF, 18, 5, 2, 1, "dev")
        furn(FurnKind.SERVER, 30, 5, 2, 2, "dev")
        furn(FurnKind.LOCKER, 18, 9, 1, 2, "dev")
        furn(FurnKind.WHITEBOARD, 21, 2, 3, 1, "dev", blocking = false)
        furn(FurnKind.PLANT, 32, 10, 1, 1, "dev")
        furn(FurnKind.NEON, 19, 11, 11, 1, "dev", blocking = false)

        // ---------- RESEARCH (interior x38-53, y2-10) ----------
        desk("research", 42, 4, 2, 43, 5)
        desk("research", 46, 7, 1, 47, 8)
        furn(FurnKind.SHELF, 38, 3, 2, 2, "research")
        furn(FurnKind.SHELF, 51, 3, 2, 2, "research")
        furn(FurnKind.SHELF, 38, 8, 2, 1, "research")
        furn(FurnKind.SHELF, 51, 8, 2, 1, "research")
        furn(FurnKind.SCREEN, 39, 2, 4, 1, "research", blocking = false) // wall screen
        furn(FurnKind.WHITEBOARD, 48, 2, 2, 1, "research", blocking = false)
        furn(FurnKind.PLANT, 38, 10, 1, 1, "research")
        furn(FurnKind.PLANT, 53, 10, 1, 1, "research")
        furn(FurnKind.NEON, 40, 10, 10, 1, "research", blocking = false)

        // ---------- MEETING (interior x2-14, y14-21) ----------
        furn(FurnKind.TABLE, 6, 16, 4, 2, "meeting")
        listOf(5, 10).forEach { furn(FurnKind.CHAIR, it, 16, 1, 1, "meeting", blocking = false) }
        listOf(7, 8).forEach {
            furn(FurnKind.CHAIR, it, 15, 1, 1, "meeting", blocking = false)
            furn(FurnKind.CHAIR, it, 18, 1, 1, "meeting", blocking = false)
        }
        furn(FurnKind.SCREEN, 6, 14, 4, 1, "meeting", blocking = false) // presentation screen
        furn(FurnKind.RUG, 5, 15, 6, 3, "meeting", blocking = false)
        furn(FurnKind.WHITEBOARD, 11, 14, 2, 1, "meeting", blocking = false)
        furn(FurnKind.PLANT, 2, 14, 1, 1, "meeting")
        furn(FurnKind.PLANT, 13, 20, 1, 1, "meeting")
        furn(FurnKind.NEON, 3, 21, 10, 1, "meeting", blocking = false)

        // ---------- COMMAND PLAZA (open floor x17-41, y13-26) ----------
        furn(FurnKind.BOARD, 22, 13, 6, 1, "plaza")        // command board (north edge)
        furn(FurnKind.HOLO, 28, 18, 3, 1, "plaza", blocking = false)  // holo table
        furn(FurnKind.RUG, 25, 17, 8, 3, "plaza", blocking = false)
        desk("plaza", 33, 22, 2, 34, 23)
        desk("plaza", 19, 18, 1, 20, 19)
        furn(FurnKind.TABLE, 18, 24, 3, 1, "plaza")
        listOf(18, 20).forEach { furn(FurnKind.CHAIR, it, 25, 1, 1, "plaza", blocking = false) }
        furn(FurnKind.SOFA, 18, 21, 2, 1, "plaza")
        furn(FurnKind.COFFEE, 40, 14, 1, 1, "plaza")
        // project display wall along the south edge (plaza-side screens)
        listOf(20, 24, 28, 32, 36).forEach {
            furn(FurnKind.SCREEN, it, 26, 1, 1, "plaza", blocking = false)
        }
        furn(FurnKind.SCREEN, 22, 26, 2, 1, "plaza", blocking = false)
        furn(FurnKind.PLANT, 17, 14, 1, 1, "plaza")
        furn(FurnKind.PLANT, 41, 25, 1, 1, "plaza")
        furn(FurnKind.PLANT, 17, 25, 1, 1, "plaza")
        furn(FurnKind.NEON, 30, 25, 10, 1, "plaza", blocking = false)
        // landmarks: courtyard trees + central fountain + vending corner
        furn(FurnKind.TREE, 18, 15, 2, 2, "plaza")
        furn(FurnKind.TREE, 39, 15, 2, 2, "plaza")
        furn(FurnKind.FOUNTAIN, 30, 16, 2, 2, "plaza")
        furn(FurnKind.VENDING, 41, 24, 1, 1, "plaza")

        // ---------- PROJECT DISPLAY gallery (x17-41, y27-28) ----------
        desk("display", 30, 27, 2, 31, 28)
        furn(FurnKind.SHELF, 20, 27, 3, 1, "display")
        furn(FurnKind.SHELF, 35, 27, 2, 1, "display")
        furn(FurnKind.PLANT, 17, 28, 1, 1, "display")
        furn(FurnKind.PLANT, 41, 28, 1, 1, "display")

        // ---------- ENGINEERING (interior x45-53, y14-24) ----------
        desk("eng", 46, 15, 2, 47, 16)
        desk("eng", 50, 19, 2, 51, 20)
        furn(FurnKind.DESK, 46, 22, 3, 1, "eng", 1)      // test bench
        furn(FurnKind.CHAIR, 47, 23, 1, 1, "eng", blocking = false)
        deskSlots += DeskSlot("eng", 47, 23, 47, 22)
        furn(FurnKind.SHELF, 52, 15, 1, 2, "eng")       // component rack
        furn(FurnKind.SERVER, 45, 22, 2, 2, "eng")      // test rig
        furn(FurnKind.WHITEBOARD, 46, 14, 2, 1, "eng", blocking = false) // arch board
        furn(FurnKind.SCREEN, 49, 14, 3, 1, "eng", blocking = false)     // test wall
        furn(FurnKind.PLANT, 53, 24, 1, 1, "eng")
        furn(FurnKind.NEON, 46, 24, 7, 1, "eng", blocking = false)

        // ---------- LOUNGE / COMMUNICATION (interior x2-14, y25-34) ----------
        desk("lounge", 10, 28, 2, 11, 29)               // assistant desk
        furn(FurnKind.SOFA, 4, 31, 3, 1, "lounge")
        furn(FurnKind.SOFA, 7, 31, 1, 1, "lounge", variant = 1)
        furn(FurnKind.COFFEE, 12, 26, 1, 1, "lounge")
        furn(FurnKind.TABLE, 7, 33, 3, 1, "lounge")
        listOf(7, 9).forEach { furn(FurnKind.CHAIR, it, 32, 1, 1, "lounge", blocking = false) }
        furn(FurnKind.SHELF, 2, 27, 2, 1, "lounge")     // doc rack
        furn(FurnKind.WHITEBOARD, 10, 25, 2, 1, "lounge", blocking = false) // notes
        furn(FurnKind.PLANT, 2, 33, 1, 1, "lounge")
        furn(FurnKind.PLANT, 13, 26, 1, 1, "lounge")
        furn(FurnKind.VENDING, 2, 25, 1, 1, "lounge")
        furn(FurnKind.RUG, 5, 31, 5, 2, "lounge", blocking = false)
        furn(FurnKind.NEON, 3, 34, 10, 1, "lounge", blocking = false)

        // ---------- BREAK ROOM (interior x18-28, y30-34) ----------
        furn(FurnKind.SOFA, 20, 33, 3, 1, "break")
        furn(FurnKind.SOFA, 23, 33, 1, 1, "break", variant = 1)
        furn(FurnKind.COFFEE, 26, 30, 1, 1, "break")
        furn(FurnKind.TABLE, 23, 31, 2, 1, "break")
        listOf(23, 24).forEach { furn(FurnKind.CHAIR, it, 30, 1, 1, "break", blocking = false) }
        furn(FurnKind.PLANT, 18, 30, 1, 1, "break")
        furn(FurnKind.PLANT, 28, 34, 1, 1, "break")
        furn(FurnKind.VENDING, 18, 34, 1, 1, "break")
        furn(FurnKind.VENDING, 27, 30, 1, 1, "break")
        furn(FurnKind.RUG, 20, 32, 4, 2, "break", blocking = false)
        furn(FurnKind.NEON, 19, 34, 9, 1, "break", blocking = false)

        // ---------- SERVER ROOM (interior x31-41, y30-34) ----------
        furn(FurnKind.SERVER, 32, 31, 2, 2, "server")
        furn(FurnKind.SERVER, 35, 31, 2, 2, "server")
        furn(FurnKind.SERVER, 38, 32, 2, 2, "server")
        furn(FurnKind.SCREEN, 31, 30, 4, 1, "server", blocking = false) // status board
        desk("server", 38, 33, 1, 39, 34)                // operator desk
        furn(FurnKind.NEON, 32, 34, 9, 1, "server", blocking = false)

        // ---------- OBSERVATION (interior x45-53, y27-34) ----------
        desk("obs", 47, 31, 2, 48, 32)
        furn(FurnKind.SCREEN, 45, 27, 4, 1, "obs", blocking = false)  // monitor wall
        furn(FurnKind.SHELF, 45, 33, 2, 1, "obs")
        furn(FurnKind.HOLO, 50, 29, 2, 1, "obs", blocking = false)   // scanner
        furn(FurnKind.PLANT, 53, 27, 1, 1, "obs")
        furn(FurnKind.PLANT, 53, 33, 1, 1, "obs")
        furn(FurnKind.RUG, 47, 30, 4, 2, "obs", blocking = false)
        furn(FurnKind.NEON, 46, 34, 7, 1, "obs", blocking = false)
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
            val p = plazaSpots().firstOrNull() ?: (29 to 20)
            return nearestWalkable(p.first, p.second)
        }
        val r = roomById[roomId] ?: return 29 to 20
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
        if (roomId == "plaza") return plazaSpots()
        val r = roomById[roomId] ?: return listOf(29 to 20)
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
     *  sofa fronts, lounge seats) — used for idle "perch" behavior. */
    fun seatSpots(roomId: String): List<Pair<Int, Int>> {
        val out = deskSlots.filter { it.room == roomId }
            .map { it.x to it.y }.toMutableList()
        when (roomId) {
            "meeting" -> out += listOf(
                5 to 16, 10 to 16, 7 to 15, 8 to 15, 7 to 18, 8 to 18)
            "lounge" -> out += listOf(4 to 30, 5 to 30, 6 to 30)
            "break" -> out += listOf(20 to 32, 21 to 32, 22 to 32,
                23 to 30, 24 to 30)
            "plaza" -> out += listOf(27 to 19, 31 to 19, 28 to 17, 30 to 17,
                18 to 19, 20 to 19, 18 to 25, 20 to 25)
            "obs" -> out += listOf(50 to 28, 51 to 28)
        }
        return out
    }

    /** Break-room tiles agents walk to when celebrating (in front of sofa). */
    val breakSeats = listOf(20 to 32, 21 to 32, 22 to 32, 23 to 30, 24 to 30)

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
    fun nearestWalkable(x: Int, y: Int, maxR: Int = 4): Pair<Int, Int> {
        if (walkable(x, y)) return x to y
        for (r in 1..maxR) for (dy in -r..r) for (dx in -r..r) {
            if (kotlin.math.abs(dx) != r && kotlin.math.abs(dy) != r) continue
            val nx = x + dx; val ny = y + dy
            if (walkable(nx, ny)) return nx to ny
        }
        return x to y
    }

    /** Open-plaza wander spots (verified walkable at runtime). */
    private fun plazaSpots(): List<Pair<Int, Int>> {
        val all = listOf(
            20 to 15, 24 to 15, 28 to 15, 32 to 15, 36 to 15,
            20 to 20, 24 to 20, 28 to 20, 32 to 20, 36 to 20,
            20 to 24, 24 to 24, 28 to 24, 32 to 24, 36 to 24,
            38 to 18, 38 to 22, 22 to 18, 34 to 24,
        )
        return all.filter { walkable(it.first, it.second) }
            .let { if (it.isEmpty()) listOf(29 to 20) else it }
    }

    /** Candidate tiles per idle activity (targets are snapped via
     *  nearestWalkable by the view model, so approximate spots are fine). */
    fun actSpots(act: IdleAct): List<Pair<Int, Int>> = when (act) {
        IdleAct.COFFEE -> listOf(
            25 to 30, 27 to 30,                     // break machine
            11 to 26, 13 to 26,                     // lounge machine
            39 to 14, 41 to 14)                     // plaza machine
        IdleAct.SLEEP -> listOf(
            20 to 32, 21 to 32, 22 to 32,           // break sofa front
            4 to 30, 5 to 30, 6 to 30)              // lounge sofa front
        IdleAct.GAME -> listOf(
            20 to 4, 24 to 4, 20 to 8, 26 to 8,     // dev desk chairs
            47 to 16, 51 to 20, 47 to 23,           // eng chairs
            43 to 5, 47 to 8,                       // research chairs
            34 to 23, 20 to 19)                     // plaza desks
        IdleAct.READ -> listOf(
            40 to 4, 40 to 5, 50 to 4,              // research shelves
            4 to 27,                                // lounge doc rack
            34 to 32, 30 to 32)                     // server racks front
        IdleAct.STRETCH -> listOf(
            8 to 6,                                 // exec rug edge
            11 to 16,                               // meeting rug edge
            24 to 18, 33 to 18,                     // plaza rug edge
            9 to 32,                                // lounge rug edge
            24 to 32)                               // break rug edge
        IdleAct.CHAT -> listOf(
            7 to 15, 7 to 18, 8 to 15, 8 to 18,     // meeting table pairs
            28 to 17, 30 to 17,                     // plaza holo pair
            4 to 30, 6 to 30,                       // lounge sofa pair
            21 to 32, 23 to 30)                     // break pair
        IdleAct.PHONE, IdleAct.NONE -> emptyList()
    }

    /** Ceiling light positions (tile coords, radius in tiles, warm color). */
    data class Light(val x: Float, val y: Float, val radius: Float, val color: Int)

    val lights: List<Light> by lazy {
        val out = mutableListOf<Light>()
        for (r in rooms) {
            out += Light(r.cx.toFloat() + 0.5f, r.cy.toFloat() + 0.5f,
                r.innerW * 0.62f, r.accent)
            out += Light((r.innerX + r.innerW * 0.25f) + 0.5f,
                (r.innerY + r.innerH * 0.3f) + 0.5f, r.innerW * 0.45f, r.accent)
            out += Light((r.innerX + r.innerW * 0.75f) + 0.5f,
                (r.innerY + r.innerH * 0.7f) + 0.5f, r.innerW * 0.45f, r.accent)
        }
        // corridor + spine + plaza lights (neutral warm)
        val warm = 0xFFFBBF24.toInt()
        listOf(
            5f to 12.5f, 20f to 12.5f, 35f to 12.5f, 50f to 12.5f,   // top corridor y12
            8f to 23.5f,                                                      // west link y23
            29f to 19.5f, 22f to 16.5f, 36f to 22.5f,                          // plaza pools
            16.5f to 5f, 16.5f to 15f, 16.5f to 25f, 16.5f to 32f,             // spine W
            42.5f to 15f, 42.5f to 22f,                                        // spine E
            43.5f to 32f,                                                      // obs link
            24f to 27.5f, 40f to 27.5f,                                        // display gallery
        ).forEach { (x, y) -> out += Light(x, y, 6f, warm) }
        out
    }

    /** Command-board gather tiles (in front of the plaza board, y14 row). */
    val boardGather = listOf(23 to 14, 24 to 14, 25 to 14, 26 to 14)

    /** Board anchor for drawing connector lines + the live plan board. */
    val boardPos = 24.5f to 13.6f
}
