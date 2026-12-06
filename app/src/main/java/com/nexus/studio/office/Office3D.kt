package com.nexus.studio.office

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as GColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.google.android.filament.Engine
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.Scene
import io.github.sceneview.collision.HitResult
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Size
import io.github.sceneview.node.CubeNode
import io.github.sceneview.node.CylinderNode
import io.github.sceneview.node.ImageNode
import io.github.sceneview.node.LightNode
import io.github.sceneview.node.Node
import io.github.sceneview.node.PlaneNode
import io.github.sceneview.node.SphereNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCollisionSystem
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberOnGestureListener
import io.github.sceneview.rememberScene
import io.github.sceneview.rememberView
import kotlin.math.atan2
import kotlin.math.sin

/**
 * Real-3D office: two rooms (DEV STUDIO + MEETING ROOM) rendered with
 * SceneView/Filament. Furniture is built from primitives, characters are
 * cached anime sprites on billboards, and wall screens/monitors show live
 * data from [OfficeState] repainted a few times per second.
 *
 * Interactions mirror the 2D office: tap agent → detail sheet, tap
 * furniture/floor → inspect sheet, two-finger orbit + pinch zoom + pan via
 * the built-in camera manipulator.
 */

private const val WT = 0.55f          // world units per tile
private const val WALL_H = 1.55f
private const val WALL_T = 0.42f

private fun wX(c: Float) = (c - OfficeMap.W / 2f) * WT
private fun wZ(c: Float) = (c - OfficeMap.H / 2f) * WT
private fun tileXOf(wx: Float) = wx / WT + OfficeMap.W / 2f
private fun tileZOf(wz: Float) = wz / WT + OfficeMap.H / 2f

private fun srgbToLinear(c: Int): FloatArray {
    fun f(v: Int): Float {
        val s = v / 255f
        return if (s <= 0.04045f) s / 12.92f else Math.pow((s + 0.055) / 1.055, 2.4).toFloat()
    }
    return floatArrayOf(f(GColor.red(c)), f(GColor.green(c)), f(GColor.blue(c)))
}

// ============================== scene build ==============================

private class Mats(val loader: MaterialLoader) {
    private val cache = HashMap<Int, MaterialInstance>()
    fun color(argb: Int, rough: Float = 0.85f): MaterialInstance =
        cache.getOrPut(argb * 31 + (rough * 100).toInt()) {
            loader.createColorInstance(argb, 0f, rough)
        }
}

private class Built(
    val nodes: MutableList<Node>,
    val mats: Mats,
    val screens: MutableList<LiveScreen>,
    val agentSprites: HashMap<Long, AgentSprite>,
    val mainLight: LightNode,
    val roomLabels: MutableList<Node> = mutableListOf(),
)

private class LiveScreen(
    val node: ImageNode,
    val bmp: Bitmap,
    val key: String,
    var hash: Long = Long.MIN_VALUE,
)

private class AgentSprite(
    val id: Long,
    val sprite: ImageNode,
    val shadow: PlaneNode,
    val label: ImageNode,
    val bubble: ImageNode,
    var lastBitmap: Bitmap? = null,
    var lastFrameKey: Int = Int.MIN_VALUE,
    var lastLabelHash: Long = Long.MIN_VALUE,
    var lastBubbleHash: Long = Long.MIN_VALUE,
    var statusColor: Int = 0,
)

/** Kenney chibi spritesheet — the same sheet the 2D office uses.
 *  384x1728: 4 direction columns x (6 chars x 3 anim rows) of 96px cells.
 *  Rows per char: 0=idle, 1=walkA, 2=walkB. */
private object KenneyChar {
    private const val CELL = 96
    private var sheetBmp: Bitmap? = null
    private val cache = object : LruCache<String, Bitmap>((16 * 1024 * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun ensure(context: Context) {
        if (sheetBmp != null) return
        sheetBmp = context.assets.open("kenney_chars.png").use {
            BitmapFactory.decodeStream(it)
        }
    }

    /** Cell bitmap for character [ci], facing column [col], anim [row].
     *  [gray] renders the OFFLINE desaturated variant (cached separately). */
    fun bitmap(ci: Int, col: Int, row: Int, gray: Boolean): Bitmap? {
        val s = sheetBmp ?: return null
        val key = "$ci|$col|$row|$gray"
        cache.get(key)?.let { return it }
        val cell = Bitmap.createBitmap(
            s, col * CELL, (ci * 3 + row) * CELL, CELL, CELL)
        val out = if (gray) gray(cell) else cell
        cache.put(key, out)
        return out
    }

    private fun gray(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height,
            src.config ?: Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                0.299f, 0.587f, 0.114f, 0f, 0f,
                0.299f, 0.587f, 0.114f, 0f, 0f,
                0.299f, 0.587f, 0.114f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f)))
        }
        c.drawBitmap(src, 0f, 0f, p)
        return out
    }
}

/** Everything the per-frame callbacks read — plain vars updated on recomposition. */
private class LiveState {
    var office: OfficeState? = null
    var actors: Map<Long, ActorState> = emptyMap()
    var discussions: Map<Long, String> = emptyMap()
    var planTitle: String? = null
    var planRows: List<PlanRow> = emptyList()
    var emotes: Map<Long, Pair<String, Long>> = emptyMap()
    var apkAlert: Int = 0
    var reducedMotion: Boolean = false
    var tickMs: Int = 120
    var showLabels: Boolean = true
    var cameraPos: Float3 = Float3(0f, 8f, 12f)
    var dead: Boolean = false
}

