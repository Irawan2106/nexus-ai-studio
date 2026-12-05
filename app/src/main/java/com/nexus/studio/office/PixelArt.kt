package com.nexus.studio.office

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** Tiny pixel buffer: one Int per pixel, ARGB. */
class Px(val w: Int, val h: Int) {
    val p = IntArray(w * h) { 0 }
    fun set(x: Int, y: Int, c: Int) {
        if (x in 0 until w && y in 0 until h) p[y * w + x] = c
    }
    fun get(x: Int, y: Int): Int =
        if (x in 0 until w && y in 0 until h) p[y * w + x] else 0
    fun rect(x: Int, y: Int, w: Int, h: Int, c: Int) {
        for (yy in y until y + h) for (xx in x until x + w) set(xx, yy, c)
    }
    fun hline(x: Int, y: Int, w: Int, c: Int) = rect(x, y, w, 1, c)
    fun vline(x: Int, y: Int, h: Int, c: Int) = rect(x, y, 1, h, c)
    fun border(x: Int, y: Int, w: Int, h: Int, c: Int) {
        hline(x, y, w, c); hline(x, y + h - 1, w, c)
        vline(x, y, h, c); vline(x + w - 1, y, h, c)
    }
    /** Alpha-blended set — for shadows/highlights over existing pixels. */
    fun blendSet(x: Int, y: Int, c: Int, t: Float) {
        if (x !in 0 until w || y !in 0 until h) return
        val i = y * w + x
        val d = p[i]
        if (d ushr 24 == 0) { p[i] = c; return }
        fun ch(sh: Int): Int {
            val da = (d shr sh) and 0xFF; val ca = (c shr sh) and 0xFF
            return (da + (ca - da) * t).toInt().coerceIn(0, 255)
        }
        p[i] = 0xFF000000.toInt() or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    fun toBitmap(): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(p, 0, w, 0, 0, w, h)
        return b
    }
    fun toImage(): ImageBitmap = toBitmap().asImageBitmap()
}

object OfficeArt {

    // ---------- palette ----------
    private const val VOID = 0xFF05070D.toInt()
    private const val WALL_BASE = 0xFF10182A.toInt()
    private const val WALL_TOP = 0xFF2A3A58.toInt()
    private const val WALL_FACE = 0xFF1A2438.toInt()
    private const val WALL_DARK = 0xFF080D18.toInt()
    private const val CORRIDOR = 0xFF0C1322.toInt()
    private const val CORRIDOR_ALT = 0xFF101A2E.toInt()
    private const val PLAZA_FLOOR = 0xFF1A1F30.toInt()
    private const val PLAZA_ALT = 0xFF232B48.toInt()
    private const val DOOR_C = 0xFF3A2F1D.toInt()
    private const val DESK_WOOD = 0xFF4A3826.toInt()
    private const val DESK_EDGE = 0xFF2E2115.toInt()
    private const val METAL = 0xFF39424F.toInt()
    private const val METAL_D = 0xFF232B38.toInt()
    private const val SCREEN_BG = 0xFF06121C.toInt()
    private const val PLANT_G = 0xFF2E7D4F.toInt()
    private const val PLANT_G2 = 0xFF49A96B.toInt()
    private const val LEAF_D = 0xFF1E5C3F.toInt()
    private const val LEAF_L = 0xFF7BC98F.toInt()
    private const val WATER = 0xFF2E7FD9.toInt()
    private const val WATER_L = 0xFF7CC4F0.toInt()
    private const val STONE = 0xFF3A4356.toInt()
    private const val STONE_D = 0xFF262E3E.toInt()
    private const val TERRACOTTA = 0xFF9A5B3C.toInt()
    private const val VEND_RED = 0xFFC0392B.toInt()
    private const val VEND_GLASS = 0xFF9FD8F0.toInt()

    private val cache = HashMap<String, ImageBitmap>()

    private fun bmp(key: String, w: Int, h: Int, draw: (Px) -> Unit): ImageBitmap =
        cache.getOrPut(key) {
            val px = Px(w, h)
            px.rect(0, 0, w, h, 0) // transparent base
            draw(px)
            px.toImage()
        }

    // ================= TILES (16x16) =================

    private fun hash(x: Int, y: Int, s: Int): Int {
        var h = x * 374761393 + y * 668265263 + s * 1442695041
        h = (h xor (h shr 13)) * 1274126177
        return (h xor (h shr 16)) and 0x7FFFFFFF
    }

    fun floorTile(room: OfficeMap.Room?, x: Int, y: Int): ImageBitmap {
        val plaza = room?.id == "plaza" || (room == null && OfficeMap.isPlaza(x, y))
        val key = if (plaza) "plaza" else room?.id ?: "cor"
        val base = room?.floor ?: if (plaza) PLAZA_FLOOR else CORRIDOR
        val alt = room?.floorAlt ?: if (plaza) PLAZA_ALT else CORRIDOR_ALT
        val accent = room?.accent ?: if (plaza) 0xFF60A5FA.toInt() else 0xFF22D3EE.toInt()
        return bmp("fl_${key}_${x}_$y", 16, 16) { px ->
            px.rect(0, 0, 16, 16, base)
            if ((x + y) % 2 == 0) px.rect(0, 0, 16, 16, blend(base, alt, 0.5f))
            for (i in 0 until 7) {
                val nx = hash(x, y, i) % 16; val ny = hash(x, y, i + 31) % 16
                px.set(nx, ny, blend(base, 0xFF000000.toInt(), 0.35f))
            }
            if (hash(x, y, 99) % 5 == 0) {
                px.set(hash(x, y, 7) % 16, hash(x, y, 8) % 16, blend(base, accent, 0.28f))
            }
            when {
                plaza -> {   // command plaza: large-format stone + compass inlay
                    if (x % 8 == 0 || y % 8 == 0) {
                        val c = blend(base, 0xFF000000.toInt(), 0.3f)
                        if (x % 8 == 0) px.vline(0, 0, 16, c)
                        if (y % 8 == 0) px.hline(0, 0, 16, c)
                    }
                    // subtle radial accent toward atrium center
                    val cx = 30; val cy = 20
                    val d = kotlin.math.abs(x - cx) + kotlin.math.abs(y - cy)
                    if (d in 8..10 && (x + y) % 2 == 0)
                        px.set(7, 7, blend(base, accent, 0.3f))
                }
                else -> when (room?.id) {
                "exec" -> {   // executive: deep carpet + diamond inlay
                    if ((x + y) % 4 == 0) {
                        px.set(0, 0, blend(base, accent, 0.3f)); px.set(15, 0, blend(base, accent, 0.3f))
                        px.set(0, 15, blend(base, accent, 0.3f)); px.set(15, 15, blend(base, accent, 0.3f))
                    }
                    if (x % 8 == 4 && y % 8 == 4) px.set(7, 7, blend(base, accent, 0.35f))
                    if (x % 2 == 0 && y % 2 == 1) px.set(3, 5, blend(base, 0xFF000000.toInt(), 0.2f))
                }
                "dev", "eng", "server", "obs", "display" -> {   // tech zones: circuit traces + nodes
                    if (x % 8 == 0 && y % 4 == 2) px.hline(0, 2, 16, blend(base, accent, 0.22f))
                    if (y % 8 == 0 && x % 4 == 2) px.vline(2, 0, 16, blend(base, accent, 0.22f))
                    if (x % 8 == 0 && y % 8 == 0) px.rect(7, 7, 2, 2, blend(base, accent, 0.4f))
                }
                "meeting" -> {   // meeting room: carpet tile grid
                    val c = blend(base, 0xFF000000.toInt(), 0.22f)
                    px.vline(0, 0, 16, c); px.hline(0, 0, 16, c)
                    if (x % 8 == 2 && y % 8 == 6) px.set(2, 6, blend(base, accent, 0.25f))
                }
                "research", "lounge" -> {   // analysis/warm zones: dot grid + grain
                    if (x % 4 == 2 && y % 4 == 2) px.set(2, 2, blend(base, accent, 0.3f))
                    if (y % 8 == 3) px.set((x * 5 + y) % 16, 3, blend(base, 0xFF000000.toInt(), 0.25f))
                }
                "break" -> woodFloor(px, x, y, base, alt, accent, light = false)
                "garden" -> {   // garden court: lawn grass + blades + flowers
                    val blade = blend(base, 0xFF000000.toInt(), 0.3f)
                    val lite = blend(base, accent, 0.35f)
                    if (x % 4 == 1 && y % 4 == 2) px.set(3, 6, blade)
                    if (x % 4 == 3 && y % 4 == 0) px.set(11, 9, blade)
                    if (x % 8 == 5 && y % 8 == 3) px.set(7, 4, lite)
                    if (hash(x, y, 55) % 23 == 0)
                        px.set(hash(x, y, 56) % 16, hash(x, y, 57) % 16,
                            blend(base, 0xFFF472B6.toInt(), 0.5f))
                }
                else -> woodFloor(px, x, y, base, alt, accent, light = true)
                }
            }
            // ambient occlusion: wall directly north casts a soft shadow south
            if (OfficeMap.tileAt(x, y - 1) == OfficeMap.WALL) {
                for (r in 0 until 4) {
                    val a = 0.28f * (1f - r / 4f)
                    for (xx in 0 until 16) px.blendSet(xx, r, 0xFF000000.toInt(), a)
                }
            }
        }
    }

