package com.nexus.studio.office

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Office 4.3 — true isometric (2:1 dimetric) renderer. The tile map is
 * baked once into a supersampled-free world-space bitmap: every floor
 * tile is a diamond, walls are extruded prisms (top + two camera-facing
 * sides), and furniture is prerendered as an isometric box per piece so
 * the per-frame pass can y-sort it against agents. Agents stay billboard
 * sprites — the classic iso look.
 *
 * World space = bitmap pixels. Projection: screenX = (u-v)*HW + OX,
 * screenY = (u+v)*HH + OY - z, where (u,v) are continuous tile coords and
 * z is height in px upward. Tile (x,y) spans u∈[x,x+1], v∈[y,y+1]; its
 * diamond corners are (x,y) top, (x+1,y) right, (x+1,y+1) bottom,
 * (x,y+1) left.
 */
object IsoArt {

    const val HW = 24f                    // px — half tile width
    const val HH = 12f                    // px — half tile height (2:1 iso)
    const val MX = 10f                    // side margin
    const val WALL_H = 30f                // exterior wall height (px)
    const val CURB_H = 11f                // interior partition height (px)
    const val MY = 46f                    // top margin (wall headroom + labels)
    private val OX = OfficeMap.H * HW + MX
    private val OY = MY

    val MAP_W = ((OfficeMap.W + OfficeMap.H) * HW + MX * 2).toInt()
    val MAP_H = ((OfficeMap.W + OfficeMap.H) * HH + MY + MX).toInt()

    /** Agent sprite draw size (world px) — ~2 diamond heights. */
    const val AGENT_SIZE = 68f

    // ------------------------------------------------------------------
    // projection
    // ------------------------------------------------------------------

    /** Screen x for continuous tile coords (u,v) at height z. */
    fun X(u: Float, v: Float, z: Float = 0f) = (u - v) * HW + OX
    /** Screen y for continuous tile coords (u,v) at height z. */
    fun Y(u: Float, v: Float, z: Float = 0f) = (u + v) * HH + OY - z

    /** Agent foot anchor (bottom-center of sprite) for interpolated
     *  tile-space coords (already tile-center based, ~x+0.5). */
    fun footX(rx: Float, ry: Float) = X(rx, ry + 0.32f)
    fun footY(rx: Float, ry: Float) = Y(rx, ry + 0.32f)

    /** World px → continuous tile coords (for hit-testing). */
    fun worldToTile(wx: Float, wy: Float): Pair<Float, Float> {
        val a = (wx - OX) / HW
        val b = (wy - OY) / HH
        return ((a + b) / 2f) to ((b - a) / 2f)
    }

    /** Prism height per furniture kind (px). */
    fun heightOf(f: OfficeMap.Furniture): Float = when (f.kind) {
        OfficeMap.FurnKind.TREE -> 46f
        OfficeMap.FurnKind.SHELF, OfficeMap.FurnKind.LOCKER,
        OfficeMap.FurnKind.VENDING -> 30f
        OfficeMap.FurnKind.BOARD, OfficeMap.FurnKind.WHITEBOARD,
        OfficeMap.FurnKind.SERVER -> 26f
        OfficeMap.FurnKind.HOLO -> 34f
        OfficeMap.FurnKind.SCREEN -> 20f
        OfficeMap.FurnKind.SOFA, OfficeMap.FurnKind.TABLE,
        OfficeMap.FurnKind.DESK, OfficeMap.FurnKind.FOUNTAIN -> 14f
        OfficeMap.FurnKind.PLANT -> 18f
        OfficeMap.FurnKind.CHAIR -> 10f
        OfficeMap.FurnKind.COFFEE -> 16f
        else -> 0f
    }

    /** Screen pos of a point above a furniture footprint center. */
    fun topPoint(f: OfficeMap.Furniture): Pair<Float, Float> {
        val u = f.x + f.w / 2f; val v = f.y + f.h / 2f
        val z = heightOf(f)
        return X(u, v, z) to Y(u, v, z)
    }

    /** Depth key for y-sorting: screen y of the footprint's deepest corner. */
    fun depthOf(f: OfficeMap.Furniture) = Y(f.x + f.w.toFloat(), f.y + f.h.toFloat())

