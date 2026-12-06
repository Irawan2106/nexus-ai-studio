package com.nexus.studio.office

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache

/**
 * Hand-drawn anime chibi characters, ported 1:1 from the approved Three.js
 * preview (/tmp/three-preview/main.js) to android.graphics.Canvas.
 *
 * Each character is a 256x320 bitmap rendered once per (archetype, pose)
 * and cached — runtime cost is a texture upload, not per-frame drawing.
 * Poses are parameterized (legs / arms / eyes / mouth) on top of the shared
 * base body so every OfficeArt.Pose maps to a real variant.
 */
object AnimeChar {

    /** Pose variants the 3D office understands. */
    enum class Pose {
        STAND, SIT, WALK_A, WALK_B,
        TYPE, THINK, TALK, MEET, CELEBRATE, FAIL,
        SLEEP, READ, COFFEE, PHONE, GAME, STRETCH, BLINK, WORK
    }

    /** Map the shared office pose enum onto sprite variants. */
    fun poseOf(p: OfficeArt.Pose): Pose = when (p) {
        OfficeArt.Pose.STAND, OfficeArt.Pose.IDLE_A, OfficeArt.Pose.IDLE_B -> Pose.STAND
        OfficeArt.Pose.BLINK -> Pose.BLINK
        OfficeArt.Pose.WALK_A -> Pose.WALK_A
        OfficeArt.Pose.WALK_B -> Pose.WALK_B
        OfficeArt.Pose.TYPE_A, OfficeArt.Pose.TYPE_B -> Pose.TYPE
        OfficeArt.Pose.THINK -> Pose.THINK
        OfficeArt.Pose.TALK -> Pose.TALK
        OfficeArt.Pose.MEET -> Pose.MEET
        OfficeArt.Pose.CELEBRATE -> Pose.CELEBRATE
        OfficeArt.Pose.FAIL -> Pose.FAIL
        OfficeArt.Pose.SIT_A, OfficeArt.Pose.SIT_B -> Pose.SIT
        OfficeArt.Pose.SLEEP -> Pose.SLEEP
        OfficeArt.Pose.READ -> Pose.READ
        OfficeArt.Pose.COFFEE -> Pose.COFFEE
        OfficeArt.Pose.PHONE -> Pose.PHONE
        OfficeArt.Pose.GAME -> Pose.GAME
        OfficeArt.Pose.STRETCH -> Pose.STRETCH
    }

    /** Character bible entry — docs/anime-characters.md. */
    data class Def(
        val name: String,
        val hair: Int, val hairD: Int, val hairL: Int,
        val skin: Int, val shirt: Int, val shirtD: Int,
        val pants: Int, val eye: Int,
        val style: String,   // long | twintail | spiky | messy | bob | short
        val top: String,     // suit | hoodie | tee | jacket | robe | labcoat
        val acc: String,     // tie | phones | cap | glowtrim | leaf | glasses | none
    )

