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
    fun rect(x: Int, y: Int, w: Int, h: Int, c: Int) {
        for (yy in y until y + h) for (xx in x until x + w) set(xx, yy, c)
    }
    fun hline(x: Int, y: Int, w: Int, c: Int) = rect(x, y, w, 1, c)
    fun vline(x: Int, y: Int, h: Int, c: Int) = rect(x, y, 1, h, c)
    fun border(x: Int, y: Int, w: Int, h: Int, c: Int) {
        hline(x, y, w, c); hline(x, y + h - 1, w, c)
        vline(x, y, h, c); vline(x + w - 1, y, h, c)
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
    private const val WALL_BASE = 0xFF141B2B.toInt()
    private const val WALL_TOP = 0xFF26344E.toInt()
    private const val WALL_DARK = 0xFF0B101D.toInt()
    private const val CORRIDOR = 0xFF0C1322.toInt()
    private const val CORRIDOR_ALT = 0xFF101A2E.toInt()
    private const val PLAZA_FLOOR = 0xFF1A1F30.toInt()
    private const val PLAZA_ALT = 0xFF232B48.toInt()
    private const val DOOR_C = 0xFF3A2F1D.toInt()
    private const val DESK_WOOD = 0xFF3A2E22.toInt()
    private const val DESK_EDGE = 0xFF241B12.toInt()
    private const val METAL = 0xFF39424F.toInt()
    private const val METAL_D = 0xFF232B38.toInt()
    private const val SCREEN_BG = 0xFF06121C.toInt()
    private const val GREEN = 0xFF3FAE6A.toInt()
    private const val PLANT_G = 0xFF2E7D4F.toInt()
    private const val PLANT_G2 = 0xFF49A96B.toInt()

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
            // subtle checker + noise
            if ((x + y) % 2 == 0) px.rect(0, 0, 16, 16, blend(base, alt, 0.5f))
            for (i in 0 until 7) {
                val nx = hash(x, y, i) % 16; val ny = hash(x, y, i + 31) % 16
                px.set(nx, ny, blend(base, 0xFF000000.toInt(), 0.35f))
            }
            // sparse accent pixels (carpet fibers / floor glow)
            if (hash(x, y, 99) % 5 == 0) {
                px.set(hash(x, y, 7) % 16, hash(x, y, 8) % 16, blend(base, accent, 0.28f))
            }
            // per-room floor motif — keeps rooms visually distinct
            when {
                plaza -> {   // central hall: compass inlay + wide seams
                    if (x % 8 == 0 || y % 8 == 0) {
                        val c = blend(base, 0xFF000000.toInt(), 0.28f)
                        if (x % 8 == 0) px.vline(0, 0, 16, c)
                        if (y % 8 == 0) px.hline(0, 0, 16, c)
                    }
                    if (x % 16 == 8 && y % 16 == 8)
                        px.set(7, 7, blend(base, accent, 0.4f))
                }
                else -> when (room?.id) {
                "exec" -> {   // executive: diamond inlay
                    if ((x + y) % 4 == 0) {
                        px.set(0, 0, blend(base, accent, 0.3f)); px.set(15, 0, blend(base, accent, 0.3f))
                        px.set(0, 15, blend(base, accent, 0.3f)); px.set(15, 15, blend(base, accent, 0.3f))
                    }
                    if (x % 8 == 4 && y % 8 == 4) px.set(7, 7, blend(base, accent, 0.35f))
                }
                "dev", "eng", "server", "obs", "display" -> {   // tech zones: circuit traces + nodes
                    if (x % 8 == 0 && y % 4 == 2) px.hline(0, 2, 16, blend(base, accent, 0.22f))
                    if (y % 8 == 0 && x % 4 == 2) px.vline(2, 0, 16, blend(base, accent, 0.22f))
                    if (x % 8 == 0 && y % 8 == 0) px.rect(7, 7, 2, 2, blend(base, accent, 0.4f))
                }
                "research", "meeting", "lounge" -> {   // analysis zones: dot grid
                    if (x % 4 == 2 && y % 4 == 2) px.set(2, 2, blend(base, accent, 0.3f))
                }
                "break" -> {   // warm lounge: plank seams
                    if (y % 8 == 7) px.hline(0, 7, 16, blend(base, 0xFF000000.toInt(), 0.3f))
                }
                }
            }
        }
    }

    fun wallTile(): ImageBitmap = bmp("wall", 16, 16) { px ->
        px.rect(0, 0, 16, 16, WALL_BASE)
        px.hline(0, 0, 16, WALL_TOP)
        px.hline(0, 1, 16, blend(WALL_TOP, WALL_BASE, 0.5f))
        // wainscot band + baseboard
        px.rect(0, 11, 16, 4, WALL_DARK)
        px.hline(0, 11, 16, blend(WALL_DARK, WALL_TOP, 0.4f))
        px.hline(0, 15, 16, blend(WALL_DARK, 0xFF000000.toInt(), 0.4f))
        // panel seams
        px.vline(5, 2, 9, blend(WALL_BASE, WALL_DARK, 0.5f))
        px.vline(10, 2, 9, blend(WALL_BASE, WALL_DARK, 0.5f))
        px.set(3, 8, blend(WALL_TOP, 0xFF000000.toInt(), 0.3f))
        px.set(11, 8, blend(WALL_TOP, 0xFF000000.toInt(), 0.3f))
    }

    fun doorTile(): ImageBitmap = bmp("door", 16, 16) { px ->
        px.rect(0, 0, 16, 16, CORRIDOR)
        px.rect(1, 1, 14, 14, DOOR_C)
        px.hline(1, 7, 14, blend(DOOR_C, 0xFF000000.toInt(), 0.4f))
        px.set(13, 7, 0xFF22D3EE.toInt()) // handle glow
        px.hline(0, 0, 16, WALL_TOP)
        px.hline(0, 15, 16, WALL_DARK)
    }

    // ================= FURNITURE =================

    fun furnitureSprite(f: OfficeMap.Furniture): ImageBitmap {
        val w = f.w * 16; val h = f.h * 16
        return bmp("f_${f.kind}_${f.x}_${f.y}_${f.w}_${f.h}_${f.variant}", w, h) { px ->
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
            }
        }
    }

    private fun drawDesk(px: Px, w: Int, h: Int, monitors: Int) {
        // desktop surface
        px.rect(0, 4, w, 4, DESK_WOOD)
        px.hline(0, 4, w, blend(DESK_WOOD, 0xFFFFFFFF.toInt(), 0.15f))
        // front panel + kick
        px.rect(0, 8, w, h - 8, DESK_EDGE)
        px.hline(0, 8, w, blend(DESK_EDGE, 0xFFFFFFFF.toInt(), 0.12f))
        px.rect(2, h - 2, w - 4, 1, METAL_D)
        // monitors along the back edge
        val mw = 10
        for (i in 0 until monitors.coerceIn(1, 3)) {
            val mx = 4 + i * (mw + 4)
            if (mx + mw > w - 2) break
            px.rect(mx - 1, 0, mw + 2, 5, METAL_D)          // bezel
            px.rect(mx, 1, mw, 3, SCREEN_BG)               // screen
            px.hline(mx, 2, mw, 0xFF22D3EE.toInt())        // content line
            px.set(mx + 2, 3, 0xFF34D399.toInt())
        }
        // keyboard + mouse dots
        px.rect(w / 2 - 6, 5, 12, 2, METAL_D)
        px.set(w - 5, 6, METAL)
    }

    private fun drawChair(px: Px, w: Int, h: Int) {
        px.rect(4, 0, 8, 5, METAL_D)          // backrest
        px.hline(4, 2, 8, 0xFF22D3EE.toInt()) // accent strip
        px.rect(3, 5, 10, 5, METAL)           // seat
        px.rect(3, 10, 10, 3, METAL_D)        // base
        px.set(7, 13, 0xFF0B101D.toInt())
    }

    private fun drawSofa(px: Px, w: Int, h: Int, variant: Int) {
        px.rect(0, 0, w, 4, METAL_D)          // back
        px.rect(0, 4, w, h - 4, 0xFF2A3444.toInt()) // cushions
        px.vline(0, 0, h, METAL_D); px.vline(w - 1, 0, h, METAL_D) // arms
        for (x in 4 until w - 2 step 5) px.vline(x, 5, h - 6, 0xFF202A3A.toInt())
        if (variant == 1) { px.rect(0, h - 3, w, 3, METAL_D) }
    }

    private fun drawCoffee(px: Px, w: Int, h: Int) {
        px.rect(3, 5, 10, 11, METAL_D)        // machine body
        px.rect(4, 6, 8, 4, SCREEN_BG)        // display
        px.hline(5, 7, 6, 0xFF22D3EE.toInt())
        px.rect(5, 11, 6, 3, METAL)           // drip tray
        px.rect(6, 2, 4, 3, 0xFFCBD5E1.toInt()) // cup
        px.set(7, 1, 0xFF94A3B8.toInt())      // steam
        px.set(8, 0, 0xFF94A3B8.toInt())
    }

    private fun drawPlant(px: Px, w: Int, h: Int) {
        px.rect(5, 10, 6, 6, 0xFF4A3B2C.toInt())  // pot
        px.rect(4, 9, 8, 2, 0xFF5A4836.toInt())
        px.set(7, 7, PLANT_G); px.set(8, 6, PLANT_G2); px.set(6, 5, PLANT_G)
        px.set(9, 5, PLANT_G); px.set(7, 4, PLANT_G2); px.set(8, 3, PLANT_G)
        px.set(5, 6, PLANT_G2); px.set(10, 6, PLANT_G)
        px.set(7, 2, PLANT_G2); px.set(8, 2, PLANT_G)
    }

    private fun drawShelf(px: Px, w: Int, h: Int) {
        px.border(0, 0, w, h, METAL_D)
        for (sy in 4 until h step 5) {
            px.hline(1, sy, w - 2, METAL_D)
            var x = 2
            while (x < w - 3) {
                val c = when ((x * 7 + sy) % 4) {
                    0 -> 0xFF22D3EE.toInt(); 1 -> 0xFFA78BFA.toInt()
                    2 -> 0xFF34D399.toInt(); else -> 0xFFFB7185.toInt()
                }
                px.rect(x, sy - 3, 3, 3, c)
                x += 4 + (x % 3)
            }
        }
    }

    private fun drawBoard(px: Px, w: Int, h: Int) {
        // standing task-board kiosk
        px.rect(0, 0, w, h - 3, 0xFF0B1220.toInt())
        px.border(0, 0, w, h - 3, METAL_D)
        px.rect(0, 0, w, 2, 0xFF22D3EE.toInt())          // header
        // fake task rows
        for (r in 0 until 4) {
            val ry = 4 + r * 3
            px.hline(2, ry, 5, 0xFF334155.toInt())         // bullet
            px.hline(8, ry, (w - 14) - (r * 4).coerceAtLeast(0),
                if (r == 1) 0xFF34D399.toInt() else 0xFF475569.toInt())
        }
        px.vline(0, h - 3, 3, METAL_D); px.vline(w - 1, h - 3, 3, METAL_D) // legs
    }

    private fun drawTable(px: Px, w: Int, h: Int) {
        px.rect(0, 0, w, h / 2 + 2, 0xFF2E3A4E.toInt())  // top
        px.hline(0, 0, w, blend(0xFF2E3A4E.toInt(), 0xFFFFFFFF.toInt(), 0.15f))
        px.rect(0, h / 2 + 2, w, h - h / 2 - 2, METAL_D) // apron
        for (x in listOf(2, w - 4)) for (y in listOf(h / 2 + 3, h - 2))
            px.rect(x, y, 2, 2, WALL_DARK)
    }

    private fun drawScreen(px: Px, w: Int, h: Int) {
        px.rect(0, 0, w, h, METAL_D)
        px.rect(1, 1, w - 2, h - 2, SCREEN_BG)
        px.hline(2, 3, (w - 4).coerceAtLeast(2), 0xFF22D3EE.toInt())
        px.hline(2, 6, ((w - 8).coerceAtLeast(2)), 0xFF34D399.toInt())
        px.hline(2, h - 4, ((w - 10).coerceAtLeast(2)), 0xFFA78BFA.toInt())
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
    }

    private fun drawServer(px: Px, w: Int, h: Int) {
        px.rect(0, 0, w, h, METAL_D)
        px.border(0, 0, w, h, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.15f))
        for (r in 1 until h - 1 step 3) {
            px.hline(1, r, w - 2, WALL_DARK)
            for (i in 0 until w - 3) {
                val on = (r * 3 + i) % 4 != 0
                px.set(2 + i, r - 1, if (on) (if (i % 3 == 0) 0xFF34D399.toInt() else 0xFF22D3EE.toInt()) else WALL_DARK)
            }
        }
    }

    private fun drawNeon(px: Px, w: Int, h: Int, room: String) {
        val accent = OfficeMap.room(room)?.accent ?: 0xFF22D3EE.toInt()
        px.hline(0, h / 2, w, accent)
        px.hline(0, h / 2 - 1, w, blend(accent, 0xFFFFFFFF.toInt(), 0.4f))
        px.hline(0, h / 2 + 1, w, blend(accent, 0xFF000000.toInt(), 0.4f))
    }

    private fun drawRug(px: Px, w: Int, h: Int, room: String) {
        val accent = OfficeMap.room(room)?.accent ?: 0xFF22D3EE.toInt()
        px.rect(0, 0, w, h, blend(0xFF0B101D.toInt(), accent, 0.12f))
        px.border(0, 0, w, h, blend(accent, 0xFF000000.toInt(), 0.3f))
        for (y in 4 until h - 2 step 6) for (x in 4 until w - 2 step 6)
            px.set(x, y, blend(accent, 0xFF000000.toInt(), 0.45f))
    }

    private fun drawLocker(px: Px, w: Int, h: Int) {
        px.rect(0, 0, w, h, METAL_D)
        px.border(0, 0, w, h, blend(METAL_D, 0xFFFFFFFF.toInt(), 0.15f))
        px.vline(w / 2, 1, h - 2, WALL_DARK)
        px.set(w / 2 - 1, 3, 0xFF22D3EE.toInt()); px.set(w / 2 + 1, 3, 0xFF22D3EE.toInt())
        for (y in 6 until h - 1 step 3) px.hline(2, y, w - 4, WALL_DARK)
    }

    private fun drawWhiteboard(px: Px, w: Int, h: Int) {
        px.rect(0, 3, w, h - 5, 0xFFE8ECF4.toInt())
        px.border(0, 3, w, h - 5, METAL_D)
        px.hline(2, 5, w - 6, 0xFF94A3B8.toInt())
        px.hline(3, 8, (w - 10).coerceAtLeast(2), 0xFF64748B.toInt())
        px.hline(3, 11, (w - 14).coerceAtLeast(2), 0xFF64748B.toInt())
        px.rect(1, h - 3, w - 2, 2, METAL_D) // tray
        px.vline(2, h - 3, 3, METAL_D); px.vline(w - 3, h - 3, 3, METAL_D)
    }

    // ================= AGENT SPRITES =================

    enum class Pose {
        STAND, IDLE_A, IDLE_B, BLINK, WALK_A, WALK_B, TYPE_A, TYPE_B,
        THINK, TALK, CELEBRATE, FAIL, SIT_A, SIT_B,
        SLEEP, GAME, READ, COFFEE, STRETCH, PHONE, MEET
    }

    /** 16x22 chibi android. pose selects the frame; archetype selects palette.
     *  [seed] (agent id) jitters GENERIC agents so no two look identical. */
    fun agentSprite(arch: Archetype, pose: Pose, seed: Long = 0): ImageBitmap =
        bmp("ag_${arch.name}_${seed}_$pose", 16, 22) { px -> drawAgent(px, arch, pose, seed) }

    private data class Pal(
        val suit: Int, val suitD: Int, val accent: Int, val visor: Int,
        val hair: Int, val skin: Int, val pants: Int, val shoe: Int,
        val trim: Int,
    )

    private fun pal(arch: Archetype, seed: Long = 0): Pal {
        val p = when (arch) {
            Archetype.GEMINI -> Pal(
                suit = 0xFFE9EEF6.toInt(), suitD = 0xFFB9C4D6.toInt(),
                accent = 0xFF22D3EE.toInt(), visor = 0xFF7DEBFF.toInt(),
                hair = 0xFFC7D2E4.toInt(), skin = 0xFFD9E2EE.toInt(),
                pants = 0xFF8FA0BC.toInt(), shoe = 0xFF39424F.toInt(),
                trim = 0xFFDCE6F2.toInt())
            Archetype.OPENCODE -> Pal(
                suit = 0xFF1B2230.toInt(), suitD = 0xFF111826.toInt(),
                accent = 0xFF22D3EE.toInt(), visor = 0xFF22D3EE.toInt(),
                hair = 0xFF0E1219.toInt(), skin = 0xFF2A3345.toInt(),
                pants = 0xFF161D2A.toInt(), shoe = 0xFF0B0F18.toInt(),
                trim = 0xFF0A0E16.toInt())
            Archetype.DEVIN -> Pal(
                suit = 0xFF1A1426.toInt(), suitD = 0xFF120D1C.toInt(),
                accent = 0xFFF97316.toInt(), visor = 0xFFFB923C.toInt(),
                hair = 0xFF0D0A18.toInt(), skin = 0xFF33244A.toInt(),
                pants = 0xFF171022.toInt(), shoe = 0xFF0A0714.toInt(),
                trim = 0xFF6D28D9.toInt())
            Archetype.GROQ -> Pal(
                suit = 0xFFDDE3EE.toInt(), suitD = 0xFFB4BFCE.toInt(),
                accent = 0xFF8B5CF6.toInt(), visor = 0xFFC4B5FD.toInt(),
                hair = 0xFF9AA7BD.toInt(), skin = 0xFFE8EEF8.toInt(),
                pants = 0xFF7C8AA5.toInt(), shoe = 0xFF3A4356.toInt(),
                trim = 0xFFDDD6FE.toInt())
            Archetype.KILO -> Pal(
                suit = 0xFF3B1D5E.toInt(), suitD = 0xFF2A1248.toInt(),
                accent = 0xFFE879F9.toInt(), visor = 0xFFF0ABFC.toInt(),
                hair = 0xFF1A0B2E.toInt(), skin = 0xFF5B3A8C.toInt(),
                pants = 0xFF241040.toInt(), shoe = 0xFF120A24.toInt(),
                trim = 0xFFD8B4FE.toInt())
            Archetype.HERMES -> Pal(
                suit = 0xFF63B79A.toInt(), suitD = 0xFF3E7D68.toInt(),
                accent = 0xFF2DD4BF.toInt(), visor = 0xFF5EEAD4.toInt(),
                hair = 0xFF0F3D34.toInt(), skin = 0xFFD9F2EA.toInt(),
                pants = 0xFF1E4A40.toInt(), shoe = 0xFF0E2B25.toInt(),
                trim = 0xFF99F6E4.toInt())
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
     * 16x22 chibi android, front view. Head x3-12 (hair cap + visor face),
     * slim torso x4-11, arms hugging the body, legs x4-6 / x9-11.
     */
    private fun drawAgent(px: Px, arch: Archetype, pose: Pose, seed: Long = 0) {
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

        // ---- head: x3-12, hair cap y0-2, face y3-7, jaw y8, neck y9 ----
        px.rect(3, hy, 10, 3, p.hair)
        px.rect(4, hy + 3, 8, 5, p.skin)
        px.rect(4, hy + 4, 8, 2, p.visor)
        if (eyesClosed) px.hline(5, hy + 5, 6, 0xFF0B101D.toInt())
        else {
            px.set(5, hy + 5, 0xFFFFFFFF.toInt())
            px.set(10, hy + 5, 0xFFFFFFFF.toInt())
        }
        px.rect(4, hy + 8, 8, 1, p.hair)
        px.rect(7, hy + 9, 2, 1, p.skin)

        // ---- torso: x4-11, y10-15 ----
        val ty = 10 + bob
        px.rect(4, ty, 8, 6, p.suit)
        px.hline(4, ty, 8, p.suitD)                  // collar shadow
        px.hline(5, ty + 3, 6, p.accent)              // chest light
        px.set(7, ty + 4, p.accent)
        px.hline(4, ty + 5, 8, p.pants)               // belt

        // ---- arms: columns x2-3 / x12-13 ----
        drawArm(px, p, 2, 11 + bob, armL)
        drawArm(px, p, 12, 11 + bob, armR)

        // ---- legs ----
        if (crouch) {
            // seated: thighs forward, shins down, shoes on floor
            px.rect(4, 16, 8, 2, p.pants)
            px.rect(4, 18, 3, 3, p.pants); px.rect(9, 18, 3, 3, p.pants)
            px.hline(4, 21, 3, p.shoe); px.hline(9, 21, 3, p.shoe)
        } else {
            val ly = 16 + bob
            px.rect(4 + legL, ly, 3, 5, p.pants)
            px.rect(9 + legR, ly, 3, 5, p.pants)
            px.hline(4 + legL, 21, 3, p.shoe)
            px.hline(9 + legR, 21, 3, p.shoe)
        }

        // ---- archetype gear ----
        when (arch) {
            Archetype.GEMINI -> {
                px.set(7, hy, p.accent); px.set(8, hy, p.accent)  // crest nub
                px.hline(3, hy + 1, 10, p.trim)                   // silver headband
                px.hline(5, ty + 1, 6, p.trim)                    // tie
                px.set(7, ty + 2, p.accent)
            }
            Archetype.OPENCODE -> {
                px.hline(3, hy + 1, 10, p.accent)                 // headphone band
                px.vline(2, hy + 2, 4, p.accent); px.vline(13, hy + 2, 4, p.accent)
                px.hline(4, ty + 4, 8, p.trim)                    // hoodie pocket
                px.set(6, ty + 4, p.accent); px.set(9, ty + 4, p.accent)
            }
            Archetype.DEVIN -> {
                px.hline(3, hy + 2, 10, p.accent)                 // goggles strap
                px.set(3, hy + 4, p.accent); px.set(12, hy + 4, p.accent)
                px.set(5, ty + 1, p.accent); px.set(10, ty + 2, p.accent)
                px.set(6, ty + 3, p.accent); px.set(9, ty + 4, p.accent)  // circuits
                px.hline(4, ty + 5, 8, p.trim)                    // tool belt
                px.set(5, ty + 5, p.accent); px.set(10, ty + 5, p.accent)
            }
            Archetype.GROQ -> {
                px.set(3, hy, p.hair); px.set(12, hy, p.hair)    // swept hair
                px.hline(4, hy + 8, 8, p.trim)                    // jaw trim
                px.set(7, ty, p.accent); px.set(8, ty, p.accent)  // collar gem
            }
            Archetype.GENERIC -> {
                px.hline(4, hy + 1, 8, p.trim)
            }
            Archetype.KILO -> {
                px.hline(3, hy + 1, 10, p.accent)                 // antenna band
                px.set(7, hy, p.accent); px.set(8, hy, p.accent)  // dish nub
                px.set(5, ty + 1, p.accent); px.set(10, ty + 2, p.accent)
                px.set(6, ty + 3, p.accent); px.set(9, ty + 4, p.accent)  // data nodes
                px.hline(4, ty + 5, 8, p.trim)                    // utility belt
                px.set(7, ty + 5, p.accent)
            }
            Archetype.HERMES -> {
                px.hline(3, hy + 2, 10, p.accent)                 // scarf wrap
                px.set(3, hy + 4, p.accent); px.set(12, hy + 4, p.accent)
                px.hline(5, ty + 1, 6, p.accent)                  // satchel strap
                px.rect(10, ty + 3, 2, 3, p.trim)                 // satchel
                px.set(6, ty + 4, p.accent)
            }
        }

        // ---- activity props (held items) ----
        when (pose) {
            Pose.READ -> {
                px.rect(6, ty + 3, 4, 2, 0xFFE8ECF4.toInt())   // book
                px.hline(6, ty + 4, 4, 0xFF94A3B8.toInt())
            }
            Pose.COFFEE -> {
                px.rect(11, 12 + bob, 2, 2, 0xFFCBD5E1.toInt()) // cup at hand
                px.set(12, 11 + bob, 0xFFCBD5E1.toInt())        // steam
            }
            Pose.PHONE -> {
                px.rect(12, 8 + bob, 2, 3, 0xFF0B101D.toInt())  // phone
                px.set(13, 9 + bob, 0xFF22D3EE.toInt())         // screen glow
            }
            else -> {}
        }
    }

    private enum class ArmMode { DOWN, FWD, FWD2, UP, CHIN, SLUMP }

    private fun drawArm(px: Px, p: Pal, x: Int, y: Int, mode: ArmMode) {
        when (mode) {
            ArmMode.DOWN -> { px.rect(x, y, 2, 5, p.suitD); px.set(x, y + 5, p.skin) }
            ArmMode.FWD -> { px.rect(x, y + 3, 3, 2, p.suitD); px.set(x + (if (x < 8) 3 else -1), y + 4, p.skin) }
            ArmMode.FWD2 -> { px.rect(x, y + 4, 3, 2, p.suitD); px.set(x + (if (x < 8) 3 else -1), y + 5, p.skin) }
            ArmMode.UP -> { px.rect(x - 1, y - 3, 2, 5, p.suitD); px.set(x - 1, y - 4, p.skin) }
            ArmMode.CHIN -> { px.rect(x, y + 2, 2, 3, p.suitD); px.set(x + (if (x < 8) 1 else -1), y + 1, p.skin) }
            ArmMode.SLUMP -> { px.rect(x, y + 4, 2, 4, p.suitD) }
        }
    }

    // ================= STATIC MAP RENDER =================

    /** Renders the whole office (tiles + furniture) into one bitmap, 768x512. */
    fun renderMap(): ImageBitmap {
        val w = OfficeMap.W * OfficeMap.TILE
        val h = OfficeMap.H * OfficeMap.TILE
        return bmp("map_v2", w, h) { px ->
            px.rect(0, 0, w, h, VOID)
            for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
                val t = OfficeMap.tile[OfficeMap.idx(x, y)]
                val room = OfficeMap.roomAt(x, y)
                val img = when (t) {
                    OfficeMap.FLOOR -> floorTile(room, x, y)
                    OfficeMap.WALL -> wallTile()
                    OfficeMap.DOOR -> doorTile()
                    else -> null
                }
                if (img != null) blit(px, img, x * 16, y * 16)
            }
            // furniture sorted by y for pseudo-depth
            OfficeMap.furniture.sortedWith(compareBy({ it.y }, { it.x })).forEach { f ->
                blit(px, furnitureSprite(f), f.x * 16, f.y * 16)
            }
        }
    }

    private fun blit(dst: Px, src: ImageBitmap, dx: Int, dy: Int) {
        // ImageBitmap -> pixels via android Bitmap is awkward; keep a parallel
        // bitmap cache instead.
        val bmp = bitmapOf(src) ?: return
        val w = minOf(src.width, dst.w - dx); val h = minOf(src.height, dst.h - dy)
        if (w <= 0 || h <= 0) return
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
            // ImageBitmap backed by Bitmap via asAndroidBitmap()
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