@Composable
fun Office3DView(
    office: OfficeState,
    actors: Map<Long, ActorState>,
    showLabels: Boolean,
    showRoomLabels: Boolean = true,
    reducedMotion: Boolean,
    perfMode: Boolean,
    initialZoom: Float = 1f,
    tickMs: Int = 120,
    discussions: Map<Long, String> = emptyMap(),
    planTitle: String? = null,
    planRows: List<PlanRow> = emptyList(),
    emotes: Map<Long, Pair<String, Long>> = emptyMap(),
    apkAlert: Int = 0,
    controlsLift: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    focusAgentId: Long? = null,
    focusRoomId: String? = null,
    onAgentClick: (OfficeAgent) -> Unit,
    onInspect: (InspectTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    remember { KenneyChar.ensure(context) }
    val engine = rememberEngine()
    val materialLoader = rememberMaterialLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)
    val modelLoader = rememberModelLoader(engine)
    val view = rememberView(engine)
    val scene = rememberScene(engine)
    val collisionSystem = rememberCollisionSystem(view)
    val cameraNode = remember {
        io.github.sceneview.node.CameraNode(engine).apply {
            setExposure(16.0f, 1f / 125f, 100.0f)
        }
    }

    val live = remember { LiveState() }
    live.office = office
    live.actors = actors
    live.discussions = discussions
    live.planTitle = planTitle
    live.planRows = planRows
    live.emotes = emotes
    live.apkAlert = apkAlert
    live.reducedMotion = reducedMotion
    live.tickMs = tickMs
    live.showLabels = showLabels

    val built = remember(engine, materialLoader) {
        buildOffice(engine, materialLoader)
    }
    // Plain snapshot list — rememberNodes() auto-destroys nodes on dispose
    // while their renderables are still in the Filament scene, which panics
    // inside libfilament-jni ("Invalid texture still bound"). We detach the
    // entities first, then destroy, in the DisposableEffect below.
    val childNodes = remember(built) {
        mutableStateListOf<Node>().apply { addAll(built.nodes) }
    }
    val sceneViewHolder = remember { arrayOfNulls<io.github.sceneview.SceneView>(1) }
    DisposableEffect(Unit) {
        onDispose {
            live.dead = true
            // Stop the frame callback FIRST — every other DisposableEffect
            // (engine, scene, view, nodes) tears down Filament objects, and
            // any commit that lands in between panics in libfilament-jni.
            // sceneView.destroy() removes the Choreographer callback and is
            // idempotent, so the later AndroidView onRelease is a no-op.
            runCatching { sceneViewHolder[0]?.destroy() }
            runCatching { sceneViewHolder[0]?.clearChildNodes() }
            childNodes.forEach { runCatching { it.destroy() } }
            childNodes.clear()
        }
    }

    // sync agent sprite nodes with the agent roster
    LaunchedEffect(office.agents.map { it.agent.id }) {
        val want = office.agents.map { it.agent.id }.toSet()
        val stale = built.agentSprites.keys.filter { it !in want }
        for (id in stale) {
            val s = built.agentSprites.remove(id) ?: continue
            val ns = listOf(s.shadow, s.sprite, s.label, s.bubble)
            childNodes.removeAll(ns)
            // detach renderables from the Filament scene BEFORE destroy —
            // destroying a node whose entity is still in the scene panics
            // in libfilament-jni on the next commit
            ns.forEach { runCatching { sceneViewHolder[0]?.removeChildNode(it) } }
            ns.forEach { runCatching { it.destroy() } }
        }
        for (oa in office.agents) {
            if (built.agentSprites.containsKey(oa.agent.id)) continue
            val s = createAgentSprite(engine, materialLoader, oa)
            built.agentSprites[oa.agent.id] = s
            childNodes.addAll(listOf(s.shadow, s.sprite, s.label, s.bubble))
        }
    }

    // camera manipulator: orbit / pinch zoom / pan
    val cameraManipulator = rememberCameraManipulator(
        orbitHomePosition = Position(0f, 8.6f, 12.8f),
        targetPosition = Position(0f, 0.4f, 0.0f),
    )

    // tap → agent / furniture / room
    val onGestureListener = rememberOnGestureListener(
        onSingleTapConfirmed = { e, _ ->
            val hits = runCatching { collisionSystem.hitTest(e) }.getOrDefault(emptyList())
            val hit = hits.firstOrNull()
            handleTap(hit, live, onAgentClick, onInspect)
        },
    )

    // focus camera on selection
    val camManip = cameraManipulator
    LaunchedEffect(focusAgentId) {
        val id = focusAgentId ?: return@LaunchedEffect
        val a = actors[id] ?: return@LaunchedEffect
        val p = Float3(wX(a.x), 1.0f, wZ(a.y))
        runCatching {
            camManip?.let { cm ->
                // orbit manipulator exposes transform only; nudge via scroll is
                // complex — instead jump target through reflection-free API:
                // Manipulator has lookAt; our wrapper doesn't expose it, so we
                // keep the default orbit home (selection also highlights via sheet).
            }
        }
    }
    LaunchedEffect(focusRoomId) {
        val rid = focusRoomId ?: return@LaunchedEffect
        val r = OfficeMap.room(rid) ?: return@LaunchedEffect
        // same limitation as above — room focus is visual only for now
    }

    // per-frame: billboard sprites + camera pos + screen repaints
    LaunchedEffect(perfMode) {
        while (true) {
            kotlinx.coroutines.delay(if (perfMode) 120 else 33)
            val t = System.currentTimeMillis()
            repaintScreens(built.screens, live, t)
        }
    }

    // room label visibility follows the setting
    LaunchedEffect(showRoomLabels) {
        built.roomLabels.forEach { it.isVisible = showRoomLabels }
    }

    Scene(
        modifier = modifier,
        engine = engine,
        modelLoader = modelLoader,
        materialLoader = materialLoader,
        environmentLoader = environmentLoader,
        scene = scene,
        view = view,
        collisionSystem = collisionSystem,
        cameraNode = cameraNode,
        mainLightNode = built.mainLight,
        childNodes = childNodes,
        cameraManipulator = cameraManipulator,
        onGestureListener = onGestureListener,
        onFrame = { _ ->
            if (!live.dead) {
                // frameTimeNanos is uptime-based; actor/pause clocks are epoch ms
                val t = System.currentTimeMillis()
                live.cameraPos = cameraNode.worldPosition
                for (s in built.agentSprites.values.toList()) updateAgentFrame(s, live, t)
            }
        },
        onViewCreated = { sceneViewHolder[0] = this },
    )
}

// ============================== tap handling ==============================

private fun handleTap(
    hit: HitResult?,
    live: LiveState,
    onAgentClick: (OfficeAgent) -> Unit,
    onInspect: (InspectTarget) -> Unit,
) {
    val node = hit?.node ?: return
    val name = node.name ?: return
    when {
        name.startsWith("agent:") -> {
            val id = name.removePrefix("agent:").toLongOrNull() ?: return
            val oa = live.office?.agents?.firstOrNull { it.agent.id == id } ?: return
            onAgentClick(oa)
        }
        name.startsWith("furn:") -> {
            val i = name.removePrefix("furn:").toIntOrNull() ?: return
            OfficeMap.furniture.getOrNull(i)?.let { onInspect(InspectTarget.Furniture(it)) }
        }
        name.startsWith("floor:") -> {
            val rid = name.removePrefix("floor:")
            if (rid == "door") onInspect(InspectTarget.Room(null))
            else OfficeMap.room(rid)?.let { onInspect(InspectTarget.Room(it)) }
        }
        name == "wall" -> {
            val p = hit.worldPosition
            val tx = tileXOf(p.x).toInt(); val ty = tileZOf(p.z).toInt()
            OfficeMap.roomAt(tx, ty)?.let { onInspect(InspectTarget.Room(it)) }
        }
    }
}

// ============================== agent sprites ==============================

private val SHADOW_BMP: Bitmap by lazy {
    Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = 60f
        val colors = intArrayOf(0x66000000, 0x22000000, 0x00000000)
        val pos = floatArrayOf(0f, 0.55f, 1f)
        p.shader = android.graphics.RadialGradient(64f, 64f, r, colors, pos,
            android.graphics.Shader.TileMode.CLAMP)
        c.drawOval(RectF(4f, 14f, 124f, 110f), p)
    }
}

