package com.nexus.studio.office

/**
 * Static office layout: organic tile map, zones, walls, doors, furniture
 * and desk slots. All coordinates are in TILES (16px each in world space).
 *
 * Office 4.2 — portrait 9:16 campus (40x72): three zone columns —
 * top offices (exec/dev/research), mid band (lounge / CENTRAL ATRIUM /
 * engineering), lower band (meeting/break/server) around covered walks,
 * a PROJECT DISPLAY gallery, and a large GARDEN COURT with an
 * observation post. Sized to fit a portrait phone without panning.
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
    const val W = 40
    const val H = 72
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
        Room("exec", "EXECUTIVE", 3, 1, 11, 11,
            floor = 0xFF241F33.toInt(), floorAlt = 0xFF2E2740.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("dev", "DEV STUDIO", 15, 1, 11, 11,
            floor = 0xFF1D2B2E.toInt(), floorAlt = 0xFF26363B.toInt(), accent = 0xFFFB923C.toInt()),
        Room("research", "RESEARCH", 27, 1, 11, 11,
            floor = 0xFF2A2233.toInt(), floorAlt = 0xFF362B42.toInt(), accent = 0xFFF0ABFC.toInt()),
        Room("lounge", "LOUNGE", 3, 14, 11, 13,
            floor = 0xFF33261E.toInt(), floorAlt = 0xFF402F24.toInt(), accent = 0xFFFB923C.toInt()),
        Room("plaza", "CENTRAL ATRIUM", 14, 13, 13, 16,
            floor = 0xFF3E3A2E.toInt(), floorAlt = 0xFF4C4738.toInt(), accent = 0xFF7DD3FC.toInt()),
        Room("eng", "ENGINEERING", 27, 14, 11, 13,
            floor = 0xFF332217.toInt(), floorAlt = 0xFF422B1D.toInt(), accent = 0xFFFB923C.toInt()),
        Room("meeting", "MEETING", 3, 29, 11, 12,
            floor = 0xFF1E3325.toInt(), floorAlt = 0xFF27402E.toInt(), accent = 0xFF4ADE80.toInt()),
        Room("break", "BREAK ROOM", 15, 29, 11, 12,
            floor = 0xFF453522.toInt(), floorAlt = 0xFF54422B.toInt(), accent = 0xFFFBBF24.toInt()),
        Room("server", "SERVER ROOM", 27, 29, 11, 12,
            floor = 0xFF1C1613.toInt(), floorAlt = 0xFF251E19.toInt(), accent = 0xFF22D3EE.toInt()),
        Room("display", "PROJECT DISPLAY", 3, 43, 35, 2,
            floor = 0xFF331B2A.toInt(), floorAlt = 0xFF41223A.toInt(), accent = 0xFFF472B6.toInt()),
        Room("obs", "OBSERVATION", 27, 45, 11, 11,
            floor = 0xFF16221F.toInt(), floorAlt = 0xFF1E2D29.toInt(), accent = 0xFF38BDF8.toInt()),
        Room("garden", "GARDEN COURT", 0, 41, 40, 31,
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
        "YY   #######  Y ######    Y    #####  YY",
        "YY  #EEEEEEE# Y#VVVVV#    Y    #RRRR# YY",
        "YY #EEEEEEEEE#Y#VVVVV#    Y####RRRRRR#YY",
        "YY #EEEEEEEEE#Y#VVVVVV####Y#RRRRRRRRR#YY",
        "YY #EEEEEEEEE#Y#VVVVVVVVV#Y#RRRRRRRRR#YY",
        "YY #EEEEEEEEEDYDVVVVVVVVV#YDRRRRRRRRR#YY",
        "YY #EEEEEEEEE#Y#VVVVVVVVV#Y#RRRRRRRRR#YY",
        "YY #EEEEEEEEE#Y#VVVVVVVVV#Y#RRRRRRRRR#YY",
        "YY #EEEEEEEEE#Y#VVVVVVVVV#Y#RRRRRRRRR#YY",
        "YY  #EEEEEEE# Y#VVVVVVVVV#Y #RRRRRRR# YY",
        "YY   ###D###  Y ####D#### Y  ###D###  YY",
        "........................................",
        "........................................",
        "YY   ###D###  Y...........Y  ###D###  YY",
        "YY  #AAAAAAA# Y...........Y #GGGGGGG# YY",
        "YY #AAAAAAAAA#Y...........Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y..YY...YY..Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y..YY...YY..Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y..YY...YY..Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAADY..YY...YY..YDGGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y..YY...YY..Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y..YY...YY..Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y..YY...YY..Y#GGGGGGGGG#YY",
        "YY #AAAAAAAAA#Y...........Y#GGGGGGGGG#YY",
        "YY  #AAAAAAA# Y...........Y #GGGGGGG# YY",
        "YY   ###D###  Y...........Y  ###D###  YY",
        "........................................",
        "........................................",
        "YY   ###D###  Y  ###D###  Y    #D#### YY",
        "YY  #MMMMMMM# Y #BBBBBBB# Y    #SSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y    #SSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y####SSSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y#SSSSSSSSS#YY",
        "YY #MMMMMMMMMDYDBBBBBBBBBDYDSSSSSSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y#SSSSSSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y#SSSSSSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y#SSSSSSSSS#YY",
        "YY #MMMMMMMMM#Y#BBBBBBBBB#Y#SSSSSSSSS#YY",
        "YY  #MMMMMMM# Y #BBBBBBB# Y#SSSSSSSSS#YY",
        "YY   ###D###  Y  ###D###  Y ####D#### YY",
        "........................................",
        "........................................",
        "YY PPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPYY",
        "YY PPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPPYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYY###D###YYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYY#OOOOOOO#YYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYY#OOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYY#OOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYY#OOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYDOOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYY#OOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYY#OOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYY#OOOOOOOOO#YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYY#OOOOOOO#YYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYY###D###YYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY ...................................YY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
        "YY YYYYYYYYYYYYYYYYY.YYYYYYYYYYYYYYYYYYY",
    )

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
        // ---------- EXECUTIVE ----------
        desk("exec", 5, 3, 3, 6, 4)
        furn(FurnKind.HOLO, 9, 2, 2, 1, "exec", blocking = false)
        furn(FurnKind.SCREEN, 11, 4, 1, 2, "exec", blocking = false)
        furn(FurnKind.WHITEBOARD, 4, 2, 2, 1, "exec", blocking = false)
        furn(FurnKind.SOFA, 9, 9, 2, 1, "exec")
        furn(FurnKind.PLANT, 4, 10, 1, 1, "exec")
        furn(FurnKind.PLANT, 12, 10, 1, 1, "exec")
        furn(FurnKind.RUG, 5, 6, 3, 2, "exec", blocking = false)
        furn(FurnKind.NEON, 4, 10, 8, 1, "exec", blocking = false)
        // ---------- DEV STUDIO ----------
        desk("dev", 17, 3, 2, 18, 4)
        desk("dev", 20, 3, 2, 21, 4)
        desk("dev", 17, 7, 2, 18, 8)
        furn(FurnKind.SHELF, 16, 5, 1, 2, "dev")
        furn(FurnKind.SERVER, 23, 5, 1, 2, "dev")
        furn(FurnKind.LOCKER, 16, 9, 1, 2, "dev")
        furn(FurnKind.WHITEBOARD, 18, 2, 3, 1, "dev", blocking = false)
        furn(FurnKind.PLANT, 24, 10, 1, 1, "dev")
        furn(FurnKind.NEON, 17, 10, 7, 1, "dev", blocking = false)
        // ---------- RESEARCH ----------
        desk("research", 30, 4, 2, 31, 5)
        desk("research", 33, 7, 1, 34, 8)
        furn(FurnKind.SHELF, 28, 3, 2, 2, "research")
        furn(FurnKind.SHELF, 35, 3, 1, 2, "research")
        furn(FurnKind.SHELF, 28, 8, 2, 1, "research")
        furn(FurnKind.SHELF, 35, 8, 1, 1, "research")
        furn(FurnKind.SCREEN, 30, 2, 4, 1, "research", blocking = false)
        furn(FurnKind.WHITEBOARD, 34, 2, 2, 1, "research", blocking = false)
        furn(FurnKind.PLANT, 28, 10, 1, 1, "research")
        furn(FurnKind.PLANT, 36, 10, 1, 1, "research")
        furn(FurnKind.NEON, 29, 10, 7, 1, "research", blocking = false)
        // ---------- LOUNGE ----------
        desk("lounge", 10, 16, 2, 11, 17)
        furn(FurnKind.SOFA, 5, 22, 3, 1, "lounge")
        furn(FurnKind.SOFA, 8, 22, 1, 1, "lounge", variant = 1)
        furn(FurnKind.COFFEE, 12, 15, 1, 1, "lounge")
        furn(FurnKind.TABLE, 7, 24, 3, 1, "lounge")
        furn(FurnKind.CHAIR, 7, 23, 1, 1, "lounge", blocking = false)
        furn(FurnKind.CHAIR, 9, 23, 1, 1, "lounge", blocking = false)
        furn(FurnKind.SHELF, 4, 16, 2, 1, "lounge")
        furn(FurnKind.WHITEBOARD, 10, 15, 2, 1, "lounge", blocking = false)
        furn(FurnKind.PLANT, 4, 24, 1, 1, "lounge")
        furn(FurnKind.PLANT, 4, 25, 1, 1, "lounge")
        furn(FurnKind.VENDING, 4, 15, 1, 1, "lounge")
        furn(FurnKind.RUG, 5, 22, 5, 1, "lounge", blocking = false)
        furn(FurnKind.NEON, 5, 25, 7, 1, "lounge", blocking = false)
        // ---------- CENTRAL ATRIUM ----------
        furn(FurnKind.BOARD, 19, 14, 4, 1, "plaza")
        furn(FurnKind.FOUNTAIN, 19, 20, 2, 2, "plaza")
        furn(FurnKind.HOLO, 20, 17, 2, 1, "plaza", blocking = false)
        furn(FurnKind.RUG, 19, 18, 3, 3, "plaza", blocking = false)
        desk("plaza", 16, 15, 2, 17, 16)
        desk("plaza", 23, 15, 2, 24, 16)
        desk("plaza", 16, 24, 1, 17, 25)
        furn(FurnKind.TABLE, 19, 23, 2, 1, "plaza")
        furn(FurnKind.CHAIR, 19, 24, 1, 1, "plaza", blocking = false)
        furn(FurnKind.CHAIR, 20, 24, 1, 1, "plaza", blocking = false)
        furn(FurnKind.SOFA, 15, 21, 2, 1, "plaza")
        furn(FurnKind.SCREEN, 17, 25, 1, 1, "plaza", blocking = false)
        furn(FurnKind.SCREEN, 19, 25, 1, 1, "plaza", blocking = false)
        furn(FurnKind.SCREEN, 21, 25, 1, 1, "plaza", blocking = false)
        furn(FurnKind.SCREEN, 23, 25, 1, 1, "plaza", blocking = false)
        furn(FurnKind.COFFEE, 24, 15, 1, 1, "plaza")
        furn(FurnKind.VENDING, 15, 15, 1, 1, "plaza")
        furn(FurnKind.PLANT, 15, 14, 1, 1, "plaza")
        furn(FurnKind.PLANT, 25, 14, 1, 1, "plaza")
        furn(FurnKind.NEON, 19, 13, 4, 1, "plaza", blocking = false)
        furn(FurnKind.PLANT, 17, 17, 1, 1, "plaza")
        furn(FurnKind.PLANT, 18, 17, 1, 1, "plaza")
        furn(FurnKind.PLANT, 17, 23, 1, 1, "plaza")
        furn(FurnKind.PLANT, 18, 23, 1, 1, "plaza")
        furn(FurnKind.PLANT, 22, 17, 1, 1, "plaza")
        furn(FurnKind.PLANT, 23, 17, 1, 1, "plaza")
        furn(FurnKind.PLANT, 22, 23, 1, 1, "plaza")
        furn(FurnKind.PLANT, 23, 23, 1, 1, "plaza")
        // ---------- ENGINEERING ----------
        desk("eng", 30, 16, 2, 31, 17)
        desk("eng", 34, 18, 2, 35, 19)
        desk("eng", 30, 23, 2, 31, 24)
        furn(FurnKind.SHELF, 28, 16, 1, 2, "eng")
        furn(FurnKind.SERVER, 34, 15, 2, 2, "eng")
        furn(FurnKind.WHITEBOARD, 28, 15, 2, 1, "eng", blocking = false)
        furn(FurnKind.SCREEN, 31, 15, 3, 1, "eng", blocking = false)
        furn(FurnKind.PLANT, 36, 25, 1, 1, "eng")
        furn(FurnKind.NEON, 30, 25, 6, 1, "eng", blocking = false)
        // ---------- MEETING ----------
        furn(FurnKind.TABLE, 7, 32, 4, 2, "meeting")
        furn(FurnKind.CHAIR, 6, 32, 1, 1, "meeting", blocking = false)
        furn(FurnKind.CHAIR, 11, 32, 1, 1, "meeting", blocking = false)
        furn(FurnKind.CHAIR, 7, 31, 1, 1, "meeting", blocking = false)
        furn(FurnKind.CHAIR, 7, 34, 1, 1, "meeting", blocking = false)
        furn(FurnKind.CHAIR, 8, 31, 1, 1, "meeting", blocking = false)
        furn(FurnKind.CHAIR, 8, 34, 1, 1, "meeting", blocking = false)
        furn(FurnKind.SCREEN, 7, 31, 4, 1, "meeting", blocking = false)
        furn(FurnKind.RUG, 6, 31, 6, 3, "meeting", blocking = false)
        furn(FurnKind.WHITEBOARD, 11, 31, 1, 1, "meeting", blocking = false)
        furn(FurnKind.PLANT, 4, 31, 1, 1, "meeting")
        furn(FurnKind.PLANT, 12, 39, 1, 1, "meeting")
        furn(FurnKind.NEON, 5, 39, 7, 1, "meeting", blocking = false)
        // ---------- BREAK ROOM ----------
        furn(FurnKind.SOFA, 18, 38, 3, 1, "break")
        furn(FurnKind.SOFA, 21, 38, 1, 1, "break", variant = 1)
        furn(FurnKind.COFFEE, 24, 31, 1, 1, "break")
        furn(FurnKind.VENDING, 24, 32, 1, 1, "break")
        furn(FurnKind.TABLE, 20, 35, 2, 1, "break")
        furn(FurnKind.CHAIR, 20, 34, 1, 1, "break", blocking = false)
        furn(FurnKind.CHAIR, 21, 34, 1, 1, "break", blocking = false)
        furn(FurnKind.PLANT, 17, 31, 1, 1, "break")
        furn(FurnKind.PLANT, 24, 39, 1, 1, "break")
        furn(FurnKind.VENDING, 17, 39, 1, 1, "break")
        furn(FurnKind.RUG, 18, 37, 5, 1, "break", blocking = false)
        furn(FurnKind.NEON, 18, 39, 6, 1, "break", blocking = false)
        // ---------- SERVER ROOM ----------
        furn(FurnKind.SERVER, 31, 32, 2, 2, "server")
        furn(FurnKind.SERVER, 33, 33, 2, 2, "server")
        furn(FurnKind.SERVER, 29, 35, 2, 2, "server")
        furn(FurnKind.SCREEN, 31, 31, 3, 1, "server", blocking = false)
        desk("server", 31, 38, 1, 32, 39)
        furn(FurnKind.NEON, 29, 39, 6, 1, "server", blocking = false)
        // ---------- PROJECT DISPLAY ----------
        desk("display", 19, 43, 2, 20, 44)
        furn(FurnKind.SHELF, 5, 43, 3, 1, "display")
        furn(FurnKind.SHELF, 30, 44, 3, 1, "display")
        furn(FurnKind.PLANT, 3, 43, 1, 1, "display")
        furn(FurnKind.PLANT, 37, 43, 1, 1, "display")
        // ---------- OBSERVATION ----------
        furn(FurnKind.HOLO, 35, 47, 1, 1, "obs", blocking = false)
        furn(FurnKind.SCREEN, 28, 46, 2, 1, "obs", blocking = false)
        desk("obs", 29, 50, 2, 30, 51)
        furn(FurnKind.SHELF, 28, 53, 2, 1, "obs")
        furn(FurnKind.PLANT, 36, 46, 1, 1, "obs")
        furn(FurnKind.PLANT, 36, 54, 1, 1, "obs")
        furn(FurnKind.RUG, 29, 49, 3, 1, "obs", blocking = false)
        furn(FurnKind.NEON, 29, 54, 3, 1, "obs", blocking = false)
        // ---------- GARDEN ----------
        furn(FurnKind.FOUNTAIN, 9, 52, 2, 2, "garden")
        furn(FurnKind.TABLE, 6, 60, 2, 1, "garden")
        furn(FurnKind.CHAIR, 6, 61, 1, 1, "garden", blocking = false)
        furn(FurnKind.CHAIR, 7, 61, 1, 1, "garden", blocking = false)
        furn(FurnKind.TABLE, 30, 62, 2, 1, "garden")
        furn(FurnKind.CHAIR, 30, 63, 1, 1, "garden", blocking = false)
        furn(FurnKind.CHAIR, 31, 63, 1, 1, "garden", blocking = false)
        furn(FurnKind.TABLE, 14, 66, 2, 1, "garden")
        furn(FurnKind.CHAIR, 14, 67, 1, 1, "garden", blocking = false)
        furn(FurnKind.CHAIR, 15, 67, 1, 1, "garden", blocking = false)
        furn(FurnKind.TREE, 4, 48, 2, 2, "garden")
        furn(FurnKind.TREE, 35, 66, 2, 2, "garden")
        furn(FurnKind.TREE, 24, 68, 2, 2, "garden")
        furn(FurnKind.TREE, 5, 69, 2, 2, "garden")
        furn(FurnKind.PLANT, 15, 48, 1, 1, "garden")
        furn(FurnKind.PLANT, 33, 58, 1, 1, "garden")
        furn(FurnKind.PLANT, 25, 63, 1, 1, "garden")
        furn(FurnKind.PLANT, 12, 70, 1, 1, "garden")
        furn(FurnKind.PLANT, 26, 60, 1, 1, "garden")
        furn(FurnKind.NEON, 10, 58, 4, 1, "garden", blocking = false)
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
                6 to 32, 11 to 32, 7 to 31, 8 to 31, 7 to 34, 8 to 34)
            "lounge" -> out += listOf(5 to 23, 6 to 23, 7 to 23, 8 to 23)
            "break" -> out += listOf(18 to 37, 19 to 37, 20 to 37, 21 to 37,
                20 to 34, 21 to 34)
            "plaza" -> out += listOf(17 to 16, 24 to 16, 17 to 25, 19 to 24,
                20 to 24, 15 to 22, 16 to 22)
            "obs" -> out += listOf(30 to 51)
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
            16 to 14, 20 to 14, 24 to 14,           // atrium north walk
            16 to 18, 20 to 18, 24 to 18,
            16 to 22, 20 to 22, 24 to 22,
            16 to 26, 20 to 26, 24 to 26,           // atrium south walk
            8 to 12, 16 to 12, 24 to 12, 32 to 12,  // promenade 1
            8 to 27, 16 to 27, 24 to 27, 32 to 27,  // promenade 2
            8 to 41, 20 to 41, 32 to 41,            // path to gallery
            10 to 43, 16 to 44, 24 to 44, 32 to 43, // display gallery
            20 to 50, 20 to 60, 20 to 70,           // garden spine path
            8 to 58, 16 to 58, 28 to 58, 34 to 58,  // garden cross path
            10 to 66, 30 to 64,                     // garden lawns
        )
        return all.filter { walkable(it.first, it.second) }
            .let { if (it.isEmpty()) listOf(30 to 18) else it }
    }

    /** Candidate tiles per idle activity (targets are snapped via
     *  nearestWalkable by the view model, so approximate spots are fine). */
    fun actSpots(act: IdleAct): List<Pair<Int, Int>> = when (act) {
        IdleAct.COFFEE -> listOf(
            23 to 32, 24 to 33,                     // break machines
            11 to 16, 12 to 15,                     // lounge machine + table
            23 to 16, 16 to 16)                     // atrium coffee + vending
        IdleAct.SLEEP -> listOf(
            18 to 37, 19 to 37, 20 to 37, 21 to 37, // break sofa front
            5 to 23, 6 to 23, 7 to 23, 8 to 23)     // lounge sofa front
        IdleAct.GAME -> listOf(
            18 to 4, 21 to 4, 18 to 8,              // dev desk chairs
            31 to 17, 35 to 19, 31 to 24, 31 to 29, // eng chairs + bench
            31 to 5, 34 to 8,                       // research chairs
            17 to 16, 24 to 16, 17 to 25,           // atrium desks
            32 to 39, 20 to 44, 30 to 51, 6 to 5, 11 to 17)
        IdleAct.READ -> listOf(
            28 to 5, 29 to 5, 35 to 5,              // research shelves
            28 to 9, 29 to 9, 35 to 9,
            4 to 17, 5 to 17,                       // lounge doc rack
            31 to 34, 32 to 34, 33 to 35, 34 to 35, 29 to 37, 30 to 37, // server racks
            28 to 54, 29 to 54)                     // obs shelf front
        IdleAct.STRETCH -> listOf(
            7 to 7,                                 // exec rug edge
            9 to 33,                                // meeting rug edge
            20 to 19,                               // atrium rug edge
            7 to 23,                                // lounge rug edge
            20 to 37,                               // break rug edge
            10 to 60, 30 to 62)                     // garden lawns
        IdleAct.CHAT -> listOf(
            7 to 31, 8 to 31, 7 to 34, 8 to 34,     // meeting table pairs
            21 to 18, 23 to 18,                     // atrium holo pair
            5 to 23, 7 to 23,                       // lounge sofa pair
            19 to 37, 21 to 37,                     // break sofa pair
            6 to 61, 7 to 61, 14 to 67, 15 to 67,   // garden bench pairs
            31 to 60, 33 to 60)                     // garden lawn pair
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
            8f to 12.5f, 20f to 12.5f, 32f to 12.5f,   // promenade 1
            8f to 27.5f, 20f to 27.5f, 32f to 27.5f,   // promenade 2
            20f to 20.5f,                             // atrium pool
            8f to 41.5f, 20f to 41.5f, 32f to 41.5f,   // gallery path
            20f to 52f, 20f to 64f,                   // garden spine
            10f to 58.5f, 30f to 58.5f,               // garden cross path
        ).forEach { (x, y) -> out += Light(x, y, 6f, warm) }
        out
    }

    /** Command-board gather tiles (in front of the atrium board, y16 row). */
    val boardGather = listOf(19 to 15, 20 to 15, 21 to 15, 22 to 15)

    /** Board anchor for drawing connector lines + the live plan board. */
    val boardPos = 21.0f to 15.6f
}
