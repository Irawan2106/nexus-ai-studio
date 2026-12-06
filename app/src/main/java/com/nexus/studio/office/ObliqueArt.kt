package com.nexus.studio.office

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

/**
 * Office 4.2 — 2.5D oblique (cabinet) renderer. The map is drawn once into
 * a supersampled bitmap with smooth vector-style shading (no chunky pixels):
 * floors keep their top face, perimeter walls extrude upward with a roof
 * cap and brick face, interior partitions stay low curbs. Furniture is
 * prerendered per piece so the per-frame pass can y-sort it against agents.
 *
 * World space = bitmap pixels. 1 tile = ART*SS px (ART=16 art px, SS=3).
 */
object ObliqueArt {

    const val ART = 16
    const val SS = 3
    const val TILE_PX = ART * SS          // 48 world px per tile
    const val WALL_H = 16                 // art px — exterior wall height (1 tile)
    const val CURB_H = 7                  // art px — interior partition height
    const val MX = 6                      // art px side/bottom margin
    const val MY = 6 + WALL_H             // top margin (wall tops need headroom)

    val mapArtW = OfficeMap.W * ART + MX * 2
    val mapArtH = OfficeMap.H * ART + MY + MX
    val MAP_W = mapArtW * SS
    val MAP_H = mapArtH * SS

    /** Agent sprite draw size (world px) — ~2.1 tiles tall, bigger than v3. */
    const val AGENT_SIZE = 100

    // ------------------------------------------------------------------
    // coordinate helpers (world px)
    // ------------------------------------------------------------------

    /** Floor-tile origin (top-left of tile tx,ty) in world px. */
    fun tileX(tx: Float) = (MX + tx * ART) * SS
    fun tileY(ty: Float) = (MY + ty * ART) * SS

    /** Agent foot position (bottom-center) for tile-space coords. */
    fun footX(tx: Float) = (MX + (tx + 0.5f) * ART) * SS
    fun footY(ty: Float) = (MY + (ty + 1.02f) * ART) * SS

    /** World px → tile coords (for hit-testing). */
    fun worldToTile(wx: Float, wy: Float): Pair<Float, Float> =
        ((wx / SS - MX) / ART) to ((wy / SS - MY) / ART)

    // ------------------------------------------------------------------
    // palette
    // ------------------------------------------------------------------