    /** Horizontal wood planks with staggered seams + grain streaks. */
    private fun woodFloor(px: Px, x: Int, y: Int, base: Int, alt: Int,
                          accent: Int, light: Boolean) {
        if (y % 8 == 7) px.hline(0, 7, 16, blend(base, 0xFF000000.toInt(), 0.4f))
        val seamX = (x * 7 + (y / 8) * 5) % 16
        if (seamX == 0) px.vline(0, 0, 8, blend(base, 0xFF000000.toInt(), 0.3f))
        if (y % 8 == 3) px.set((x * 3 + y) % 16, 3, blend(base, 0xFF000000.toInt(), 0.22f))
        if (y % 8 == 5) px.set((x * 5 + 2) % 16, 5, blend(base, alt, 0.4f))
        if (light && (x + y) % 9 == 0) px.set(8, 2, blend(base, accent, 0.18f))
    }

    // ---------- WALLS: neighbor-aware edge/corner/window tiles ----------

    /**
     * Wall tile variant from open neighbors (floor/door on each side).
     *  - floor SOUTH of wall  → front face (dark base + top cap + baseboard)
     *  - floor NORTH only     → top surface (lighter, thin south edge)
     *  - floor EAST+SOUTH etc → corner caps wrapping the exposed corner
     *  - occasional window on south-facing stretches
     */
    fun wallSprite(x: Int, y: Int): ImageBitmap {
        val n = OfficeMap.isOpenTile(x, y - 1)
        val s = OfficeMap.isOpenTile(x, y + 1)
        val e = OfficeMap.isOpenTile(x + 1, y)
        val w = OfficeMap.isOpenTile(x - 1, y)
        val outer = !n && !s && !e && !w
        return bmp("wall_${x}_$y", 16, 16) { px ->
            when {
                s -> {   // front face — the money shot for depth
                    px.rect(0, 0, 16, 16, WALL_FACE)
                    // top cap (wall top surface seen edge-on)
                    px.rect(0, 0, 16, 5, WALL_TOP)
                    px.hline(0, 0, 16, blend(WALL_TOP, 0xFFFFFFFF.toInt(), 0.22f))
                    px.hline(0, 1, 16, blend(WALL_TOP, WALL_FACE, 0.55f))
                    // face paneling + grime
                    px.vline(5, 5, 9, blend(WALL_FACE, WALL_DARK, 0.5f))
                    px.vline(10, 5, 9, blend(WALL_FACE, WALL_DARK, 0.5f))
                    px.hline(0, 9, 16, blend(WALL_FACE, WALL_DARK, 0.35f))
                    // baseboard
                    px.rect(0, 13, 16, 2, WALL_DARK)
                    px.hline(0, 13, 16, blend(WALL_DARK, WALL_FACE, 0.4f))
                    // corner caps where the wall turns toward open floor
                    if (e) { px.rect(13, 5, 3, 10, WALL_DARK); px.vline(15, 0, 15, WALL_DARK) }
                    if (w) { px.rect(0, 5, 3, 10, WALL_DARK); px.vline(0, 0, 15, WALL_DARK) }
                    // window on ~1/4 of south-facing stretches
                    if (hash(x, y, 7) % 4 == 0 && !e && !w) {
                        px.rect(2, 2, 12, 7, METAL_D)              // frame
                        for (yy in 3 until 8) for (xx in 3 until 13) {
                            val t = (yy - 3) / 5f
                            px.set(xx, yy, blend(0xFF0E1E33.toInt(), 0xFF3A6EA8.toInt(), t))
                        }
                        px.vline(8, 3, 5, METAL_D)                  // mullion
                        px.hline(3, 5, 10, 0x88FFFFFF.toInt())      // glass shine
                        px.set(5, 4, 0xAAFFFFFF.toInt())
                    }
                }
                n && !s -> {   // top surface — floor is north, we see the top
                    px.rect(0, 0, 16, 16, WALL_TOP)
                    px.hline(0, 0, 16, blend(WALL_TOP, 0xFFFFFFFF.toInt(), 0.18f))
                    px.hline(0, 15, 16, WALL_DARK)               // south lip shadow
                    px.vline(0, 0, 16, blend(WALL_TOP, WALL_DARK, 0.3f))
                    px.vline(15, 0, 16, blend(WALL_TOP, WALL_DARK, 0.3f))
                    // subtle top panel seams
                    px.vline(7, 2, 12, blend(WALL_TOP, WALL_DARK, 0.35f))
                    px.hline(0, 8, 16, blend(WALL_TOP, WALL_DARK, 0.3f))
                }
                else -> {      // wall core / outer edge — dark mass
                    px.rect(0, 0, 16, 16, if (outer) WALL_DARK else WALL_BASE)
                    px.hline(0, 0, 16, blend(if (outer) WALL_DARK else WALL_BASE,
                        WALL_TOP, 0.35f))
                    px.hline(0, 15, 16, blend(if (outer) WALL_DARK else WALL_BASE,
                        0xFF000000.toInt(), 0.45f))
                    if (!outer) {
                        px.vline(5, 1, 14, blend(WALL_BASE, WALL_DARK, 0.5f))
                        px.vline(10, 1, 14, blend(WALL_BASE, WALL_DARK, 0.5f))
                    }
                    // inner corner hint when two wall sides meet floor diagonally
                    if (e && s.not()) px.vline(15, 0, 16, WALL_DARK)
                    if (w && s.not()) px.vline(0, 0, 16, WALL_DARK)
                }
            }
        }
    }

    fun doorTile(x: Int, y: Int): ImageBitmap {
        // passage axis: open N/S → doorway in an E-W wall; open E/W → N-S wall
        val ns = OfficeMap.isOpenTile(x, y - 1) || OfficeMap.isOpenTile(x, y + 1)
        val room = OfficeMap.roomAt(x, y)
        val base = room?.floor ?: CORRIDOR
        return bmp("door_${x}_$y", 16, 16) { px ->
            px.rect(0, 0, 16, 16, base)
            if ((x + y) % 2 == 0) px.rect(0, 0, 16, 16, blend(base, 0xFF000000.toInt(), 0.2f))
            // threshold planks
            if (ns) {
                px.hline(0, 7, 16, blend(base, 0xFF000000.toInt(), 0.35f))
                px.hline(0, 8, 16, blend(base, 0xFF000000.toInt(), 0.35f))
                // door frame posts on E/W edges
                px.rect(0, 0, 2, 16, DOOR_C); px.rect(14, 0, 2, 16, DOOR_C)
                px.vline(1, 0, 16, blend(DOOR_C, 0xFFFFFFFF.toInt(), 0.2f))
                px.vline(14, 0, 16, blend(DOOR_C, 0xFFFFFFFF.toInt(), 0.2f))
                // half-open door slab hint on one side
                px.rect(3, 2, 3, 12, blend(DOOR_C, 0xFF000000.toInt(), 0.3f))
                px.hline(3, 7, 3, 0xFF22D3EE.toInt())
            } else {
                px.vline(7, 0, 16, blend(base, 0xFF000000.toInt(), 0.35f))
                px.vline(8, 0, 16, blend(base, 0xFF000000.toInt(), 0.35f))
                px.rect(0, 0, 16, 2, DOOR_C); px.rect(0, 14, 16, 2, DOOR_C)
                px.hline(0, 1, 16, blend(DOOR_C, 0xFFFFFFFF.toInt(), 0.2f))
                px.hline(0, 14, 16, blend(DOOR_C, 0xFFFFFFFF.toInt(), 0.2f))
                px.rect(2, 3, 12, 3, blend(DOOR_C, 0xFF000000.toInt(), 0.3f))
                px.vline(6, 3, 3, 0xFF22D3EE.toInt())
            }
            // center marker light
            px.set(7, 7, 0xFF22D3EE.toInt()); px.set(8, 8, 0xFF22D3EE.toInt())
        }
    }

    // ================= FURNITURE =================

    /** Extra headroom (px) above a furniture footprint so sprites can have
     *  real height — drawn at y - pad, sorted with characters by depth. */
    fun spritePad(f: OfficeMap.Furniture): Int {
        if (isFlatDecal(f.kind)) return 0
        return when (f.kind) {
        OfficeMap.FurnKind.TREE -> 22
        OfficeMap.FurnKind.SHELF, OfficeMap.FurnKind.BOARD,
        OfficeMap.FurnKind.WHITEBOARD, OfficeMap.FurnKind.LOCKER -> 8
        OfficeMap.FurnKind.DESK, OfficeMap.FurnKind.SERVER,
        OfficeMap.FurnKind.VENDING, OfficeMap.FurnKind.SCREEN,
        OfficeMap.FurnKind.HOLO, OfficeMap.FurnKind.FOUNTAIN,
        OfficeMap.FurnKind.PLANT, OfficeMap.FurnKind.SOFA -> 6
        else -> 4
        }
    }

    /** Floor-level decals baked into the base map (never occlude agents). */
    fun isFlatDecal(kind: OfficeMap.FurnKind) =
        kind == OfficeMap.FurnKind.RUG || kind == OfficeMap.FurnKind.NEON