    private fun rgb(hex: String) = Color.parseColor(hex)
    private fun shade(color: Int, f: Float): Int {
        val r = (Color.red(color) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private val BASE_DEFS = linkedMapOf<Archetype, Def>(
        Archetype.GEMINI to Def("Gemini",
            hair = rgb("#E8F0F8"), hairD = rgb("#9FB4CC"), hairL = Color.WHITE,
            skin = rgb("#FBE3CE"), shirt = rgb("#141A26"), shirtD = rgb("#0B0F18"),
            pants = rgb("#1A2233"), eye = rgb("#22D3EE"),
            style = "long", top = "suit", acc = "tie"),
        Archetype.DEVIN to Def("Devin",
            hair = rgb("#C97B3D"), hairD = rgb("#8A4E1E"), hairL = rgb("#F0BE8A"),
            skin = rgb("#F5D7B8"), shirt = rgb("#EA6A1E"), shirtD = rgb("#B34A12"),
            pants = rgb("#2A2F3A"), eye = rgb("#FB923C"),
            style = "spiky", top = "hoodie", acc = "phones"),
        Archetype.OPENCODE to Def("OpenCode",
            hair = rgb("#A78BFA"), hairD = rgb("#6D4FC2"), hairL = rgb("#DDD0FF"),
            skin = rgb("#F5D7B8"), shirt = rgb("#C4B5FD"), shirtD = rgb("#9B8AE0"),
            pants = rgb("#3B3550"), eye = rgb("#22D3EE"),
            style = "bob", top = "tee", acc = "cap"),
        Archetype.KILO to Def("Kilo",
            hair = rgb("#F9A8D4"), hairD = rgb("#D14D8A"), hairL = rgb("#FDE2F0"),
            skin = rgb("#FBE3CE"), shirt = rgb("#E0218A"), shirtD = rgb("#A8125E"),
            pants = rgb("#1A1220"), eye = rgb("#F472B6"),
            style = "twintail", top = "jacket", acc = "glowtrim"),
        Archetype.HERMES to Def("Hermes",
            hair = rgb("#8A6B4A"), hairD = rgb("#5E452C"), hairL = rgb("#C4A276"),
            skin = rgb("#F0D4C0"), shirt = rgb("#5E6B3A"), shirtD = rgb("#42502A"),
            pants = rgb("#3E3226"), eye = rgb("#86EFAC"),
            style = "messy", top = "robe", acc = "leaf"),
        Archetype.GROQ to Def("Groq",
            hair = rgb("#3B5BA5"), hairD = rgb("#27406F"), hairL = rgb("#7E9BD4"),
            skin = rgb("#FBE3CE"), shirt = rgb("#F2F5FA"), shirtD = rgb("#C9D4E4"),
            pants = rgb("#2B3350"), eye = rgb("#38BDF8"),
            style = "short", top = "labcoat", acc = "glasses"),
        Archetype.GENERIC to Def("Agent",
            hair = rgb("#A3E635"), hairD = rgb("#5E9E12"), hairL = rgb("#D9FF9E"),
            skin = rgb("#F5D7B8"), shirt = rgb("#65A30D"), shirtD = rgb("#3F7A0A"),
            pants = rgb("#2A3320"), eye = rgb("#84CC16"),
            style = "bob", top = "hoodie", acc = "none"),
    )

    /** Per-agent def — GENERIC agents get a hair/shirt hue nudge per id so no
     *  two overflow agents look identical (mirrors the old accent logic). */
    fun defOf(arch: Archetype, agentId: Long): Def {
        val base = BASE_DEFS.getValue(arch)
        if (arch != Archetype.GENERIC) return base
        val hues = floatArrayOf(0f, 40f, 80f, 140f, 200f, 280f)
        val dh = hues[(agentId % hues.size).toInt()]
        if (dh == 0f) return base
        return base.copy(
            hair = android.graphics.Color.HSVToColor(
                floatArrayOf((84f + dh) % 360f, 0.55f, 0.75f)),
            hairD = android.graphics.Color.HSVToColor(
                floatArrayOf((84f + dh) % 360f, 0.6f, 0.45f)),
            hairL = android.graphics.Color.HSVToColor(
                floatArrayOf((84f + dh) % 360f, 0.5f, 0.9f)),
        )
    }

    // ================= bitmap cache =================

    private const val W = 256
    private const val H = 320

    private val cache = object : LruCache<String, Bitmap>((24 * 1024 * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Rendered sprite for an agent archetype + pose (cached). */
    fun bitmap(arch: Archetype, agentId: Long, pose: Pose): Bitmap {
        val key = "${arch.name}|$agentId|${pose.name}"
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        draw(canvas, defOf(arch, agentId), pose)
        cache.put(key, bmp)
        return bmp
    }

    // ================= canvas helpers =================

    private class C(private val g: Canvas) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        }

        fun ell(cx: Float, cy: Float, rx: Float, ry: Float, color: Int) {
            fill.color = color
            g.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), fill)
        }
        fun rr(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
            fill.color = color
            g.drawRoundRect(RectF(x, y, x + w, y + h), r, r, fill)
        }
        fun circ(cx: Float, cy: Float, r: Float, color: Int) {
            fill.color = color; g.drawCircle(cx, cy, r, fill)
        }
        fun path(color: Int, build: Path.() -> Unit) {
            val p = Path().apply(build)
            fill.color = color; g.drawPath(p, fill)
        }
        fun strokePath(color: Int, width: Float, build: Path.() -> Unit) {
            val p = Path().apply(build)
            stroke.color = color; stroke.strokeWidth = width
            g.drawPath(p, stroke)
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
            stroke.color = color; stroke.strokeWidth = width
            g.drawLine(x1, y1, x2, y2, stroke)
        }
        fun arc(cx: Float, cy: Float, rx: Float, ry: Float,
                a0: Float, a1: Float, color: Int, width: Float) {
            stroke.color = color; stroke.strokeWidth = width
            g.drawArc(RectF(cx - rx, cy - ry, cx + rx, cy + ry),
                a0, a1 - a0, false, stroke)
        }
    }