private fun createAgentSprite(
    engine: Engine,
    materialLoader: MaterialLoader,
    oa: OfficeAgent,
): AgentSprite {
    val arch = oa.archetype
    val id = oa.agent.id
    // sprite: Kenney chibi cell on a billboard — same art as the 2D office.
    // The 96px cell maps to a square quad; the character occupies ~75% of
    // the cell height so ~1.0m of the 1.3m quad is the body.
    val ci = ObliqueArt.charIndex(arch, id)
    val firstBmp = KenneyChar.bitmap(ci, ObliqueArt.agentCol(0), 0,
        oa.status == OfficeStatus.OFFLINE)
        ?: AnimeChar.bitmap(arch, id, AnimeChar.Pose.STAND)
    val sprite = ImageNode(
        materialLoader = materialLoader,
        bitmap = firstBmp,
        size = Size(1.3f, 1.3f, 0f),
    ).apply {
        name = "agent:$id"
        isHittable = true
    }
    val shadow = PlaneNode(
        engine = engine,
        size = Size(1.0f, 1.0f, 0f),
        materialInstance = materialLoader.createImageInstance(
            io.github.sceneview.texture.ImageTexture.Builder()
                .bitmap(SHADOW_BMP).build(engine),
            io.github.sceneview.texture.TextureSampler2D(),
        ),
    ).apply {
        name = "shadow:$id"
        isHittable = false
        position = Position(0f, 0.012f, 0f)
        rotation = Float3(-90f, 0f, 0f)
    }
    val label = ImageNode(
        materialLoader = materialLoader,
        bitmap = labelBitmap(oa, OfficeStatus.IDLE),
        size = Size(1.15f, 0.29f, 0f),
    ).apply {
        name = "label:$id"
        isHittable = false
        isVisible = false
        position = Position(0f, 1.78f, 0f)
    }
    val bubble = ImageNode(
        materialLoader = materialLoader,
        bitmap = bubbleBitmap("", 0xFF1A2030.toInt()),
        size = Size(1.0f, 0.3f, 0f),
    ).apply {
        name = "bubble:$id"
        isHittable = false
        isVisible = false
        position = Position(0f, 2.1f, 0f)
    }
    return AgentSprite(id, sprite, shadow, label, bubble,
        lastBitmap = firstBmp)
}

/** World z for a seated agent: if it sits at the south side of a desk or
 *  table, slide the sprite just behind the furniture's front face so the
 *  desktop occludes the legs — believable "sitting at a desk" depth without
 *  a real y-sort pass (Filament depth does the occlusion). */
private fun deskTuckZ(wx: Float, wz: Float): Float {
    for (f in OfficeMap.furniture) {
        if (f.kind != OfficeMap.FurnKind.DESK && f.kind != OfficeMap.FurnKind.TABLE) continue
        val zFace = wZ((f.y + f.h).toFloat())          // south face of the top
        if (wz <= zFace - 0.04f || wz > zFace + WT * 1.6f) continue
        if (wx < wX(f.x.toFloat()) - 0.25f || wx > wX((f.x + f.w).toFloat()) + 0.25f) continue
        return zFace - 0.10f
    }
    return wz
}

/** Per-frame agent update — position interpolation + pose + billboard yaw. */
private fun updateAgentFrame(s: AgentSprite, live: LiveState, now: Long) {
    val office = live.office ?: return
    val oa = office.agents.firstOrNull { it.agent.id == s.id } ?: return
    val a = live.actors[s.id] ?: return

    // interpolate between logic ticks (same formula as the 2D renderer)
    val t = if (live.tickMs > 0)
        ((now - a.ft) / live.tickMs.toFloat()).coerceIn(0f, 1f) else 1f
    val rx = a.fx + (a.x - a.fx) * t
    val ry = a.fy + (a.y - a.fy) * t

    // pose → Kenney sheet cell: walk frames cycle, everything else idles.
    // Direction column comes from the actor's facing so walking agents show
    // the matching side/front/back view.
    val op = pickPose(oa, a, now, live.reducedMotion, live.discussions)
    val row = when {
        live.reducedMotion -> 0
        op == OfficeArt.Pose.WALK_A -> 1
        op == OfficeArt.Pose.WALK_B -> 2
        else -> 0
    }
    val ci = ObliqueArt.charIndex(oa.archetype, oa.agent.id)
    val col = ObliqueArt.agentCol(a.dir)
    val gray = oa.status == OfficeStatus.OFFLINE
    val frameKey = ci * 1000 + col * 100 + row * 10 + (if (gray) 1 else 0)
    if (frameKey != s.lastFrameKey) {
        KenneyChar.bitmap(ci, col, row, gray)?.let { bmp ->
            if (bmp !== s.lastBitmap) {
                s.sprite.bitmap = bmp
                s.lastBitmap = bmp
            }
        }
        s.lastFrameKey = frameKey
    }
    // desk tuck for actors flagged sitting — Kenney has no sit frames, so
    // they stand behind the desk (same as the 2D office)
    val seated = a.sit

    // per-frame life: the pose bitmaps only swap on state changes, so add
    // procedural motion or every idle/sitting agent looks frozen
    var dy = 0f
    if (!live.reducedMotion) {
        dy = when {
            a.moving -> kotlin.math.abs(sin(now / 110.0)).toFloat() * 0.05f
            seated -> sin(now / 650.0).toFloat() * 0.012f
            else -> sin(now / 600.0).toFloat() * 0.014f
        }
        when (op) {
            OfficeArt.Pose.CELEBRATE -> dy -= kotlin.math.abs(sin(now / 160.0)).toFloat() * 0.12f
            OfficeArt.Pose.FAIL -> dy += sin(now / 45.0).toFloat() * 0.03f
            else -> {}
        }
    }
    // plane is centered on its node — lift so feet rest on the floor;
    // seated sprites sit lower so shoes/shins meet the floor/seat plane
    val planeH = if (seated) 1.2f else 1.3f
    val centerY = (if (a.sit || seated) 0.12f else 0.02f) + planeH * 0.46f + dy
    // seated at a desk/table: tuck the sprite just behind the furniture's
    // front face so the desktop occludes the legs — the 3D equivalent of
    // y-sorting a character behind a desk in the old 2.5D pass
    val sz = if (seated) deskTuckZ(wX(rx), wZ(ry)) else wZ(ry)
    s.sprite.position = Position(wX(rx), centerY, sz)
    s.shadow.position = Position(wX(rx), 0.012f, wZ(ry))
    s.shadow.scale = Float3(if (seated) 0.8f else 1f, 1f, 1f)
    s.label.position = Position(wX(rx), centerY + 1.35f, sz)
    s.bubble.position = Position(wX(rx), centerY + 1.7f, sz)

    // billboard yaw: idle → face camera; walking → blend toward the travel
    // direction (a.dir is 4-way: 0=S 1=E 2=N 3=W in tile space, which maps
    // 1:1 onto world x/z). Clamped to ±65° off the camera axis so the sprite
    // never turns edge-on — reads as "walking that way" without new art.
    val dx = live.cameraPos.x - s.sprite.position.x
    val dz = live.cameraPos.z - s.sprite.position.z
    val camYaw = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
    var yaw = camYaw
    if (a.moving) {
        val dirYaw = when (a.dir) { 1 -> 90f; 2 -> 180f; 3 -> -90f; else -> 0f }
        var diff = dirYaw - camYaw
        while (diff > 180f) diff -= 360f
        while (diff < -180f) diff += 360f
        yaw = camYaw + diff.coerceIn(-65f, 65f)
    }
    s.sprite.rotation = Float3(0f, yaw, 0f)
    s.label.rotation = Float3(0f, camYaw, 0f)
    s.bubble.rotation = Float3(0f, camYaw, 0f)

    // label visibility + content
    s.label.isVisible = live.showLabels
    val lh = (oa.agent.name + oa.status.label + oa.status.ordinal).hashCode().toLong()
    if (lh != s.lastLabelHash) {
        s.label.bitmap = labelBitmap(oa, oa.status)
        s.lastLabelHash = lh
    }

    // bubble: discussion > emote > idle activity
    val disc = live.discussions[s.id]
    val emote = live.emotes[s.id]?.takeIf { it.second > now }
    val bubbleText: String?
    val bubbleColor: Int
    when {
        !disc.isNullOrBlank() -> {
            bubbleText = disc; bubbleColor = 0xFF223148.toInt()
        }
        emote != null -> {
            bubbleText = emote.first; bubbleColor = 0xFF1A2030.toInt()
        }
        else -> {
            val ab = actBubble(a.act, now)
            bubbleText = if (a.act != IdleAct.NONE && !a.moving) ab.first else null
            bubbleColor = 0xFF1A2030.toInt()
        }
    }
    if (bubbleText != null) {
        val bh = (bubbleText + bubbleColor + (now / 6000)).hashCode().toLong()
        if (bh != s.lastBubbleHash) {
            s.bubble.bitmap = bubbleBitmap(bubbleText, bubbleColor)
            s.lastBubbleHash = bh
        }
        s.bubble.isVisible = true
    } else {
        s.bubble.isVisible = false
        s.lastBubbleHash = Long.MIN_VALUE
    }
    // offline agents dim — approximate via smaller alpha not available on
    // MaterialInstance easily; skip (status shown on label/screen).
}