    fun furnitureSprite(f: OfficeMap.Furniture): ImageBitmap {
        val pad = spritePad(f)
        val w = f.w * 16; val h = f.h * 16
        val inner = bmp("fi_${f.kind}_${f.w}_${f.h}_${f.variant}", w, h) { px ->
            when (f.kind) {
                OfficeMap.FurnKind.DESK -> drawDesk(px, w, h, f.variant)
                OfficeMap.FurnKind.CHAIR -> drawChair(px, w, h)
                OfficeMap.FurnKind.SOFA -> drawSofa(px, w, h, f.variant)
                OfficeMap.FurnKind.COFFEE -> drawCoffee(px, w, h)
                OfficeMap.FurnKind.PLANT -> drawPlant(px, w, h)
                OfficeMap.FurnKind.SHELF -> drawShelf(px, w, h)
                OfficeMap.FurnKind.BOARD -> drawBoard(px, w, h)
                OfficeMap.FurnKind.TABLE -> drawTable(px, w, h)
                OfficeMap.FurnKind.SCREEN -> drawScreen(px, w, h)
                OfficeMap.FurnKind.HOLO -> drawHolo(px, w, h)
                OfficeMap.FurnKind.SERVER -> drawServer(px, w, h)
                OfficeMap.FurnKind.NEON -> drawNeon(px, w, h, f.room)
                OfficeMap.FurnKind.RUG -> drawRug(px, w, h, f.room)
                OfficeMap.FurnKind.LOCKER -> drawLocker(px, w, h)
                OfficeMap.FurnKind.WHITEBOARD -> drawWhiteboard(px, w, h)
                OfficeMap.FurnKind.TREE -> drawTree(px, w, h)
                OfficeMap.FurnKind.FOUNTAIN -> drawFountain(px, w, h)
                OfficeMap.FurnKind.VENDING -> drawVending(px, w, h)
            }
        }
        if (pad == 0) return inner
        return bmp("fo_${f.kind}_${f.x}_${f.y}_${f.w}_${f.h}_${f.variant}_$pad", w, h + pad) { px ->
            // contact shadow first (alpha-blended over floor at draw time)
            contactShadow(px, 1, h + pad - 4, w - 2, 4)
            // blit inner content bottom-aligned
            val src = inner.asAndroidBitmap()
            val buf = IntArray(w * h)
            src.getPixels(buf, 0, w, 0, 0, w, h)
            for (yy in 0 until h) for (xx in 0 until w) {
                val c = buf[yy * w + xx]
                if (c ushr 24 != 0) px.set(xx, yy + pad, c)
            }
            drawOverhang(px, f, pad)
        }
    }

    /** Soft elliptical contact shadow at the sprite's bottom edge. */
    private fun contactShadow(px: Px, x: Int, y: Int, w: Int, h: Int) {
        for (yy in 0 until h) {
            val t = yy.toFloat() / h
            val inset = (t * 4).toInt()
            val a = (0x30 * (1f - t * 0.5f)).toInt()
            for (xx in x + inset until x + w - inset)
                px.set(xx, y + yy, (a shl 24) or 0x000000)
        }
    }

    /** Art that rises above the footprint (canopy, shelf tops, signage). */
    private fun drawOverhang(px: Px, f: OfficeMap.Furniture, pad: Int) {
        val w = f.w * 16; val h = f.h * 16
        when (f.kind) {
            OfficeMap.FurnKind.TREE -> {
                val cx = w / 2
                // canopy: 3 stacked blobs reaching into headroom
                blob(px, cx, pad + 2, 13, PLANT_G)
                blob(px, cx - 3, pad + 8, 10, LEAF_D)
                blob(px, cx + 4, pad + 9, 9, PLANT_G2)
                blob(px, cx, pad + 14, 8, LEAF_L)
                // trunk visible between canopy and footprint top
                px.rect(cx - 2, pad + 16, 4, h - 16 + 6, 0xFF4A3626.toInt())
            }
            OfficeMap.FurnKind.SHELF -> {
                // cabinet top + top-shelf books peeking over the rim
                px.rect(0, pad - 2, w, 3, METAL_D)
                px.hline(0, pad - 2, w, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.15f))
                var bx = 2
                while (bx < w - 4) {
                    val c = when ((bx * 7) % 4) {
                        0 -> 0xFF22D3EE.toInt(); 1 -> 0xFFA78BFA.toInt()
                        2 -> 0xFF34D399.toInt(); else -> 0xFFFB7185.toInt()
                    }
                    px.rect(bx, pad - 5, 3, 4, c)
                    bx += 4 + (bx % 3)
                }
            }
            OfficeMap.FurnKind.BOARD -> {
                // header light bar above the kiosk
                px.rect(1, pad - 3, w - 2, 3, 0xFF22D3EE.toInt())
                px.hline(1, pad - 3, w - 2, blend(0xFF22D3EE.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
            }
            OfficeMap.FurnKind.VENDING -> {
                // lit top sign
                px.rect(1, pad - 4, w - 2, 4, VEND_RED)
                px.hline(1, pad - 4, w - 2, blend(VEND_RED, 0xFFFFFFFF.toInt(), 0.35f))
                px.hline(3, pad - 2, w - 6, 0xFFFFE9A8.toInt())
            }
            OfficeMap.FurnKind.SCREEN -> {
                // antenna + status dot above the panel
                px.vline(w / 2, pad - 4, 4, METAL_D)
                px.set(w / 2, pad - 5, if (f.room == "exec") 0xFF34D399.toInt() else 0xFF22D3EE.toInt())
            }
            OfficeMap.FurnKind.FOUNTAIN -> {
                // water sparkle above rim
                px.set(w / 2 - 2, pad + 1, WATER_L); px.set(w / 2 + 3, pad, WATER_L)
                px.set(w / 2 + 1, pad + 3, WATER_L)
            }
            else -> {}
        }
    }

    private fun blob(px: Px, cx: Int, cy: Int, r: Int, c: Int) {
        for (y in -r..r) for (x in -r..r)
            if (x * x + y * y <= r * r) px.set(cx + x, cy + y, c)
    }

    // ---------- furniture painters (content area = footprint) ----------

    private fun drawDesk(px: Px, w: Int, h: Int, monitors: Int) {
        // drop shadow under desk front edge
        px.rect(0, h - 2, w, 2, 0x40000000)
        // desktop surface with wood grain
        px.rect(0, 3, w, 5, DESK_WOOD)
        px.hline(0, 3, w, blend(DESK_WOOD, 0xFFFFFFFF.toInt(), 0.18f))
        for (x in 3 until w step 7) px.vline(x, 4, 3, blend(DESK_WOOD, 0xFF000000.toInt(), 0.25f))
        // front panel + kick plate
        px.rect(0, 8, w, h - 8, DESK_EDGE)
        px.hline(0, 8, w, blend(DESK_EDGE, 0xFFFFFFFF.toInt(), 0.14f))
        px.rect(2, h - 2, w - 4, 1, METAL_D)
        // modesty panel seam
        px.vline(w / 2, 9, h - 10, blend(DESK_EDGE, 0xFF000000.toInt(), 0.4f))
        // monitors on stands along the back edge
        val mw = 9
        for (i in 0 until monitors.coerceIn(1, 3)) {
            val mx = 3 + i * (mw + 4)
            if (mx + mw > w - 2) break
            px.vline(mx + mw / 2, 0, 3, METAL_D)             // stand
            px.rect(mx - 1, 3, mw + 2, 6, METAL_D)           // bezel
            px.rect(mx, 4, mw, 4, SCREEN_BG)                 // screen
            px.hline(mx, 5, mw, 0xFF22D3EE.toInt())          // content lines
            px.hline(mx, 6, (mw - 3).coerceAtLeast(2), 0xFF34D399.toInt())
            px.set(mx + 2, 7, 0xFFA78BFA.toInt())
        }
        // keyboard + mouse + papers + mug clutter
        px.rect(w / 2 - 6, 8, 12, 2, METAL_D)
        px.hline(w / 2 - 5, 8, 10, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.2f))
        px.set(w - 5, 9, METAL); px.set(w - 4, 9, METAL)
        px.rect(2, 9, 4, 2, 0xFFE8ECF4.toInt())             // paper stack
        px.set(3, 10, 0xFF94A3B8.toInt())
        px.rect(w - 8, 9, 2, 2, 0xFFCBD5E1.toInt())         // mug
        px.set(w - 7, 8, 0xFF94A3B8.toInt())
    }

    private fun drawChair(px: Px, w: Int, h: Int) {
        // caster base
        px.set(3, h - 1, METAL_D); px.set(w - 4, h - 1, METAL_D)
        px.rect(4, h - 3, w - 8, 2, METAL_D)
        // seat cushion
        px.rect(3, h - 7, w - 6, 4, 0xFF2A3444.toInt())
        px.hline(3, h - 7, w - 6, blend(0xFF2A3444.toInt(), 0xFFFFFFFF.toInt(), 0.15f))
        // backrest with accent strip + headrest
        px.rect(4, 1, w - 8, h - 8, METAL_D)
        px.hline(4, 2, w - 8, 0xFF22D3EE.toInt())
        px.rect(5, 0, w - 10, 1, METAL)
        px.vline(4, 3, h - 10, blend(METAL_D, 0xFF000000.toInt(), 0.4f))
        px.vline(w - 5, 3, h - 10, blend(METAL_D, 0xFF000000.toInt(), 0.4f))
    }