    // ================= character =================

    private const val CX = 128f
    private val HEAD_X = CX; private val HEAD_Y = 108f
    private val HEAD_RX = 56f; private val HEAD_RY = 60f

    private fun draw(g: Canvas, P: Def, pose: Pose) {
        val c = C(g)
        val sitting = pose == Pose.SIT || pose == Pose.SLEEP
        val walking = pose == Pose.WALK_A || pose == Pose.WALK_B
        // limb offsets per pose
        val legDX = when (pose) {
            Pose.WALK_A -> 7f; Pose.WALK_B -> -7f; else -> 0f
        }
        val armDY = when (pose) {
            Pose.CELEBRATE, Pose.STRETCH -> -26f
            Pose.FAIL -> 12f
            else -> 0f
        }
        val bodyDY = when (pose) {
            Pose.FAIL -> 10f
            Pose.CELEBRATE -> -4f
            else -> 0f
        }

        // ---- back hair (behind everything) ----
        c.path(P.hair) {
            when (P.style) {
                "long" -> {
                    moveTo(CX - 62, 96f)
                    cubicTo(CX - 92, 190f, CX - 80, 262f, CX - 58, 268f)
                    lineTo(CX + 58, 268f)
                    cubicTo(CX + 80, 262f, CX + 92, 190f, CX + 62, 96f)
                    quadTo(CX, 62f, CX - 62, 96f)
                    close()
                }
                "twintail" -> {
                    for (s in listOf(-1f, 1f)) {
                        moveTo(CX + s * 46, 92f)
                        cubicTo(CX + s * 110, 140f, CX + s * 118, 220f, CX + s * 96, 258f)
                        cubicTo(CX + s * 82, 220f, CX + s * 76, 150f, CX + s * 44, 108f)
                        close()
                    }
                }
                "ponytail" -> {
                    moveTo(CX + 40, 78f)
                    cubicTo(CX + 120, 90f, CX + 128, 190f, CX + 104, 250f)
                    cubicTo(CX + 88, 200f, CX + 84, 120f, CX + 46, 96f)
                    close()
                }
                "spiky" -> {
                    moveTo(CX - 60, 100f)
                    val spikes = listOf(
                        -52f to 60f, -38f to 38f, -22f to 55f, -6f to 32f,
                        10f to 52f, 26f to 34f, 42f to 54f, 56f to 40f, 62f to 70f)
                    for ((dx, dy) in spikes) {
                        lineTo(CX + dx, dy); lineTo(CX + dx + 8, dy + 22)
                    }
                    lineTo(CX + 62, 110f); quadTo(CX, 80f, CX - 60, 100f)
                    close()
                }
                "messy" -> {
                    moveTo(CX - 62, 92f)
                    cubicTo(CX - 80, 130f, CX - 72, 168f, CX - 60, 178f)
                    lineTo(CX + 60, 178f)
                    cubicTo(CX + 72, 168f, CX + 80, 130f, CX + 62, 92f)
                    quadTo(CX, 66f, CX - 62, 92f)
                    close()
                }
                else -> { // bob / short — short back cap
                    moveTo(CX - 58, 98f)
                    cubicTo(CX - 72, 140f, CX - 60, 168f, CX - 48, 172f)
                    lineTo(CX + 48, 172f)
                    cubicTo(CX + 60, 168f, CX + 72, 140f, CX + 58, 98f)
                    quadTo(CX, 70f, CX - 58, 98f)
                    close()
                }
            }
        }
        if (P.style == "messy") {
            // stray strands
            for ((dx, dy) in listOf(-48f to 120f, 0f to 128f, 48f to 118f)) {
                c.line(CX + dx, dy, CX + dx * 1.1f, dy + 26, P.hair, 7f)
            }
        }

        // ---- legs + shoes ----
        if (sitting) {
            c.rr(CX - 38, 236f, 34f, 20f, 10f, P.pants)
            c.rr(CX + 4, 236f, 34f, 20f, 10f, P.pants)
            c.rr(CX - 36, 250f, 22f, 44f, 9f, P.pants)
            c.rr(CX + 14, 250f, 22f, 44f, 9f, P.pants)
            c.rr(CX - 42, 290f, 36f, 13f, 6f, rgb("#232A3D"))
            c.rr(CX + 6, 290f, 36f, 13f, 6f, rgb("#232A3D"))
            c.rr(CX - 28, 252f, 7f, 40f, 3f, 0x2E000000)
            c.rr(CX + 21, 252f, 7f, 40f, 3f, 0x2E000000)
        } else {
            val swing = if (walking) legDX else 0f
            c.rr(CX - 34 + swing, 238f, 26f, 56f, 10f, P.pants)
            c.rr(CX + 8 - swing, 238f, 26f, 56f, 10f, P.pants)
            c.rr(CX - 40 + swing, 288f, 36f, 14f, 7f, rgb("#232A3D"))
            c.rr(CX + 4 - swing, 288f, 36f, 14f, 7f, rgb("#232A3D"))
            c.rr(CX - 22 + swing, 238f, 8f, 56f, 4f, 0x2E000000)
            c.rr(CX + 20 - swing, 238f, 8f, 56f, 4f, 0x2E000000)
        }

        // ---- torso ----
        val longTop = P.top == "labcoat" || P.top == "robe"
        val torsoBottom = if (longTop) 268f else 246f
        val torsoY = 168f + bodyDY
        c.rr(CX - 46, torsoY, 92f, torsoBottom - torsoY, 22f, P.shirt)
        when (P.top) {
            "suit" -> {
                c.path(rgb("#E8ECF4")) {
                    moveTo(CX - 12, torsoY + 2); lineTo(CX + 12, torsoY + 2)
                    lineTo(CX, torsoY + 37); close()
                }
                c.line(CX - 20, torsoY + 4, CX - 4, torsoY + 32, P.shirtD, 4f)
                c.line(CX + 20, torsoY + 4, CX + 4, torsoY + 32, P.shirtD, 4f)
            }
            "hoodie" -> {
                c.ell(CX, torsoY, 26f, 12f, P.shirtD)
                c.line(CX - 8, torsoY + 28, CX - 8, torsoY + 48, rgb("#F2F5FA"), 4f)
                c.line(CX + 8, torsoY + 28, CX + 8, torsoY + 48, rgb("#F2F5FA"), 4f)
            }
            "jacket" -> {
                c.line(CX - 44, torsoY + 22, CX - 44, torsoBottom - 8, rgb("#FF7AD9"), 4f)
                c.line(CX + 44, torsoY + 22, CX + 44, torsoBottom - 8, rgb("#FF7AD9"), 4f)
            }
            "labcoat" -> {
                c.path(P.shirtD) {
                    moveTo(CX - 14, torsoY + 4); lineTo(CX + 14, torsoY + 4)
                    lineTo(CX + 8, torsoBottom - 6); lineTo(CX - 8, torsoBottom - 6)
                    close()
                }
                c.rr(CX - 38, torsoY + 42, 18f, 12f, 3f, rgb("#D5DEE9"))
                c.rr(CX + 20, torsoY + 42, 18f, 12f, 3f, rgb("#D5DEE9"))
            }
            "robe" -> {
                c.rr(CX - 46, torsoY + 48, 92f, 12f, 0f, rgb("#3E3226"))
                c.rr(CX - 6, torsoY + 48, 12f, 18f, 0f, rgb("#8A6B4A"))
            }
        }
        // collar/shade
        c.rr(CX - 46, torsoBottom - 20, 92f, 20f, 10f, P.shirtD)
        if (P.top != "suit" && P.top != "labcoat" && P.top != "robe") {
            c.path(P.shirtD) {
                moveTo(CX - 46, torsoY + 28); lineTo(CX - 18, torsoY + 4)
                lineTo(CX - 8, torsoY + 16); lineTo(CX - 34, torsoY + 38)
                close()
            }
        }
        // tie accessory on suits
        if (P.acc == "tie") {
            c.path(rgb("#22D3EE")) {
                moveTo(CX - 7, torsoY + 8); lineTo(CX + 7, torsoY + 8)
                lineTo(CX, torsoY + 38); close()
            }
            c.path(rgb("#0E7490")) {
                moveTo(CX - 5, torsoY + 32); lineTo(CX + 5, torsoY + 32)
                lineTo(CX, torsoY + 46); close()
            }
        }

        // ---- arms ----
        val armY = 208f + armDY + bodyDY * 0.5f
        val armSwing = if (walking) -legDX * 0.8f else 0f
        when (pose) {
            Pose.CELEBRATE, Pose.STRETCH -> {
                c.ell(CX - 62, armY - 20, 13f, 34f, P.shirt)
                c.ell(CX + 62, armY - 20, 13f, 34f, P.shirt)
                c.ell(CX - 66, armY - 48, 10f, 10f, P.skin)
                c.ell(CX + 66, armY - 48, 10f, 10f, P.skin)
            }
            Pose.TYPE, Pose.GAME -> { // arms forward typing
                c.ell(CX - 52, armY + 14, 12f, 26f, P.shirt)
                c.ell(CX + 52, armY + 14, 12f, 26f, P.shirt)
                c.ell(CX - 40, armY + 38, 10f, 9f, P.skin)
                c.ell(CX + 40, armY + 38, 10f, 9f, P.skin)
            }
            Pose.THINK -> { // right hand to chin
                c.ell(CX - 56 + armSwing, armY, 13f, 30f, P.shirt)
                c.ell(CX + 56, armY - 18, 13f, 26f, P.shirt)
                c.ell(CX - 56 + armSwing, armY + 32, 10f, 9f, P.skin)
                c.ell(CX + 48, armY - 34, 10f, 9f, P.skin)
            }
            Pose.TALK, Pose.MEET -> { // one arm gesturing
                c.ell(CX - 56 + armSwing, armY, 13f, 30f, P.shirt)
                c.ell(CX + 58, armY - 14, 13f, 30f, P.shirt)
                c.ell(CX - 56 + armSwing, armY + 32, 10f, 9f, P.skin)
                c.ell(CX + 62, armY - 36, 10f, 9f, P.skin)
            }
            Pose.PHONE -> { // right arm holds phone to ear
                c.ell(CX - 56 + armSwing, armY, 13f, 30f, P.shirt)
                c.ell(CX + 56, armY - 8, 13f, 30f, P.shirt)
                c.ell(CX - 56 + armSwing, armY + 32, 10f, 9f, P.skin)
                c.ell(CX + 60, armY - 30, 10f, 9f, P.skin)
                c.rr(CX + 66, armY - 52, 10f, 18f, 3f, rgb("#1A2030"))
            }
            Pose.COFFEE, Pose.READ -> { // hands together in front
                c.ell(CX - 40, armY + 16, 12f, 26f, P.shirt)
                c.ell(CX + 40, armY + 16, 12f, 26f, P.shirt)
                c.ell(CX - 30, armY + 40, 10f, 9f, P.skin)
                c.ell(CX + 30, armY + 40, 10f, 9f, P.skin)
            }
            Pose.WORK -> { // standing work — arms low, hands on a held tool
                c.ell(CX - 52, armY + 12, 13f, 28f, P.shirt)
                c.ell(CX + 52, armY + 12, 13f, 28f, P.shirt)
                c.ell(CX - 30, armY + 32, 10f, 9f, P.skin)
                c.ell(CX + 30, armY + 32, 10f, 9f, P.skin)
                c.rr(CX - 9, armY + 24, 18f, 13f, 3f, rgb("#8A93A8"))
                c.rr(CX - 9, armY + 24, 18f, 4f, 3f, rgb("#D5DCE8"))
            }
            Pose.FAIL -> {
                c.ell(CX - 58, armY + 14, 13f, 30f, P.shirt)
                c.ell(CX + 58, armY + 14, 13f, 30f, P.shirt)
                c.ell(CX - 60, armY + 44, 10f, 9f, P.skin)
                c.ell(CX + 60, armY + 44, 10f, 9f, P.skin)
            }
            else -> {
                c.ell(CX - 56 + armSwing, armY, 13f, 30f, P.shirt)
                c.ell(CX + 56 - armSwing, armY, 13f, 30f, P.shirt)
                c.ell(CX - 56 + armSwing, armY + 32, 10f, 9f, P.skin)
                c.ell(CX + 56 - armSwing, armY + 32, 10f, 9f, P.skin)
            }
        }

        // ---- neck + head ----
        c.rr(CX - 9, 152 + bodyDY, 18f, 20f, 6f, shade(P.skin, 0.92f))
        val headY = HEAD_Y + bodyDY * 0.6f
        c.ell(HEAD_X, headY, HEAD_RX, HEAD_RY, P.skin)
        c.ell(HEAD_X - 55, headY - 8, 8f, 12f, shade(P.skin, 0.9f))
        c.ell(HEAD_X + 55, headY - 8, 8f, 12f, shade(P.skin, 0.9f))

        // ---- face ----
        val ey = headY - 8f; val ex = 21f
        val closedEyes = pose == Pose.SLEEP || pose == Pose.BLINK
        val happyEyes = pose == Pose.CELEBRATE || pose == Pose.GAME
        for (s in listOf(-1f, 1f)) {
            val x = CX + s * ex
            if (closedEyes) {
                c.arc(x, ey + 4, 12f, 8f, 20f, 160f, 0xFF2A2030.toInt(), 4f)
            } else if (happyEyes) {
                c.arc(x, ey + 10, 12f, 10f, 200f, 340f, 0xFF2A2030.toInt(), 4f)
            } else {
                c.ell(x, ey, 13f, 17f, Color.WHITE)
                c.ell(x, ey + 2, 10f, 14f, P.eye)
                c.ell(x, ey + 6, 10f, 9f, shade(P.eye, 0.45f))
                c.ell(x, ey + 3, 5.5f, 8f, rgb("#1A2030"))
                c.circ(x - 3, ey - 3, 4f, Color.WHITE)
                c.circ(x + 3.5f, ey + 5, 2f, Color.WHITE)
                c.arc(x, ey - 2, 14f, 14f, 207f, 333f, 0xFF2A2030.toInt(), 4f)
                c.arc(x, ey - 24, 11f, 6f, 180f, 360f, shade(P.hairD, 0.8f), 3.5f)
            }
        }
        // nose + mouth
        c.circ(CX - 3, headY + 32, 3f, 0x55C8786E)
        c.circ(CX + 3, headY + 32, 3f, 0x55C8786E)
        when (pose) {
            Pose.TALK, Pose.MEET -> {
                c.ell(CX, headY + 44, 6f, 7f, rgb("#B06060"))
                c.ell(CX, headY + 47, 4f, 4f, rgb("#7A3030"))
            }
            Pose.FAIL -> c.arc(CX, headY + 52, 7f, 6f, 200f, 340f, rgb("#B06060"), 3.5f)
            Pose.CELEBRATE, Pose.GAME -> c.arc(CX, headY + 42, 8f, 7f, 20f, 160f, rgb("#B06060"), 3.5f)
            else -> c.arc(CX, headY + 40, 7f, 6f, 36f, 144f, rgb("#B06060"), 3.5f)
        }
        // blush
        c.ell(CX - 36, headY + 28, 9f, 5f, 0x66F4828C)
        c.ell(CX + 36, headY + 28, 9f, 5f, 0x66F4828C)

        // ---- front hair / bangs ----
        c.path(P.hair) {
            moveTo(CX - 60, headY - 12)
            quadTo(CX - 58, headY - 68, CX, headY - 70)
            quadTo(CX + 58, headY - 68, CX + 60, headY - 12)
            // jagged bangs (same point list as the preview)
            val bang = floatArrayOf(
                52f, 40f, 40f, 38f, 56f, 44f, 38f, 46f, 50f, 48f,
                44f, 50f, 54f, 52f, 42f, 56f, 50f, 56f, 56f, 60f)
            val step = 120f / (bang.size - 1)
            for (i in 0 until bang.size step 2)
                lineTo(CX - 60 + (i + 1) * step, headY - 70 + bang[i + 1])
            quadTo(CX + 58, headY - 38, CX + 52, headY - 12)
            quadTo(CX + 30, headY - 20, CX, headY - 18)
            quadTo(CX - 30, headY - 20, CX - 52, headY - 12)
            quadTo(CX - 58, headY - 38, CX - 60, headY - 12)
            close()
        }
        // hair shine strands
        c.line(CX - 30, headY - 46, CX - 34, headY - 6, P.hairL, 5f)
        c.line(CX + 8, headY - 52, CX + 6, headY - 10, P.hairL, 5f)
        // side locks
        c.ell(CX - 54, headY + 32, 12f, 34f, P.hair)
        c.ell(CX + 54, headY + 32, 12f, 34f, P.hair)
        // ahoge
        c.line(CX + 4, headY - 68, CX + 40, headY - 82, P.hairD, 6f)
        c.circ(CX + 41, headY - 81, 4f, P.hairL)

        // ---- accessories ----
        when (P.acc) {
            "phones" -> {
                c.arc(CX, headY - 12, 62f, 62f, 189f, 351f, rgb("#1A2030"), 9f)
                c.rr(CX - 72, headY - 12, 18f, 30f, 8f, rgb("#1A2030"))
                c.rr(CX + 54, headY - 12, 18f, 30f, 8f, rgb("#1A2030"))
                c.rr(CX - 70, headY - 6, 14f, 18f, 6f, rgb("#EA6A1E"))
                c.rr(CX + 56, headY - 6, 14f, 18f, 6f, rgb("#EA6A1E"))
            }
            "cap" -> {
                c.path(rgb("#22D3EE")) {
                    moveTo(CX - 44, headY - 56)
                    quadTo(CX, headY - 92, CX + 44, headY - 56)
                    quadTo(CX, headY - 34, CX - 44, headY - 56)
                    close()
                }
                c.ell(CX - 30, headY - 42, 26f, 10f, rgb("#22D3EE"))
                c.circ(CX, headY - 62, 7f, rgb("#0E7490"))
            }
            "glasses" -> {
                c.arc(CX - 21, headY - 10, 17f, 17f, 0f, 360f, rgb("#2A3350"), 4f)
                c.arc(CX + 21, headY - 10, 17f, 17f, 0f, 360f, rgb("#2A3350"), 4f)
                c.line(CX - 4, headY - 10, CX + 4, headY - 10, rgb("#2A3350"), 4f)
                c.line(CX - 38, headY - 12, CX - 52, headY - 16, rgb("#2A3350"), 4f)
                c.line(CX + 38, headY - 12, CX + 52, headY - 16, rgb("#2A3350"), 4f)
            }
            "leaf" -> {
                c.ell(CX + 44, headY - 42, 10f, 5f, rgb("#4ADE80"))
                c.line(CX + 36, headY - 38, CX + 52, headY - 48, rgb("#166534"), 1.5f)
            }
        }

        // cel-shade hair bottom edge
        c.path(0x29000000) {
            moveTo(CX - 56, headY - 12)
            quadTo(CX, headY + 2, CX + 56, headY - 12)
            quadTo(CX, headY + 14, CX - 56, headY - 12)
            close()
        }
    }
}