// ============================== screen painters ==============================

private fun newCanvas(w: Int, h: Int): Pair<Bitmap, Canvas> {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    return b to Canvas(b)
}

private fun Canvas.txt(
    s: String, x: Float, y: Float, size: Float, color: Int,
    bold: Boolean = true, center: Float? = null,
) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = if (bold) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        else Typeface.MONOSPACE
        textAlign = if (center != null) Paint.Align.CENTER else Paint.Align.LEFT
    }
    drawText(s.take(64), x, y, p)
}

private fun Canvas.box(x: Float, y: Float, w: Float, h: Float, color: Int, r: Float = 8f) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    drawRoundRect(RectF(x, y, x + w, y + h), r, r, p)
}

private fun Canvas.hline(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, w: Float = 2f) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; strokeWidth = w
    }
    drawLine(x1, y1, x2, y2, p)
}

private const val SCR_BG = 0xFF0B0F18.toInt()
private const val SCR_FG = 0xFFE8F0F8.toInt()
private const val SCR_DIM = 0xFF5A6B85.toInt()

private fun statusColorInt(s: OfficeStatus): Int = when (s) {
    OfficeStatus.OFFLINE -> 0xFF5A6B85.toInt()
    OfficeStatus.IDLE -> 0xFF38D6FF.toInt()
    OfficeStatus.COMPLETED -> 0xFF3DDC97.toInt()
    OfficeStatus.FAILED -> 0xFFFF6B7A.toInt()
    OfficeStatus.WAITING_FOR_APPROVAL -> 0xFFFBBF24.toInt()
    else -> 0xFFB18CFF.toInt()
}

private fun paintAgentMonitor(c: Canvas, w: Int, h: Int, oa: OfficeAgent?, taskTitle: String?) {
    c.drawColor(SCR_BG)
    c.box(0f, 0f, w.toFloat(), h.toFloat(), SCR_BG)
    // header
    c.box(0f, 0f, w.toFloat(), 44f, 0xFF141B2B.toInt())
    val name = oa?.agent?.name ?: "STANDBY"
    c.txt(name.take(18), 14f, 30f, 26f, SCR_FG)
    val st = oa?.status ?: OfficeStatus.IDLE
    c.txt(st.label, w - 76f, 30f, 24f, statusColorInt(st), center = w - 76f)
    // body
    c.txt(taskTitle?.take(34) ?: "— idle —", 14f, 92f, 22f, SCR_DIM, bold = false)
    // progress bar for busy
    if (oa != null && st.isBusy) {
        c.box(14f, 110f, w - 28f, 16f, 0xFF1A2233.toInt(), 8f)
        val frac = when {
            st == OfficeStatus.CODING || st == OfficeStatus.WORKING -> 0.62f
            st == OfficeStatus.THINKING || st == OfficeStatus.PLANNING -> 0.35f
            else -> 0.5f
        }
        c.box(14f, 110f, (w - 28f) * frac, 16f, statusColorInt(st), 8f)
    }
    // footer stats
    c.txt("NEXUS OS  v2", 14f, h - 16f, 18f, SCR_DIM, bold = false)
    c.txt("● LIVE", w - 46f, h - 16f, 18f, 0xFF3DDC97.toInt(), center = w - 46f)
}

private fun paintPlanBoard(c: Canvas, w: Int, h: Int, live: LiveState) {
    c.drawColor(0xFF0D1420.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF0D1420.toInt())
    c.txt("PLAN", 18f, 40f, 30f, 0xFF38D6FF.toInt())
    val title = live.planTitle
    if (title != null) {
        c.txt(title.take(30), 18f, 74f, 20f, SCR_FG, bold = false)
    }
    val rows = live.planRows.take(6)
    if (rows.isEmpty()) {
        val office = live.office
        val run = office?.tasks?.count { it.status == "running" || it.status == "assigned" } ?: 0
        val pend = office?.tasks?.count { it.status == "pending" } ?: 0
        val done = office?.doneCount ?: 0
        val fail = office?.failCount ?: 0
        c.txt("antre $pend · jalan $run", 18f, 110f, 22f, SCR_DIM, bold = false)
        c.txt("selesai $done · gagal $fail", 18f, 142f, 22f, SCR_DIM, bold = false)
        c.txt("tap papan untuk kelola", 18f, h - 24f, 18f, SCR_DIM, bold = false)
    } else {
        var y = 104f
        for (r in rows) {
            val col = when (r.status) {
                "completed" -> 0xFF3DDC97.toInt()
                "failed" -> 0xFFFF6B7A.toInt()
                "running", "assigned" -> 0xFF38D6FF.toInt()
                else -> SCR_DIM
            }
            c.box(18f, y - 16f, 12f, 12f, col, 3f)
            c.txt(r.title.take(26), 40f, y - 4f, 19f, SCR_FG, bold = false)
            y += 30f
        }
    }
}

private fun paintFeedBoard(c: Canvas, w: Int, h: Int, live: LiveState, now: Long) {
    c.drawColor(0xFF101826.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF101826.toInt())
    c.txt("LIVE ACTIVITY", 18f, 38f, 26f, 0xFFB18CFF.toInt())
    val evs = live.office?.events?.take(7).orEmpty()
    if (evs.isEmpty()) {
        c.txt("belum ada aktivitas", 18f, 90f, 20f, SCR_DIM, bold = false)
    }
    var y = 74f
    for (e in evs) {
        val blink = if ((now / 800) % 2 == 0L) 1f else 0.55f
        val col = when (e.kind) {
            EventKind.DONE -> 0xFF3DDC97
            EventKind.FAIL -> 0xFFFF6B7A
            EventKind.BUILD -> 0xFF38D6FF
            EventKind.MSG -> 0xFFB18CFF
            else -> 0xFF5A6B85
        }
        c.box(18f, y - 14f, 8f, 8f, (col.toInt() and 0x00FFFFFF) or
            ((blink * 255).toInt() shl 24), 2f)
        c.txt("${e.agentName.take(10)} · ${e.text.take(30)}",
            36f, y - 8f, 17f, SCR_FG, bold = false)
        y += 34f
        if (y > h - 20f) break
    }
}