    // ------------------------------------------------------------------
    // palette helpers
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
    private fun blend(c: Int, toward: Int, t: Float): Int {
        fun ch(sh: Int): Int {
            val a = (c shr sh) and 0xFF; val b = (toward shr sh) and 0xFF
            return (a + (b - a) * t).toInt().coerceIn(0, 255)
        }
        return 0xFF000000.toInt() or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    /** Deterministic per-tile hash 0..n-1 (stable decor, no Random). */
    private fun h2(x: Int, y: Int, s: Int): Int {
        var h = x * 374761393 + y * 668265263 + s * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return (h xor (h ushr 16)) and 0x7fffffff
    }

    // ------------------------------------------------------------------
    // canvas helpers (world px)
    // ------------------------------------------------------------------

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun Canvas.poly(pts: FloatArray, c: Int) {
        val p = Path()
        p.moveTo(pts[0], pts[1])
        var i = 2
        while (i + 1 < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
        p.close()
        paint.color = c; paint.style = Paint.Style.FILL
        drawPath(p, paint)
    }
    private fun Canvas.polyStroke(pts: FloatArray, c: Int, w: Float = 1f) {
        val p = Path()
        p.moveTo(pts[0], pts[1])
        var i = 2
        while (i + 1 < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
        p.close()
        paint.color = c; paint.style = Paint.Style.STROKE; paint.strokeWidth = w
        drawPath(p, paint)
    }
    private fun Canvas.circle(cx: Float, cy: Float, r: Float, c: Int) {
        paint.color = c; paint.style = Paint.Style.FILL
        drawCircle(cx, cy, r, paint)
    }
    private fun Canvas.line(x0: Float, y0: Float, x1: Float, y1: Float, c: Int, w: Float = 1f) {
        paint.color = c; paint.style = Paint.Style.STROKE; paint.strokeWidth = w
        drawLine(x0, y0, x1, y1, paint)
    }
    private fun Canvas.oval(l: Float, t: Float, r: Float, b: Float, c: Int) {
        paint.color = c; paint.style = Paint.Style.FILL
        drawOval(RectF(l, t, r, b), paint)
    }

    /** Diamond of tile rect [u0,u1]×[v0,v1] at height z → 8 coords. */
    private fun dia(u0: Float, v0: Float, u1: Float, v1: Float, z: Float): FloatArray =
        floatArrayOf(
            X(u0, v0, z), Y(u0, v0, z),
            X(u1, v0, z), Y(u1, v0, z),
            X(u1, v1, z), Y(u1, v1, z),
            X(u0, v1, z), Y(u0, v1, z))

    /** Vertical face on the +v side (front-bottom edge) between heights. */
    private fun faceV(c: Canvas, u0: Float, u1: Float, v: Float,
                      z0: Float, z1: Float, col: Int) {
        c.poly(floatArrayOf(
            X(u0, v, z0), Y(u0, v, z0),
            X(u1, v, z0), Y(u1, v, z0),
            X(u1, v, z1), Y(u1, v, z1),
            X(u0, v, z1), Y(u0, v, z1)), col)
    }
    /** Vertical face on the +u side (right-bottom edge) between heights. */
    private fun faceU(c: Canvas, u: Float, v0: Float, v1: Float,
                      z0: Float, z1: Float, col: Int) {
        c.poly(floatArrayOf(
            X(u, v0, z0), Y(u, v0, z0),
            X(u, v1, z0), Y(u, v1, z0),
            X(u, v1, z1), Y(u, v1, z1),
            X(u, v0, z1), Y(u, v0, z1)), col)
    }
    /** Flat quad on a horizontal plane at height z (floor decal/detail). */
    private fun flat(c: Canvas, u0: Float, v0: Float, u1: Float, v1: Float,
                     z: Float, col: Int) {
        c.poly(dia(u0, v0, u1, v1, z), col)
    }
    /** Upright quad lying ON the +v face plane (screens, doors, labels). */
    private fun panelV(c: Canvas, u0: Float, u1: Float, v: Float,
                       z0: Float, z1: Float, col: Int) {
        faceV(c, u0, u1, v + 0.02f, z0, z1, col)
    }
    /** Upright quad lying ON the +u face plane. */
    private fun panelU(c: Canvas, u: Float, v0: Float, v1: Float,
                       z0: Float, z1: Float, col: Int) {
        faceU(c, u + 0.02f, v0, v1, z0, z1, col)
    }

    // ------------------------------------------------------------------
    // materials
    // ------------------------------------------------------------------

    private val VOID_A = argb(13, 17, 26)
    private val VOID_B = argb(10, 13, 20)
    private val CORRIDOR_FLOOR = 0xFF0C1322.toInt()
    private val CORRIDOR_ALT = 0xFF101A2E.toInt()

    private fun materialOf(roomId: String): String = when (roomId) {
        "garden" -> "grass"
        else -> "ceramic"
    }

    // ------------------------------------------------------------------
    // floor tiles
    // ------------------------------------------------------------------

    private fun roomOfTile(x: Int, y: Int): OfficeMap.Room? =
        OfficeMap.roomAt(x, y) ?: if (OfficeMap.isPlaza(x, y))
            OfficeMap.room("plaza") else null

    private fun drawFloorTile(c: Canvas, x: Int, y: Int, t: Int) {
        val u = x.toFloat(); val v = y.toFloat()
        if (t == OfficeMap.VOID) {
            val col = if ((x + y) % 2 == 0) VOID_A else VOID_B
            c.poly(dia(u, v, u + 1, v + 1, 0f), col)
            // sparse ground noise
            repeat(3) {
                val gu = u + 0.15f + (h2(x, y, it) % 70) / 100f
                val gv = v + 0.15f + (h2(x, y, it + 30) % 70) / 100f
                c.circle(X(gu, gv), Y(gu, gv), 1.1f, shade(col, 0.7f))
            }
            return
        }
        if (t == OfficeMap.DOOR) {
            val room = roomOfTile(x, y)
            val base = room?.floor ?: CORRIDOR_FLOOR
            c.poly(dia(u, v, u + 1, v + 1, 0f), base)
            // threshold frame: darker diamond inset + cyan marker
            c.polyStroke(dia(u + 0.08f, v + 0.08f, u + 0.92f, v + 0.92f, 0f),
                argb(30, 22, 14), 1.4f)
            c.circle(X(u + 0.5f, v + 0.5f), Y(u + 0.5f, v + 0.5f), 1.6f,
                argb(90, 220, 250))
            return
        }
        val room = roomOfTile(x, y)
        val base = room?.floor ?: CORRIDOR_FLOOR
        val alt = room?.floorAlt ?: CORRIDOR_ALT
        val accent = room?.accent ?: 0xFF7DD3FC.toInt()
        val col = if ((x + y) % 2 == 0) base else blend(base, alt, 0.6f)
        c.poly(dia(u, v, u + 1, v + 1, 0f), col)
        val dark = shade(col, 0.72f)
        // inner edge shadow so tiles read as separate pavers
        c.polyStroke(dia(u + 0.04f, v + 0.04f, u + 0.96f, v + 0.96f, 0f),
            Color.argb(70, 0, 0, 0), 0.8f)
        val rid = room?.id ?: "plaza"
        if (materialOf(rid) == "grass") {
            // lawn blades + occasional accent bloom
            repeat(3) {
                val gu = u + 0.2f + (h2(x, y, it + 5) % 60) / 100f
                val gv = v + 0.2f + (h2(x, y, it + 45) % 60) / 100f
                val bx = X(gu, gv); val by = Y(gu, gv)
                c.line(bx, by, bx - 1.5f, by - 3.5f, dark, 1f)
            }
            if (h2(x, y, 91) % 15 == 0)
                c.circle(X(u + 0.5f, v + 0.5f) + 2, Y(u + 0.5f, v + 0.5f) - 2,
                    1.4f, accent)
        } else {
            // wood plank seams running along the u axis (two per tile)
            if (rid != "display") {
                val seam = shade(col, 0.62f)
                for (k in 1..2) {
                    val vv = v + k * 0.33f
                    val px0 = X(u, vv); val py0 = Y(u, vv)
                    val px1 = X(u + 1, vv); val py1 = Y(u + 1, vv)
                    c.line(px0, py0, px1, py1, Color.argb(90, 0, 0, 0), 0.9f)
                }
                // sparse grain dot
                if (h2(x, y, 62) % 6 == 0) {
                    val gu = u + 0.3f + (h2(x, y, 63) % 40) / 100f
                    val gv = v + 0.3f + (h2(x, y, 64) % 40) / 100f
                    c.circle(X(gu, gv), Y(gu, gv), 0.9f, seam)
                }
            } else {
                // display gallery: glossy dark tiles + accent glint
                if (h2(x, y, 7) % 4 == 0)
                    c.circle(X(u + 0.5f, v + 0.5f), Y(u + 0.5f, v + 0.5f),
                        1.5f, blend(accent, 0xFFFFFFFF.toInt(), 0.3f))
            }
        }
        // rare accent inlay corner tick
        if (h2(x, y, 5) % 9 == 0) {
            val a = (accent and 0x00FFFFFF) or (100 shl 24)
            val bx = X(u + 0.8f, v + 0.8f); val by = Y(u + 0.8f, v + 0.8f)
            c.poly(floatArrayOf(bx, by - 1.5f, bx + 1.5f, by, bx, by + 1.5f,
                bx - 1.5f, by), a)
        }
    }

    // ------------------------------------------------------------------
    // walls (extruded prisms)
    // ------------------------------------------------------------------

    private fun isWall(x: Int, y: Int) =
        OfficeMap.inBounds(x, y) && OfficeMap.tile[OfficeMap.idx(x, y)] == OfficeMap.WALL

    private fun drawWall(c: Canvas, x: Int, y: Int) {
        val u = x.toFloat(); val v = y.toFloat()
        // tall wall on the building edge (void or garden outside);
        // low curb for partitions between interior rooms
        val exterior = listOf(x to y - 1, x to y + 1, x - 1 to y, x + 1 to y)
            .any { (nx, ny) ->
                !OfficeMap.inBounds(nx, ny) ||
                    OfficeMap.tile[OfficeMap.idx(nx, ny)] == OfficeMap.VOID ||
                    OfficeMap.roomAt(nx, ny)?.id == "garden"
            }
        val h = if (exterior) WALL_H else CURB_H
        // side faces first (they hang below the top)
        if (!isWall(x + 1, y)) {           // +u face visible
            val col = if (exterior) argb(38, 47, 66) else argb(52, 62, 84)
            faceU(c, u + 1f, v, v + 1f, 0f, h, col)
            // top edge highlight
            faceU(c, u + 1.001f, v, v + 1f, h - 1.4f, h, lit(col, 0.35f))
        }
        if (!isWall(x, y + 1)) {           // +v face visible
            val col = if (exterior) argb(30, 37, 52) else argb(42, 50, 70)
            faceV(c, u, u + 1f, v + 1f, 0f, h, col)
            faceV(c, u, u + 1f, v + 1.001f, h - 1.4f, h, lit(col, 0.35f))
        }
        // roof / curb top
        val top = if (exterior) argb(58, 70, 96) else argb(74, 88, 118)
        c.poly(dia(u, v, u + 1, v + 1, h), top)
        // parapet rim light on the two front top edges
        c.line(X(u + 1, v, h), Y(u + 1, v, h), X(u + 1, v + 1, h), Y(u + 1, v + 1, h),
            argb(80, 200, 240), 1.2f)
        c.line(X(u, v + 1, h), Y(u, v + 1, h), X(u + 1, v + 1, h), Y(u + 1, v + 1, h),
            argb(80, 200, 240), 1.2f)
        if (!exterior) {
            // curb cap stripe
            c.polyStroke(dia(u + 0.06f, v + 0.06f, u + 0.94f, v + 0.94f, h),
                argb(120, 220, 250), 0.8f)
        } else {
            // roof panel seams
            c.polyStroke(dia(u + 0.1f, v + 0.1f, u + 0.9f, v + 0.9f, h),
                shade(top, 0.75f), 0.8f)
            // cyan edge light along the roof rim — night-ops signature
            c.line(X(u, v, h), Y(u, v, h), X(u + 1, v, h), Y(u + 1, v, h),
                argb(80, 210, 250), 1f)
        }
        // base shadow on floor in front of the wall faces
        if (!isWall(x, y + 1))
            c.poly(floatArrayOf(
                X(u, v + 1), Y(u, v + 1), X(u + 1, v + 1), Y(u + 1, v + 1),
                X(u + 1.15f, v + 1.3f), Y(u + 1.15f, v + 1.3f),
                X(u - 0.15f, v + 1.3f), Y(u - 0.15f, v + 1.3f)),
                Color.argb(60, 0, 0, 0))
    }

    // ------------------------------------------------------------------
    // floor decals (rugs, neon) — baked into base map
    // ------------------------------------------------------------------

    private fun drawDecal(c: Canvas, f: OfficeMap.Furniture) {
        val u0 = f.x.toFloat(); val v0 = f.y.toFloat()
        val u1 = u0 + f.w; val v1 = v0 + f.h
        if (f.kind == OfficeMap.FurnKind.RUG) {
            flat(c, u0 + 0.1f, v0 + 0.1f, u1 - 0.1f, v1 - 0.1f, 0f, argb(70, 52, 105))
            flat(c, u0 + 0.22f, v0 + 0.22f, u1 - 0.22f, v1 - 0.22f, 0.5f, argb(102, 78, 150))
            c.polyStroke(dia(u0 + 0.3f, v0 + 0.3f, u1 - 0.3f, v1 - 0.3f, 0.5f),
                argb(150, 210, 245), 0.9f)
        } else if (f.kind == OfficeMap.FurnKind.NEON) {
            val acc = OfficeMap.room(f.room)?.accent ?: 0xFF7DD3FC.toInt()
            // dim under-glow strip + bright core along the footprint center
            val horizontal = f.w >= f.h
            if (horizontal) {
                val vv = (v0 + v1) / 2f
                flat(c, u0 + 0.1f, vv - 0.16f, u1 - 0.1f, vv + 0.16f, 0.4f,
                    Color.argb(50, Color.red(acc), Color.green(acc), Color.blue(acc)))
                c.line(X(u0 + 0.2f, vv), Y(u0 + 0.2f, vv),
                    X(u1 - 0.2f, vv), Y(u1 - 0.2f, vv), acc, 2.4f)
                c.line(X(u0 + 0.2f, vv), Y(u0 + 0.2f, vv),
                    X(u1 - 0.2f, vv), Y(u1 - 0.2f, vv), 0xFFFFFFFF.toInt(), 0.9f)
            } else {
                val uu = (u0 + u1) / 2f
                flat(c, uu - 0.16f, v0 + 0.1f, uu + 0.16f, v1 - 0.1f, 0.4f,
                    Color.argb(50, Color.red(acc), Color.green(acc), Color.blue(acc)))
                c.line(X(uu, v0 + 0.2f), Y(uu, v0 + 0.2f),
                    X(uu, v1 - 0.2f), Y(uu, v1 - 0.2f), acc, 2.4f)
                c.line(X(uu, v0 + 0.2f), Y(uu, v0 + 0.2f),
                    X(uu, v1 - 0.2f), Y(uu, v1 - 0.2f), 0xFFFFFFFF.toInt(), 0.9f)
            }
        }
    }

    /** Warm/cool light pools baked under furniture — night-ops signature. */
    private fun drawLightPools(c: Canvas) {
        val pp = Paint(Paint.ANTI_ALIAS_FLAG)
        for (f in OfficeMap.furniture) {
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON ||
                f.kind == OfficeMap.FurnKind.PLANT || f.kind == OfficeMap.FurnKind.TREE ||
                f.kind == OfficeMap.FurnKind.FOUNTAIN) continue
            val tech = f.room == "server" || f.room == "display" || f.room == "obs"
            val mid = if (tech) Color.argb(60, 96, 205, 255)
                      else Color.argb(52, 255, 182, 92)
            val cu = f.x + f.w / 2f; val cv = f.y + f.h / 2f
            val cx = X(cu, cv); val cy = Y(cu, cv)
            val r = maxOf(f.w, f.h) * HW * 0.85f
            pp.shader = RadialGradient(cx, cy, r,
                intArrayOf(mid, Color.argb(0, 0, 0, 0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            c.drawOval(RectF(cx - r, cy - r * 0.5f, cx + r, cy + r * 0.5f), pp)
        }
        pp.shader = null
    }

    // ------------------------------------------------------------------
    // static map bake
    // ------------------------------------------------------------------

    /** Base map: floor diamonds → light pools → decals → wall prisms.
     *  Furniture/agents draw per-frame for real y-sorting. */
    fun renderMap(): ImageBitmap {
        val bmp = Bitmap.createBitmap(MAP_W, MAP_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(argb(7, 9, 14))
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
            val t = OfficeMap.tile[OfficeMap.idx(x, y)]
            if (t == OfficeMap.WALL) continue
            drawFloorTile(c, x, y, t)
        }
        drawLightPools(c)
        for (f in OfficeMap.furniture)
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON)
                drawDecal(c, f)
        // walls: far (small u+v) first so nearer prisms overlap correctly
        val walls = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W)
            if (OfficeMap.tile[OfficeMap.idx(x, y)] == OfficeMap.WALL) walls += x to y
        walls.sortBy { it.first + it.second }
        for ((x, y) in walls) drawWall(c, x, y)
        return bmp.asImageBitmap()
    }

    /** Mini-map: base + all furniture baked in (no agents). */
    fun renderMapFull(): ImageBitmap {
        val bmp = Bitmap.createBitmap(MAP_W, MAP_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(argb(7, 9, 14))
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
            val t = OfficeMap.tile[OfficeMap.idx(x, y)]
            if (t == OfficeMap.WALL) continue
            drawFloorTile(c, x, y, t)
        }
        drawLightPools(c)
        for (f in OfficeMap.furniture)
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON)
                drawDecal(c, f)
        val walls = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W)
            if (OfficeMap.tile[OfficeMap.idx(x, y)] == OfficeMap.WALL) walls += x to y
        walls.sortBy { it.first + it.second }
        for ((x, y) in walls) drawWall(c, x, y)
        for (f in OfficeMap.furniture.sortedBy { depthOf(it) }) {
            if (f.kind == OfficeMap.FurnKind.RUG || f.kind == OfficeMap.FurnKind.NEON) continue
            val (img, org) = furnitureBitmap(f)
            c.drawBitmap(img.asAndroidBitmap(),
                org.x, org.y, null)
        }
        return bmp.asImageBitmap()
    }

    // ------------------------------------------------------------------
    // furniture sprites (prerendered iso prisms)
    // ------------------------------------------------------------------

    private data class FurnSprite(val img: ImageBitmap, val origin: Offset)
    private val furnCache = HashMap<String, FurnSprite>()

    /** Isometric prism sprite + world-px draw origin (top-left). */
    fun furnitureBitmap(f: OfficeMap.Furniture): Pair<ImageBitmap, Offset> {
        val key = "${f.kind}|${f.x}|${f.y}|${f.w}|${f.h}|${f.variant}|${f.room}"
        furnCache[key]?.let { return it.img to it.origin }
        val h = heightOf(f)
        val xs = floatArrayOf(
            X(f.x.toFloat(), f.y.toFloat()),
            X(f.x + f.w.toFloat(), f.y.toFloat()),
            X(f.x + f.w.toFloat(), f.y + f.h.toFloat()),
            X(f.x.toFloat(), f.y + f.h.toFloat()))
        val ys = floatArrayOf(
            Y(f.x.toFloat(), f.y.toFloat()),
            Y(f.x + f.w.toFloat(), f.y.toFloat()),
            Y(f.x + f.w.toFloat(), f.y + f.h.toFloat()),
            Y(f.x.toFloat(), f.y + f.h.toFloat()))
        val minX = xs.min(); val maxX = xs.max()
        val minY = ys.min() - h - 22f; val maxY = ys.max() + 4f
        val m = 8f
        val bw = (maxX - minX + m * 2).toInt().coerceAtLeast(4)
        val bh = (maxY - minY + m * 2).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(m - minX, m - minY)
        drawFurn(c, f)
        val img = bmp.asImageBitmap()
        val org = Offset(minX - m, minY - m)
        furnCache[key] = FurnSprite(img, org)
        return img to org
    }

    // ---- iso furniture art ----

    private val WOOD = argb(148, 110, 70)
    private val WOODD = argb(104, 74, 48)
    private val METAL = argb(74, 86, 104)
    private val DARK = argb(38, 44, 58)

    /** Draw one furniture piece as an iso prism + details, in world coords. */
    private fun drawFurn(c: Canvas, f: OfficeMap.Furniture) {
        val u0 = f.x.toFloat(); val v0 = f.y.toFloat()
        val u1 = u0 + f.w; val v1 = v0 + f.h
        val h = heightOf(f)
        if (h <= 0f) return
        val (top, right, front) = furnColors(f)
        // contact shadow on the floor under the footprint
        c.poly(floatArrayOf(
            X(u0, v0), Y(u0, v0), X(u1, v0), Y(u1, v0),
            X(u1 + 0.2f, v1 + 0.2f), Y(u1 + 0.2f, v1 + 0.2f),
            X(u0 - 0.2f, v1 + 0.2f), Y(u0 - 0.2f, v1 + 0.2f)),
            Color.argb(70, 0, 0, 0))
        // +u side face, +v side face, then top
        faceU(c, u1, v0, v1, 0f, h, right)
        faceV(c, u0, u1, v1, 0f, h, front)
        c.poly(dia(u0, v0, u1, v1, h), top)
        // top edge sheen
        c.line(X(u0, v0, h), Y(u0, v0, h), X(u1, v0, h), Y(u1, v0, h),
            Color.argb(60, 255, 240, 210), 1f)
        drawFurnDetails(c, f, u0, v0, u1, v1, h, top)
    }

    private fun furnColors(f: OfficeMap.Furniture): Triple<Int, Int, Int> {
        val base = when (f.kind) {
            OfficeMap.FurnKind.DESK -> WOOD
            OfficeMap.FurnKind.CHAIR -> argb(66, 72, 92)
            OfficeMap.FurnKind.SOFA -> argb(104, 90, 132)
            OfficeMap.FurnKind.TABLE -> WOOD
            OfficeMap.FurnKind.SHELF -> argb(110, 80, 52)
            OfficeMap.FurnKind.SERVER -> argb(30, 35, 48)
            OfficeMap.FurnKind.VENDING -> argb(198, 58, 54)
            OfficeMap.FurnKind.PLANT -> argb(150, 92, 60)
            OfficeMap.FurnKind.TREE -> argb(110, 76, 46)
            OfficeMap.FurnKind.FOUNTAIN -> argb(104, 138, 172)
            OfficeMap.FurnKind.BOARD, OfficeMap.FurnKind.WHITEBOARD ->
                argb(58, 68, 92)
            OfficeMap.FurnKind.SCREEN -> DARK
            OfficeMap.FurnKind.HOLO -> argb(40, 96, 128)
            OfficeMap.FurnKind.LOCKER -> argb(84, 96, 120)
            OfficeMap.FurnKind.COFFEE -> argb(120, 80, 52)
            else -> METAL
        }
        return Triple(lit(base, 0.28f), shade(base, 0.82f), shade(base, 0.6f))
    }

    /** Kind-specific details drawn on/above the prism. */
    private fun drawFurnDetails(c: Canvas, f: OfficeMap.Furniture,
                                 u0: Float, v0: Float, u1: Float, v1: Float,
                                 h: Float, top: Int) {
        val cu = (u0 + u1) / 2f; val cv = (v0 + v1) / 2f
        when (f.kind) {
            OfficeMap.FurnKind.DESK -> {
                // monitor(s) standing on the back edge of the desktop
                val n = f.variant.coerceIn(1, 3)
                for (i in 0 until n) {
                    val mu = u0 + (i + 0.5f) * (u1 - u0) / n
                    val mv = v0 + (v1 - v0) * 0.3f
                    // stand
                    c.poly(floatArrayOf(
                        X(mu - 0.18f, mv, h), Y(mu - 0.18f, mv, h),
                        X(mu + 0.18f, mv, h), Y(mu + 0.18f, mv, h),
                        X(mu + 0.18f, mv, h + 7f), Y(mu + 0.18f, mv, h + 7f),
                        X(mu - 0.18f, mv, h + 7f), Y(mu - 0.18f, mv, h + 7f)),
                        DARK)
                    // screen face (camera side)
                    panelV(c, mu - 0.3f, mu + 0.3f, mv + 0.12f, h + 7f, h + 15f,
                        argb(40, 90, 160))
                    panelV(c, mu - 0.26f, mu + 0.26f, mv + 0.13f, h + 8.5f, h + 13.5f,
                        argb(90, 200, 255))
                }
                // keyboard strip
                flat(c, cu - 0.5f, cv - 0.1f, cu + 0.5f, cv + 0.28f, h + 0.5f,
                    argb(52, 58, 74))
            }
            OfficeMap.FurnKind.CHAIR -> {
                // backrest rising behind the seat (north edge)
                faceV(c, u0 + 0.15f, u1 - 0.15f, v0 + 0.12f, h, h + 9f,
                    shade(top, 0.7f))
                flat(c, u0 + 0.2f, v0 + 0.25f, u1 - 0.2f, v1 - 0.15f, h + 0.5f,
                    shade(top, 0.85f))
            }
            OfficeMap.FurnKind.SOFA -> {
                // backrest along the north edge + arm hints
                faceV(c, u0 + 0.08f, u1 - 0.08f, v0 + 0.14f, h, h + 8f,
                    shade(top, 0.72f))
                faceU(c, u1 - 0.16f, v0 + 0.2f, v1 - 0.2f, h, h + 5f,
                    shade(top, 0.66f))
                faceU(c, u0 + 0.02f, v0 + 0.2f, v1 - 0.2f, h, h + 5f,
                    shade(top, 0.66f))
                // cushion seams
                val n = maxOf(1, f.w - 1)
                for (i in 1 until n)
                    c.line(X(u0 + i * (u1 - u0) / n.toFloat(), v0 + 0.3f, h),
                        Y(u0 + i * (u1 - u0) / n.toFloat(), v0 + 0.3f, h),
                        X(u0 + i * (u1 - u0) / n.toFloat(), v1 - 0.3f, h),
                        Y(u0 + i * (u1 - u0) / n.toFloat(), v1 - 0.3f, h),
                        shade(top, 0.55f), 0.8f)
            }
            OfficeMap.FurnKind.TABLE -> {
                // center runner down the middle
                flat(c, cu - 0.18f, v0 + 0.15f, cu + 0.18f, v1 - 0.15f, h + 0.5f,
                    argb(196, 60, 60))
            }
            OfficeMap.FurnKind.SHELF -> {
                // shelf boards on the front (+v) face + book tops
                var z = 5f
                while (z < h - 2) {
                    faceV(c, u0 + 0.06f, u1 - 0.06f, v1 + 0.01f, z, z + 1.4f,
                        shade(top, 0.55f))
                    z += 7f
                }
                var bx = u0 + 0.15f
                val bookCols = intArrayOf(argb(210, 70, 70), argb(70, 150, 220),
                    argb(245, 205, 70), argb(100, 205, 100), argb(220, 140, 220))
                var bi = 0
                while (bx < u1 - 0.4f) {
                    flat(c, bx, v0 + 0.1f, bx + 0.22f, v1 - 0.35f, h + 0.4f,
                        bookCols[bi % 5])
                    bx += 0.3f; bi++
                }
            }
            OfficeMap.FurnKind.SERVER -> {
                // LED dots baked on the +v face; per-frame blink adds motion
                var r = 0
                while (r < 3) {
                    var col = 0
                    while (col < maxOf(1, f.w * 2)) {
                        val uu = u0 + 0.2f + col * 0.38f
                        val zz = 4f + r * 8f
                        panelV(c, uu, uu + 0.16f, v1, zz, zz + 1.2f,
                            if ((r + col) % 3 == 0) argb(50, 220, 110)
                            else argb(240, 170, 60))
                        col++
                    }
                    r++
                }
            }
            OfficeMap.FurnKind.VENDING -> {
                // glass front: lit upper + dark lower on +v face
                panelV(c, u0 + 0.08f, u1 - 0.08f, v1, h * 0.45f, h - 2f,
                    argb(226, 234, 244))
                panelV(c, u0 + 0.08f, u1 - 0.08f, v1, 3f, h * 0.45f,
                    argb(120, 30, 28))
                // drink silhouettes
                var dx = u0 + 0.18f
                val drink = intArrayOf(argb(230, 90, 90), argb(90, 160, 230),
                    argb(240, 210, 90))
                var di = 0
                while (dx < u1 - 0.4f) {
                    panelV(c, dx, dx + 0.18f, v1 + 0.01f, h * 0.5f, h * 0.75f,
                        drink[di % 3])
                    dx += 0.26f; di++
                }
            }
            OfficeMap.FurnKind.PLANT -> {
                // foliage blobs rising from the pot
                val bx = X(cu, cv, h); val by = Y(cu, cv, h)
                c.oval(bx - 7, by - 12, bx + 7, by + 2, argb(52, 152, 74))
                c.oval(bx - 4, by - 16, bx + 5, by - 4, argb(90, 196, 100))
                c.oval(bx - 9, by - 8, bx - 1, by + 3, argb(40, 120, 60))
                c.oval(bx + 2, by - 9, bx + 10, by + 2, argb(40, 120, 60))
            }
            OfficeMap.FurnKind.TREE -> {
                // trunk + layered canopy
                faceV(c, cu - 0.12f, cu + 0.12f, cv, 0f, h * 0.45f,
                    argb(96, 66, 40))
                val bx = X(cu, cv, h * 0.5f); val by = Y(cu, cv, h * 0.5f)
                val blobs = arrayOf(
                    floatArrayOf(-8f, -6f, 9f), floatArrayOf(8f, -6f, 9f),
                    floatArrayOf(-4f, -12f, 9f), floatArrayOf(5f, -12f, 9f),
                    floatArrayOf(0f, -16f, 10f))
                for (b in blobs)
                    c.oval(bx + b[0] - b[2], by + b[1] - b[2] * 0.7f,
                        bx + b[0] + b[2], by + b[1] + b[2] * 0.7f,
                        argb(46, 138, 62))
                c.oval(bx - 5, by - 14, bx + 1, by - 6, argb(88, 178, 92))
            }
            OfficeMap.FurnKind.FOUNTAIN -> {
                // basin: ellipse rim + water + center spire
                val bx = X(cu, cv, h * 0.55f); val by = Y(cu, cv, h * 0.55f)
                val rx = (u1 - u0 + v1 - v0) * HW * 0.42f
                c.oval(bx - rx, by - rx * 0.5f, bx + rx, by + rx * 0.5f,
                    argb(96, 160, 205))
                c.oval(bx - rx * 0.8f, by - rx * 0.4f, bx + rx * 0.8f,
                    by + rx * 0.28f, argb(140, 205, 240))
                faceV(c, cu - 0.1f, cu + 0.1f, cv, h * 0.55f, h, argb(120, 160, 200))
                c.circle(bx, by - 3f, 2.2f, argb(220, 245, 255))
            }
            OfficeMap.FurnKind.BOARD, OfficeMap.FurnKind.WHITEBOARD -> {
                // screen content on the +v face
                val isBoard = f.kind == OfficeMap.FurnKind.BOARD
                panelV(c, u0 + 0.1f, u1 - 0.1f, v1, 4f, h - 3f,
                    if (isBoard) argb(30, 48, 84) else argb(226, 230, 238))
                var li = 0
                while (li < 3) {
                    val zz = 7f + li * 6f
                    panelV(c, u0 + 0.2f, u1 - (0.3f + li * 0.2f), v1 + 0.02f,
                        zz, zz + 1.6f,
                        if (isBoard) argb(130, 185, 240) else argb(140, 165, 205))
                    li++
                }
                if (isBoard)
                    panelV(c, u0 + 0.2f, u0 + 0.5f, v1 + 0.02f, 3f, 5f,
                        argb(245, 205, 80))
                // status light on top
                c.circle(X(cu, cv, h + 1f), Y(cu, cv, h + 1f), 1.8f,
                    argb(70, 230, 140))
            }
            OfficeMap.FurnKind.SCREEN -> {
                // monitor: stand + glowing panel facing camera
                faceV(c, cu - 0.1f, cu + 0.1f, cv, 0f, 4f, DARK)
                panelV(c, u0 + 0.12f, u1 - 0.12f, v1, 4f, h - 1f,
                    argb(36, 80, 150))
                panelV(c, u0 + 0.18f, u1 - 0.18f, v1 + 0.01f, 6f, h - 5f,
                    argb(80, 180, 240))
            }
            OfficeMap.FurnKind.HOLO -> {
                // translucent beam column + bright core
                val uA = u0 + 0.2f; val uB = u1 - 0.2f
                val vA = v0 + 0.2f; val vB = v1 - 0.2f
                c.poly(dia(uA, vA, uB, vB, 0f), Color.argb(60, 90, 220, 250))
                c.poly(dia(uA + 0.08f, vA + 0.08f, uB - 0.08f, vB - 0.08f, 0f),
                    Color.argb(110, 160, 240, 255))
                c.poly(dia(uA, vA, uB, vB, h * 0.7f),
                    Color.argb(40, 120, 235, 255))
                c.circle(X(cu, cv, h * 0.7f + 4f), Y(cu, cv, h * 0.7f + 4f),
                    3f, argb(210, 250, 255))
            }
            OfficeMap.FurnKind.LOCKER -> {
                // door seams + vents + handle on +v face
                val n = maxOf(1, f.h)
                for (i in 1 until n) {
                    val vv = v0 + i * (v1 - v0) / n.toFloat()
                    c.line(X(u0 + 0.08f, vv), Y(u0 + 0.08f, vv),
                        X(u1 - 0.08f, vv), Y(u1 - 0.08f, vv),
                        shade(top, 0.5f), 0.9f)
                }
                panelV(c, u1 - 0.3f, u1 - 0.18f, v1 + 0.01f, h * 0.4f,
                    h * 0.55f, argb(210, 210, 220))
            }
            OfficeMap.FurnKind.COFFEE -> {
                // machine body + dispenser + cup rail
                faceV(c, u0 + 0.1f, u1 - 0.1f, v1, h, h + 10f,
                    shade(top, 0.7f))
                panelV(c, u0 + 0.15f, u1 - 0.15f, v1 + 0.02f, h + 1f, h + 8f,
                    argb(60, 40, 30))
                flat(c, u0 + 0.2f, v0 + 0.2f, u0 + 0.38f, v0 + 0.4f, h + 10.5f,
                    argb(230, 220, 200))
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------------
    // Kenney character spritesheet (unchanged from 4.2)
    // ------------------------------------------------------------------

    /** 384x1728 sheet (6x upscale of the 64x288 Kenney source):
     *  6 characters x 3 anim rows (idle, walkA, walkB) stacked vertically,
     *  4 direction columns (left, front, back, right) of 96px cells. */
    var sheet: androidx.compose.ui.graphics.ImageBitmap? = null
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

    /** Per-agent identity accent (ring under sprite + label pip tint).
     *  Matches the PixelArt palette accents where dedicated. */
    fun agentAccent(arch: Archetype, agentId: Long): Int {
        val c = when (arch) {
            Archetype.GEMINI -> 0xFF22D3EE
            Archetype.OPENCODE -> 0xFFFB923C
            Archetype.DEVIN -> 0xFFA78BFA
            Archetype.GROQ -> 0xFFF472B6
            Archetype.KILO -> 0xFF34D399
            Archetype.HERMES -> 0xFFFBBF24
            Archetype.GENERIC -> {
                // deterministic per-id hue so generic agents still differ
                val hue = ((agentId * 67) % 360).toInt().toFloat()
                return hsv(hue, 0.7f, 0.95f)
            }
        }
        return c.toInt()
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
}