    private fun argb(r: Int, g: Int, b: Int) = Color.argb(255, r, g, b)
    private fun shade(c: Int, f: Float): Int {
        val r = (Color.red(c) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(c) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(c) * f).toInt().coerceIn(0, 255)
        return Color.argb(255, r, g, b)
    }
    private fun lit(c: Int, f: Float): Int {
        fun ch(v: Int) = (v + (255 - v) * f * 0.4f).toInt().coerceIn(0, 255)
        return Color.argb(255, ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
    }
    /** Deterministic per-tile hash 0..n-1 (stable decor, no Random). */
    private fun h2(x: Int, y: Int, s: Int): Int {
        var h = x * 374761393 + y * 668265263 + s * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return (h xor (h ushr 16)) and 0x7fffffff
    }

    // ------------------------------------------------------------------
    // materials
    // ------------------------------------------------------------------

    private val VOID_GRASS1 = argb(26, 44, 30)
    private val VOID_GRASS2 = argb(20, 36, 24)

    private fun materialOf(roomId: String): String = when (roomId) {
        "garden" -> "grass"
        else -> "ceramic"
    }

    // ------------------------------------------------------------------
    // static map: floors + decals + walls
    // ------------------------------------------------------------------

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpFilterPaint = Paint().apply { isFilterBitmap = true }

    private fun Canvas.rectArt(x: Float, y: Float, w: Float, h: Float, c: Int) {
        paint.color = c; paint.style = Paint.Style.FILL
        drawRect(x, y, x + w, y + h, paint)
    }
    private fun Canvas.ovalArt(l: Float, t: Float, r: Float, b: Float, c: Int) {
        paint.color = c; paint.style = Paint.Style.FILL
        drawOval(RectF(l, t, r, b), paint)
    }
    private fun Canvas.lineArt(x0: Float, y0: Float, x1: Float, y1: Float,
                               c: Int, w: Float = 1f) {
        paint.color = c; paint.style = Paint.Style.STROKE; paint.strokeWidth = w
        drawLine(x0, y0, x1, y1, paint)
    }
    private fun Canvas.polyArt(pts: FloatArray, c: Int) {
        val p = Path()
        p.moveTo(pts[0], pts[1])
        var i = 2
        while (i + 1 < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
        p.close()
        paint.color = c; paint.style = Paint.Style.FILL
        drawPath(p, paint)
    }

    private fun drawFloorTile(c: Canvas, x: Int, y: Int, ch: Char) {
        val X = x * ART.toFloat(); val Y = y * ART.toFloat()
        if (ch == '#') return
        if (ch == ' ') {                       // void → lawn around campus
            val col = if ((x + y) % 2 == 0) VOID_GRASS1 else VOID_GRASS2
            c.rectArt(X, Y, ART.toFloat(), ART.toFloat(), col)
            repeat(4) {
                val bx = X + 1 + (h2(x, y, it) % 14); val by = Y + 1 + (h2(x, y, it + 40) % 14)
                c.lineArt(bx, by, bx, by - 2.4f, shade(col, 0.66f), 1f)
            }
            if (h2(x, y, 77) % 16 == 0)
                c.rectArt(X + 3 + (h2(x, y, 78) % 9), Y + 3 + (h2(x, y, 79) % 9),
                    1.4f, 1.4f, argb(240, 200, 90))
            return
        }
        if (ch == 'D') {                       // door: dark wood + frame
            c.rectArt(X, Y, ART.toFloat(), ART.toFloat(), argb(74, 52, 32))
            for (i in 0 until 4)
                c.lineArt(X + i * 4 + 2, Y, X + i * 4 + 2, Y + ART, argb(56, 38, 22), 1f)
            c.rectArt(X, Y, 2f, ART.toFloat(), argb(38, 26, 16))
            c.rectArt(X + ART - 2, Y, 2f, ART.toFloat(), argb(38, 26, 16))
            c.rectArt(X, Y, ART.toFloat(), 2f, argb(104, 76, 46))
            return
        }
        val rid = when (ch) {
            '.' -> "plaza"
            else -> zoneRoom(ch)
        }
        val room = OfficeMap.room(rid)
        val base = room?.floor ?: CORRIDOR_FLOOR
        val alt = room?.floorAlt ?: CORRIDOR_ALT
        val accent = room?.accent ?: 0xFF7DD3FC.toInt()
        val col = if ((x + y) % 2 == 0) base else alt
        c.rectArt(X, Y, ART.toFloat(), ART.toFloat(), col)
        val dark = shade(col, 0.78f); val lite = lit(col, 0.9f)
        if (materialOf(rid) == "grass") {
            repeat(4) {
                val bx = X + 1 + (h2(x, y, it + 11) % 14)
                val by = Y + 1 + (h2(x, y, it + 51) % 14)
                c.lineArt(bx, by, bx, by - 2.4f, dark, 1f)
            }
            if (h2(x, y, 91) % 14 == 0)
                c.rectArt(X + 3 + (h2(x, y, 92) % 9), Y + 3 + (h2(x, y, 93) % 9),
                    1.4f, 1.4f, accent)
        } else {
            // warm wood planks — horizontal boards with staggered butt
            // joints, grain streaks and a soft varnish sheen
            val band = y / 4                       // one plank row = 4 tiles
            val tone = if (band % 2 == 0) WOOD_A else WOOD_B
            c.rectArt(X, Y, ART.toFloat(), ART.toFloat(), tone)
            // grain: two faint streaks per tile, stable per tile
            val gx = X + 2 + (h2(x, y, 61) % 10)
            c.lineArt(gx, Y + 1f, gx + (h2(x, y, 62) % 6), Y + ART - 2f,
                shade(tone, 0.68f), 0.8f)
            val gx2 = X + 3 + (h2(x, y, 63) % 9)
            c.lineArt(gx2, Y + 2f, gx2 - 3, Y + ART - 1f,
                shade(tone, 0.85f), 0.8f)
            // occasional knot
            if (h2(x, y, 71) % 23 == 0)
                c.ovalArt(X + 4, Y + 5, X + 9, Y + 10, shade(tone, 0.55f))
            // varnish sheen — soft light crown top-left, shade toe bottom-right
            c.polyArt(floatArrayOf(X, Y, X + ART, Y, X, Y + ART * 0.5f),
                Color.argb(46, 255, 236, 200))
            paint.color = Color.argb(60, 30, 16, 6)
            paint.style = Paint.Style.FILL
            c.drawRect(X, Y + ART * 0.55f, X + ART, Y + ART, paint)
            val sx = X + 3 + (h2(x, y, 64) % 6)
            c.lineArt(sx, Y + 2.5f, sx + 4f, Y + 2.5f,
                Color.argb(120, 255, 240, 210), 1f)
            // seams: horizontal board edge every 4 tiles + staggered
            // vertical butt joints (period 8 tiles, offset per band)
            paint.color = WOOD_SEAM; paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            if (y % 4 == 0)
                c.drawRect(X + 0.5f, Y + 0.5f, X + ART - 0.5f, Y + 1.5f, paint)
            if (x % 8 == (band * 3 + 1) % 8)
                c.drawRect(X + 0.5f, Y + 0.5f, X + 1.5f, Y + ART - 0.5f, paint)
        }
        // sparse zone-accent inlay — occasional corner tick only, so the
        // floor stays clean wood instead of a dotted grid
        if (h2(x, y, 5) % 7 == 0) {
            val a = (accent and 0x00FFFFFF) or (110 shl 24)
            c.rectArt(X + ART - 2, Y + ART - 2, 1.6f, 1.6f, a)
        }
    }

    private fun zoneRoom(ch: Char): String = when (ch) {
        'E' -> "exec"; 'V' -> "dev"; 'G' -> "eng"; 'R' -> "research"
        'M' -> "meeting"; 'A' -> "lounge"; 'S' -> "server"; 'B' -> "break"
        'O' -> "obs"; 'P' -> "display"; 'Y' -> "garden"
        else -> "plaza"
    }

    private val CORRIDOR_FLOOR = argb(0x3E, 0x3A, 0x2E)
    private val CORRIDOR_ALT = argb(0x4C, 0x47, 0x38)
    private val WOOD_A = argb(0x46, 0x32, 0x20)     // dark walnut
    private val WOOD_B = argb(0x38, 0x26, 0x16)     // near-ebony band
    private val WOOD_SEAM = argb(0x1E, 0x14, 0x0C)

    private fun isExteriorWall(x: Int, y: Int): Boolean {
        for ((dx, dy) in listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0))
            if (OfficeMap.tileAt(x + dx, y + dy) == OfficeMap.VOID) return true
        return false
    }

    private fun brickLines(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float,
                           mortar: Int, bh: Float = 4f, off: Int = 0) {
        var y = y0; var row = 0
        while (y < y1) {
            c.lineArt(x0, y, x1, y, mortar, 1f)
            var x = x0 + ((off + row * 3) % bh.toInt()) * bh
            while (x < x1) {
                c.lineArt(x, y, minOf(x + bh, x1), minOf(y + bh, y1), mortar, 1f)
                x += bh
            }
            y += bh; row++
        }
    }

    private fun drawWall(c: Canvas, x: Int, y: Int) {
        val X = x * ART.toFloat(); val Y = y * ART.toFloat()
        if (isExteriorWall(x, y)) {
            val roof = argb(52, 62, 80); val face = argb(34, 42, 58)
            val bot = argb(18, 22, 30); val mortarR = shade(roof, 0.72f)
            val mortarF = shade(face, 0.7f)
            // roof cap sits on the row above (wall extrudes upward 1 tile)
            c.rectArt(X, Y - WALL_H, ART.toFloat(), ART.toFloat(), roof)
            brickLines(c, X, Y - WALL_H, X + ART, Y, mortarR, 4f)
            c.rectArt(X, Y - WALL_H, ART.toFloat(), 2f, lit(roof, 0.5f))
            // cyan edge light along the roof rim — night-ops signature
            c.rectArt(X, Y - WALL_H, ART.toFloat(), 1.2f, argb(70, 190, 235))
            c.rectArt(X, Y - 2, ART.toFloat(), 2f, shade(roof, 0.8f))
            // south face covers this tile's row
            c.rectArt(X, Y, ART.toFloat(), ART.toFloat(), face)
            brickLines(c, X, Y, X + ART, Y + ART, mortarF, 4f, 2)
            c.rectArt(X, Y, ART.toFloat(), 2f, shade(face, 0.8f))
            c.rectArt(X, Y + ART - 4, ART.toFloat(), 4f, bot)
            c.rectArt(X, Y + ART - 7, ART.toFloat(), 3f, argb(8, 10, 14))   // AO
        } else {
            val curb = argb(66, 76, 96); val face2 = argb(44, 52, 70)
            c.rectArt(X, Y - CURB_H, ART.toFloat(), ART.toFloat() + CURB_H, curb)
            c.rectArt(X, Y - CURB_H, ART.toFloat(), 1.4f, argb(90, 210, 250))
            c.rectArt(X, Y + ART - CURB_H, ART.toFloat(), CURB_H.toFloat(), face2)
            c.rectArt(X, Y + ART - CURB_H, ART.toFloat(), 2f, lit(face2, 0.3f))
            c.rectArt(X, Y + ART - 4, ART.toFloat(), 4f, argb(20, 24, 32))
        }
    }

    /** Warm/cool light pools baked into the floor under furniture — the
     *  night-ops signature. Drawn after floors, before furniture. */
    private fun drawLightPools(c: Canvas) {
        val pp = Paint(Paint.ANTI_ALIAS_FLAG)
        for (f in OfficeMap.furniture) {
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON ||
                f.kind == OfficeMap.FurnKind.PLANT || f.kind == OfficeMap.FurnKind.TREE ||
                f.kind == OfficeMap.FurnKind.FOUNTAIN) continue
            val tech = f.room == "server" || f.room == "display" || f.room == "obs"
            val mid = if (tech) Color.argb(64, 96, 205, 255)
                      else Color.argb(58, 255, 182, 92)
            val cx = (f.x + f.w / 2f) * ART
            val cy = (f.y + f.h / 2f) * ART
            val r = maxOf(f.w, f.h) * ART * 0.62f
            pp.shader = RadialGradient(cx, cy, r,
                intArrayOf(mid, Color.argb(0, 0, 0, 0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            c.drawOval(RectF(cx - r, cy - r * 0.72f, cx + r, cy + r * 0.72f), pp)
        }
        pp.shader = null
    }

    private fun drawDecal(c: Canvas, f: OfficeMap.Furniture) {
        val X = f.x * ART.toFloat(); val Y = f.y * ART.toFloat()
        val w = f.w * ART.toFloat(); val h = f.h * ART.toFloat()
        if (f.kind == OfficeMap.FurnKind.RUG) {
            c.rectArt(X, Y, w, h, argb(64, 48, 96))
            c.rectArt(X + 2, Y + 2, w - 4, h - 4, argb(92, 70, 136))
            paint.color = argb(140, 200, 240); paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            c.drawRect(X + 4, Y + 4, X + w - 4, Y + h - 4, paint)
        } else if (f.kind == OfficeMap.FurnKind.NEON) {
            val colr = if (f.room == "server") argb(255, 90, 210) else argb(70, 235, 255)
            val yy = Y + h / 2
            c.rectArt(X, yy - 5, w, 10f, shade(colr, 0.25f))
            c.rectArt(X, yy - 2, w, 4f, colr)
            var i = 0
            while (i < f.w * 4) { c.rectArt(X + 2 + i * 4f, yy - 0.7f, 1.4f, 1.4f, Color.WHITE); i++ }
        }
    }

    /** Base map: floors → decals → walls. Furniture/agents draw per-frame. */
    fun renderMap(): ImageBitmap {
        val bmp = Bitmap.createBitmap(mapArtW * SS, mapArtH * SS, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(argb(18, 22, 30))
        c.save(); c.scale(SS.toFloat(), SS.toFloat()); c.translate(MX.toFloat(), MY.toFloat())
        // floors
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
            val t = OfficeMap.tile[OfficeMap.idx(x, y)]
            val ch = when (t) {
                OfficeMap.FLOOR -> charAt(x, y)
                OfficeMap.DOOR -> 'D'
                OfficeMap.VOID -> ' '
                else -> '#'
            }
            drawFloorTile(c, x, y, ch)
        }
        drawLightPools(c)
        // floor decals (rugs, neon strips)
        for (f in OfficeMap.furniture)
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON)
                drawDecal(c, f)
        // walls, top row first so lower roofs overlap correctly
        val walls = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W)
            if (OfficeMap.tile[OfficeMap.idx(x, y)] == OfficeMap.WALL) walls += x to y
        walls.sortBy { it.second * 1000 + it.first }
        for ((x, y) in walls) drawWall(c, x, y)
        c.restore()
        return bmp.asImageBitmap()
    }

    /** Mini-map version: base + all furniture baked in (no agents). */
    fun renderMapFull(): ImageBitmap {
        val bmp = Bitmap.createBitmap(mapArtW * SS, mapArtH * SS, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(argb(18, 22, 30))
        c.save(); c.scale(SS.toFloat(), SS.toFloat()); c.translate(MX.toFloat(), MY.toFloat())
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
            val t = OfficeMap.tile[OfficeMap.idx(x, y)]
            val ch = when (t) {
                OfficeMap.FLOOR -> charAt(x, y)
                OfficeMap.DOOR -> 'D'
                OfficeMap.VOID -> ' '
                else -> '#'
            }
            drawFloorTile(c, x, y, ch)
        }
        drawLightPools(c)
        for (f in OfficeMap.furniture)
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON)
                drawDecal(c, f)
        val walls = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W)
            if (OfficeMap.tile[OfficeMap.idx(x, y)] == OfficeMap.WALL) walls += x to y
        walls.sortBy { it.second * 1000 + it.first }
        for ((x, y) in walls) drawWall(c, x, y)
        for (f in OfficeMap.furniture.sortedBy { (it.y + it.h) * 1000 + it.x }) {
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON) continue
            val img = furnitureBitmap(f)
            c.drawBitmap(img.asAndroidBitmap(),
                (f.x * ART).toFloat(), (f.y * ART).toFloat(), bmpFilterPaint)
        }
        c.restore()
        return bmp.asImageBitmap()
    }

    /** Recover the ASCII char for a floor tile (for material lookup). */
    private fun charAt(x: Int, y: Int): Char {
        // zoneGrid → room id → letter is lossy; use room id directly instead.
        val r = OfficeMap.roomAt(x, y) ?: return '.'
        return when (r.id) {
            "exec" -> 'E'; "dev" -> 'V'; "eng" -> 'G'; "research" -> 'R'
            "meeting" -> 'M'; "lounge" -> 'A'; "server" -> 'S'; "break" -> 'B'
            "obs" -> 'O'; "display" -> 'P'; "garden" -> 'Y'
            else -> '.'
        }
    }

    // ------------------------------------------------------------------
    // furniture sprites (cached bitmaps at world scale)
    // ------------------------------------------------------------------

    private val furnCache = HashMap<String, ImageBitmap>()

    /** Night-ops grade applied to every furniture sprite: dims toward a
     *  cool dark slate so emissive details (screens, LEDs, neon) carry
     *  the scene instead of daylight-bright albedo. */
    private val nightFilter = Paint().apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            0.42f, 0.00f, 0.10f, 0f, 0f,
            0.40f, 0.02f, 0.12f, 0f, 0f,
            0.46f, 0.04f, 0.26f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f)))
    }

    fun furnitureBitmap(f: OfficeMap.Furniture): ImageBitmap {
        val key = "${f.kind}|${f.w}|${f.h}|${f.variant}|${f.room}|night"
        furnCache[key]?.let { return it }
        val w = f.w * ART; val h = f.h * ART
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val sc = Canvas(src)
        drawFurniture(sc, f.kind, f.w * ART.toFloat(), f.h * ART.toFloat(),
            f.variant, f.room)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawBitmap(src, 0f, 0f, nightFilter)
        val img = bmp.asImageBitmap()
        furnCache[key] = img
        return img
    }

    private val WOOD = argb(152, 112, 72); private val WOODD = argb(106, 76, 50)
    private val METAL = argb(72, 82, 98); private val DARK = argb(36, 40, 52)

    private fun Canvas.shadowArt(x: Float, y: Float, w: Float, h: Float, strong: Boolean = true) {
        ovalArt(x + 2, y + h - 4, x + w - 2, y + h - 1,
            if (strong) argb(20, 18, 16) else argb(30, 28, 26))
    }
    private fun Canvas.panelArt(x: Float, y: Float, w: Float, h: Float, c: Int,
                                inner: Int) {
        rectArt(x, y, w, h, c)
        paint.color = argb(14, 12, 10); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
        drawRect(x, y, x + w, y + h, paint)
        rectArt(x + 2, y + 2, w - 4, h - 4, inner)
    }

    private fun drawFurniture(c: Canvas, k: OfficeMap.FurnKind,
                              ww: Float, hh: Float, variant: Int, room: String) {
        val cx = ww / 2f
        when (k) {
            OfficeMap.FurnKind.DESK -> {
                c.shadowArt(0f, 0f, ww, hh)
                c.panelArt(0f, 0f, ww, hh, WOOD, argb(122, 90, 58))
                c.rectArt(1f, 1f, ww - 2, 1.6f, lit(WOOD, 0.5f))
                var mx = 3f
                while (mx < ww - 6) {
                    c.rectArt(mx, 3f, 5f, 5f, DARK)
                    c.rectArt(mx + 1, 4f, 3f, 3f, argb(70, 160, 230))
                    c.lineArt(mx + 2, 5f, mx + 4, 6f, argb(160, 220, 255), 1f)
                    c.rectArt(mx - 1, 8f, 7f, 1.4f, argb(60, 60, 72))
                    mx += 7f
                }
                c.rectArt(cx - 4, 10f, 8f, 1.2f, argb(40, 42, 56))
                c.rectArt(ww - 8, 10f, 4f, 2f, argb(230, 225, 210))
            }
            OfficeMap.FurnKind.CHAIR -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.panelArt(0f, 0f, ww, hh, argb(62, 66, 84), argb(46, 50, 66))
                c.rectArt(2f, 2f, ww - 5, 2f, argb(80, 86, 110))
            }
            OfficeMap.FurnKind.SOFA -> {
                c.shadowArt(0f, 0f, ww, hh)
                c.panelArt(0f, 0f, ww, hh, argb(98, 86, 124), argb(124, 108, 156))
                var i = 0f
                while (i * 6 + 8 < ww) {
                    c.rectArt(3 + i * 6, 3f, 5f, hh - 7, argb(140, 122, 170)); i++
                }
                c.rectArt(2f, hh - 5, ww - 5, 3f, argb(72, 60, 98))
            }
            OfficeMap.FurnKind.TABLE -> {
                c.shadowArt(0f, 0f, ww, hh)
                c.panelArt(0f, 0f, ww, hh, WOOD, argb(174, 132, 88))
                c.rectArt(2f, 2f, ww - 5, 1f, lit(WOOD, 0.5f))
                c.rectArt(2f, hh - 4, ww - 5, 1f, WOODD)
                c.rectArt(cx - 2, 5f, 4f, hh - 10, argb(200, 60, 60))
            }
            OfficeMap.FurnKind.SHELF -> {
                c.shadowArt(0f, 0f, ww, hh)
                c.panelArt(0f, 0f, ww, hh, argb(112, 82, 52), argb(92, 66, 42))
                val bookCols = intArrayOf(
                    argb(210, 70, 70), argb(70, 150, 220), argb(245, 205, 70),
                    argb(100, 205, 100), argb(220, 140, 220))
                var row = 0
                while (row < 3) {
                    val yy = 4 + row * 4
                    c.rectArt(2f, yy.toFloat(), ww - 5, 1f, argb(72, 52, 34))
                    val n = minOf((ww / 4).toInt(), 6)
                    for (j in 0 until n)
                        c.rectArt((3 + j * 4).toFloat(), yy - 3f, 2f, 3f, bookCols[(row + j) % 5])
                    row++
                }
                c.rectArt(1f, 1f, 1.6f, hh - 3, lit(argb(112, 82, 52), 0.4f))
            }
            OfficeMap.FurnKind.SERVER -> {
                c.shadowArt(0f, 0f, ww, hh)
                c.panelArt(0f, 0f, ww, hh, argb(30, 34, 46), argb(22, 26, 38))
                val rows = (hh / ART).toInt(); val cols = (ww / ART).toInt()
                for (i in 0 until rows) {
                    for (j in 0 until cols) {
                        val yy = 3 + i * 4; val xx = 3 + j * 5
                        if (yy + 3 < hh && xx + 5 < ww) {
                            val led = if ((i + j) % 3 == 0) argb(46, 226, 96) else argb(244, 168, 48)
                            c.rectArt(xx.toFloat(), yy.toFloat(), 2f, 2f, led)
                            c.rectArt(xx + 3f, yy.toFloat(), 2f, 2f, argb(56, 60, 76))
                            c.rectArt(xx.toFloat(), yy + 2f, 5f, 1f, argb(46, 50, 64))
                        }
                    }
                }
            }
            OfficeMap.FurnKind.VENDING -> {
                c.shadowArt(0f, 0f, ww, hh)
                c.panelArt(0f, 0f, ww, hh, argb(196, 54, 54), argb(158, 40, 40))
                c.rectArt(2f, 2f, ww - 5, 7f, argb(228, 236, 246))
                paint.color = argb(15, 12, 10); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
                c.drawRect(2f, 2f, ww - 3, 9f, paint)
                val drink = intArrayOf(argb(230, 90, 90), argb(90, 160, 230), argb(240, 210, 90))
                for (i in 0 until 3)
                    c.rectArt(3 + i * 4f, 3f, 3f, 5f, drink[i])
                if (hh >= 48) {
                    c.rectArt(3f, 11f, ww / 2 - 3, hh - 14, argb(110, 26, 26))
                    c.rectArt(ww / 2 + 2, 11f, ww / 2 - 5, hh - 17, argb(40, 44, 58))
                    c.rectArt(ww / 2 + 3, hh - 5, ww / 2 - 7, 1f, argb(240, 200, 60))
                }
            }
            OfficeMap.FurnKind.PLANT -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.rectArt(4f, hh - 6, ww - 9, 4f, argb(154, 84, 54))
                paint.color = argb(15, 12, 10); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
                c.drawRect(4f, hh - 6, ww - 5, hh - 2, paint)
                c.rectArt(5f, hh - 7, ww - 11, 1f, argb(184, 108, 70))
                val pcx = ww / 2; val pcy = hh / 2 - 3
                val blobs = arrayOf(
                    floatArrayOf(-4f, 0f, 4f), floatArrayOf(4f, 0f, 4f),
                    floatArrayOf(0f, -3f, 4f), floatArrayOf(0f, 1f, 3f))
                for (b in blobs)
                    c.ovalArt(pcx + b[0] - b[2], pcy + b[1] - b[2],
                        pcx + b[0] + b[2], pcy + b[1] + b[2], argb(52, 152, 74))
                c.ovalArt(pcx - 2, pcy - 4, pcx + 2, pcy - 1, argb(92, 196, 100))
            }
            OfficeMap.FurnKind.TREE -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                val tcx = ww / 2; val tcy = hh / 2 + 2
                c.rectArt(tcx - 1, tcy - 1, 2f, hh - 4, argb(116, 80, 48))
                paint.color = argb(15, 12, 10); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
                c.drawRect(tcx - 1, tcy - 1, tcx + 1, hh - 2, paint)
                val blobs = arrayOf(
                    floatArrayOf(-5f, -4f, 6f), floatArrayOf(5f, -4f, 6f),
                    floatArrayOf(-3f, -7f, 5f), floatArrayOf(3f, -7f, 5f),
                    floatArrayOf(0f, -9f, 6f), floatArrayOf(0f, -1f, 5f))
                for (b in blobs)
                    c.ovalArt(tcx + b[0] - b[2], tcy + b[1] - b[2],
                        tcx + b[0] + b[2], tcy + b[1] + b[2], argb(48, 144, 64))
                c.ovalArt(tcx - 3, tcy - 8, tcx + 1, tcy - 4, argb(90, 180, 90))
            }
            OfficeMap.FurnKind.FOUNTAIN -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                val fcx = ww / 2; val fcy = hh / 2 + 1
                c.ovalArt(1f, 1f, ww - 2, hh - 3, argb(96, 158, 208))
                paint.color = argb(46, 98, 150); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
                c.drawOval(RectF(1f, 1f, ww - 2, hh - 3), paint)
                c.ovalArt(3f, 3f, ww - 4, hh - 6, argb(142, 204, 244))
                c.rectArt(fcx - 1, fcy - 5, 2f, 10f, argb(126, 166, 216))
                paint.color = argb(46, 98, 150); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
                c.drawRect(fcx - 1, fcy - 5, fcx + 1, fcy + 5, paint)
                c.ovalArt(fcx - 2, fcy - 2, fcx + 2, fcy + 2, argb(190, 230, 250))
                c.rectArt(fcx, 3f, 1.2f, 1.2f, argb(220, 245, 255))
                c.rectArt(fcx + 3, 6f, 1.2f, 1.2f, argb(220, 245, 255))
            }
            OfficeMap.FurnKind.BOARD, OfficeMap.FurnKind.WHITEBOARD -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.panelArt(0f, 0f, ww, hh, argb(62, 72, 94),
                    if (k == OfficeMap.FurnKind.WHITEBOARD) argb(228, 231, 238) else argb(36, 52, 84))
                if (k == OfficeMap.FurnKind.WHITEBOARD) {
                    c.lineArt(3f, 4f, ww - 4, 5f, argb(120, 160, 220), 1f)
                    c.lineArt(3f, 7f, ww - 8, 8f, argb(120, 160, 220), 1f)
                    c.rectArt(3f, 10f, 4f, 2f, argb(220, 90, 90))
                } else {
                    for (j in 0 until 3)
                        c.lineArt(3f, 4f + j * 3f, ww - 4, 4f + j * 3f, argb(140, 190, 240), 1f)
                    c.rectArt(3f, hh - 5, 5f, 2f, argb(240, 200, 80))
                }
            }
            OfficeMap.FurnKind.HOLO -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.panelArt(0f, 0f, ww, hh, argb(34, 84, 116), argb(24, 64, 92))
                c.polyArt(floatArrayOf(cx - 4, 5f, cx + 4, 5f, cx + 2, hh - 4, cx - 2, hh - 4),
                    argb(96, 224, 244))
                c.rectArt(cx - 1, 6f, 2f, hh - 9, argb(176, 244, 255))
                c.ovalArt(cx - 3, 4f, cx + 3, 7f, argb(200, 250, 255))
            }
            OfficeMap.FurnKind.SCREEN -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.panelArt(0f, 0f, ww, hh, DARK, argb(28, 66, 120))
                c.rectArt(2f, 2f, ww - 5, hh - 5, argb(46, 116, 200))
                c.lineArt(3f, 3f, ww - 5, hh - 6, argb(130, 205, 255), 1f)
                c.rectArt(cx - 2, hh - 3, 4f, 2f, argb(60, 60, 74))
            }
            OfficeMap.FurnKind.COFFEE -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.rectArt(3f, hh - 7, ww - 7, 5f, argb(126, 84, 54))
                paint.color = argb(15, 12, 10); paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f
                c.drawRect(3f, hh - 7, ww - 4, hh - 2, paint)
                c.rectArt(4f, hh - 8, ww - 9, 1f, argb(160, 60, 50))
                c.rectArt(2f, hh - 3, ww - 5, 2f, argb(90, 60, 40))
                c.lineArt(5f, hh - 9, 5f, hh - 11, argb(220, 220, 230), 1f)
            }
            OfficeMap.FurnKind.LOCKER -> {
                c.shadowArt(0f, 0f, ww, hh, false)
                c.panelArt(0f, 0f, ww, hh, argb(84, 94, 116), argb(62, 72, 92))
                for (j in 0 until (hh / ART).toInt())
                    c.rectArt(2f, 3 + j * 4f, ww - 5, 1f, argb(46, 56, 76))
                c.rectArt(ww - 4, hh / 2f, 2f, 3f, argb(200, 200, 210))
            }
            else -> { // RUG / NEON handled as decals; nothing else reaches here
                c.rectArt(0f, 0f, ww, hh, argb(255, 0, 255))
            }
        }
    }

    // ------------------------------------------------------------------
    // Kenney character spritesheet
    // ------------------------------------------------------------------

    /** 384x1728 sheet (6x upscale of the 64x288 Kenney source):
     *  6 characters x 3 anim rows (idle, walkA, walkB) stacked vertically,
     *  4 direction columns (left, front, back, right) of 96px cells.
     *  Loaded once from assets by the screen. */
    var sheet: ImageBitmap? = null
    const val CELL = 96

    /** Sheet column for a facing dir (0=S/front 1=E 2=N 3=W). */
    fun agentCol(dir: Int): Int = when (dir) {
        0 -> 1; 1 -> 3; 2 -> 2; else -> 0
    }

    /** Sheet row for a pose: 0=idle, 1/2=walk frames. */
    fun agentRow(pose: OfficeArt.Pose, now: Long, reducedMotion: Boolean): Int {
        if (pose == OfficeArt.Pose.WALK_A) return if (reducedMotion) 0 else 1
        if (pose == OfficeArt.Pose.WALK_B) return if (reducedMotion) 0 else 2
        return 0
    }

    /** Archetype → Kenney character index (GENERIC cycles by agent id). */
    fun charIndex(arch: Archetype, agentId: Long): Int = when (arch) {
        Archetype.GEMINI -> 0
        Archetype.OPENCODE -> 1
        Archetype.DEVIN -> 2
        Archetype.GROQ -> 3
        Archetype.KILO -> 4
        Archetype.HERMES -> 5
        Archetype.GENERIC -> (agentId % 6).toInt()
    }
}