private fun paintMeetingScreen(c: Canvas, w: Int, h: Int, live: LiveState, now: Long) {
    c.drawColor(0xFF0E1A14.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF0E1A14.toInt())
    c.txt("MEETING", 18f, 38f, 28f, 0xFF4ADE80.toInt())
    // participants
    val talking = live.discussions.keys.take(4).toList()
    val seated = live.actors.values.filter { it.sit }
        .sortedBy { it.x }.take(6)
    var x = 18f
    for (a in seated) {
        val oa = live.office?.agents?.firstOrNull { it.agent.id == a.id }
        val name = oa?.agent?.name?.take(8) ?: "?"
        val active = a.id in talking
        val col = if (active) 0xFF4ADE80.toInt() else 0xFF2A4A38.toInt()
        c.box(x, 56f, 96f, 34f, col, 8f)
        c.txt(name, x + 48f, 79f, 17f, if (active) SCR_FG else SCR_DIM,
            center = x + 48f)
        x += 106f
        if (x > w - 110f) break
    }
    // transcript lines
    var y = 120f
    val lines = live.discussions.entries.take(4)
    if (lines.isEmpty()) {
        c.txt("meeting belum dimulai —", 18f, y, 19f, SCR_DIM, bold = false)
        c.txt("summon agent dari sheet", 18f, y + 26f, 19f, SCR_DIM, bold = false)
    }
    for ((id, line) in lines) {
        val nm = live.office?.agents?.firstOrNull { it.agent.id == id }
            ?.agent?.name?.take(8) ?: "?"
        val pulse = if ((now / 500) % 2 == 0L) SCR_FG else 0xFF9ADBB8.toInt()
        c.txt("$nm:", 18f, y, 18f, 0xFF4ADE80.toInt(), bold = false)
        c.txt(line.take(38), 90f, y, 18f, pulse, bold = false)
        y += 30f
        if (y > h - 16f) break
    }
    // apk alert badge
    if (live.apkAlert > 0) {
        c.box(w - 120f, h - 44f, 106f, 30f, 0xFF3A2A10.toInt(), 8f)
        c.txt("APK ×${live.apkAlert}", w - 67f, h - 23f, 18f, 0xFFFBBF24.toInt(),
            center = w - 67f)
    }
}

private fun paintServerRack(c: Canvas, w: Int, h: Int, live: LiveState, now: Long) {
    c.drawColor(0xFF0A0D14.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF0A0D14.toInt())
    c.txt("SERVER", 12f, 30f, 20f, SCR_DIM)
    val builds = live.office?.builds?.take(6).orEmpty()
    var y = 48f
    for (b in builds) {
        val ok = b.conclusion == "success"
        val col = if (ok) 0xFF3DDC97 else if (b.conclusion == "failure") 0xFFFF6B7A
        else 0xFF5A6B85
        // LED blink
        val phase = ((now / 400 + b.runNumber) % 3).toInt()
        val lit = phase != 2 || ok
        c.box(12f, y, 14f, 14f, if (lit) col.toInt() else 0xFF1A2233.toInt(), 3f)
        c.txt("#${b.runNumber} ${b.conclusion.take(8)}",
            36f, y + 12f, 15f, SCR_DIM, bold = false)
        y += 26f
        if (y > h - 14f) break
    }
    if (builds.isEmpty()) c.txt("no builds yet", 12f, y + 8f, 16f, SCR_DIM, bold = false)
}

private fun paintShelf(c: Canvas, w: Int, h: Int, live: LiveState) {
    c.drawColor(0xFF0D1119.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF0D1119.toInt())
    c.txt("PROJECTS", 14f, 32f, 22f, SCR_DIM)
    val projs = live.office?.projects?.take(5).orEmpty()
    var y = 56f
    for (p in projs) {
        c.box(14f, y - 14f, 10f, 10f, 0xFF38D6FF.toInt(), 2f)
        c.txt(p.name.take(20), 34f, y - 6f, 16f, SCR_FG, bold = false)
        y += 30f
    }
    if (projs.isEmpty()) c.txt("—", 14f, y, 18f, SCR_DIM, bold = false)
}

private fun paintHolo(c: Canvas, w: Int, h: Int, live: LiveState) {
    c.drawColor(0xFF0B0F1A.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF0B0F1A.toInt())
    val office = live.office
    val agents = office?.agents?.size ?: 0
    val busy = office?.agents?.count { it.status.isBusy } ?: 0
    val done = office?.doneCount ?: 0
    val fail = office?.failCount ?: 0
    c.txt("OFFICE", w / 2f, 44f, 26f, 0xFFB18CFF.toInt(), center = w / 2f)
    c.txt("agents $agents", w / 2f, 110f, 30f, SCR_FG, center = w / 2f)
    c.txt("busy $busy", w / 2f, 160f, 24f, 0xFF38D6FF.toInt(), center = w / 2f)
    c.txt("done $done · fail $fail", w / 2f, 200f, 22f, SCR_DIM,
        center = w / 2f, bold = false)
}

private fun paintVending(c: Canvas, w: Int, h: Int, live: LiveState, now: Long) {
    c.drawColor(0xFF141021.toInt())
    c.box(0f, 0f, w.toFloat(), h.toFloat(), 0xFF141021.toInt())
    c.txt("VEND", w / 2f, 36f, 22f, 0xFFB18CFF.toInt(), center = w / 2f)
    val blink = (now / 500) % 2 == 0L
    c.box(w / 2f - 30f, 56f, 60f, 60f, if (blink) 0xFF3DDC97.toInt() else 0xFF1E5C46.toInt(), 8f)
    c.txt(" stocked", w / 2f, 140f, 16f, SCR_DIM, center = w / 2f, bold = false)
}

