package com.nexus.studio.office

/**
 * Static office layout: organic tile map, zones, walls, doors, furniture
 * and desk slots. All coordinates are in TILES (16px each in world space).
 *
 * Office 4.0 — multi-blob campus (64x44): separate building clusters
 * (exec/dev/research north, lounge/meeting west, engineering east,
 * break/server/obs south) linked by covered walks, around a dominant
 * CENTRAL ATRIUM and a large outdoor GARDEN COURT with courtyards,
 * paths and landmarks. Not a room grid — an asymmetric RPG headquarters.
 *
 * Legend: '#'=wall ' '=void '.'=plaza/walk floor 'D'=door
 *   E=exec V=dev G=eng R=research M=meeting A=lounge
 *   S=server B=break O=obs P=display gallery Y=garden
 *
 * Zones (12): EXECUTIVE, DEV STUDIO, RESEARCH, LOUNGE, MEETING,
 * CENTRAL ATRIUM, PROJECT DISPLAY, ENGINEERING, BREAK ROOM,
 * SERVER ROOM, OBSERVATION, GARDEN COURT.
 * Every '.' tile (atrium + walks + garden paths) belongs to the
 * CENTRAL ATRIUM zone so all covered floor shares one material.
 */
object OfficeMap {

    const val TILE = 16
    const val W = 64
    const val H = 44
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
        Room("exec", "EXECUTIVE", 2, 1, 12, 11,
            floor = 0xFF241F33.toInt(), floorAlt = 0xFF2E2740.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("dev", "DEV STUDIO", 19, 1, 16, 12,
            floor = 0xFF1D2B2E.toInt(), floorAlt = 0xFF26363B.toInt(), accent = 0xFFFB923C.toInt()),
        Room("research", "RESEARCH", 38, 1, 16, 11,
            floor = 0xFF2A2233.toInt(), floorAlt = 0xFF362B42.toInt(), accent = 0xFFF0ABFC.toInt()),
        Room("lounge", "LOUNGE", 2, 13, 12, 14,
            floor = 0xFF33261E.toInt(), floorAlt = 0xFF402F24.toInt(), accent = 0xFFFB923C.toInt()),
        Room("meeting", "MEETING", 2, 28, 15, 10,
            floor = 0xFF1E3325.toInt(), floorAlt = 0xFF27402E.toInt(), accent = 0xFF4ADE80.toInt()),
        Room("plaza", "CENTRAL ATRIUM", 14, 13, 33, 16,
            floor = 0xFF3E3A2E.toInt(), floorAlt = 0xFF4C4738.toInt(), accent = 0xFF7DD3FC.toInt()),
        Room("display", "PROJECT DISPLAY", 16, 27, 29, 2,
            floor = 0xFF331B2A.toInt(), floorAlt = 0xFF41223A.toInt(), accent = 0xFFF472B6.toInt()),
        Room("eng", "ENGINEERING", 47, 13, 16, 18,
            floor = 0xFF332217.toInt(), floorAlt = 0xFF422B1D.toInt(), accent = 0xFFFB923C.toInt()),
        Room("break", "BREAK ROOM", 15, 32, 12, 9,
            floor = 0xFF453522.toInt(), floorAlt = 0xFF54422B.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("server", "SERVER ROOM", 46, 31, 10, 10,
            floor = 0xFF1C1613.toInt(), floorAlt = 0xFF251E19.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("obs", "OBSERVATION", 57, 31, 6, 10,
            floor = 0xFF16221F.toInt(), floorAlt = 0xFF1E2D29.toInt(), accent = 0xFF38BDF8.toInt()),
        Room("garden", "GARDEN COURT", 15, 31, 31, 12,
            floor = 0xFF33511E.toInt(), floorAlt = 0xFF3F6228.toInt(), accent = 0xFF86EFAC.toInt()),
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
        "    ######    YYYYY ##########    YYYYY    #########  YYYYYYYYY",
        "   #EEEEE#    YYYYY#VVVVVVVVV#    YYYYY    #RRRRRRRR# YYYYYYYYY",
        "  #EEEEEE#    YYYYY#VVVVVVVVV#    YYYY#####RRRRRRRRRR#YYYYYYYYY",
        "  #EEEEEEE####YYYYY#VVVVVVVVV#    YYYY#RRRRRRRRRRRRRR#YYYYYYYYY",
        "  #EEEEEEEEEE#YYYYY#VVVVVVVVVV#####YYY#RRRRRRRRRRRRRR#YYYYYYYYY",
        "  #EEEEEEEEEEDYYYYY#VVVVVVVVVVVVVV#YYYDRRRRRRRRRRRRRR#YYYYYYYYY",
        "  #EEEEEEEEEE#YYYYYDVVVVVVVVVVVVVV#YYY#RRRRRRRRRRRRRR#YYYYYYYYY",
        "  #EEEEEEEEEE#YYYYY#VVVVVVVVVVVVVV#YYY#RRRRRRRRRRRRRR#YYYYYYYYY",
        "  #EEEEEEEEEE#YYYYY#VVVVVVVVVVVVVV#YYY#RRRRRRRRRRRRRR#YYYYYYYYY",
        "   #EEEEEEEE# YYYYY#VVVVVVVVVVVVVV#YYYY#RRRRRRRRRRRR# YYYYYYYYY",
        "    ###D####  YYYYY#VVVVVVVVVVVVVV#YYYY #####D######  YYYYYYYYY",
        "  ..................######D#######.............................",
        "    ###D####  .................................  #####D######",
        "   #AAAAAAAA# ................................. #GGGGGGGGGGGG#",
        "  #AAAAAAAAAA#.................................#GGGGGGGGGGGGGG#",
        "  #AAAAAAAAAA#.................................#GGGGGGGGGGGGGG#",
        "  #AAAAAAAAAA#............YYY...YYYYYYYY.......#GGGGGGGGGGGGGG#",
        "  #AAAAAAAAAAD............YYY...YYYYYYYY.......DGGGGGGGGGGGGGG#",
        "  #AAAAAAAAAA#............YYY...YYYYYYYY.......#GGGGGG#####GGG#",
        "  #AAAAAAAAAA#............YYY...YYYYYYYY.......#GGGGG#     #GG#",
        "  #AAAAAAAAAA#............YYY...YYYYYYYY.......#GGGGG#     #GG#",
        "  #AAAAAAAAAA#............YYY...YYYYYYYY.......#GGGGG#     #GG#",
        "  #AAAAAAAAAAD............YYY...YYYYYYYY.......#GGGGG#     #GG#",
        "  #AAAAAAAAAA#............YYY...YYYYYYYY.......#GGGGG#     #GG#",
        "   #AAAAAAAA# .................................DGGGGGG#####GGG#",
        "    ########  ................................. #GGGGGGGGGGGG#",
        "              ..PPPPPPPPPPPPPPPPPPPPPPPPPPPPP..  ###GGGGGGGG#",
        "    ########  ..PPPPPPPPPPPPPPPPPPPPPPPPPPPPP..     #GGGGGGGG##",
        "   #MMMMMMMM# ##....................................DGGGGGGGGG#",
        "  #MMMMMMMMMM#M#....................................###########",
        "  #MMMMMMMMMMMM#DYYYYYYYYYYYYY.YYYYYY.YYYYYYYYYYYY#D###YYYY##YY",
        "  #MMMMMMMMMMM##Y###D####YYYYY.YYYYYY.YYYYYYYYYYYY#SSSS#YY#OO#Y",
        "  #MMMMMMMMMMDYY#BBBBBBBB#YYYY.YYYYYY.YYYYYYYYYYYY#SSSS#YDOOOO#",
        "  #MMMMMMMMMM#Y#BBBBBBBBBB#YYY.YYYYYY.YYYYYYYY####SSSSS#Y#OOOO#",
        "  #MMMMMMMMMM#Y#BBBBBBBBBB#YYY.YYYYYY.YYYYYYYYDSSSSSSSS#Y#OOOO#",
        "   #MMMMMMMM# YDBBBBBBBBBBD..................Y#SSSSSSSS#Y#OOOO#",
        "    ######D#  Y#BBBBBBBBBB#YYY.YYYYYY.YYYYYYYY#SSSSSSSS#Y#OOOO#",
        "  YYYYYYYYYYYYY#BBBBBBBBBB#YYY.YYYYYY.YYYYYYYY#SSSSSSSS#Y#OOOO#",
        "  YYYYYYYYYYYYYY#BBBBBBBB#YYYY.YYYYYY.YYYYYYYY#SSSSSSSS#YY#OO#Y",
        "  YYYYYYYYYYYYYYY########YYYYY.YYYYYY.YYYYYYYYY########YYYY##YY",
        "  YYYYYYYYYYYYYYYYYYYYYYYYYYYY.YYYYYY.YYYYYYYYYYYYYYYYYYYYYYYYY",
        "  YYYYYYYYYYYYYYYYYYYYYYYYYYYY.YYYYYY.YYYYYYYYYYYYYYYYYYYYYYYYY",
        ""

    /** ASCII letter -> zone room id. '.' handled separately (atrium). */
    private val zoneLetter = mapOf(
        'E' to "exec", 'V' to "dev", 'G' to "eng", 'R' to "research",
        'M' to "meeting", 'A' to "lounge", 'S' to "server", 'B' to "break",
        'O' to "obs", 'P' to "display", 'Y' to "garden",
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
        // ---------- EXECUTIVE wing (interior x3-12, y2-10) ----------
        furn(FurnKind.DESK, 5, 3, 4, 2, "exec", variant = 3)   // executive desk
        furn(FurnKind.CHAIR, 6, 5, 1, 1, "exec", blocking = false)
        deskSlots += DeskSlot("exec", 6, 5, 6, 4)
        furn(FurnKind.HOLO, 8, 2, 2, 1, "exec", blocking = false)    // strategy holo
        furn(FurnKind.SCREEN, 12, 4, 1, 2, "exec", blocking = false) // monitor wall E
        furn(FurnKind.WHITEBOARD, 3, 2, 2, 1, "exec", blocking = false)
        furn(FurnKind.SOFA, 9, 9, 2, 1, "exec")
        furn(FurnKind.PLANT, 3, 10, 1, 1, "exec")
        furn(FurnKind.PLANT, 12, 10, 1, 1, "exec")
        furn(FurnKind.RUG, 5, 6, 3, 2, "exec", blocking = false)
        furn(FurnKind.NEON, 4, 10, 8, 1, "exec", blocking = false)

        // ---------- DEV STUDIO (interior x20-32, y2-11) ----------
        desk("dev", 21, 3, 3, 22, 4)
        desk("dev", 26, 3, 3, 27, 4)
        desk("dev", 21, 7, 3, 22, 8)
        desk("dev", 27, 7, 3, 28, 8)
        furn(FurnKind.SHELF, 20, 5, 2, 1, "dev")
        furn(FurnKind.SERVER, 30, 5, 2, 2, "dev")
        furn(FurnKind.LOCKER, 20, 10, 1, 2, "dev")
        furn(FurnKind.WHITEBOARD, 22, 2, 3, 1, "dev", blocking = false)
        furn(FurnKind.PLANT, 32, 10, 1, 1, "dev")
        furn(FurnKind.NEON, 21, 11, 10, 1, "dev", blocking = false)

        // ---------- RESEARCH (interior x40-52, y2-10) ----------
        desk("research", 43, 4, 2, 44, 5)
        desk("research", 48, 7, 1, 49, 8)
        furn(FurnKind.SHELF, 40, 3, 2, 2, "research")
        furn(FurnKind.SHELF, 51, 3, 2, 2, "research")
        furn(FurnKind.SHELF, 40, 8, 2, 1, "research")
        furn(FurnKind.SHELF, 51, 8, 2, 1, "research")
        furn(FurnKind.SCREEN, 43, 2, 4, 1, "research", blocking = false)
        furn(FurnKind.WHITEBOARD, 47, 2, 2, 1, "research", blocking = false)
        furn(FurnKind.PLANT, 40, 10, 1, 1, "research")
        furn(FurnKind.PLANT, 52, 10, 1, 1, "research")
        furn(FurnKind.NEON, 41, 10, 9, 1, "research", blocking = false)

        // ---------- LOUNGE / COMMUNICATION (interior x3-12, y14-25) ----------
        desk("lounge", 10, 15, 2, 11, 16)
        furn(FurnKind.SOFA, 4, 22, 3, 1, "lounge")
        furn(FurnKind.SOFA, 7, 22, 1, 1, "lounge", variant = 1)
        furn(FurnKind.COFFEE, 12, 14, 1, 1, "lounge")
        furn(FurnKind.TABLE, 7, 24, 3, 1, "lounge")
        furn(FurnKind.CHAIR, 7, 23, 1, 1, "lounge", blocking = false)
        furn(FurnKind.CHAIR, 9, 23, 1, 1, "lounge", blocking = false)
        furn(FurnKind.SHELF, 3, 15, 2, 1, "lounge")
        furn(FurnKind.WHITEBOARD, 10, 14, 2, 1, "lounge", blocking = false)
        furn(FurnKind.PLANT, 3, 24, 1, 1, "lounge")
        furn(FurnKind.PLANT, 3, 25, 1, 1, "lounge")
        furn(FurnKind.VENDING, 3, 14, 1, 1, "lounge")
        furn(FurnKind.RUG, 5, 22, 5, 1, "lounge", blocking = false)
        furn(FurnKind.NEON, 4, 25, 8, 1, "lounge", blocking = false)

        // ---------- MEETING (interior x3-12, y29-37) ----------
        furn(FurnKind.TABLE, 6, 32, 4, 2, "meeting")
        listOf(5, 10).forEach { furn(FurnKind.CHAIR, it, 32, 1, 1, "meeting", blocking = false) }
        listOf(7, 8).forEach {
            furn(FurnKind.CHAIR, it, 31, 1, 1, "meeting", blocking = false)
            furn(FurnKind.CHAIR, it, 34, 1, 1, "meeting", blocking = false)
        }
        furn(FurnKind.SCREEN, 6, 29, 4, 1, "meeting", blocking = false)
        furn(FurnKind.RUG, 5, 31, 6, 3, "meeting", blocking = false)
        furn(FurnKind.WHITEBOARD, 11, 29, 1, 1, "meeting", blocking = false)
        furn(FurnKind.WHITEBOARD, 15, 30, 1, 2, "meeting", blocking = false)
        furn(FurnKind.PLANT, 4, 29, 1, 1, "meeting")
        furn(FurnKind.PLANT, 12, 35, 1, 1, "meeting")
        furn(FurnKind.NEON, 4, 36, 8, 1, "meeting", blocking = false)

        // ---------- CENTRAL ATRIUM (open floor x14-46, y13-28) ----------
        furn(FurnKind.BOARD, 28, 15, 6, 1, "plaza")        // command board (north edge)
        furn(FurnKind.FOUNTAIN, 33, 20, 2, 2, "plaza")    // command monument
        furn(FurnKind.HOLO, 24, 21, 3, 1, "plaza", blocking = false)
        furn(FurnKind.RUG, 26, 18, 8, 3, "plaza", blocking = false)
        desk("plaza", 18, 16, 2, 19, 17)
        desk("plaza", 38, 16, 2, 39, 17)
        desk("plaza", 18, 24, 1, 19, 25)
        furn(FurnKind.TABLE, 33, 23, 3, 1, "plaza")
        furn(FurnKind.CHAIR, 33, 24, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 35, 24, 1, 1, "plaza", blocking = false)
        furn(FurnKind.SOFA, 17, 21, 2, 1, "plaza")
        listOf(20, 24, 28, 32, 36, 40).forEach {
            furn(FurnKind.SCREEN, it, 26, 1, 1, "plaza", blocking = false)
        }
        furn(FurnKind.COFFEE, 44, 15, 1, 1, "plaza")
        furn(FurnKind.VENDING, 17, 15, 1, 1, "plaza")
        furn(FurnKind.PLANT, 16, 14, 1, 1, "plaza")
        furn(FurnKind.PLANT, 45, 25, 1, 1, "plaza")
        furn(FurnKind.NEON, 26, 13, 8, 1, "plaza", blocking = false)
        // atrium life: corner planters, bench pairs, path lighting
        listOf(15 to 14, 45 to 14, 15 to 27, 45 to 27, 20 to 28, 42 to 28).forEach { (px, py) ->
            furn(FurnKind.PLANT, px, py, 1, 1, "plaza") }
        furn(FurnKind.TABLE, 24, 19, 2, 1, "plaza")
        furn(FurnKind.CHAIR, 24, 20, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 25, 20, 1, 1, "plaza", blocking = false)
        furn(FurnKind.TABLE, 38, 22, 2, 1, "plaza")
        furn(FurnKind.CHAIR, 38, 21, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 39, 21, 1, 1, "plaza", blocking = false)
        furn(FurnKind.RUG, 30, 22, 6, 2, "plaza", blocking = false)
        furn(FurnKind.NEON, 15, 21, 3, 1, "plaza", blocking = false)
        furn(FurnKind.NEON, 42, 18, 3, 1, "plaza", blocking = false)
        // walkway carpets crossing the atrium
        listOf(20 to 20, 20 to 25, 34 to 20, 34 to 25).forEach { (rx, ry) ->
            furn(FurnKind.RUG, rx, ry, 8, 1, "plaza", blocking = false) }
        // command plaza: holo stage + communal tables + planter grid
        furn(FurnKind.HOLO, 31, 17, 3, 1, "plaza", blocking = false)
        furn(FurnKind.TABLE, 30, 18, 4, 1, "plaza")
        furn(FurnKind.CHAIR, 30, 19, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 33, 19, 1, 1, "plaza", blocking = false)
        furn(FurnKind.TABLE, 22, 22, 3, 1, "plaza")
        furn(FurnKind.CHAIR, 22, 23, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 24, 23, 1, 1, "plaza", blocking = false)
        furn(FurnKind.TABLE, 40, 19, 3, 1, "plaza")
        furn(FurnKind.CHAIR, 40, 20, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 42, 20, 1, 1, "plaza", blocking = false)
        listOf(17 to 17, 29 to 15, 37 to 16, 44 to 22, 17 to 25, 29 to 27,
            37 to 26, 44 to 16).forEach { (px, py) ->
            furn(FurnKind.PLANT, px, py, 1, 1, "plaza") }
        furn(FurnKind.RUG, 29, 19, 6, 3, "plaza", blocking = false)

        // ---------- PROJECT DISPLAY gallery (x16-44, y27-28) ----------
        desk("display", 30, 27, 2, 31, 28)
        furn(FurnKind.SHELF, 18, 27, 3, 1, "display")
        furn(FurnKind.SHELF, 38, 27, 2, 1, "display")
        furn(FurnKind.PLANT, 16, 28, 1, 1, "display")
        furn(FurnKind.PLANT, 44, 28, 1, 1, "display")

        // ---------- ENGINEERING complex (interior x48-61, y14-28) ----------
        desk("eng", 50, 15, 2, 51, 16)
        desk("eng", 58, 17, 2, 59, 18)
        desk("eng", 50, 24, 2, 51, 25)
        desk("eng", 55, 28, 2, 56, 29)
        furn(FurnKind.DESK, 56, 25, 3, 1, "eng")      // test bench
        furn(FurnKind.CHAIR, 57, 26, 1, 1, "eng", blocking = false)
        deskSlots += DeskSlot("eng", 57, 26, 57, 25)
        furn(FurnKind.SHELF, 48, 15, 1, 2, "eng")     // component rack
        furn(FurnKind.SERVER, 60, 15, 2, 2, "eng")    // test rig
        furn(FurnKind.SHELF, 60, 20, 1, 2, "eng")
        furn(FurnKind.WHITEBOARD, 48, 14, 2, 1, "eng", blocking = false)
        furn(FurnKind.SCREEN, 51, 14, 3, 1, "eng", blocking = false)
        furn(FurnKind.PLANT, 61, 28, 1, 1, "eng")
        furn(FurnKind.NEON, 50, 26, 9, 1, "eng", blocking = false)

        // ---------- BREAK ROOM pavilion (interior x16-25, y33-39) ----------
        furn(FurnKind.SOFA, 18, 38, 3, 1, "break")
        furn(FurnKind.SOFA, 21, 38, 1, 1, "break", variant = 1)
        furn(FurnKind.COFFEE, 24, 33, 1, 1, "break")
        furn(FurnKind.TABLE, 21, 35, 2, 1, "break")
        furn(FurnKind.CHAIR, 21, 34, 1, 1, "break", blocking = false)
        furn(FurnKind.CHAIR, 22, 34, 1, 1, "break", blocking = false)
        furn(FurnKind.PLANT, 17, 33, 1, 1, "break")
        furn(FurnKind.PLANT, 24, 39, 1, 1, "break")
        furn(FurnKind.VENDING, 25, 34, 1, 1, "break")
        furn(FurnKind.VENDING, 17, 39, 1, 1, "break")
        furn(FurnKind.RUG, 18, 37, 5, 1, "break", blocking = false)
        furn(FurnKind.NEON, 17, 39, 7, 1, "break", blocking = false)

        // ---------- SERVER FACILITY (interior x47-53, y32-39) ----------
        furn(FurnKind.SERVER, 50, 33, 2, 2, "server")
        furn(FurnKind.SERVER, 52, 33, 2, 2, "server")
        furn(FurnKind.SERVER, 48, 36, 2, 2, "server")
        furn(FurnKind.SCREEN, 50, 32, 3, 1, "server", blocking = false)
        desk("server", 50, 37, 1, 51, 38)
        furn(FurnKind.NEON, 48, 39, 5, 1, "server", blocking = false)

        // ---------- OBSERVATION (interior x57-61, y32-39) ----------
        furn(FurnKind.HOLO, 61, 33, 1, 1, "obs", blocking = false)
        furn(FurnKind.SCREEN, 58, 32, 2, 1, "obs", blocking = false)
        desk("obs", 58, 35, 2, 59, 36)
        furn(FurnKind.SHELF, 58, 38, 2, 1, "obs")
        furn(FurnKind.PLANT, 60, 32, 1, 1, "obs")
        furn(FurnKind.PLANT, 61, 38, 1, 1, "obs")
        furn(FurnKind.RUG, 58, 34, 3, 1, "obs", blocking = false)
        furn(FurnKind.NEON, 58, 39, 2, 1, "obs", blocking = false)

        // ---------- GARDEN COURT (outdoor: lawns, paths, trees, benches) ----------
        furn(FurnKind.TREE, 28, 32, 2, 2, "garden")
        furn(FurnKind.TREE, 42, 32, 2, 2, "garden")
        furn(FurnKind.TREE, 16, 41, 2, 2, "garden")
        furn(FurnKind.TREE, 34, 41, 2, 2, "garden")
        furn(FurnKind.TREE, 44, 33, 2, 2, "garden")
        // north courtyards between the wings
        furn(FurnKind.TREE, 15, 3, 2, 2, "garden")
        furn(FurnKind.TREE, 16, 8, 2, 2, "garden")
        furn(FurnKind.TREE, 35, 4, 2, 2, "garden")
        furn(FurnKind.TREE, 35, 9, 2, 2, "garden")
        furn(FurnKind.TREE, 55, 3, 2, 2, "garden")
        furn(FurnKind.TREE, 60, 7, 2, 2, "garden")
        furn(FurnKind.FOUNTAIN, 57, 9, 2, 2, "garden")
        // benches + planting
        furn(FurnKind.TABLE, 32, 34, 2, 1, "garden")
        furn(FurnKind.CHAIR, 32, 33, 1, 1, "garden", blocking = false)
        furn(FurnKind.CHAIR, 33, 33, 1, 1, "garden", blocking = false)
        furn(FurnKind.TABLE, 38, 39, 2, 1, "garden")
        furn(FurnKind.CHAIR, 38, 40, 1, 1, "garden", blocking = false)
        furn(FurnKind.CHAIR, 39, 40, 1, 1, "garden", blocking = false)
        furn(FurnKind.PLANT, 20, 41, 1, 1, "garden")
        furn(FurnKind.PLANT, 45, 41, 1, 1, "garden")
        listOf(17 to 33, 23 to 33, 30 to 36, 44 to 36, 50 to 36).forEach { (px, py) ->
            furn(FurnKind.PLANT, px, py, 1, 1, "garden") }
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
        val r = roomById[roomId] ?: return listOf(30 to 18)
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
     *  sofa fronts, lounge seats) — used for idle "perch" behavior. */
    fun seatSpots(roomId: String): List<Pair<Int, Int>> {
        val out = deskSlots.filter { it.room == roomId }
            .map { it.x to it.y }.toMutableList()
        when (roomId) {
            "meeting" -> out += listOf(
                5 to 32, 10 to 32, 7 to 31, 8 to 31, 7 to 34, 8 to 34)
            "lounge" -> out += listOf(4 to 21, 5 to 21, 6 to 21, 7 to 21)
            "break" -> out += listOf(18 to 37, 19 to 37, 20 to 37, 21 to 37,
                21 to 34, 22 to 34)
            "plaza" -> out += listOf(17 to 20, 18 to 20, 33 to 24, 35 to 24,
                25 to 27, 35 to 27)
            "obs" -> out += listOf(61 to 34)
        }
        return out
    }

    /** Break-room tiles agents walk to when celebrating (in front of sofa). */
    val breakSeats = listOf(18 to 37, 19 to 37, 20 to 37, 21 to 37)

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

    /** Open-atrium + walkway wander spots (verified walkable at runtime). */
    private fun plazaSpots(): List<Pair<Int, Int>> {
        val all = listOf(
            17 to 16, 21 to 16, 25 to 16, 29 to 16, 33 to 16, 37 to 16, 41 to 16,
            17 to 19, 21 to 19, 25 to 19, 34 to 19, 38 to 19, 42 to 19,
            17 to 22, 21 to 22, 29 to 22, 34 to 22, 38 to 22, 42 to 22,
            21 to 24, 25 to 24, 29 to 24, 37 to 24, 41 to 24,
            10 to 12, 40 to 12, 55 to 12,          // grand walk
            14 to 20, 15 to 20, 45 to 20, 46 to 20, // promenades
            20 to 29, 40 to 29, 20 to 30, 55 to 30, // south walk
            25 to 27, 35 to 27,                     // display gallery
        )
        return all.filter { walkable(it.first, it.second) }
            .let { if (it.isEmpty()) listOf(30 to 18) else it }
    }

    /** Candidate tiles per idle activity (targets are snapped via
     *  nearestWalkable by the view model, so approximate spots are fine). */
    fun actSpots(act: IdleAct): List<Pair<Int, Int>> = when (act) {
        IdleAct.COFFEE -> listOf(
            16 to 38, 24 to 33,                     // break machines
            4 to 14, 12 to 15,                      // lounge machine + table
            43 to 15, 18 to 15)                     // atrium coffee + vending
        IdleAct.SLEEP -> listOf(
            18 to 37, 19 to 37, 20 to 37, 21 to 37, // break sofa front
            4 to 21, 5 to 21, 6 to 21, 7 to 21)     // lounge sofa front
        IdleAct.GAME -> listOf(
            22 to 4, 27 to 4, 22 to 8, 28 to 8,     // dev desk chairs
            51 to 16, 56 to 20, 51 to 25, 57 to 27, // eng chairs + bench
            44 to 5, 49 to 8,                       // research chairs
            19 to 17, 39 to 17, 19 to 25,           // atrium desks
            59 to 36, 31 to 28, 51 to 38, 6 to 5, 11 to 16)
        IdleAct.READ -> listOf(
            40 to 5, 41 to 5, 51 to 5, 52 to 5,     // research shelves
            40 to 9, 41 to 9,
            3 to 16, 4 to 16,                       // lounge doc rack
            48 to 35, 49 to 35, 51 to 35, 52 to 35, // server racks front
            57 to 37, 58 to 37)                     // obs shelf front
        IdleAct.STRETCH -> listOf(
            8 to 7,                                 // exec rug edge
            11 to 32,                               // meeting rug edge
            25 to 19, 34 to 19,                     // atrium rug edge
            10 to 22,                               // lounge rug edge
            23 to 37,                               // break rug edge
            28 to 35, 40 to 35)                     // garden lawns
        IdleAct.CHAT -> listOf(
            7 to 31, 8 to 31, 7 to 34, 8 to 34,     // meeting table pairs
            24 to 22, 26 to 22,                     // atrium holo pair
            4 to 21, 6 to 21,                       // lounge sofa pair
            19 to 37, 21 to 37,                     // break sofa pair
            32 to 33, 33 to 33,                     // garden bench pair
            57 to 5, 59 to 5)                       // NE courtyard pair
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
        // walks + atrium + garden paths (neutral warm)
        val warm = 0xFFFBBF24.toInt()
        listOf(
            5f to 12.5f, 20f to 12.5f, 36f to 12.5f, 50f to 12.5f, 60f to 12.5f, // grand walk
            14.5f to 20f, 45.5f to 20f,                                            // promenades
            24f to 17.5f, 38f to 22.5f,                                            // atrium pools
            20f to 29.5f, 40f to 29.5f, 56f to 29.5f,                              // south walk
            30f to 36.5f, 37.5f to 33.5f,                                          // garden paths
            16f to 6f, 36f to 6f, 58f to 6f,                                       // north courtyards
            7f to 40.5f,                                                           // south garden
        ).forEach { (x, y) -> out += Light(x, y, 6f, warm) }
        out
    }

    /** Command-board gather tiles (in front of the atrium board, y16 row). */
    val boardGather = listOf(29 to 16, 30 to 16, 31 to 16, 32 to 16)

    /** Board anchor for drawing connector lines + the live plan board. */
    val boardPos = 31.0f to 15.6f
}