    private fun drawSofa(px: Px, w: Int, h: Int, variant: Int) {
        px.rect(0, h - 2, w, 2, 0x40000000)
        // backrest
        px.rect(0, 0, w, 4, METAL_D)
        px.hline(0, 0, w, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.16f))
        // seat cushions with seam divisions
        px.rect(0, 4, w, h - 6, 0xFF333D52.toInt())
        for (x in 5 until w - 1 step 6) px.vline(x, 5, h - 8, 0xFF262F42.toInt())
        px.hline(0, h - 3, w, 0xFF262F42.toInt())
        // arms
        px.rect(0, 0, 2, h, METAL_D); px.rect(w - 2, 0, 2, h, METAL_D)
        px.vline(1, 0, h, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.14f))
        px.vline(w - 2, 0, h, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.14f))
        // throw pillows
        if (variant == 1) {
            px.rect(2, 4, 4, 4, 0xFF4A5B7D.toInt())
            px.rect(w - 6, 4, 4, 4, 0xFF4A5B7D.toInt())
        } else {
            px.rect(3, 5, 3, 3, 0xFF4A5B7D.toInt())
        }
        // feet
        px.set(1, h - 1, WALL_DARK); px.set(w - 2, h - 1, WALL_DARK)
    }

    private fun drawCoffee(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        px.rect(2, 3, w - 4, h - 5, 0xFF8A3B2E.toInt())     // body
        px.hline(2, 3, w - 4, blend(0xFF8A3B2E.toInt(), 0xFFFFFFFF.toInt(), 0.2f))
        px.rect(3, 4, w - 6, 3, SCREEN_BG)                  // display
        px.hline(4, 5, w - 10, 0xFF22D3EE.toInt())
        px.hline(4, 6, (w - 14).coerceAtLeast(2), 0xFF34D399.toInt())
        px.rect(4, h - 5, w - 8, 2, METAL_D)                // drip tray
        px.rect(w / 2 - 2, h - 8, 4, 3, 0xFFCBD5E1.toInt()) // cup
        px.set(w / 2 - 1, h - 9, 0xFF94A3B8.toInt())
        px.set(w / 2, h - 10, 0xFF94A3B8.toInt())
        px.set(w - 5, 1, 0xFFEF4444.toInt())                // power LED
    }

    private fun drawPlant(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x30000000)
        // terracotta pot
        px.rect(4, h - 8, w - 8, 6, TERRACOTTA)
        px.hline(4, h - 8, w - 8, blend(TERRACOTTA, 0xFFFFFFFF.toInt(), 0.2f))
        px.rect(3, h - 9, w - 6, 2, blend(TERRACOTTA, 0xFF000000.toInt(), 0.3f))
        // spiky multi-shade foliage
        val cx = w / 2
        blob(px, cx, h - 12, 5, PLANT_G)
        blob(px, cx - 2, h - 15, 4, PLANT_G2)
        blob(px, cx + 2, h - 14, 4, LEAF_D)
        px.set(cx, h - 17, LEAF_L); px.set(cx - 1, h - 16, LEAF_L)
        px.set(cx + 1, h - 18, LEAF_L)
    }

    private fun drawShelf(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        px.border(0, 0, w, h, METAL_D)
        px.rect(1, 1, w - 2, h - 2, 0xFF161E2C.toInt())
        for (sy in 4 until h - 1 step 5) {
            px.hline(1, sy, w - 2, METAL_D)
            var x = 2
            while (x < w - 3) {
                val c = when ((x * 7 + sy) % 4) {
                    0 -> 0xFF22D3EE.toInt(); 1 -> 0xFFA78BFA.toInt()
                    2 -> 0xFF34D399.toInt(); else -> 0xFFFB7185.toInt()
                }
                px.rect(x, sy - 3, 3, 3, c)
                px.set(x, sy - 3, blend(c, 0xFFFFFFFF.toInt(), 0.3f))
                x += 4 + (x % 3)
            }
        }
        // base cabinets
        px.rect(1, h - 4, w - 2, 3, METAL_D)
        px.hline(2, h - 3, w - 4, WALL_DARK)
    }

    private fun drawBoard(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        // kiosk body
        px.rect(1, 3, w - 2, h - 5, 0xFF0B1220.toInt())
        px.border(1, 3, w - 2, h - 5, METAL_D)
        px.rect(1, 3, w - 2, 3, 0xFF22D3EE.toInt())       // header
        px.hline(2, 4, w - 6, 0xFF7DEBFF.toInt())
        // fake task rows with status colors
        for (r in 0 until 4) {
            val ry = 8 + r * 3
            if (ry + 1 >= h - 3) break
            val mc = when (r) {
                0 -> 0xFF34D399.toInt(); 1 -> 0xFFFBBF24.toInt()
                2 -> 0xFF475569.toInt(); else -> 0xFFFB7185.toInt()
            }
            px.rect(3, ry, 3, 3, mc)
            px.hline(8, ry + 1, (w - 16) - r * 3, 0xFF475569.toInt())
        }
        // legs
        px.vline(1, h - 3, 3, METAL_D); px.vline(w - 2, h - 3, 3, METAL_D)
        px.rect(0, h - 1, 4, 1, METAL_D); px.rect(w - 4, h - 1, 4, 1, METAL_D)
    }

    private fun drawTable(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        // table top: wood + edge highlight + items
        px.rect(0, 0, w, h / 2 + 2, 0xFF6B4A2E.toInt())
        px.hline(0, 0, w, blend(0xFF6B4A2E.toInt(), 0xFFFFFFFF.toInt(), 0.22f))
        for (x in 4 until w - 2 step 9) px.vline(x, 1, h / 2, blend(0xFF6B4A2E.toInt(), 0xFF000000.toInt(), 0.3f))
        // clutter: laptop, papers, water bottle, snack bowl
        px.rect(w / 2 - 4, 1, 8, 5, METAL_D)
        px.rect(w / 2 - 3, 2, 6, 3, SCREEN_BG)
        px.hline(w / 2 - 3, 3, 6, 0xFF22D3EE.toInt())
        px.rect(2, 2, 5, 3, 0xFFE8ECF4.toInt())
        px.set(3, 3, 0xFF94A3B8.toInt())
        px.rect(w - 7, 3, 2, 4, WATER_L)
        px.rect(w - 9, 2, 3, 2, 0xFFFBBF24.toInt())
        // apron + legs
        px.rect(0, h / 2 + 2, w, h - h / 2 - 2, METAL_D)
        px.hline(0, h / 2 + 2, w, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.14f))
        for (x in listOf(2, w - 4)) for (y in listOf(h - 3, h - 1))
            px.rect(x, y, 2, 2, WALL_DARK)
    }

    private fun drawScreen(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        // stand
        px.rect(w / 2 - 1, h - 4, 2, 3, METAL_D)
        px.rect(w / 2 - 4, h - 2, 8, 2, METAL_D)
        // bezel + screen
        px.rect(0, 0, w, h - 3, METAL_D)
        px.rect(1, 1, w - 2, h - 5, SCREEN_BG)
        px.hline(2, 3, (w - 4).coerceAtLeast(2), 0xFF22D3EE.toInt())
        px.hline(2, 6, ((w - 8).coerceAtLeast(2)), 0xFF34D399.toInt())
        px.hline(2, h - 6, ((w - 10).coerceAtLeast(2)), 0xFFA78BFA.toInt())
        // scanline texture
        for (y in 2 until h - 4 step 3) px.hline(1, y, w - 2, 0x18000000)
    }

    private fun drawHolo(px: Px, w: Int, h: Int) {
        val cx = w / 2; val cy = h / 2
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - cx; val dy = (y - cy) * 2
            val d = dx * dx + dy * dy
            if (d in 60..140) px.set(x, y, 0x5522D3EE.toInt())
            if (d < 30) px.set(x, y, 0x3322D3EE.toInt())
        }
        px.rect(cx - 2, cy - 1, 5, 3, 0xAA22D3EE.toInt())
        px.set(cx - 6, cy - 4, 0x5522D3EE.toInt()); px.set(cx + 6, cy - 4, 0x5522D3EE.toInt())
    }

    private fun drawServer(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        px.rect(0, 0, w, h, METAL_D)
        px.border(0, 0, w, h, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.15f))
        for (r in 1 until h - 1 step 3) {
            px.hline(1, r, w - 2, WALL_DARK)
            for (i in 0 until w - 3) {
                val on = (r * 3 + i) % 4 != 0
                px.set(2 + i, r - 1, if (on) (if (i % 3 == 0) 0xFF34D399.toInt() else 0xFF22D3EE.toInt()) else WALL_DARK)
            }
        }
        // top vent + status strip
        px.hline(1, 1, w - 2, blend(METAL_D, 0xFF000000.toInt(), 0.5f))
        px.set(w - 3, 1, 0xFFEF4444.toInt())
    }

    private fun drawNeon(px: Px, w: Int, h: Int, room: String) {
        val accent = OfficeMap.room(room)?.accent ?: 0xFF22D3EE.toInt()
        px.hline(0, h / 2, w, accent)
        px.hline(0, h / 2 - 1, w, blend(accent, 0xFFFFFFFF.toInt(), 0.4f))
        px.hline(0, h / 2 + 1, w, blend(accent, 0xFF000000.toInt(), 0.4f))
    }

    private fun drawRug(px: Px, w: Int, h: Int, room: String) {
        val accent = OfficeMap.room(room)?.accent ?: 0xFF22D3EE.toInt()
        px.rect(0, 0, w, h, blend(0xFF0B101D.toInt(), accent, 0.14f))
        px.border(0, 0, w, h, blend(accent, 0xFF000000.toInt(), 0.3f))
        // inner border + diamond motif
        if (w > 8 && h > 8) {
            px.border(3, 2, w - 6, h - 4, blend(accent, 0xFF000000.toInt(), 0.4f))
            val cx = w / 2; val cy = h / 2
            px.set(cx, cy, blend(accent, 0xFFFFFFFF.toInt(), 0.35f))
            px.set(cx - 3, cy, blend(accent, 0xFF000000.toInt(), 0.4f))
            px.set(cx + 3, cy, blend(accent, 0xFF000000.toInt(), 0.4f))
            px.set(cx, cy - 2, blend(accent, 0xFF000000.toInt(), 0.4f))
            px.set(cx, cy + 2, blend(accent, 0xFF000000.toInt(), 0.4f))
        } else {
            for (y in 2 until h - 1 step 4) for (x in 2 until w - 1 step 4)
                px.set(x, y, blend(accent, 0xFF000000.toInt(), 0.45f))
        }
    }

    private fun drawLocker(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        px.rect(0, 0, w, h, METAL_D)
        px.border(0, 0, w, h, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.15f))
        px.vline(w / 2, 1, h - 2, WALL_DARK)
        px.set(w / 2 - 2, 3, 0xFF22D3EE.toInt()); px.set(w / 2 + 1, 3, 0xFF22D3EE.toInt())
        for (y in 6 until h - 1 step 3) {
            px.hline(2, y, w - 4, WALL_DARK)
            for (x in 3 until w - 3 step 4) px.set(x, y - 1, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.2f))
        }
        // vents at bottom
        px.hline(2, h - 3, w - 4, WALL_DARK)
    }

    private fun drawWhiteboard(px: Px, w: Int, h: Int) {
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        // board surface
        px.rect(0, 2, w, h - 6, 0xFFE8ECF4.toInt())
        px.border(0, 2, w, h - 6, METAL_D)
        // marker scribbles
        px.hline(2, 4, w - 6, 0xFF94A3B8.toInt())
        px.hline(3, 7, (w - 10).coerceAtLeast(2), 0xFF3B82F6.toInt())
        px.hline(3, 10, (w - 14).coerceAtLeast(2), 0xFFEF4444.toInt())
        px.hline(2, h - 8, (w - 8).coerceAtLeast(2), 0xFF64748B.toInt())
        // tray with markers
        px.rect(1, h - 4, w - 2, 2, METAL_D)
        px.set(3, h - 4, 0xFFEF4444.toInt()); px.set(5, h - 4, 0xFF3B82F6.toInt())
        // legs
        px.vline(2, h - 4, 4, METAL_D); px.vline(w - 3, h - 4, 4, METAL_D)
    }

    // ---------- new landmark furniture ----------

    private fun drawTree(px: Px, w: Int, h: Int) {
        // trunk + root flare at footprint bottom
        val cx = w / 2
        px.rect(cx - 3, h - 10, 6, 10, 0xFF4A3626.toInt())
        px.hline(cx - 3, h - 10, 6, blend(0xFF4A3626.toInt(), 0xFFFFFFFF.toInt(), 0.15f))
        px.rect(cx - 5, h - 4, 10, 4, 0xFF3A2A1C.toInt())   // roots/soil mound
        // low canopy skirt inside footprint (full canopy lives in overhang)
        blob(px, cx, h - 12, 8, PLANT_G)
        blob(px, cx - 4, h - 10, 5, PLANT_G2)
        blob(px, cx + 4, h - 10, 5, LEAF_D)
        px.set(cx - 2, h - 14, LEAF_L); px.set(cx + 3, h - 13, LEAF_L)
    }

    private fun drawFountain(px: Px, w: Int, h: Int) {
        val cx = w / 2; val cy = h / 2
        px.rect(1, h - 2, w - 2, 2, 0x40000000)
        // stone rim
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - cx; val dy = (y - cy) * 1.4f
            val d = kotlin.math.sqrt((dx * dx + dy * dy).toFloat())
            if (d < w / 2f - 1) px.set(x, y, STONE_D)
            else if (d < w / 2f) px.set(x, y, STONE)
        }
        px.hline(2, 2, w - 4, blend(STONE, 0xFFFFFFFF.toInt(), 0.25f))
        // water basin
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val dx = x - cx; val dy = (y - cy) * 1.4f
            val d = kotlin.math.sqrt((dx * dx + dy * dy).toFloat())
            if (d < w / 2f - 3) px.set(x, y, WATER)
        }
        // center spire + falling drops
        px.rect(cx - 1, cy - 4, 3, 5, STONE)
        px.set(cx, cy - 5, WATER_L)
        px.set(cx - 3, cy - 2, WATER_L); px.set(cx + 3, cy - 1, WATER_L)
        px.set(cx - 2, cy + 1, WATER_L); px.set(cx + 2, cy + 2, WATER_L)
        // sparkle pixels
        px.set(cx - 5, cy - 3, WATER_L); px.set(cx + 5, cy - 4, WATER_L)
    }

    private fun drawVending(px: Px, w: Int, h: Int) {
        px.rect(0, 0, w, h, VEND_RED)
        px.border(0, 0, w, h, blend(VEND_RED, 0xFF000000.toInt(), 0.4f))
        px.hline(0, 0, w, blend(VEND_RED, 0xFFFFFFFF.toInt(), 0.25f))
        // glass front with lit rows of snacks
        px.rect(1, 2, w - 2, h - 6, VEND_GLASS)
        px.rect(2, 3, w - 4, 2, 0xFFFB923C.toInt())
        px.rect(2, 6, w - 4, 2, 0xFF34D399.toInt())
        px.rect(2, 9, w - 4, 2, 0xFFFB7185.toInt())
        if (h > 14) px.rect(2, 12, w - 4, 2, 0xFF60A5FA.toInt())
        // dispense slot + buttons
        px.rect(2, h - 4, w - 4, 2, METAL_D)
        px.set(w - 3, h - 5, 0xFF22D3EE.toInt())
        px.set(w - 3, h - 7, 0xFFEF4444.toInt())
    }

    // ================= AGENT SPRITES =================

    enum class Pose {
        STAND, IDLE_A, IDLE_B, BLINK, WALK_A, WALK_B, TYPE_A, TYPE_B,
        THINK, TALK, CELEBRATE, FAIL, SIT_A, SIT_B,
        SLEEP, GAME, READ, COFFEE, STRETCH, PHONE, MEET
    }

    const val AGENT_W = 16
    const val AGENT_H = 24

    /** Chibi humanoid sprite. dir: 0=front(S) 1=right(E) 2=back(N) 3=left(W).
     *  Left is the mirrored right profile — a real side view, not a flipped
     *  front sprite. [seed] jitters GENERIC agents so no two look identical. */
    fun agentSprite(arch: Archetype, pose: Pose, dir: Int = 0, seed: Long = 0): ImageBitmap {
        val d = dir.coerceIn(0, 3)
        val eff = if (d == 3) 1 else d          // draw right profile, mirror for left
        val mirror = d == 3
        return bmp("ag_${arch.name}_${seed}_${pose}_d${eff}${if (mirror) "m" else ""}",
            AGENT_W, AGENT_H) { px ->
            drawAgent(px, arch, pose, eff, seed)
            if (mirror) mirrorX(px)
        }
    }

    private fun mirrorX(px: Px) {
        for (y in 0 until px.h) for (x in 0 until px.w / 2) {
            val a = px.get(x, y); val b = px.get(px.w - 1 - x, y)
            px.set(x, y, b); px.set(px.w - 1 - x, y, a)
        }
    }

    /** 3.0 spec palettes: executive white/silver, navy+amber assistant,
     *  graphite+green analyst, graphite hoodie dev, black+violet engineer,
     *  black/silver+violet researcher. */
    private data class Pal(
        val suit: Int, val suitD: Int, val accent: Int, val visor: Int,
        val hair: Int, val skin: Int, val pants: Int, val shoe: Int,
        val trim: Int,
    )

    private fun pal(arch: Archetype, seed: Long = 0): Pal {
        val p = when (arch) {
            Archetype.GEMINI -> Pal(
                suit = 0xFFE9EEF6.toInt(), suitD = 0xFFB9C4D6.toInt(),
                accent = 0xFF22D3EE.toInt(), visor = 0xFF38BDF8.toInt(),
                hair = 0xFFC7D2E4.toInt(), skin = 0xFFD9E2EE.toInt(),
                pants = 0xFF8FA0BC.toInt(), shoe = 0xFF39424F.toInt(),
                trim = 0xFFDCE6F2.toInt())
            Archetype.OPENCODE -> Pal(
                suit = 0xFF23272E.toInt(), suitD = 0xFF161A21.toInt(),
                accent = 0xFF22D3EE.toInt(), visor = 0xFF22D3EE.toInt(),
                hair = 0xFF0E1219.toInt(), skin = 0xFF2A3345.toInt(),
                pants = 0xFF161D2A.toInt(), shoe = 0xFF0B0F18.toInt(),
                trim = 0xFF0A0E16.toInt())
            Archetype.DEVIN -> Pal(
                suit = 0xFF17131C.toInt(), suitD = 0xFF100C14.toInt(),
                accent = 0xFF8B5CF6.toInt(), visor = 0xFFA78BFA.toInt(),
                hair = 0xFF0D0A18.toInt(), skin = 0xFF33244A.toInt(),
                pants = 0xFF171022.toInt(), shoe = 0xFF0A0714.toInt(),
                trim = 0xFFF97316.toInt())
            Archetype.GROQ -> Pal(
                suit = 0xFF1C1F26.toInt(), suitD = 0xFF12151C.toInt(),
                accent = 0xFF8B5CF6.toInt(), visor = 0xFFC4B5FD.toInt(),
                hair = 0xFF9AA7BD.toInt(), skin = 0xFFE8EEF8.toInt(),
                pants = 0xFF2A2F3A.toInt(), shoe = 0xFF3A4356.toInt(),
                trim = 0xFFDDD6FE.toInt())
            Archetype.KILO -> Pal(
                suit = 0xFF2A2F38.toInt(), suitD = 0xFF1C2029.toInt(),
                accent = 0xFF34D399.toInt(), visor = 0xFF6EE7B7.toInt(),
                hair = 0xFF232830.toInt(), skin = 0xFF3E4756.toInt(),
                pants = 0xFF1E242E.toInt(), shoe = 0xFF12161E.toInt(),
                trim = 0xFF34D399.toInt())
            Archetype.HERMES -> Pal(
                suit = 0xFF1E2A44.toInt(), suitD = 0xFF141D33.toInt(),
                accent = 0xFFF59E0B.toInt(), visor = 0xFFFCD34D.toInt(),
                hair = 0xFF241A12.toInt(), skin = 0xFFD9C4A8.toInt(),
                pants = 0xFF16203A.toInt(), shoe = 0xFF0E1626.toInt(),
                trim = 0xFFFBBF24.toInt())
            Archetype.GENERIC -> Pal(
                suit = 0xFF2B3345.toInt(), suitD = 0xFF1E2635.toInt(),
                accent = 0xFF22D3EE.toInt(), visor = 0xFF67E8F9.toInt(),
                hair = 0xFF3A4356.toInt(), skin = 0xFF3B465E.toInt(),
                pants = 0xFF232B3C.toInt(), shoe = 0xFF141926.toInt(),
                trim = 0xFF1A2233.toInt())
        }
        // GENERIC agents get a per-id hue jitter on accent/visor so each
        // team member looks distinct even without a dedicated archetype
        if (arch == Archetype.GENERIC && seed != 0L) {
            val hue = ((seed * 37) % 360).toInt()
            val jAccent = hsv(hue.toFloat(), 0.75f, 0.95f)
            val jVisor = hsv(hue.toFloat(), 0.65f, 1.0f)
            val jSuit = hsv(((hue + 200) % 360).toFloat(), 0.25f, 0.32f)
            return p.copy(accent = jAccent, visor = jVisor,
                suit = jSuit, suitD = shade(jSuit, 0.8f),
                trim = shade(jAccent, 0.7f))
        }
        return p
    }

    private fun hsv(h: Float, s: Float, v: Float): Int {
        val c = v * s; val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
        val m = v - c
        val (r, g, b) = when (h.toInt() / 60 % 6) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return 0xFF000000.toInt() or
            (((r + m) * 255).toInt() shl 16) or (((g + m) * 255).toInt() shl 8) or
            ((b + m) * 255).toInt()
    }

    private fun shade(color: Int, f: Float): Int {
        fun ch(sh: Int) = (((color shr sh) and 0xFF) * f).toInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /**
     * 16x24 chibi humanoid.
     * Layout: head x3-12 y0-8 · torso x4-11 y9-16 · arms x2-3/x12-13 ·
     * legs y17-22 · shoes y22-23.
     * dir: 0 front, 1 right profile, 2 back (hair covers face).
     */
    private fun drawAgent(px: Px, arch: Archetype, pose: Pose, dir: Int, seed: Long = 0) {
        val p = pal(arch, seed)
        var headDy = 0
        var bob = 0
        var legL = 0; var legR = 0
        var armL = ArmMode.DOWN; var armR = ArmMode.DOWN
        var crouch = false
        var eyesClosed = false
        when (pose) {
            Pose.IDLE_B -> { headDy = -1; bob = -1 }
            Pose.WALK_A -> { legL = -1; legR = 1; armL = ArmMode.FWD; armR = ArmMode.DOWN }
            Pose.WALK_B -> { legL = 1; legR = -1; armL = ArmMode.DOWN; armR = ArmMode.FWD; bob = -1 }
            Pose.TYPE_A -> { crouch = true; armL = ArmMode.FWD; armR = ArmMode.FWD }
            Pose.TYPE_B -> { crouch = true; armL = ArmMode.FWD2; armR = ArmMode.FWD2; headDy = 1 }
            Pose.THINK -> { crouch = true; armR = ArmMode.CHIN; headDy = -1 }
            Pose.TALK -> { armR = ArmMode.UP }
            Pose.CELEBRATE -> { armL = ArmMode.UP; armR = ArmMode.UP; headDy = -1 }
            Pose.FAIL -> { headDy = 2; armL = ArmMode.SLUMP; armR = ArmMode.SLUMP }
            Pose.SIT_A, Pose.SIT_B -> { crouch = true; armL = ArmMode.FWD; armR = ArmMode.FWD }
            Pose.SLEEP -> { crouch = true; headDy = 2; eyesClosed = true
                armL = ArmMode.SLUMP; armR = ArmMode.SLUMP }
            Pose.GAME -> { crouch = true; armL = ArmMode.FWD; armR = ArmMode.FWD }
            Pose.READ -> { armL = ArmMode.FWD; armR = ArmMode.FWD2 }
            Pose.COFFEE -> { armR = ArmMode.CHIN }
            Pose.STRETCH -> { armL = ArmMode.UP; armR = ArmMode.UP; headDy = -1 }
            Pose.PHONE -> { armR = ArmMode.UP }
            Pose.MEET -> { crouch = true; armR = ArmMode.UP; headDy = -1 }
            Pose.STAND, Pose.IDLE_A, Pose.BLINK -> { eyesClosed = pose == Pose.BLINK }
        }
        val hy = headDy + bob
        val ty = 9 + bob

        // ---- legs (behind torso) ----
        if (crouch) {
            px.rect(4, 17, 8, 2, p.pants)                    // thighs
            px.rect(4, 19, 3, 3, p.pants); px.rect(9, 19, 3, 3, p.pants)
            px.hline(4, 22, 3, p.shoe); px.hline(9, 22, 3, p.shoe)
        } else {
            val ly = 17 + bob
            px.rect(4 + legL, ly, 3, 5, p.pants)
            px.rect(9 + legR, ly, 3, 5, p.pants)
            px.hline(4 + legL, ly + 5, 3, p.shoe)
            px.hline(9 + legR, ly + 5, 3, p.shoe)
            // shoe highlight
            px.set(4 + legL, ly + 5, blend(p.shoe, 0xFFFFFFFF.toInt(), 0.2f))
            px.set(9 + legR, ly + 5, blend(p.shoe, 0xFFFFFFFF.toInt(), 0.2f))
        }

        // ---- torso ----
        px.rect(4, ty, 8, 8, p.suit)
        px.hline(4, ty, 8, p.suitD)                          // collar shadow
        px.hline(5, ty + 3, 6, p.accent)                     // chest light
        px.set(7, ty + 4, p.accent)
        px.hline(4, ty + 6, 8, p.pants)                      // belt line
        // jacket zipper / seam
        px.vline(7, ty + 1, 5, blend(p.suit, p.suitD, 0.6f))

        // ---- arms ----
        drawArm(px, p, 2, 10 + bob, armL, dir)
        drawArm(px, p, 12, 10 + bob, armR, dir)

        // ---- head per direction ----
        when (dir) {
            0 -> drawHeadFront(px, arch, p, hy, eyesClosed)
            2 -> drawHeadBack(px, arch, p, hy)
            else -> drawHeadSide(px, arch, p, hy, eyesClosed, dir == 1)
        }

        // ---- archetype gear (direction-aware) ----
        drawGear(px, arch, p, hy, ty, dir)

        // ---- activity props (hidden from behind) ----
        if (dir != 2) when (pose) {
            Pose.READ -> {
                px.rect(6, ty + 3, 4, 2, 0xFFE8ECF4.toInt())
                px.hline(6, ty + 4, 4, 0xFF94A3B8.toInt())
            }
            Pose.COFFEE -> {
                px.rect(11, 13 + bob, 2, 2, 0xFFCBD5E1.toInt())
                px.set(12, 12 + bob, 0xFFCBD5E1.toInt())
            }
            Pose.PHONE -> {
                px.rect(12, 8 + bob, 2, 3, 0xFF0B101D.toInt())
                px.set(13, 9 + bob, 0xFF22D3EE.toInt())
            }
            else -> {}
        }
    }

    // ---------- head variants ----------

    /** Front: hair cap + face with visor band + eyes. */
    private fun drawHeadFront(px: Px, arch: Archetype, p: Pal, hy: Int, eyesClosed: Boolean) {
        // hair: cap + side locks (shape varies per archetype)
        px.rect(3, hy, 10, 3, p.hair)
        when (arch) {
            Archetype.GROQ -> { px.rect(3, hy + 3, 1, 3, p.hair); px.rect(12, hy + 3, 1, 2, p.hair) }
            Archetype.OPENCODE -> { px.rect(3, hy + 3, 1, 2, p.hair); px.rect(12, hy + 3, 1, 2, p.hair) }
            Archetype.HERMES -> { px.rect(3, hy + 2, 1, 4, p.hair) }   // side sweep
            else -> { px.rect(3, hy + 3, 1, 2, p.hair); px.rect(12, hy + 3, 1, 2, p.hair) }
        }
        // face
        px.rect(4, hy + 3, 8, 5, p.skin)
        px.hline(4, hy + 3, 8, blend(p.skin, p.hair, 0.3f))      // hairline
        // visor band across the eyes
        px.rect(4, hy + 4, 8, 2, p.visor)
        if (eyesClosed) {
            px.hline(5, hy + 5, 6, 0xFF0B101D.toInt())
        } else {
            px.set(5, hy + 5, 0xFFFFFFFF.toInt())
            px.set(10, hy + 5, 0xFFFFFFFF.toInt())
            px.set(6, hy + 5, blend(p.visor, 0xFF000000.toInt(), 0.5f))
            px.set(9, hy + 5, blend(p.visor, 0xFF000000.toInt(), 0.5f))
        }
        // mouth + jaw
        px.set(7, hy + 7, blend(p.skin, 0xFF000000.toInt(), 0.45f))
        px.set(8, hy + 7, blend(p.skin, 0xFF000000.toInt(), 0.45f))
        px.rect(4, hy + 8, 8, 1, p.hair)                        // jaw shadow
        px.rect(7, hy + 9, 2, 1, p.skin)                        // neck
    }

    /** Back: hair covers the whole head, no face; archetype pack details. */
    private fun drawHeadBack(px: Px, arch: Archetype, p: Pal, hy: Int) {
        px.rect(3, hy, 10, 8, p.hair)
        px.hline(3, hy, 10, blend(p.hair, 0xFFFFFFFF.toInt(), 0.12f))
        px.hline(4, hy + 3, 8, blend(p.hair, 0xFF000000.toInt(), 0.3f))  // hair part
        when (arch) {
            Archetype.OPENCODE -> { px.rect(10, hy + 2, 2, 4, p.trim) }   // hoodie hood
            Archetype.DEVIN -> { px.rect(4, hy + 1, 8, 2, p.trim) }      // collar mantle
            Archetype.GEMINI -> { px.rect(6, hy, 4, 1, p.trim) }         // crest back
            else -> {}
        }
        px.rect(7, hy + 9, 2, 1, p.skin)                        // neck
    }

    /** Side profile: hair mass on the back side, face on the front side.
     *  [right] = facing east (+x); mirrored copy serves west. */
    private fun drawHeadSide(px: Px, arch: Archetype, p: Pal, hy: Int,
                             eyesClosed: Boolean, right: Boolean) {
        // facing right: face pixels on the right half, hair on the left
        val fx = if (right) 8 else 3          // face block x
        val hx = if (right) 3 else 8          // hair mass x
        px.rect(hx, hy, 5, 8, p.hair)                     // back-of-head mass
        px.rect(fx, hy + 1, 5, 4, p.skin)                 // face profile
        px.rect(fx, hy, 5, 2, p.hair)                     // top hair forward
        px.hline(fx, hy + 1, 5, blend(p.skin, p.hair, 0.3f))
        // eye + nose + mouth on the facing edge
        val ex = if (right) fx + 3 else fx + 1
        px.set(ex, hy + 3, if (eyesClosed) 0xFF0B101D.toInt() else 0xFF111111.toInt())
        px.set(if (right) fx + 4 else fx, hy + 4, blend(p.skin, 0xFF000000.toInt(), 0.3f)) // nose
        px.set(if (right) fx + 3 else fx + 1, hy + 5, blend(p.skin, 0xFF000000.toInt(), 0.4f))
        // visor stripe along the face side
        px.hline(fx, hy + 2, 5, blend(p.visor, p.hair, 0.55f))
        px.rect(7, hy + 9, 2, 1, p.skin)                  // neck
        // archetype side gear
        when (arch) {
            Archetype.OPENCODE -> { px.rect(hx - 1, hy + 1, 1, 3, p.accent); px.set(fx + 4, hy + 1, p.accent) }
            Archetype.DEVIN -> px.set(ex, hy + 1, p.accent)
            Archetype.GEMINI -> px.set(fx + 2, hy, p.trim)
            else -> {}
        }
    }

    /** Direction-aware costume details on head/torso. */
    private fun drawGear(px: Px, arch: Archetype, p: Pal, hy: Int, ty: Int, dir: Int) {
        when (arch) {
            Archetype.GEMINI -> {
                if (dir == 0) {
                    px.set(7, hy, p.accent); px.set(8, hy, p.accent)  // crest nub
                    px.hline(3, hy + 1, 10, p.trim)                   // silver headband
                    px.hline(5, ty + 1, 6, p.trim)                    // tie
                    px.set(7, ty + 2, p.accent)
                } else {
                    px.hline(3, hy + 1, 10, p.trim)
                    if (dir == 2) px.hline(5, ty + 1, 6, p.trim)      // cape collar
                }
            }
            Archetype.OPENCODE -> {
                px.hline(3, hy, 10, p.accent)                         // headphone band
                px.vline(2, hy + 1, 4, p.accent); px.vline(13, hy + 1, 4, p.accent)
                if (dir == 0) {
                    px.hline(4, ty + 4, 8, p.trim)                    // hoodie pocket
                    px.set(6, ty + 4, p.accent); px.set(9, ty + 4, p.accent)
                }
            }
            Archetype.DEVIN -> {
                if (dir == 0) {
                    px.hline(3, hy + 2, 10, p.accent)                 // goggles strap
                    px.set(3, hy + 4, p.accent); px.set(12, hy + 4, p.accent)
                    px.set(5, ty + 1, p.accent); px.set(10, ty + 2, p.accent)
                    px.set(6, ty + 3, p.accent); px.set(9, ty + 4, p.accent)
                    px.hline(4, ty + 6, 8, p.trim)                    // tool belt
                    px.set(5, ty + 6, p.accent); px.set(10, ty + 6, p.accent)
                } else {
                    px.set(5, ty + 1, p.accent); px.set(10, ty + 2, p.accent)
                    px.set(6, ty + 3, p.accent); px.set(9, ty + 4, p.accent)
                    if (dir == 2) px.hline(4, ty + 6, 8, p.trim)
                }
            }
            Archetype.GROQ -> {
                px.set(3, hy, p.hair); px.set(12, hy, p.hair)        // swept hair
                if (dir == 0) px.hline(4, hy + 8, 8, p.trim)         // jaw trim
                px.set(7, ty, p.accent); px.set(8, ty, p.accent)     // collar gem
            }
            Archetype.KILO -> {
                px.hline(3, hy, 10, p.accent)                         // antenna band
                px.set(7, hy - 1, p.accent); px.set(8, hy - 1, p.accent) // dish nub
                px.set(5, ty + 1, p.accent); px.set(10, ty + 2, p.accent)
                px.set(6, ty + 3, p.accent); px.set(9, ty + 4, p.accent)
                if (dir == 0) {
                    px.hline(4, ty + 6, 8, p.trim)                    // utility belt
                    px.set(7, ty + 6, p.accent)
                }
            }
            Archetype.HERMES -> {
                px.hline(3, hy + 2, 10, p.accent)                     // scarf wrap
                px.set(3, hy + 4, p.accent); px.set(12, hy + 4, p.accent)
                if (dir == 0) {
                    px.hline(5, ty + 1, 6, p.accent)                  // satchel strap
                    px.rect(10, ty + 3, 2, 3, p.trim)                 // satchel
                    px.set(6, ty + 4, p.accent)
                }
            }
            Archetype.GENERIC -> {
                px.hline(4, hy + 1, 8, p.trim)
            }
        }
    }

    private enum class ArmMode { DOWN, FWD, FWD2, UP, CHIN, SLUMP }

    private fun drawArm(px: Px, p: Pal, x: Int, y: Int, mode: ArmMode, dir: Int) {
        // back view: arms mostly hidden behind torso — draw slimmer hints
        if (dir == 2) {
            when (mode) {
                ArmMode.UP -> { px.rect(x - 1, y - 3, 2, 5, p.suitD); px.set(x - 1, y - 4, p.skin) }
                ArmMode.SLUMP -> { px.rect(x, y + 4, 2, 4, p.suitD) }
                else -> { px.rect(x, y + 1, 2, 4, p.suitD) }
            }
            return
        }
        when (mode) {
            ArmMode.DOWN -> { px.rect(x, y, 2, 5, p.suitD); px.set(x, y + 5, p.skin) }
            ArmMode.FWD -> { px.rect(x, y + 2, 3, 2, p.suitD); px.set(x + (if (x < 8) 3 else -1), y + 3, p.skin) }
            ArmMode.FWD2 -> { px.rect(x, y + 3, 3, 2, p.suitD); px.set(x + (if (x < 8) 3 else -1), y + 4, p.skin) }
            ArmMode.UP -> { px.rect(x - 1, y - 3, 2, 5, p.suitD); px.set(x - 1, y - 4, p.skin) }
            ArmMode.CHIN -> { px.rect(x, y + 1, 2, 3, p.suitD); px.set(x + (if (x < 8) 1 else -1), y, p.skin) }
            ArmMode.SLUMP -> { px.rect(x, y + 4, 2, 4, p.suitD) }
        }
    }

    // ================= STATIC MAP RENDER =================

    /** Base layer: void + floor/wall/door tiles + flat floor decals
     *  (rugs, neon strips). Furniture and characters draw on top per-frame
     *  with real y-sorting. */
    fun renderMap(): ImageBitmap {
        val w = OfficeMap.W * OfficeMap.TILE
        val h = OfficeMap.H * OfficeMap.TILE
        return bmp("map_v3_base", w, h) { px ->
            px.rect(0, 0, w, h, VOID)
            for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
                val t = OfficeMap.tile[OfficeMap.idx(x, y)]
                val room = OfficeMap.roomAt(x, y)
                val img = when (t) {
                    OfficeMap.FLOOR -> floorTile(room, x, y)
                    OfficeMap.WALL -> wallSprite(x, y)
                    OfficeMap.DOOR -> doorTile(x, y)
                    else -> null
                }
                if (img != null) blit(px, img, x * 16, y * 16)
            }
            // flat decals (rugs, neon) belong to the floor layer
            OfficeMap.furniture.filter { isFlatDecal(it.kind) }
                .sortedWith(compareBy({ it.y }, { it.x })).forEach { f ->
                    val img = furnitureSprite(f)
                    blit(px, img, f.x * 16, f.y * 16 - spritePad(f))
                }
        }
    }

    /** Full static render incl. furniture — used for the mini-map. */
    fun renderMapFull(): ImageBitmap {
        val w = OfficeMap.W * OfficeMap.TILE
        val h = OfficeMap.H * OfficeMap.TILE
        return bmp("map_v3_full", w, h) { px ->
            px.rect(0, 0, w, h, VOID)
            for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
                val t = OfficeMap.tile[OfficeMap.idx(x, y)]
                val room = OfficeMap.roomAt(x, y)
                val img = when (t) {
                    OfficeMap.FLOOR -> floorTile(room, x, y)
                    OfficeMap.WALL -> wallSprite(x, y)
                    OfficeMap.DOOR -> doorTile(x, y)
                    else -> null
                }
                if (img != null) blit(px, img, x * 16, y * 16)
            }
            OfficeMap.furniture.sortedWith(compareBy({ it.y }, { it.x })).forEach { f ->
                val pad = spritePad(f)
                val img = furnitureSprite(f)
                blit(px, img, f.x * 16, f.y * 16 - pad, img.height)
            }
        }
    }

    // ================= ISOMETRIC MAP RENDER =================
    // 2:1 diamond projection. All coords passed to isoX/isoY are tile-space
    // "center" coords (tile index + 0.5, or actor float pos).

    const val ISO_OX = 360f
    const val ISO_OY = 20f
    const val ISO_W = 880
    const val ISO_H = 464
    const val ITW = 8          // half diamond width (px)
    const val ITH = 4          // half diamond height (px)
    const val IWH = 12         // wall prism height (px)

    fun isoX(tx: Float, ty: Float) = ISO_OX + (tx - ty) * ITW
    fun isoY(tx: Float, ty: Float) = ISO_OY + (tx + ty) * ITH

    private val ISO_VOID = 0xFF0B0A08.toInt()
    private val ISO_WALL_TOP = 0xFFB99B77.toInt()
    private val ISO_WALL_L = 0xFF7A6142.toInt()
    private val ISO_WALL_R = 0xFF96744F.toInt()
    private val ISO_DOOR = 0xFF4A3826.toInt()

    /** Whole HQ pre-rendered as an isometric diorama: floor diamonds,
     *  extruded wall prisms, rugs/neon as tinted diamonds. Furniture and
     *  agents are drawn per-frame as billboards (y-sorted by depth). */
    fun renderMapIso(): ImageBitmap = bmp("map_iso_v1", ISO_W, ISO_H) { px ->
        px.rect(0, 0, ISO_W, ISO_H, ISO_VOID)
        data class T(val x: Int, val y: Int, val t: Int)
        val tiles = ArrayList<T>(OfficeMap.W * OfficeMap.H / 2)
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
            val t = OfficeMap.tile[OfficeMap.idx(x, y)]
            if (t != OfficeMap.VOID) tiles += T(x, y, t)
        }
        tiles.sortBy { (it.x + it.y) * 128 + it.x }
        // lawn fringe: void tiles touching the campus become grass
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
            if (OfficeMap.tile[OfficeMap.idx(x, y)] != OfficeMap.VOID) continue
            var near = false
            // 4-dir neighbor check
            for ((nx, ny) in listOf(x + 1 to y, x - 1 to y, x to y + 1, x to y - 1)) {
                if (OfficeMap.inBounds(nx, ny) &&
                    OfficeMap.tile[OfficeMap.idx(nx, ny)] != OfficeMap.VOID) { near = true; break }
            }
            if (!near) continue
            val cx = isoX(x + 0.5f, y + 0.5f); val cy = isoY(x + 0.5f, y + 0.5f)
            val g1 = 0xFF33511E.toInt(); val g2 = 0xFF2A4419.toInt()
            fillPoly(px, listOf(
                cx to (cy - ITH), (cx + ITW) to cy,
                cx to (cy + ITH), (cx - ITW) to cy),
                if ((x + y) % 2 == 0) g1 else g2)
        }
        for (tl in tiles) drawIsoTile(px, tl.x, tl.y, tl.t)
        // rugs + neon strips become tinted floor diamonds
        for (f in OfficeMap.furniture) {
            if (f.kind != OfficeMap.FurnKind.RUG &&
                f.kind != OfficeMap.FurnKind.NEON) continue
            val room = OfficeMap.room(f.room)
            val col = when (f.kind) {
                OfficeMap.FurnKind.NEON -> (room?.accent ?: 0xFF7DD3FC.toInt())
                else -> blend(room?.accent ?: 0xFF888888.toInt(),
                    room?.floor ?: 0xFF333333.toInt(), 0.55f)
            }
            for (yy in f.y until f.y + f.h) for (xx in f.x until f.x + f.w) {
                if (OfficeMap.tileAt(xx, yy) != OfficeMap.FLOOR &&
                    OfficeMap.tileAt(xx, yy) != OfficeMap.DOOR) continue
                val cx = isoX(xx + 0.5f, yy + 0.5f); val cy = isoY(xx + 0.5f, yy + 0.5f)
                fillPoly(px, listOf(
                    cx to (cy - ITH + 1f), (cx + ITW - 1f) to cy,
                    cx to (cy + ITH - 1f), (cx - ITW + 1f) to cy), col)
            }
        }
    }

    private fun drawIsoTile(px: Px, x: Int, y: Int, t: Int) {
        val room = OfficeMap.roomAt(x, y)
        val cx = isoX(x + 0.5f, y + 0.5f); val cy = isoY(x + 0.5f, y + 0.5f)
        val base = room?.floor ?: CORRIDOR
        val alt = room?.floorAlt ?: CORRIDOR_ALT
        val col = if ((x + y) % 2 == 0) base else alt
        // floor diamond
        fillPoly(px, listOf(
            cx to (cy - ITH), (cx + ITW) to cy,
            cx to (cy + ITH), (cx - ITW) to cy), col)
        // subtle inner facet for texture
        fillPoly(px, listOf(
            cx to (cy - ITH + 2f), (cx + ITW - 2f) to cy,
            cx to (cy + ITH - 2f), (cx - ITW + 2f) to cy),
            blend(col, 0xFFFFFFFF.toInt(), 0.05f))
        when (t) {
            OfficeMap.DOOR -> {
                fillPoly(px, listOf(
                    cx to (cy - ITH + 1f), (cx + ITW - 3f) to cy,
                    cx to (cy + ITH - 1f), (cx - ITW + 3f) to cy), ISO_DOOR)
            }
            OfficeMap.WALL -> {
                // exterior walls get full prisms; interior partitions stay
                // low curbs so rooms don't turn into a forest of brown blocks
                var exterior = false
                for ((nx, ny) in listOf(x + 1 to y, x - 1 to y, x to y + 1, x to y - 1)) {
                    if (!OfficeMap.inBounds(nx, ny) ||
                        OfficeMap.tile[OfficeMap.idx(nx, ny)] == OfficeMap.VOID) {
                        exterior = true; break
                    }
                }
                val h = if (exterior) IWH else 4
                val top = cy - h
                // right face (SE)
                fillPoly(px, listOf(
                    cx to (top + ITH), (cx + ITW) to top,
                    (cx + ITW) to cy, cx to (cy + ITH)), ISO_WALL_R)
                // left face (SW)
                fillPoly(px, listOf(
                    (cx - ITW) to top, cx to (top + ITH),
                    cx to (cy + ITH), (cx - ITW) to cy), ISO_WALL_L)
                // top face
                fillPoly(px, listOf(
                    cx to (top - ITH), (cx + ITW) to top,
                    cx to (top + ITH), (cx - ITW) to top), ISO_WALL_TOP)
                // top edge highlight
                fillPoly(px, listOf(
                    cx to (top - ITH + 1f), (cx + ITW - 1f) to (top + 1f),
                    cx to (top + ITH - 1f), (cx - ITW + 1f) to (top + 1f)),
                    blend(ISO_WALL_TOP, 0xFFFFFFFF.toInt(), 0.18f))
            }
        }
    }

    /** Scanline polygon fill (convex quads/diamonds). */
    private fun fillPoly(px: Px, pts: List<Pair<Float, Float>>, c: Int) {
        if (pts.size < 3) return
        val y0 = pts.minOf { it.second }.toInt().coerceAtLeast(0)
        val y1 = pts.maxOf { it.second }.toInt().coerceAtMost(px.h - 1)
        for (yy in y0..y1) {
            val yc = yy + 0.5f
            val xs = ArrayList<Float>(6)
            for (i in pts.indices) {
                val (ax, ay) = pts[i]; val (bx, by) = pts[(i + 1) % pts.size]
                if ((ay <= yc && by > yc) || (by <= yc && ay > yc))
                    xs += ax + (yc - ay) * (bx - ax) / (by - ay)
            }
            xs.sort()
            var k = 0
            while (k + 1 < xs.size) {
                val xa = xs[k].toInt().coerceIn(0, px.w)
                val xb = xs[k + 1].toInt().coerceIn(0, px.w)
                for (xx in xa until xb) px.set(xx, yy, c)
                k += 2
            }
        }
    }

    private fun blit(dst: Px, src: ImageBitmap, dx: Int, dy: Int,
                     srcH: Int = src.height) {
        val bmp = bitmapOf(src) ?: return
        val w = minOf(src.width, dst.w - dx)
        val h = minOf(srcH, dst.h - dy)
        if (w <= 0 || h <= 0 || dx < 0 || dy < 0) return
        val buf = IntArray(w * h)
        bmp.getPixels(buf, 0, w, 0, 0, w, h)
        for (yy in 0 until h) for (xx in 0 until w) {
            val c = buf[yy * w + xx]
            if (c ushr 24 != 0) dst.set(dx + xx, dy + yy, c)
        }
    }

    private val bmpCache = HashMap<ImageBitmap, Bitmap>()
    private fun bitmapOf(img: ImageBitmap): Bitmap? {
        bmpCache[img]?.let { return it }
        return try {
            val b = img.asAndroidBitmap()
            bmpCache[img] = b; b
        } catch (_: Exception) { null }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val ca = (a shr shift) and 0xFF; val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * t).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