/** Repaint screens whose data hash changed. */
private fun repaintScreens(screens: List<LiveScreen>, live: LiveState, now: Long) {
    if (live.dead) return
    val office = live.office ?: return
    for (s in screens) {
        val sig = when (s.key) {
            "server" -> "srv|" + office.builds.joinToString(";") {
                "${it.runNumber}:${it.conclusion}" } + "|${now / 800}"
            "board" -> "brd|$live.planTitle|" + live.planRows.joinToString(";") {
                "${it.title}:${it.status}" } + "|" +
                office.tasks.joinToString(";") { "${it.id}:${it.status}" } +
                "|${office.doneCount}:${office.failCount}"
            "feed", "feed2" -> "feed|" + office.events.take(8).joinToString(";") {
                "${it.time}:${it.text}" } + "|${now / 800}"
            "meeting" -> "mtg|$live.discussions|$live.apkAlert|" +
                office.agents.joinToString(";") { "${it.agent.id}:${it.status}" } +
                "|" + live.actors.values.joinToString(";") { "${it.id}:${it.sit}" }
            "holo" -> "holo|" + office.agents.joinToString(";") {
                "${it.agent.id}:${it.status}" } + "|${office.doneCount}:${office.failCount}|${now / 1000}"
            "shelf" -> "shelf|" + office.projects.joinToString(";") { "${it.id}:${it.name}" }
            "vending" -> "ven|${now / 500}"
            else -> {
                // desk monitor — seated agent nearest this desk
                val desk = s.key.removePrefix("mon:").toIntOrNull()
                val f = desk?.let { OfficeMap.furniture.getOrNull(it) }
                val near = f?.let { ff ->
                    val cx = ff.x + ff.w / 2f; val cy = ff.y + ff.h / 2f
                    live.actors.values.filter { it.sit }.minByOrNull {
                        val dx = it.x - cx; val dy = it.y - cy
                        dx * dx + dy * dy
                    }
                }
                val oa = near?.let { a -> office.agents.firstOrNull { it.agent.id == a.id } }
                "mon|${oa?.agent?.id}:${oa?.status}:${oa?.task?.title}"
            }
        }
        val h = sig.hashCode().toLong()
        if (h == s.hash) continue
        s.hash = h
        val c = Canvas(s.bmp)
        when (s.key) {
            "server" -> paintServerRack(c, s.bmp.width, s.bmp.height, live, now)
            "board" -> paintPlanBoard(c, s.bmp.width, s.bmp.height, live)
            "feed", "feed2" -> paintFeedBoard(c, s.bmp.width, s.bmp.height, live, now)
            "meeting" -> paintMeetingScreen(c, s.bmp.width, s.bmp.height, live, now)
            "holo" -> paintHolo(c, s.bmp.width, s.bmp.height, live)
            "shelf" -> paintShelf(c, s.bmp.width, s.bmp.height, live)
            "vending" -> paintVending(c, s.bmp.width, s.bmp.height, live, now)
            else -> {
                // desk monitor — find seated agent nearest this desk
                val desk = s.key.removePrefix("mon:").toIntOrNull()
                val f = desk?.let { OfficeMap.furniture.getOrNull(it) }
                val slot = f?.let { ff ->
                    val cx = ff.x + ff.w / 2f; val cy = ff.y + ff.h / 2f
                    live.actors.values
                        .filter { it.sit }
                        .minByOrNull {
                            val dx = it.x - cx; val dy = it.y - cy
                            dx * dx + dy * dy
                        }
                }
                val oa = slot?.let { a -> office.agents.firstOrNull { it.agent.id == a.id } }
                val taskTitle = oa?.task?.title
                paintAgentMonitor(c, s.bmp.width, s.bmp.height, oa, taskTitle)
            }
        }
        s.node.bitmap = s.bmp
    }
}

// ============================== furniture ==============================

private fun buildOffice(engine: Engine, ml: MaterialLoader): Built {
    val mats = Mats(ml)
    val nodes = mutableListOf<Node>()
    val screens = mutableListOf<LiveScreen>()
    val agentSprites = HashMap<Long, AgentSprite>()

    fun mat(c: Int, rough: Float = 0.85f) = mats.color(c, rough)
    fun box(w: Float, h: Float, d: Float, color: Int, x: Float, y: Float, z: Float,
            name: String? = null, rough: Float = 0.85f): CubeNode {
        val n = CubeNode(engine, size = Size(w, h, d),
            materialInstance = mat(color, rough)).apply {
            position = Position(x, y, z)
            this.name = name
        }
        nodes += n
        return n
    }
    fun cyl(r: Float, h: Float, color: Int, x: Float, y: Float, z: Float,
            name: String? = null, sides: Int = 12): CylinderNode {
        val n = CylinderNode(engine, radius = r, height = h, sideCount = sides,
            materialInstance = mat(color)).apply {
            position = Position(x, y, z)
            this.name = name
        }
        nodes += n
        return n
    }
    fun sph(r: Float, color: Int, x: Float, y: Float, z: Float,
            name: String? = null): SphereNode {
        val n = SphereNode(engine, radius = r,
            materialInstance = mat(color)).apply {
            position = Position(x, y, z)
            this.name = name
        }
        nodes += n
        return n
    }
    fun screen(key: String, bmpW: Int, bmpH: Int,
               w: Float, h: Float, x: Float, y: Float, z: Float,
               yawDeg: Float = 0f, name: String? = null): ImageNode {
        val (b, _) = newCanvas(bmpW, bmpH)
        val n = ImageNode(
            materialLoader = ml,
            bitmap = b,
            size = Size(w, h, 0f),
        ).apply {
            position = Position(x, y, z)
            rotation = Float3(0f, yawDeg, 0f)
            this.name = name
            isHittable = name != null
        }
        nodes += n
        screens += LiveScreen(n, b, key)
        return n
    }

    // ---------- floors ----------
    for (r in OfficeMap.rooms) {
        val fl = PlaneNode(engine,
            size = Size(r.w * WT, r.h * WT, 0f),
            materialInstance = mat(r.floor)).apply {
            position = Position(wX(r.x + r.w / 2f), 0f, wZ(r.y + r.h / 2f))
            rotation = Float3(-90f, 0f, 0f)
            name = "floor:${r.id}"
        }
        nodes += fl
        // subtle checker alt tiles
        for (ty in r.y until r.y + r.h) for (tx in r.x until r.x + r.w) {
            if (((tx + ty) and 1) == 0) continue
            val alt = PlaneNode(engine,
                size = Size(WT * 0.96f, WT * 0.96f, 0f),
                materialInstance = mat(r.floorAlt)).apply {
                position = Position(wX(tx + 0.5f), 0.006f, wZ(ty + 0.5f))
                rotation = Float3(-90f, 0f, 0f)
                isHittable = false
            }
            nodes += alt
        }
    }
    // doorway floor
    PlaneNode(engine, size = Size(WT, WT, 0f),
        materialInstance = mat(0xFF2A3444.toInt())).apply {
        position = Position(wX(15.5f), 0.004f, wZ(7.5f))
        rotation = Float3(-90f, 0f, 0f)
        name = "floor:door"
    }.also { nodes += it }

    // ---------- walls ----------
    for (y in 0 until OfficeMap.H) for (x in 0 until OfficeMap.W) {
        if (OfficeMap.tileAt(x, y) != OfficeMap.WALL) continue
        val southEdge = y == OfficeMap.H - 2 && OfficeMap.tileAt(x, y - 1) != OfficeMap.VOID
        val h = if (southEdge) 0.24f else WALL_H
        val yPos = if (southEdge) h / 2f else h / 2f
        box(WT + 0.02f, h, WT + 0.02f, 0xFF141B2B.toInt(),
            wX(x + 0.5f), yPos, wZ(y + 0.5f), name = "wall")
    }
    // door frame: jambs on the north/south edges of the doorway tile
    // (15,7) — the wall runs N-S so the opening is crossed along X
    box(0.36f, WALL_H, 0.1f, 0xFF2A3A55.toInt(), wX(15.5f), WALL_H / 2f, wZ(7.04f))
    box(0.36f, WALL_H, 0.1f, 0xFF2A3A55.toInt(), wX(15.5f), WALL_H / 2f, wZ(7.96f))
    // header beam across the top of the opening
    box(WT * 0.96f, 0.14f, WT * 0.96f, 0xFF1E293B.toInt(),
        wX(15.5f), WALL_H - 0.07f, wZ(7.5f))

    // ---------- furniture ----------
    val furnTag = "furn:"
    OfficeMap.furniture.forEachIndexed { i, f ->
        val tag = "$furnTag$i"
        val cx = wX(f.x + f.w / 2f); val cz = wZ(f.y + f.h / 2f)
        val fw = f.w * WT; val fd = f.h * WT
        when (f.kind) {
            OfficeMap.FurnKind.DESK -> {
                val topY = 0.74f
                box(fw * 0.96f, 0.07f, fd * 0.9f, 0xFF3A4A66.toInt(),
                    cx, topY, cz, tag)
                // modesty panel
                box(fw * 0.96f, 0.5f, 0.05f, 0xFF2C3A55.toInt(),
                    cx, topY - 0.3f, cz - fd * 0.42f, tag)
                // legs
                for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f))
                    box(0.07f, topY - 0.04f, 0.07f, 0xFF232F47.toInt(),
                        cx + sx * (fw * 0.44f), (topY - 0.04f) / 2f,
                        cz + sz * (fd * 0.38f), tag)
                // monitors face +z (agent sits south of desk)
                val nMon = f.variant.coerceIn(1, 3)
                for (m in 0 until nMon) {
                    val mx = cx + (m - (nMon - 1) / 2f) * 0.42f
                    cyl(0.03f, 0.22f, 0xFF1A2233.toInt(), mx, topY + 0.13f, cz - 0.06f, tag, 8)
                    screen("mon:$i", 512, 320, 0.5f, 0.31f,
                        mx, topY + 0.36f, cz + 0.02f, 0f, tag)
                    box(0.54f, 0.34f, 0.03f, 0xFF0A0F1C.toInt(),
                        mx, topY + 0.36f, cz - 0.005f, tag)
                }
                // keyboard
                box(0.42f, 0.02f, 0.16f, 0xFF1A2233.toInt(),
                    cx, topY + 0.045f, cz + 0.14f, tag)
            }
            OfficeMap.FurnKind.CHAIR -> {
                box(0.42f, 0.07f, 0.42f, 0xFF2E3D5C.toInt(), cx, 0.45f, cz, tag)
                box(0.42f, 0.5f, 0.07f, 0xFF2E3D5C.toInt(),
                    cx, 0.72f, cz - 0.18f, tag)
                cyl(0.04f, 0.44f, 0xFF232F47.toInt(), cx, 0.22f, cz, tag, 8)
            }
            OfficeMap.FurnKind.TABLE -> {
                val topY = 0.74f
                box(fw * 0.96f, 0.08f, fd * 0.96f, 0xFF4A3B2E.toInt(), cx, topY, cz, tag)
                for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f))
                    box(0.09f, topY - 0.05f, 0.09f, 0xFF33291F.toInt(),
                        cx + sx * (fw * 0.44f), (topY - 0.05f) / 2f,
                        cz + sz * (fd * 0.42f), tag)
                // centerpiece holo-lite
                cyl(0.16f, 0.05f, 0xFF1A2233.toInt(), cx, topY + 0.05f, cz, tag, 12)
                sph(0.07f, 0xFFB18CFF.toInt(), cx, topY + 0.22f, cz, tag)
            }
            OfficeMap.FurnKind.SOFA -> {
                box(fw * 0.96f, 0.32f, fd * 0.9f, 0xFF37466B.toInt(), cx, 0.2f, cz, tag)
                box(fw * 0.96f, 0.55f, 0.16f, 0xFF2C3A5E.toInt(),
                    cx, 0.62f, cz - fd * 0.38f, tag)
                for (sx in listOf(-1f, 1f))
                    box(0.14f, 0.4f, fd * 0.9f, 0xFF2C3A5E.toInt(),
                        cx + sx * fw * 0.44f, 0.42f, cz, tag)
                // cushions
                val n = f.w.coerceAtLeast(2)
                for (k in 0 until n)
                    box(fw / n * 0.8f, 0.12f, fd * 0.6f, 0xFF42548C.toInt(),
                        cx - fw / 2f + fw * (k + 0.5f) / n, 0.42f, cz + 0.03f, tag)
            }
            OfficeMap.FurnKind.COFFEE -> {
                box(0.55f, 0.85f, 0.5f, 0xFF2A3348.toInt(), cx, 0.43f, cz, tag)
                box(0.6f, 0.08f, 0.55f, 0xFF3A4666.toInt(), cx, 0.9f, cz, tag)
                box(0.4f, 0.3f, 0.02f, 0xFF151B2E.toInt(), cx, 0.6f, cz + 0.26f, tag)
                box(0.34f, 0.2f, 0.01f, 0xFF38D6FF.toInt(), cx, 0.62f, cz + 0.275f, tag)
            }
            OfficeMap.FurnKind.PLANT -> {
                cyl(0.16f, 0.3f, 0xFF4A3B52.toInt(), cx, 0.15f, cz, tag, 10)
                sph(0.3f, 0xFF2E7D4F.toInt(), cx, 0.62f, cz, tag)
                sph(0.2f, 0xFF3A9D63.toInt(), cx + 0.14f, 0.5f, cz + 0.08f, tag)
            }
            OfficeMap.FurnKind.SHELF -> {
                box(fw * 0.9f, 1.9f, 0.34f, 0xFF2A3348.toInt(), cx, 0.95f, cz, tag)
                for (lvl in 0 until 4) {
                    box(fw * 0.86f, 0.05f, 0.3f, 0xFF3A4666.toInt(),
                        cx, 0.35f + lvl * 0.45f, cz, tag)
                    // books
                    var bx = cx - fw * 0.36f
                    var k = 0
                    while (bx < cx + fw * 0.3f) {
                        val bw = 0.07f + ((k * 37 + f.x) % 3) * 0.02f
                        val bh = 0.22f + ((k * 53 + f.y) % 4) * 0.04f
                        val cols = intArrayOf(0xFF38D6FF.toInt(), 0xFFB18CFF.toInt(),
                            0xFF3DDC97.toInt(), 0xFFFBBF24.toInt(), 0xFFFB7185.toInt())
                        box(bw, bh, 0.2f, cols[(k + f.x + f.y) % cols.size],
                            bx + bw / 2f, 0.35f + lvl * 0.45f + 0.03f + bh / 2f, cz, tag)
                        bx += bw + 0.015f; k++
                    }
                }
                screen("shelf:$i", 256, 192, fw * 0.7f, 0.3f,
                    cx, 1.15f, cz + 0.19f, 0f, tag)
            }
            OfficeMap.FurnKind.BOARD -> {
                // task board on south wall — faces north (-z)
                for (sx in listOf(-1f, 1f))
                    box(0.06f, 1.3f, 0.06f, 0xFF232F47.toInt(),
                        cx + sx * fw * 0.42f, 0.65f, cz - fd * 0.2f, tag)
                box(fw * 0.96f, 1.0f, 0.07f, 0xFF141B2B.toInt(),
                    cx, 1.35f, cz - fd * 0.2f, tag)
                screen("board", 512, 384, fw * 0.9f, 0.85f,
                    cx, 1.38f, cz - fd * 0.2f + 0.045f, 180f, tag)
            }
            OfficeMap.FurnKind.SCREEN -> {
                // big wall screen, north wall — faces south (+z)
                box(fw * 0.98f, 0.8f, 0.08f, 0xFF0A0F1C.toInt(), cx, 1.6f, cz, tag)
                screen("meeting", 640, 360, fw * 0.9f, 0.68f,
                    cx, 1.62f, cz + 0.05f, 0f, tag)
            }
            OfficeMap.FurnKind.WHITEBOARD -> {
                val south = f.y > 8
                val yaw = if (south) 180f else 0f
                box(fw * 0.96f, 0.95f, 0.06f, 0xFF1A2233.toInt(), cx, 1.5f, cz, tag)
                screen(if (south) "feed" else "feed2", 512, 384, fw * 0.88f, 0.8f,
                    cx, 1.52f, cz + if (south) -0.045f else 0.045f, yaw, tag)
            }
            OfficeMap.FurnKind.HOLO -> {
                cyl(0.3f, 0.55f, 0xFF1A2233.toInt(), cx, 0.28f, cz, tag, 14)
                cyl(0.4f, 0.04f, 0xFFB18CFF.toInt(), cx, 0.58f, cz, tag, 20)
                val orb = sph(0.17f, 0xFF8B5CF6.toInt(), cx, 1.15f, cz, tag)
                // holo screen above pedestal
                screen("holo", 256, 256, 0.6f, 0.6f, cx, 1.75f, cz, 0f, tag)
                orb.isHittable = false
            }
            OfficeMap.FurnKind.SERVER -> {
                box(fw * 0.8f, 1.9f, fd * 0.7f, 0xFF11151F.toInt(), cx, 0.95f, cz, tag)
                // LED front screen
                screen("server", 128, 256, fw * 0.66f, 1.6f,
                    cx, 0.95f, cz + fd * 0.36f + 0.02f, 0f, tag)
                for (k in 0 until 3)
                    box(fw * 0.7f, 0.04f, 0.02f, 0xFF38D6FF.toInt(),
                        cx, 0.4f + k * 0.5f, cz + fd * 0.37f, tag)
            }
            OfficeMap.FurnKind.NEON -> {
                val accent = if (f.room == "dev") 0xFF22D3EE.toInt() else 0xFFA78BFA.toInt()
                box(fw * 0.96f, 0.045f, 0.045f, accent, cx, 0.05f, cz, tag, 0.4f)
                box(0.045f, 0.045f, fd * 0.9f, accent, cx - fw * 0.46f, 0.05f, cz, tag, 0.4f)
            }
            OfficeMap.FurnKind.RUG -> {
                PlaneNode(engine, size = Size(fw * 0.94f, fd * 0.9f, 0f),
                    materialInstance = mat(if (f.room == "dev") 0xFF22333A.toInt()
                        else 0xFF1F3A2C.toInt())).apply {
                    position = Position(cx, 0.012f, cz)
                    rotation = Float3(-90f, 0f, 0f)
                    name = tag
                    isHittable = false
                }.also { nodes += it }
            }
            OfficeMap.FurnKind.LOCKER -> {
                box(fw * 0.9f, 1.8f, fd * 0.85f, 0xFF2C3A55.toInt(), cx, 0.9f, cz, tag)
                box(fw * 0.4f, 1.6f, 0.03f, 0xFF3A4A66.toInt(),
                    cx - fw * 0.18f, 0.9f, cz + fd * 0.44f, tag)
                box(fw * 0.4f, 1.6f, 0.03f, 0xFF3A4A66.toInt(),
                    cx + fw * 0.18f, 0.9f, cz + fd * 0.44f, tag)
            }
            OfficeMap.FurnKind.VENDING -> {
                box(0.62f, 1.75f, 0.58f, 0xFF232F47.toInt(), cx, 0.88f, cz, tag)
                screen("vending", 128, 256, 0.5f, 0.8f,
                    cx, 1.0f, cz + 0.3f, 0f, tag)
            }
            OfficeMap.FurnKind.TREE, OfficeMap.FurnKind.FOUNTAIN -> {
                // not used in current layout — minimal placeholder
                cyl(0.1f, 0.7f, 0xFF4A3B2E.toInt(), cx, 0.35f, cz, tag, 8)
                sph(0.35f, 0xFF2E7D4F.toInt(), cx, 0.95f, cz, tag)
            }
        }
    }

    // ---------- room labels (billboard text) ----------
    val roomLabels = mutableListOf<Node>()
    for (r in OfficeMap.rooms) {
        val bmp = roomLabelBitmap(r.name, r.accent)
        val n = ImageNode(ml, bmp, size = Size(2.6f, 0.5f, 0f)).apply {
            position = Position(wX(r.cx.toFloat()), 2.1f, wZ(r.y + 1.2f))
            name = "roomlabel:${r.id}"
            isHittable = false
        }
        nodes += n
        roomLabels += n
    }

    // ---------- lights ----------
    val main = LightNode(engine, LightManager.Type.DIRECTIONAL) {
        color(1f, 0.96f, 0.9f)
        intensity(220_000f)
        direction(0.35f, -1f, 0.45f)
        castShadows(false)
    }
    // warm pool dev studio
    LightNode(engine, LightManager.Type.POINT) {
        position(wX(7.5f), 2.4f, wZ(7.5f))
        val c = srgbToLinear(0xFFFB923C.toInt())
        color(c[0], c[1], c[2])
        intensityCandela(30f)
        falloff(8f)
        castShadows(false)
    }.also { nodes += it }
    // cool pool meeting room
    LightNode(engine, LightManager.Type.POINT) {
        position(wX(21.5f), 2.4f, wZ(7.5f))
        val c = srgbToLinear(0xFF4ADE80.toInt())
        color(c[0], c[1], c[2])
        intensityCandela(30f)
        falloff(8f)
        castShadows(false)
    }.also { nodes += it }
    // doorway accent
    LightNode(engine, LightManager.Type.POINT) {
        position(wX(15.5f), 2.2f, wZ(7.5f))
        val c = srgbToLinear(0xFFFBBF24.toInt())
        color(c[0], c[1], c[2])
        intensityCandela(18f)
        falloff(6f)
        castShadows(false)
    }.also { nodes += it }
    // neutral fill so furniture reads even at grazing angles
    LightNode(engine, LightManager.Type.POINT) {
        position(0f, 4.5f, 0f)
        color(0.55f, 0.62f, 0.75f)
        intensityCandela(20f)
        falloff(14f)
        castShadows(false)
    }.also { nodes += it }

    return Built(nodes, mats, screens, agentSprites, main, roomLabels)
}

// ============================== bitmaps ==============================

private fun labelBitmap(oa: OfficeAgent, status: OfficeStatus): Bitmap {
    val w = 512; val h = 96
    val (b, c) = newCanvas(w, h)
    // pill background
    c.box(30f, 18f, w - 60f, h - 36f, 0xCC0B0F18.toInt(), 40f)
    // status dot
    c.box(56f, h / 2f - 8f, 16f, 16f, statusColorInt(status), 8f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F6FF.toInt(); textSize = 34f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    c.drawText(oa.agent.name.take(18), 88f, h / 2f + 12f, p)
    return b
}

private fun bubbleBitmap(text: String, bg: Int): Bitmap {
    val w = 512; val h = 128
    val (b, c) = newCanvas(w, h)
    c.box(24f, 22f, w - 48f, h - 44f, bg, 36f)
    // tail
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bg; style = Paint.Style.FILL
    }
    val path = android.graphics.Path().apply {
        moveTo(w / 2f - 14f, h - 20f)
        lineTo(w / 2f + 14f, h - 20f)
        lineTo(w / 2f, h - 2f)
        close()
    }
    c.drawPath(path, p)
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F6FF.toInt(); textSize = 36f
        typeface = Typeface.DEFAULT
    }
    // center-ish vertically
    c.drawText(text.take(30), w / 2f, h / 2f + 13f, tp.apply { textAlign = Paint.Align.CENTER })
    return b
}

private fun roomLabelBitmap(name: String, accent: Int): Bitmap {
    val w = 512; val h = 96
    val (b, c) = newCanvas(w, h)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent; textSize = 44f; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(8f, 0f, 3f, 0xAA000000.toInt())
    }
    c.drawText(name, w / 2f, h / 2f + 15f, p)
    return b
}
