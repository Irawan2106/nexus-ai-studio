package com.nexus.studio.office

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.navigation.NavHostController
import com.google.gson.JsonParser
import com.nexus.studio.NexusViewModel
import com.nexus.studio.data.AgentMessage
import com.nexus.studio.data.AgentTask
import com.nexus.studio.data.OfficeCommand
import com.nexus.studio.ui.NexusCard
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.ui.NexusStatusIndicator
import com.nexus.studio.ui.NexusSectionHeader
import com.nexus.studio.ui.NexusProgressBar
import com.nexus.studio.ui.nexusStatus
import com.nexus.studio.ui.modelLabel
import com.nexus.studio.ui.launchApkInstall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

private val clockFmt = SimpleDateFormat("HH:mm", Locale("id", "ID"))
private val dayFmt = SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))

// ================= ROOT =================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeScreen(vm: NexusViewModel, ovm: OfficeViewModel, nav: NavHostController) {
    val office by ovm.office.collectAsState()
    val actors by ovm.actors.collectAsState()
    val messages by ovm.db.agents().recentMessages().collectAsState(initial = emptyList())
    val busy by vm.busy.collectAsState()
    val commands by ovm.commands.collectAsState()
    val emotes by ovm.emotes.collectAsState()
    // APK-ready alerts: newest successful build per project that hasn't been
    // downloaded to the device yet (last 48 h only, so old builds don't nag)
    val apkAlerts = office.projects.mapNotNull { p ->
        office.builds
            .filter { it.projectId == p.id && it.conclusion == "success" }
            .maxByOrNull { it.runNumber }
            ?.takeIf {
                it.apkFileName.isBlank() &&
                    System.currentTimeMillis() - it.updatedAt < 48 * 3_600_000L
            }?.let { p to it }
    }
    val unnotifiedApk = apkAlerts.filter { !ovm.isApkNotified(it.second.id) }
    var apkPopup by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(unnotifiedApk.map { it.second.id }) {
        if (unnotifiedApk.isNotEmpty()) apkPopup = true
    }
    val isLandscape = LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE

    DisposableEffect(Unit) {
        ovm.officeVisible = true
        onDispose { ovm.officeVisible = false }
    }

    var showFeed by remember { mutableStateOf(true) }
    var feedOpen by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var showCommand by remember { mutableStateOf(false) }
    var mode3d by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<OfficeAgent?>(null) }
    var inspect by remember { mutableStateOf<InspectTarget?>(null) }
    var detailTask by remember { mutableStateOf<AgentTask?>(null) }

    // plan pipeline UI state — persisted commands drive these, so they
    // survive process death and re-appear when the app comes back
    val proposal = commands.firstOrNull { it.status == "proposing" }
    val executing = commands.firstOrNull { it.status == "executing" }
    val planRows = executing?.let { planRowsOf(it, office) }.orEmpty()

    if (isLandscape) {
        // fullscreen office: no scaffold bars, everything overlays the map
        Box(Modifier.fillMaxSize().background(NexusColors.Background)) {
            if (mode3d) {
                GodotOfficeView(Modifier.fillMaxSize(), ovm)
            } else {
                OfficeMapView(
                    office = office, actors = actors,
                    showLabels = ovm.showLabels,
                    showRoomLabels = ovm.showRoomLabels,
                    reducedMotion = ovm.reducedMotion || !ovm.animations,
                    perfMode = ovm.perfMode, initialZoom = ovm.zoom,
                    tickMs = ovm.tickIntervalMs, discussions = ovm.discussLines,
                    planTitle = executing?.let { planTitleOf(it, office) },
                    planRows = planRows,
                    emotes = emotes,
                    apkAlert = apkAlerts.size,
                    // keep the map canvas below the floating top bar so
                    // pinch-zoom/pan can never slide content under it
                    controlsLift = if (showTasks) 120.dp else 10.dp,
                    focusAgentId = selected?.agent?.id,
                    focusRoomId = (inspect as? InspectTarget.Room)?.room?.id,
                    onAgentClick = { oa -> selected = oa },
                    onInspect = { t -> inspect = t },
                    modifier = Modifier.fillMaxSize().padding(top = 58.dp),
                )
            }
            OfficeTopBar(
                office = office,
                showFeed = showFeed, showTasks = showTasks,
                onToggleFeed = { showFeed = !showFeed },
                onToggleTasks = { showTasks = !showTasks },
                onCommand = { showCommand = true },
                onSettings = { showSettings = true },
                onHome = { nav.navigate("dashboard") },
                mode3d = mode3d, onToggle3d = { mode3d = !mode3d },
                onNavigate = { r -> nav.navigate(r) },
                floating = true,
            )
            if (showFeed) {
                if (feedOpen) {
                    OfficeSidePanel(office, messages,
                        Modifier.align(Alignment.TopEnd).fillMaxHeight()
                            .width(250.dp).padding(8.dp),
                        onCollapse = { feedOpen = false })
                } else {
                    FeedPeekCard(office.events.firstOrNull(),
                        Modifier.align(Alignment.TopEnd).padding(8.dp),
                        onExpand = { feedOpen = true })
                }
            }
            if (showTasks && office.tasks.any {
                    it.status != "completed" && it.status != "failed" &&
                        it.status != "cancelled" }) {
                OfficeTaskStrip(office.tasks, office.agents,
                    onTaskClick = { detailTask = it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth())
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(NexusColors.Background)) {
            OfficeTopBar(
                office = office,
                showFeed = showFeed, showTasks = showTasks,
                onToggleFeed = { showFeed = !showFeed },
                onToggleTasks = { showTasks = !showTasks },
                onCommand = { showCommand = true },
                onSettings = { showSettings = true },
                mode3d = mode3d, onToggle3d = { mode3d = !mode3d },
                onNavigate = { r -> nav.navigate(r) },
            )

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (mode3d) {
                    GodotOfficeView(Modifier.fillMaxSize(), ovm)
                } else {
                    OfficeMapView(
                        office = office, actors = actors,
                        showLabels = ovm.showLabels,
                        showRoomLabels = ovm.showRoomLabels,
                        reducedMotion = ovm.reducedMotion || !ovm.animations,
                        perfMode = ovm.perfMode, initialZoom = ovm.zoom,
                        tickMs = ovm.tickIntervalMs, discussions = ovm.discussLines,
                        planTitle = executing?.let { planTitleOf(it, office) },
                        planRows = planRows,
                        emotes = emotes,
                        apkAlert = apkAlerts.size,
                        focusAgentId = selected?.agent?.id,
                        focusRoomId = (inspect as? InspectTarget.Room)?.room?.id,
                        onAgentClick = { oa -> selected = oa },
                        onInspect = { t -> inspect = t },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // right activity panel: compact card by default, tap to expand
                if (showFeed) {
                    if (feedOpen) {
                        OfficeSidePanel(office, messages,
                            Modifier.align(Alignment.TopEnd).fillMaxHeight()
                                .width(250.dp).padding(8.dp),
                            onCollapse = { feedOpen = false })
                    } else {
                        FeedPeekCard(office.events.firstOrNull(),
                            Modifier.align(Alignment.TopEnd).padding(8.dp),
                            onExpand = { feedOpen = true })
                    }
                }
            }

            if (showTasks) {
                OfficeTaskStrip(office.tasks, office.agents,
                    onTaskClick = { detailTask = it })
            }
        }
    }

    // ---- agent detail sheet ----
    selected?.let { oa ->
        AgentDetailSheet(
            oa = oa, ovm = ovm,
            lastMessage = messages.firstOrNull { it.agentId == oa.agent.id },
            onOpenChat = { nav.navigate("agent/${oa.agent.id}"); selected = null },
            onOpenRoute = { r -> selected = null; nav.navigate(r) },
            onDismiss = { selected = null },
        )
    }

    // ---- furniture / room inspect sheet ----
    inspect?.let { t ->
        InspectSheet(t, office, actors, messages, vm,
            reducedMotion = ovm.reducedMotion || !ovm.animations,
            onOpenAgent = { oa -> inspect = null; selected = oa },
            onRunReady = { vm.runReadyTasks() },
            onSummon = { rid -> ovm.summon(rid) },
            onOpenRoute = { r -> inspect = null; nav.navigate(r) },
            onCommand = { inspect = null; showCommand = true },
            onToggleMotion = { ovm.updateReducedMotion(!ovm.reducedMotion) },
            onDismiss = { inspect = null })
    }

    detailTask?.let { t ->
        val agentName = office.agents.firstOrNull { it.agent.id == t.agentId }?.agent?.name ?: "unassigned"
        AlertDialog(
            onDismissRequest = { detailTask = null },
            title = { Text(t.title) },
            text = {
                Column(Modifier.height(360.dp).verticalScroll(rememberScrollState())) {
                    Text("Status: ${t.status} · Agent: $agentName · Prio: ${t.priority}")
                    if (t.dependsOn.isNotBlank()) Text("Depends on: ${t.dependsOn}")
                    if (t.description.isNotBlank()) Text("\n${t.description}")
                    if (t.progress in 1..99) Text("Progress: ${t.progress}%")
                    if (t.result.isNotBlank())
                        Text("\n--- RESULT ---\n${t.result.take(3000)}",
                            color = NexusColors.Success,
                            style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { detailTask = null }) { Text("Tutup") } },
        )
    }

    if (showSettings) {
        OfficeSettingsDialog(ovm) { showSettings = false }
    }
    if (showCommand) {
        OfficeCommandDialog(vm, ovm, office, busy) { showCommand = false }
    }
    // manager's plan options — appears whenever a command reaches
    // "proposing", including after a process restart
    proposal?.let { cmd ->
        PlanOptionsDialog(cmd, ovm) { ovm.choosePlan(cmd.id, it) }
    }

    // ---- APK ready popup: once per build, balloon stays until downloaded ----
    if (apkPopup && unnotifiedApk.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = {
                apkPopup = false
                ovm.markApkNotified(unnotifiedApk.map { it.second.id })
            },
            title = { Text("APK SIAP DIDOWNLOAD") },
            text = {
                Column {
                    Text("Build terbaru sukses — APK menunggu di monitor CEO:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NexusColors.TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    unnotifiedApk.forEach { (p, b) ->
                        Text("• ${p.name} — run #${b.runNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextSecondary)
                    }
                }
            },
            confirmButton = {
                com.nexus.studio.ui.NexusPrimaryButton("Buka Monitor CEO", {
                    apkPopup = false
                    ovm.markApkNotified(unnotifiedApk.map { it.second.id })
                    OfficeMap.furniture.firstOrNull {
                        it.kind == OfficeMap.FurnKind.SCREEN && it.room == "exec"
                    }?.let { inspect = InspectTarget.Furniture(it) }
                })
            },
            dismissButton = {
                com.nexus.studio.ui.NexusSecondaryButton("Nanti", {
                    apkPopup = false
                    ovm.markApkNotified(unnotifiedApk.map { it.second.id })
                })
            },
        )
    }
}

// ================= TOP BAR =================

@Composable
private fun OfficeTopBar(
    office: OfficeState,
    showFeed: Boolean, showTasks: Boolean,
    onToggleFeed: () -> Unit, onToggleTasks: () -> Unit,
    onCommand: () -> Unit, onSettings: () -> Unit,
    onHome: (() -> Unit)? = null, floating: Boolean = false,
    mode3d: Boolean = false, onToggle3d: (() -> Unit)? = null,
    onNavigate: ((String) -> Unit)? = null,
) {
    Column(
        Modifier.then(
            if (floating) Modifier.padding(8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NexusColors.Surface)
                .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
            else Modifier
        )
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(if (floating) Color.Transparent else NexusColors.Surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("AI OFFICE", color = NexusColors.Primary,
                fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.width(10.dp))
            val online = office.agents.count { it.status != OfficeStatus.OFFLINE }
            Text("$online online · ${office.runningCount} aktif · ${office.doneCount} done · ${office.failCount} fail",
                style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary, maxLines = 1,
                modifier = Modifier.weight(1f))
            // buttons live in their own horizontally-scrollable row — the
            // bar has more actions than fit on narrow screens, and a plain
            // Row would clip the trailing ones (Set, 3D) off-screen
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                if (onHome != null) {
                    OfficeBarButton("Home", Icons.Default.Dashboard, onHome)
                }
                OfficeBarButton("Perintah", Icons.Default.Send, onCommand)
                if (onNavigate != null) {
                    OfficeBarButton("Board", Icons.Default.Build) { onNavigate("tasks") }
                    OfficeBarButton("Obs", Icons.Default.Dashboard) { onNavigate("observer") }
                }
                OfficeBarButton(if (showFeed) "Feed ✓" else "Feed", Icons.Default.Forum, onToggleFeed)
                OfficeBarButton(if (showTasks) "Task ✓" else "Task", Icons.Default.Build, onToggleTasks)
                if (onToggle3d != null) {
                    OfficeBarButton(if (mode3d) "3D ✓" else "3D",
                        Icons.Default.ViewInAr, onToggle3d)
                }
                OfficeBarButton("Set", Icons.Default.Settings, onSettings)
            }
        }
        if (!floating) HorizontalDivider(color = NexusColors.Border, thickness = 1.dp)
    }
}

@Composable
private fun OfficeBarButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                            onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(icon, null, tint = NexusColors.Primary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = NexusColors.TextSecondary,
            style = MaterialTheme.typography.labelSmall)
    }
}

// ================= MAP =================

private val MAP_W = ObliqueArt.MAP_W
private val MAP_H = ObliqueArt.MAP_H

/** Hosts the embedded Godot engine (godot/ project) as a Fragment inside
 *  the Compose tree. The engine renders the 3D office diorama; the 2D
 *  OfficeMapView stays available via the "3D" top-bar toggle. */
@Composable
private fun GodotOfficeView(modifier: Modifier = Modifier, ovm: OfficeViewModel) {
    val activity = LocalContext.current as? androidx.fragment.app.FragmentActivity
    val containerId = remember { android.view.View.generateViewId() }
    DisposableEffect(ovm) {
        ovm.godotActive = true
        onDispose { ovm.godotActive = false }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { c ->
            androidx.fragment.app.FragmentContainerView(c).apply { id = containerId }
        },
        modifier = modifier,
    )
    DisposableEffect(activity, containerId) {
        val fm = activity?.supportFragmentManager
        val id = containerId
        if (fm != null && id != 0 && fm.findFragmentById(id) == null) {
            fm.beginTransaction()
                .replace(id, org.godotengine.godot.GodotFragment().also { f ->
                    (activity as? com.nexus.studio.MainActivity)?.godotFragment = f
                })
                .commitNowAllowingStateLoss()
        }
        onDispose {
            if (fm != null && id != 0) {
                fm.findFragmentById(id)?.let {
                    fm.beginTransaction().remove(it).commitNowAllowingStateLoss()
                }
                (activity as? com.nexus.studio.MainActivity)?.godotFragment = null
            }
        }
    }
}

@Composable
private fun OfficeMapView(
    office: OfficeState, actors: Map<Long, ActorState>,
    showLabels: Boolean, showRoomLabels: Boolean = true,
    reducedMotion: Boolean, perfMode: Boolean,
    initialZoom: Float = 1f,
    tickMs: Int = 120, discussions: Map<Long, String> = emptyMap(),
    planTitle: String? = null, planRows: List<PlanRow> = emptyList(),
    emotes: Map<Long, Pair<String, Long>> = emptyMap(),
    apkAlert: Int = 0,
    controlsLift: Dp = 10.dp,
    focusAgentId: Long? = null, focusRoomId: String? = null,
    onAgentClick: (OfficeAgent) -> Unit,
    onInspect: (InspectTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val sheet = remember {
        runCatching {
            ctx.assets.open("kenney_chars.png").use { BitmapFactory.decodeStream(it) }
                ?.asImageBitmap()?.also { ObliqueArt.sheet = it }
        }.getOrNull()
    }
    val mapImg = remember { ObliqueArt.renderMap() }
    val mapFull = remember { ObliqueArt.renderMapFull() }
    val tm = rememberTextMeasurer()
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var camScale by remember { mutableFloatStateOf(initialZoom) }
    var camOffset by remember { mutableStateOf(Offset.Zero) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // ~60fps redraw; actor positions interpolate between 120ms logic ticks
    LaunchedEffectTicker(perfMode) { nowMs = System.currentTimeMillis() }

    val latestAgents by rememberUpdatedState(office.agents)
    val latestActors by rememberUpdatedState(actors)
    val latestView by rememberUpdatedState(viewSize)
    val latestScale by rememberUpdatedState(camScale)
    val latestOffset by rememberUpdatedState(camOffset)

    // focus camera on the selected agent (once per selection, not every tick)
    androidx.compose.runtime.LaunchedEffect(focusAgentId) {
        val id = focusAgentId ?: return@LaunchedEffect
        val a = latestActors[id] ?: return@LaunchedEffect
        if (viewSize.width == 0) return@LaunchedEffect
        val fit = min(viewSize.width / MAP_W.toFloat(),
            viewSize.height / MAP_H.toFloat())
        val s = fit * camScale
        camOffset = Offset(s * (MAP_W / 2f - ObliqueArt.footX(a.x)),
            s * (MAP_H / 2f - ObliqueArt.footY(a.y)))
    }

    // focus camera on the inspected room's center (once per selection)
    androidx.compose.runtime.LaunchedEffect(focusRoomId) {
        val rid = focusRoomId ?: return@LaunchedEffect
        val r = OfficeMap.room(rid) ?: return@LaunchedEffect
        if (viewSize.width == 0) return@LaunchedEffect
        val fit = min(viewSize.width / MAP_W.toFloat(),
            viewSize.height / MAP_H.toFloat())
        val s = fit * camScale
        val wx = ObliqueArt.tileX(r.cx.toFloat()) + ObliqueArt.TILE_PX / 2f
        val wy = ObliqueArt.tileY(r.cy.toFloat()) + ObliqueArt.TILE_PX / 2f
        camOffset = Offset(s * (MAP_W / 2f - wx), s * (MAP_H / 2f - wy))
    }

    BoxWithConstraints(modifier.onSizeChanged { viewSize = it }) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        camScale = (camScale * zoom).coerceIn(0.5f, 5f)
                        camOffset += pan
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { tap ->
                            val oa = hitAgent(tap, latestView, latestScale, latestOffset,
                                latestAgents, latestActors)
                            if (oa != null) onAgentClick(oa)
                            else worldTap(tap, latestView, latestScale, latestOffset)
                                ?.let { (wx, wy) -> hitObject(wx, wy)?.let(onInspect) }
                        },
                        onDoubleTap = {
                            camScale = (camScale * 1.7f).coerceIn(0.5f, 5f)
                        },
                    )
                }
        ) {
            if (viewSize.width == 0) return@Canvas
            val fit = min(size.width / MAP_W.toFloat(), size.height / MAP_H.toFloat())
            val s = fit * camScale
            val baseX = (size.width - MAP_W * s) / 2f + camOffset.x
            val baseY = (size.height - MAP_H * s) / 2f + camOffset.y

            withTransform({
                translate(baseX, baseY)
                scale(s, s, pivot = Offset.Zero)
            }) {
                drawImage(mapImg, dstSize = IntSize(MAP_W, MAP_H),
                    filterQuality = FilterQuality.None)
                drawLights(nowMs, reducedMotion)
                drawAmbient(nowMs, reducedMotion)
                if (showRoomLabels) drawRoomLabels(tm, s)
                if (planTitle != null && planRows.isNotEmpty())
                    drawPlanBoard(tm, planTitle, planRows, s)
                if (apkAlert > 0) drawApkAlert(tm, nowMs, s, apkAlert)
                drawConnectors(office.events, actors, nowMs, s)
                drawAgents(office.agents, actors, office.events, nowMs, reducedMotion,
                    showLabels, tm, s, tickMs, discussions, emotes)
                // cinematic vignette — darkens edges so light pools and
                // agents carry the frame (night-ops grade)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.Transparent,
                            Color(0x6605070C)),
                        center = Offset(MAP_W / 2f, MAP_H / 2f),
                        radius = maxOf(MAP_W, MAP_H) * 0.72f),
                    size = Size(MAP_W.toFloat(), MAP_H.toFloat()))
            }
        }

        // mini-map: live overview of the whole HQ, bottom-left corner
        Image(
            bitmap = mapFull, contentDescription = "Peta kantor",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = controlsLift + 46.dp)
                .size(width = 128.dp, height = 82.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(NexusColors.Surface.copy(alpha = 0.88f))
                .border(1.dp, NexusColors.Border, RoundedCornerShape(8.dp)),
        )

        // zoom controls
        Column(
            Modifier.align(Alignment.BottomEnd).padding(bottom = controlsLift, end = 10.dp, top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OfficeZoomButton(Icons.Default.Add, "Zoom in") {
                camScale = (camScale * 1.3f).coerceIn(0.5f, 5f)
            }
            OfficeZoomButton(Icons.Default.Remove, "Zoom out") {
                camScale = (camScale / 1.3f).coerceIn(0.5f, 5f)
            }
            OfficeZoomButton(Icons.Default.Refresh, "Reset view") {
                camScale = initialZoom; camOffset = Offset.Zero
            }
        }
    }
}

@Composable
private fun OfficeZoomButton(icon: androidx.compose.ui.graphics.vector.ImageVector,
                             desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
            .background(NexusColors.Surface.copy(alpha = 0.9f))
            .border(1.dp, NexusColors.Border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = NexusColors.Primary, modifier = Modifier.size(16.dp)) }
}

@Composable
private fun LaunchedEffectTicker(perfMode: Boolean, onTick: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(perfMode) {
        while (true) {
            kotlinx.coroutines.delay(if (perfMode) 100 else 16)
            onTick()
        }
    }
}

/** Living-environment pass: server LEDs blink, neon strips flicker,
 *  fountain sparkles, desk monitors glow. Cheap per-frame accents —
 *  the furniture bodies stay baked in the cached sprites. */
private fun DrawScope.drawAmbient(now: Long, reducedMotion: Boolean) {
    for (f in OfficeMap.furniture) {
        val x0 = ObliqueArt.tileX(f.x.toFloat()); val y0 = ObliqueArt.tileY(f.y.toFloat())
        val w = f.w * ObliqueArt.TILE_PX; val h = f.h * ObliqueArt.TILE_PX
        when (f.kind) {
            OfficeMap.FurnKind.SERVER -> {
                val n = f.w * f.h * 3
                for (i in 0 until n) {
                    val on = ((now / 380 + (i * 7 + f.x * 3).toLong()) % 5) < 2
                    val dx = x0 + 8 + ((i * 37) % (w - 20).toInt().coerceAtLeast(8))
                    val dy = y0 + 10 + ((i * 53) % (h - 24).toInt().coerceAtLeast(8))
                    drawCircle(if (on) Color(0xFF2BE66C) else Color(0xFF33404F),
                        radius = 2.4f, center = Offset(dx.toFloat(), dy.toFloat()))
                }
            }
            OfficeMap.FurnKind.NEON -> {
                val acc = OfficeMap.room(f.room)?.accent ?: 0xFF7DD3FC.toInt()
                val flick = if (reducedMotion) 0.4f else {
                    val base = 0.22 + 0.16 * kotlin.math.sin(now / 130.0 + f.x * 2.7)
                    val drop = if (((now / 97 + f.x.toLong()) % 23) == 0L) -0.12 else 0.0
                    (base + drop).toFloat().coerceIn(0f, 0.5f)
                }
                drawRect(Color(acc).copy(alpha = flick),
                    Offset(x0 - 3f, y0 + h / 2 - 6f), Size(w + 6f, 12f))
            }
            OfficeMap.FurnKind.FOUNTAIN -> {
                val cx = x0 + w / 2; val cy = y0 + h / 2
                for (i in 0 until 4) {
                    val t = now / 300.0 + i * 1.7
                    val dx = cx + kotlin.math.sin(t).toFloat() * w * 0.22f
                    val dy = cy - 6 - (((now / 500 + i * 3L) % 4).toFloat()) * 4f -
                        kotlin.math.cos(t).toFloat() * 3f
                    drawCircle(Color(0xFFBFE9FF).copy(alpha = 0.8f),
                        radius = 2f, center = Offset(dx, dy))
                }
            }
            OfficeMap.FurnKind.DESK -> {
                // monitor glow pulse — sells "powered on" workstations
                val cx = x0 + w / 2
                val pulse = if (reducedMotion) 0.10f else
                    0.08f + 0.05f * kotlin.math.sin(now / 900.0 + f.x).toFloat()
                drawCircle(Color(0xFF46A0E8).copy(alpha = pulse),
                    radius = w * 0.55f, center = Offset(cx, y0 + 12f))
            }
            else -> {}
        }
    }
}

/** DrawScope.drawText(text,...) derives its layout constraint from the
 *  remaining canvas width, which goes negative for offscreen labels and
 *  crashes the app. Measure first, then draw the layout result directly. */
private fun DrawScope.drawLabel(
    tm: androidx.compose.ui.text.TextMeasurer, text: String,
    topLeft: Offset, style: TextStyle,
) {
    drawText(tm.measure(text, style), color = style.color,
        topLeft = topLeft)
}

private fun DrawScope.drawRoomLabels(tm: androidx.compose.ui.text.TextMeasurer,
                                      s: Float) {
    val style = TextStyle(color = NexusColors.TextSecondary.copy(alpha = 0.35f),
        fontSize = (8f / s).sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    for (r in OfficeMap.rooms) {
        val label = r.name
        val wpx = tm.measure(label, style).size.width
        drawLabel(tm, label,
            Offset(ObliqueArt.tileX(r.cx.toFloat()) + ObliqueArt.TILE_PX / 2f - wpx / 2f,
                ObliqueArt.tileY(r.innerY.toFloat()) + 6f),
            style)
    }
}

/** Warm light pools over every room + corridor so nothing stays pitch dark. */
private fun DrawScope.drawLights(now: Long, reducedMotion: Boolean) {
    for (l in OfficeMap.lights) {
        // subtle flicker keeps the office feeling alive (skipped in reduced motion)
        val flicker = if (reducedMotion) 1f else
            0.92f + 0.08f * kotlin.math.sin(now / 700f + l.x)
        val c = Color(l.color)
        val r = l.radius * ObliqueArt.TILE_PX
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(c.copy(alpha = 0.16f * flicker), Color.Transparent),
                center = Offset(ObliqueArt.tileX(l.x), ObliqueArt.tileY(l.y)),
                radius = r,
            ),
            radius = r,
            center = Offset(ObliqueArt.tileX(l.x), ObliqueArt.tileY(l.y)),
        )
        // small bright bulb core at each fixture point
        drawCircle(c.copy(alpha = 0.5f * flicker), radius = 2.2f,
            center = Offset(ObliqueArt.tileX(l.x), ObliqueArt.tileY(l.y)))
    }
}

// ================= PLAN BOARD (meeting room screen) =================

private data class PlanRow(val title: String, val status: String, val agent: String)

/** Live stage rows for the executing command, joined with real task state. */
private fun planRowsOf(cmd: OfficeCommand, office: OfficeState): List<PlanRow> {
    val arr = try {
        JsonParser.parseString(cmd.stagesJson).asJsonArray
    } catch (_: Exception) { return emptyList() }
    return (0 until arr.size()).map { i ->
        val o = arr.get(i).asJsonObject
        val taskId = o.get("taskId")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val t = office.tasks.firstOrNull { it.id == taskId }
        val agent = office.agents.firstOrNull { it.agent.id == t?.agentId }
            ?.agent?.name ?: ""
        PlanRow(
            title = o.get("title")?.takeIf { it.isJsonPrimitive }?.asString
                ?: "Stage ${i + 1}",
            status = t?.status ?: "pending",
            agent = agent,
        )
    }
}

private fun planTitleOf(cmd: OfficeCommand, office: OfficeState): String {
    val key = try {
        val arr = JsonParser.parseString(cmd.optionsJson).asJsonArray
        if (cmd.chosenIndex in 0 until arr.size())
            arr.get(cmd.chosenIndex).asJsonObject
                .get("key")?.takeIf { it.isJsonPrimitive }?.asString
        else null
    } catch (_: Exception) { null }
    val done = planRowsOf(cmd, office).count { it.status == "completed" }
    val total = planRowsOf(cmd, office).size
    return "RENCANA ${key ?: ""} · $done/$total"
}

/** The plan board hangs on the command-plaza board — the "monitor" the user
 *  asked for: stages tick off live as tasks complete. */
private fun DrawScope.drawPlanBoard(
    tm: androidx.compose.ui.text.TextMeasurer,
    title: String, rows: List<PlanRow>, s: Float,
) {
    val w = 7.0f * ObliqueArt.TILE_PX
    val x0 = ObliqueArt.tileX(OfficeMap.boardPos.first) + ObliqueArt.TILE_PX / 2f - w / 2f
    val y0 = ObliqueArt.tileY(15f) + 2f
    val shown = rows.take(6)
    val rowH = 8.5f
    val h = 11f + shown.size * rowH + 3f
    // glow backing so it reads as a lit screen
    drawRoundRect(NexusColors.Primary.copy(alpha = 0.12f),
        Offset(x0 - 2f, y0 - 2f), Size(w + 4f, h + 4f),
        cornerRadius = CornerRadius(4f))
    drawRoundRect(NexusColors.Surface.copy(alpha = 0.94f),
        Offset(x0, y0), Size(w, h), cornerRadius = CornerRadius(3f))
    drawRoundRect(NexusColors.Primary.copy(alpha = 0.75f),
        Offset(x0, y0), Size(w, h), cornerRadius = CornerRadius(3f),
        style = Stroke(width = 1f))
    drawLabel(tm, title.take(24), Offset(x0 + 4f, y0 + 2.5f),
        TextStyle(color = NexusColors.Primary, fontSize = (6.4f / s).sp,
            fontWeight = FontWeight.Bold))
    shown.forEachIndexed { i, r ->
        val (mark, col) = when (r.status) {
            "completed" -> "✓" to NexusColors.Success
            "failed" -> "✗" to NexusColors.Error
            "running" -> "▶" to NexusColors.Warning
            else -> "○" to NexusColors.TextSecondary
        }
        val label = "${r.title.take(15)}" +
            (if (r.agent.isNotBlank() && r.status == "running") " ·${r.agent.take(8)}" else "")
        drawLabel(tm, "$mark $label",
            Offset(x0 + 4f, y0 + 11f + i * rowH),
            TextStyle(color = col, fontSize = (6f / s).sp))
    }
    if (rows.size > shown.size) {
        drawLabel(tm, "+${rows.size - shown.size} tahap lagi",
            Offset(x0 + 4f, y0 + 11f + shown.size * rowH),
            TextStyle(color = NexusColors.TextSecondary,
                fontSize = (5.6f / s).sp))
    }
}

/** Pulsing "APK ready" balloon floating over the CEO monitor in exec room. */
private fun DrawScope.drawApkAlert(
    tm: androidx.compose.ui.text.TextMeasurer, now: Long, s: Float, count: Int,
) {
    val mon = OfficeMap.furniture.firstOrNull {
        it.kind == OfficeMap.FurnKind.SCREEN && it.room == "exec" } ?: return
    val cx = ObliqueArt.tileX(mon.x + mon.w / 2f) + ObliqueArt.TILE_PX / 2f
    val cy = ObliqueArt.tileY(mon.y.toFloat()) - 14f
    val pulse = 1f + 0.14f * kotlin.math.sin(now / 280.0).toFloat()
    val r = 10f * pulse
    drawCircle(NexusColors.Primary.copy(alpha = 0.22f), radius = r * 1.9f,
        center = Offset(cx, cy))
    // pointer triangle toward the monitor
    val tri = androidx.compose.ui.graphics.Path().apply {
        moveTo(cx - 3.5f, cy + r * 0.8f)
        lineTo(cx + 3.5f, cy + r * 0.8f)
        lineTo(cx, cy + r * 0.8f + 6f)
        close()
    }
    drawPath(tri, NexusColors.Primary)
    drawCircle(NexusColors.Primary, radius = r, center = Offset(cx, cy))
    drawCircle(NexusColors.Surface, radius = r * 0.62f, center = Offset(cx, cy))
    val label = if (count > 1) "$count" else "APK"
    val style = TextStyle(color = NexusColors.Primary, fontSize = (7f / s).sp,
        fontWeight = FontWeight.Bold)
    val tw = tm.measure(label, style).size.width
    drawLabel(tm, label, Offset(cx - tw / 2f, cy - 4f), style)
}

private fun DrawScope.drawConnectors(
    events: List<OfficeEvent>, actors: Map<Long, ActorState>, now: Long, s: Float,
) {
    val nowSec = now
    for (e in events.take(12)) {
        val age = nowSec - e.time
        if (age > 2600 || e.agentId == 0L) continue
        if (e.kind != EventKind.ASSIGN && e.kind != EventKind.START &&
            e.kind != EventKind.DONE && e.kind != EventKind.FAIL) continue
        val a = actors[e.agentId] ?: continue
        val x1 = ObliqueArt.tileX(OfficeMap.boardPos.first) + ObliqueArt.TILE_PX / 2f
        val y1 = ObliqueArt.tileY(OfficeMap.boardPos.second.toFloat())
        val x2 = ObliqueArt.footX(a.x)
        val y2 = ObliqueArt.footY(a.y) - ObliqueArt.AGENT_SIZE * 0.55f
        val t = (age / 2600f).coerceIn(0f, 1f)
        val alpha = (1f - t) * 0.8f
        val color = when (e.kind) {
            EventKind.FAIL -> NexusColors.Error
            EventKind.DONE -> NexusColors.Success
            else -> NexusColors.Primary
        }.copy(alpha = alpha)
        drawLine(color, Offset(x1, y1), Offset(x2, y2),
            strokeWidth = 1.5f, pathEffect = null)
        // travelling dot
        val dx = x2 - x1; val dy = y2 - y1
        drawCircle(color, radius = 3f, center = Offset(x1 + dx * t, y1 + dy * t))
    }
}

/** Per-agent resolved draw state for one frame (interpolated position,
 *  pose, sprite placement). */
private data class AgentDraw(
    val oa: OfficeAgent, val a: ActorState,
    val rx: Float, val ry: Float,
    val pose: OfficeArt.Pose,
    val fx: Float, val fy: Float, val alpha: Float,
)

/** Dark slate silhouette used for the pseudo-3D side face drawn behind
 *  each furniture sprite (offset copy = fake extrusion). */
private val extrudeFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.10f, 0.00f, 0.05f, 0f, 5f,
    0.09f, 0.00f, 0.05f, 0f, 4f,
    0.13f, 0.02f, 0.10f, 0f, 9f,
    0f, 0f, 0f, 1f, 0f)))

/** Depth key for the y-sorted world pass: furniture sorts by footprint
 *  bottom edge, agents by foot position. */
private fun Any.worldDepth(): Float = when (this) {
    is OfficeMap.Furniture -> (y + h) * ObliqueArt.TILE_PX.toFloat()
    is AgentDraw -> fy
    else -> 0f
}

private fun DrawScope.drawAgents(
    agents: List<OfficeAgent>, actors: Map<Long, ActorState>,
    events: List<OfficeEvent>, now: Long, reducedMotion: Boolean, showLabels: Boolean,
    tm: androidx.compose.ui.text.TextMeasurer, s: Float,
    tickMs: Int = 120, discussions: Map<Long, String> = emptyMap(),
    emotes: Map<Long, Pair<String, Long>> = emptyMap(),
) {
    // ---- pass 1: resolve every agent's sprite state for this frame ----
    val draws = agents.mapNotNull { oa ->
        val a = actors[oa.agent.id] ?: return@mapNotNull null
        // interpolate between logic ticks → smooth 60fps motion
        val t = if (tickMs > 0) ((now - a.ft) / tickMs.toFloat()).coerceIn(0f, 1f) else 1f
        val rx = a.fx + (a.x - a.fx) * t
        val ry = a.fy + (a.y - a.fy) * t
        val pose = pickPose(oa, a, now, reducedMotion, discussions)
        var fx = ObliqueArt.footX(rx); var fy = ObliqueArt.footY(ry)
        if (!reducedMotion) when (pose) {
            // celebration hop + fail shiver sell the state without new art
            OfficeArt.Pose.CELEBRATE ->
                fy -= kotlin.math.abs(kotlin.math.sin(now / 160.0)).toFloat() * 18f
            OfficeArt.Pose.FAIL ->
                fx += kotlin.math.sin(now / 45.0).toFloat() * 3f
            else -> {}
        }
        // idle sway keeps sprites from looking pasted-on
        if (!a.moving && !reducedMotion)
            fx += kotlin.math.round(kotlin.math.sin(now / 300.0) * 1.4).toFloat()
        val alpha = if (oa.status == OfficeStatus.OFFLINE) 0.45f else 1f
        AgentDraw(oa, a, rx, ry, pose, fx, fy, alpha)
    }

    // ---- pass 2: one y-sorted world — furniture and agents share a single
    // depth pass so characters walk behind AND in front of furniture ----
    val world = ArrayList<Any>(OfficeMap.furniture.size + draws.size)
    for (f in OfficeMap.furniture) if (!OfficeArt.isFlatDecal(f.kind)) world += f
    draws.forEach { world += it }
    world.sortWith(compareBy({ it.worldDepth() }, { if (it is AgentDraw) 1 else 0 }))
    val sheet = ObliqueArt.sheet
    for (it in world) when (it) {
        is OfficeMap.Furniture -> {
            val img = ObliqueArt.furnitureBitmap(it)
            val ox = ObliqueArt.tileX(it.x.toFloat()).toInt()
            val oy = ObliqueArt.tileY(it.y.toFloat()).toInt()
            val sz = IntSize(it.w * ObliqueArt.TILE_PX, it.h * ObliqueArt.TILE_PX)
            // pseudo-extrusion: dark side-face silhouette offset down-right
            // sells height without a real 3D pass
            drawImage(img, dstOffset = IntOffset(ox + 9, oy + 13), dstSize = sz,
                colorFilter = extrudeFilter, filterQuality = FilterQuality.Low)
            drawImage(img,
                dstOffset = IntOffset(ox, oy),
                dstSize = sz,
                filterQuality = FilterQuality.Low)
        }
        is AgentDraw -> {
            if (sheet == null) continue
            val size = ObliqueArt.AGENT_SIZE.toFloat()
            // soft contact shadow grounds the sprite on the floor
            drawOval(color = Color.Black.copy(alpha = 0.35f * it.alpha),
                topLeft = Offset(it.fx - 15f, it.fy - 5f), size = Size(30f, 7f))
            // status-tinted glow pool under the agent — night-ops light
            val glow = when (it.oa.status) {
                OfficeStatus.WORKING, OfficeStatus.CODING -> Color(0xFF38D6FF)
                OfficeStatus.THINKING, OfficeStatus.PLANNING,
                OfficeStatus.RECEIVING_TASK, OfficeStatus.RESEARCHING -> Color(0xFF7DA2FF)
                OfficeStatus.COMPLETED -> Color(0xFF3DDC97)
                OfficeStatus.FAILED -> Color(0xFFFF6B7A)
                OfficeStatus.WAITING_FOR_APPROVAL, OfficeStatus.REVIEWING,
                OfficeStatus.COMMUNICATING -> Color(0xFFB18CFF)
                else -> Color(0xFFFFC478)
            }
            if (it.oa.status != OfficeStatus.OFFLINE) {
                val gr = 40f
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(glow.copy(alpha = 0.30f * it.alpha),
                            Color.Transparent),
                        center = Offset(it.fx, it.fy - 8f), radius = gr),
                    topLeft = Offset(it.fx - gr, it.fy - 8f - gr * 0.55f),
                    size = Size(gr * 2f, gr * 1.1f))
            }
            val row = ObliqueArt.agentRow(it.pose, now, reducedMotion)
            val col = ObliqueArt.agentCol(it.a.dir)
            val ci = ObliqueArt.charIndex(it.oa.archetype, it.oa.agent.id)
            val gray = if (it.oa.status == OfficeStatus.OFFLINE)
                ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                    0.299f, 0.587f, 0.114f, 0f, 0f,
                    0.299f, 0.587f, 0.114f, 0f, 0f,
                    0.299f, 0.587f, 0.114f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f))) else null
            drawImage(sheet,
                srcOffset = IntOffset(col * ObliqueArt.CELL, (ci * 3 + row) * ObliqueArt.CELL),
                srcSize = IntSize(ObliqueArt.CELL, ObliqueArt.CELL),
                dstOffset = IntOffset((it.fx - size / 2f).toInt(),
                    (it.fy - size + 4f).toInt()),
                dstSize = IntSize(size.toInt(), size.toInt()),
                alpha = it.alpha, colorFilter = gray,
                filterQuality = FilterQuality.Low)
        }
    }

    // ---- pass 3: overlays — pips, name labels, bubbles, emotes, zzz ----
    for (d in draws) drawAgentOverlay(d, events, now, reducedMotion, showLabels, tm, s,
        discussions, emotes)
}

private fun DrawScope.drawAgentOverlay(
    d: AgentDraw, events: List<OfficeEvent>, now: Long, reducedMotion: Boolean,
    showLabels: Boolean, tm: androidx.compose.ui.text.TextMeasurer, s: Float,
    discussions: Map<Long, String>, emotes: Map<Long, Pair<String, Long>>,
) {
    val oa = d.oa; val a = d.a
    val fx = d.fx; val fy = d.fy
    val headY = fy - ObliqueArt.AGENT_SIZE
    run {
        // status pip above head
        val pipColor = officeStatusColor(oa.status)
        drawRoundRect(pipColor, Offset(fx - 5f, headY - 4f), Size(10f, 4f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f))
        // thinking agents get a floating "?" — real state, not decoration
        if (d.pose == OfficeArt.Pose.THINK && !reducedMotion) {
            val bob = kotlin.math.round(kotlin.math.sin(now / 300.0) * 1.5).toFloat()
            drawLabel(tm, "?",
                Offset(fx - 4f, headY - 36f + bob),
                TextStyle(color = Color(0xFF7DD3FC),
                    fontSize = (11f / s).sp, fontWeight = FontWeight.Bold))
        }

        // name + status label (counter-scaled font)
        if (showLabels) {
            val label = "${oa.agent.name} · ${oa.status.label}"
            val style = TextStyle(
                color = if (oa.status == OfficeStatus.OFFLINE) NexusColors.TextSecondary
                        else NexusColors.TextPrimary,
                fontSize = (8f / s).sp, fontWeight = FontWeight.Medium)
            val tw = tm.measure(label, style).size.width
            val lx = fx - tw / 2f
            val ly = headY - 22f
            drawRoundRect(NexusColors.Surface.copy(alpha = 0.85f),
                Offset(lx - 3f, ly - 1f), Size(tw + 6f, 11f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f))
            drawLabel(tm, label, Offset(lx, ly - 0.5f), style)
        }

        // user-triggered emote floating above the head (~8s, gentle bob)
        val emote = emotes[oa.agent.id]
        if (emote != null && emote.second > now) {
            val bob = if (reducedMotion) 0f
                else kotlin.math.round(kotlin.math.sin(now / 180.0) * 1.5).toFloat()
            val eStyle = TextStyle(fontSize = (12f / s).sp)
            val ew = tm.measure(emote.first, eStyle).size.width
            val ex = fx - ew / 2f
            val ey = headY - 74f + bob
            drawRoundRect(Color.Black.copy(alpha = 0.45f),
                Offset(ex - 2f, ey - 2f), Size(ew + 4f, 13f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f))
            drawLabel(tm, emote.first, Offset(ex, ey - 1f), eStyle)
        }

        // speech bubble: fresh event wins; otherwise persistent "what am I
        // doing" bubble while the agent is busy / just finished / failed
        val evt = bubbleFor(oa, events, now)
        if (evt != null) {
            val (text, color) = evt
            val style = TextStyle(color = NexusColors.TextPrimary,
                fontSize = (7.5f / s).sp)
            val tw = tm.measure(text, style).size.width
            val bw = tw + 10f; val bh = 12f
            val bx = (fx - bw / 2f).coerceIn(2f, MAP_W - bw - 2f)
            val by = headY - 42f
            drawRoundRect(color.copy(alpha = 0.95f), Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f))
            drawRoundRect(NexusColors.Border, Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f),
                style = Stroke(width = 1f))
            drawLabel(tm, text, Offset(bx + 5f, by + 2.5f), style)
        } else if (oa.status.isBusy || oa.status == OfficeStatus.COMPLETED ||
            oa.status == OfficeStatus.FAILED) {
            var text = when {
                oa.status == OfficeStatus.COMPLETED -> "Tugas selesai!"
                oa.status == OfficeStatus.FAILED -> "Tugas gagal!"
                oa.task != null -> oa.task.title.take(30)
                else -> oa.status.label
            }
            val style = TextStyle(color = NexusColors.TextPrimary,
                fontSize = (7.5f / s).sp)
            // shrink until it fits inside the bubble cap
            while (text.length > 6 &&
                tm.measure(text, style).size.width > 104f) {
                text = text.dropLast(2)
            }
            val tw = tm.measure(text, style).size.width
            val bw = (tw + 10f).coerceAtMost(120f); val bh = 12f
            val bx = (fx - bw / 2f).coerceIn(2f, MAP_W - bw - 2f)
            val by = headY - 42f
            val col = officeStatusColor(oa.status)
            drawRoundRect(NexusColors.Surface.copy(alpha = 0.92f),
                Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f))
            drawRoundRect(col.copy(alpha = 0.8f), Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f),
                style = Stroke(width = 1f))
            drawLabel(tm, text, Offset(bx + 5f, by + 2.5f), style)
        } else if (discussions.containsKey(oa.agent.id)) {
            // live meeting: show their latest real statement (or "thinking")
            val line = discussions[oa.agent.id]?.take(48) ?: "…"
            val style = TextStyle(color = NexusColors.TextPrimary,
                fontSize = (7.5f / s).sp)
            val tw = tm.measure(line, style).size.width
            val bw = (tw + 10f).coerceAtMost(130f); val bh = 12f
            val bx = (fx - bw / 2f).coerceIn(2f, MAP_W - bw - 2f)
            val by = headY - 42f
            drawRoundRect(NexusColors.Surface.copy(alpha = 0.92f),
                Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f))
            drawRoundRect(NexusColors.Primary.copy(alpha = 0.8f),
                Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f),
                style = Stroke(width = 1f))
            drawLabel(tm, line, Offset(bx + 5f, by + 2.5f), style)
        } else if (oa.status == OfficeStatus.IDLE && a.act != IdleAct.NONE &&
            !a.moving) {
            // ambient activity notification bubble — only once arrived
            val (text, col) = actBubble(a.act, now)
            val style = TextStyle(color = NexusColors.TextPrimary,
                fontSize = (7.5f / s).sp)
            val tw = tm.measure(text, style).size.width
            val bw = (tw + 10f).coerceAtMost(120f); val bh = 12f
            val bx = (fx - bw / 2f).coerceIn(2f, MAP_W - bw - 2f)
            val by = headY - 42f
            drawRoundRect(NexusColors.Surface.copy(alpha = 0.92f),
                Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f))
            drawRoundRect(col.copy(alpha = 0.8f), Offset(bx, by), Size(bw, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f),
                style = Stroke(width = 1f))
            drawLabel(tm, text, Offset(bx + 5f, by + 2.5f), style)
        }

        // floating "z z z" while napping (only when actually asleep on spot)
        if (a.act == IdleAct.SLEEP && !a.moving && !reducedMotion) {
            val zs = TextStyle(color = Color(0xFF94A3B8), fontSize = (7f / s).sp,
                fontWeight = FontWeight.Bold)
            for (i in 0..2) {
                val t = ((now / 500L + i * 2L) % 6L) / 6f
                drawLabel(tm, "z",
                    Offset(fx + 12f + i * 4f,
                        headY - 10f - t * 24f),
                    zs.copy(color = Color(0xFF94A3B8).copy(alpha = (1f - t) * 0.9f)))
            }
        }
    }
}

/** Fresh (<3.5s) event text for this agent, if any. */
private fun bubbleFor(
    oa: OfficeAgent, events: List<OfficeEvent>, now: Long,
): Pair<String, Color>? {
    val e = events.firstOrNull {
        it.agentId == oa.agent.id && now - it.time < 3500 &&
            it.kind in setOf(EventKind.ASSIGN, EventKind.START, EventKind.DONE,
                EventKind.FAIL, EventKind.MSG)
    } ?: return null
    val color = when (e.kind) {
        EventKind.DONE -> NexusColors.Success
        EventKind.FAIL -> NexusColors.Error
        else -> NexusColors.Primary
    }
    return e.text.take(30) to color
}

private fun pickPose(oa: OfficeAgent, a: ActorState, now: Long,
                     reducedMotion: Boolean,
                     discussions: Map<Long, String> = emptyMap()): OfficeArt.Pose {
    if (reducedMotion) {
        if (a.moving) return OfficeArt.Pose.STAND
        if (discussions.containsKey(oa.agent.id)) return OfficeArt.Pose.TALK
        if (oa.status == OfficeStatus.IDLE && (a.sit || a.perchUntil > now))
            return OfficeArt.Pose.SIT_A
        if (oa.status == OfficeStatus.IDLE && a.act != IdleAct.NONE && !a.moving)
            return when (a.act) {
                IdleAct.SLEEP -> OfficeArt.Pose.SLEEP
                IdleAct.GAME -> OfficeArt.Pose.SIT_A
                IdleAct.READ -> OfficeArt.Pose.READ
                IdleAct.COFFEE -> OfficeArt.Pose.COFFEE
                IdleAct.CHAT -> OfficeArt.Pose.TALK
                IdleAct.PHONE -> OfficeArt.Pose.PHONE
                else -> OfficeArt.Pose.STAND
            }
        return when {
            oa.status.isBusy -> if (a.sit) OfficeArt.Pose.SIT_A else OfficeArt.Pose.STAND
            oa.status == OfficeStatus.COMPLETED -> OfficeArt.Pose.CELEBRATE
            oa.status == OfficeStatus.FAILED -> OfficeArt.Pose.FAIL
            else -> OfficeArt.Pose.STAND
        }
    }
    val frame = (now / 140L) % 2 == 0L
    val actFrame = (now / 650L) % 2 == 0L
    // paused mid-walk counts as standing idle, not walking
    val walking = a.moving && now >= a.pauseUntil
    return when {
        walking -> if (frame) OfficeArt.Pose.WALK_A else OfficeArt.Pose.WALK_B
        oa.status == OfficeStatus.COMPLETED -> OfficeArt.Pose.CELEBRATE
        oa.status == OfficeStatus.FAILED -> OfficeArt.Pose.FAIL
        discussions.containsKey(oa.agent.id) ->
            if (a.sit) {
                // seated at the meeting table: gesture / listen alternately
                if (actFrame) OfficeArt.Pose.MEET else OfficeArt.Pose.SIT_B
            } else OfficeArt.Pose.TALK
        oa.status == OfficeStatus.IDLE && a.sit ->
            if (frame) OfficeArt.Pose.SIT_A else OfficeArt.Pose.SIT_B
        oa.status == OfficeStatus.IDLE && a.perchUntil > now ->
            if (frame) OfficeArt.Pose.SIT_A else OfficeArt.Pose.SIT_B
        oa.status == OfficeStatus.IDLE && a.act != IdleAct.NONE && !a.moving -> when (a.act) {
            IdleAct.SLEEP -> OfficeArt.Pose.SLEEP
            IdleAct.GAME -> if (actFrame) OfficeArt.Pose.GAME else OfficeArt.Pose.TYPE_B
            IdleAct.READ -> OfficeArt.Pose.READ
            IdleAct.COFFEE -> if (actFrame) OfficeArt.Pose.COFFEE else OfficeArt.Pose.STAND
            IdleAct.STRETCH -> if (actFrame) OfficeArt.Pose.STRETCH else OfficeArt.Pose.IDLE_B
            IdleAct.CHAT -> OfficeArt.Pose.TALK
            IdleAct.PHONE -> OfficeArt.Pose.PHONE
            IdleAct.NONE -> OfficeArt.Pose.IDLE_A
        }
        oa.status == OfficeStatus.IDLE || oa.status == OfficeStatus.OFFLINE -> {
            // idle life: breathe + occasional blink
            when ((now / 550L) % 5L) {
                4L -> OfficeArt.Pose.BLINK
                0L, 2L -> OfficeArt.Pose.IDLE_A
                else -> OfficeArt.Pose.IDLE_B
            }
        }
        oa.status == OfficeStatus.PLANNING || oa.status == OfficeStatus.THINKING ||
            oa.status == OfficeStatus.REVIEWING || oa.status == OfficeStatus.WAITING_FOR_APPROVAL ->
            OfficeArt.Pose.THINK
        oa.status == OfficeStatus.COMMUNICATING || oa.status == OfficeStatus.RECEIVING_TASK ->
            OfficeArt.Pose.TALK
        else -> { // CODING / WORKING / RESEARCHING / UNKNOWN
            if (a.sit) {
                if (frame) OfficeArt.Pose.TYPE_A else OfficeArt.Pose.TYPE_B
            } else if (frame) OfficeArt.Pose.IDLE_A else OfficeArt.Pose.IDLE_B
        }
    }
}

/** Notification bubble text+color for an ambient idle activity. */
private fun actBubble(act: IdleAct, now: Long): Pair<String, Color> = when (act) {
    IdleAct.COFFEE -> "☕ ngopi" to Color(0xFFFBBF24)
    IdleAct.SLEEP -> "😴 zZz…" to Color(0xFF94A3B8)
    IdleAct.GAME -> "🎮 main game" to Color(0xFFA78BFA)
    IdleAct.READ -> "📖 baca-buku" to Color(0xFF34D399)
    IdleAct.STRETCH -> "🧘 stretch" to Color(0xFF22D3EE)
    IdleAct.CHAT -> when ((now / 6000L) % 3L) {
        0L -> "💬 udah kelar?" to Color(0xFF60A5FA)
        1L -> "💬 gas terus" to Color(0xFF60A5FA)
        else -> "💬 review ya" to Color(0xFF60A5FA)
    }
    IdleAct.PHONE -> "📱 scroll bentar" to Color(0xFFFB7185)
    IdleAct.NONE -> "…" to NexusColors.TextSecondary
}

private fun officeStatusColor(s: OfficeStatus): Color = when (s) {
    OfficeStatus.OFFLINE -> NexusColors.TextSecondary
    OfficeStatus.IDLE -> NexusColors.Primary
    OfficeStatus.COMPLETED -> NexusColors.Success
    OfficeStatus.FAILED -> NexusColors.Error
    OfficeStatus.WAITING_FOR_APPROVAL -> NexusColors.Warning
    else -> NexusColors.Warning
}

/** Convert a screen tap to world coords and return the agent under it. */
private fun hitAgent(
    tap: Offset, view: IntSize, camScale: Float, camOffset: Offset,
    agents: List<OfficeAgent>, actors: Map<Long, ActorState>,
): OfficeAgent? {
    if (view.width == 0) return null
    val fit = min(view.width / MAP_W.toFloat(), view.height / MAP_H.toFloat())
    val s = fit * camScale
    val baseX = (view.width - MAP_W * s) / 2f + camOffset.x
    val baseY = (view.height - MAP_H * s) / 2f + camOffset.y
    val wx = (tap.x - baseX) / s
    val wy = (tap.y - baseY) / s
    var best: OfficeAgent? = null; var bestD = Float.MAX_VALUE
    for (oa in agents) {
        val a = actors[oa.agent.id] ?: continue
        val fx = ObliqueArt.footX(a.x); val fy = ObliqueArt.footY(a.y)
        val half = ObliqueArt.AGENT_SIZE * 0.34f
        if (wx in (fx - half)..(fx + half) &&
            wy in (fy - ObliqueArt.AGENT_SIZE)..(fy + 10f)) {
            val d = (wx - fx) * (wx - fx) +
                (wy - (fy - ObliqueArt.AGENT_SIZE * 0.5f)) *
                (wy - (fy - ObliqueArt.AGENT_SIZE * 0.5f))
            if (d < bestD) { bestD = d; best = oa }
        }
    }
    return best
}

// ================= MAP OBJECT INSPECT =================

/** What the user tapped on the map that isn't an agent. */
private sealed interface InspectTarget {
    data class Furniture(val f: OfficeMap.Furniture) : InspectTarget
    /** room == null means the open CENTRAL HALL floor. */
    data class Room(val room: OfficeMap.Room?) : InspectTarget
}

/** Screen tap → world pixel coords (same transform as the map draw). */
private fun worldTap(
    tap: Offset, view: IntSize, camScale: Float, camOffset: Offset,
): Pair<Float, Float>? {
    if (view.width == 0) return null
    val fit = min(view.width / MAP_W.toFloat(), view.height / MAP_H.toFloat())
    val s = fit * camScale
    val baseX = (view.width - MAP_W * s) / 2f + camOffset.x
    val baseY = (view.height - MAP_H * s) / 2f + camOffset.y
    return ((tap.x - baseX) / s) to ((tap.y - baseY) / s)
}

/** Furniture first (smallest sprite wins), then room floor / plaza. */
private fun hitObject(wx: Float, wy: Float): InspectTarget? {
    var best: OfficeMap.Furniture? = null; var bestArea = Int.MAX_VALUE
    for (f in OfficeMap.furniture) {
        val x0 = ObliqueArt.tileX(f.x.toFloat())
        val y0 = ObliqueArt.tileY(f.y.toFloat())
        val x1 = ObliqueArt.tileX((f.x + f.w).toFloat())
        val y1 = ObliqueArt.tileY((f.y + f.h).toFloat())
        if (wx >= x0 && wx < x1 && wy >= y0 && wy < y1) {
            val area = f.w * f.h
            if (area < bestArea) { bestArea = area; best = f }
        }
    }
    if (best != null) return InspectTarget.Furniture(best)
    val (txf, tyf) = ObliqueArt.worldToTile(wx, wy)
    val tx = txf.toInt(); val ty = tyf.toInt()
    OfficeMap.roomAt(tx, ty)?.let { return InspectTarget.Room(it) }
    if (OfficeMap.isPlaza(tx, ty)) return InspectTarget.Room(null)
    return null
}

private fun furnKindLabel(k: OfficeMap.FurnKind): String = when (k) {
    OfficeMap.FurnKind.DESK -> "MEJA KERJA"
    OfficeMap.FurnKind.CHAIR -> "KURSI"
    OfficeMap.FurnKind.SOFA -> "SOFA"
    OfficeMap.FurnKind.COFFEE -> "MESIN KOPI"
    OfficeMap.FurnKind.PLANT -> "TANAMAN"
    OfficeMap.FurnKind.SHELF -> "RAK"
    OfficeMap.FurnKind.BOARD -> "PAPAN TUGAS"
    OfficeMap.FurnKind.TABLE -> "MEJA KOMUNAL"
    OfficeMap.FurnKind.SCREEN -> "MONITOR"
    OfficeMap.FurnKind.HOLO -> "HOLOGRAM"
    OfficeMap.FurnKind.SERVER -> "SERVER RACK"
    OfficeMap.FurnKind.NEON -> "LAMPU NEON"
    OfficeMap.FurnKind.RUG -> "KARPET"
    OfficeMap.FurnKind.LOCKER -> "LOKER"
    OfficeMap.FurnKind.WHITEBOARD -> "PAPAN TULIS"
    OfficeMap.FurnKind.TREE -> "POHON KANTOR"
    OfficeMap.FurnKind.FOUNTAIN -> "AIR MANCUR"
    OfficeMap.FurnKind.VENDING -> "MESIN JAJANAN"
}

private fun furnFlavor(k: OfficeMap.FurnKind): String = when (k) {
    OfficeMap.FurnKind.DESK -> "Workstation — agent bertugas dari sini."
    OfficeMap.FurnKind.CHAIR -> "Kursi ergonomis — dirancang untuk 8 jam rendering."
    OfficeMap.FurnKind.SOFA -> "Sofa lounge — tempat standup meeting versi santai."
    OfficeMap.FurnKind.COFFEE -> "Mesin kopi — output: kafein & kode."
    OfficeMap.FurnKind.PLANT -> "Tanaman digital — fotosintesis tetap 0%."
    OfficeMap.FurnKind.SHELF -> "Rak penyimpanan — penuh dengan data & barang penting."
    OfficeMap.FurnKind.BOARD -> "Papan tugas pusat — semua pekerjaan tercatat di sini."
    OfficeMap.FurnKind.TABLE -> "Meja komunal — untuk diskusi & kolaborasi."
    OfficeMap.FurnKind.SCREEN -> "Monitor — menampilkan sesuatu yang penting."
    OfficeMap.FurnKind.HOLO -> "Proyeksi hologram — konten tergantung mood sistem."
    OfficeMap.FurnKind.SERVER -> "Server rack — pendingin resmi kantor ini."
    OfficeMap.FurnKind.NEON -> "Lampu neon — dekorasi cahaya ANDA."
    OfficeMap.FurnKind.RUG -> "Karpet — mengurangi nyeri punggung agent."
    OfficeMap.FurnKind.LOCKER -> "Loker — isinya adalah urusan tim masing-masing."
    OfficeMap.FurnKind.WHITEBOARD -> "Papan tulis — saksi bisu diskusi larut malam."
    OfficeMap.FurnKind.TREE -> "Pohon kantor — oksigen untuk pikiran agent."
    OfficeMap.FurnKind.FOUNTAIN -> "Air mancur plaza — white noise favorit deep work."
    OfficeMap.FurnKind.VENDING -> "Mesin janjanan — emergency rations untuk crunch time."
}

private fun roomPurpose(id: String?): String = when (id) {
    "exec" -> "Executive Office — Gemini memimpin, merencanakan, dan mereview dari sini."
    "lounge" -> "Communication Lounge — Hermes mengoordinasikan info & membantu tim."
    "display" -> "Project Display — Kilo memantau data, project, dan hasil build."
    "dev" -> "Development Studio — OpenCode menulis kode di sini."
    "eng" -> "Engineering Lab — Devin membangun, mengetes, dan memperbaiki."
    "research" -> "Research Library — Groq meneliti & mencari solusi di sini."
    "meeting" -> "Meeting Room — semua agent bisa berkumpul di sini."
    "plaza" -> "Central Atrium — jantung HQ: papan tugas, monumen komando, meja komunal."
    "break" -> "Break Room — agent merayakan task selesai di sini."
    "server" -> "Server Facility — rack infra & status integrasi kantor."
    "obs" -> "Observation Station — monitor status seluruh sistem NEXUS."
    "garden" -> "Garden Court — courtyard outdoor: taman, jalur, dan tempat santai agent."
    else -> "Open floor — area bersama headquarters."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InspectSheet(
    target: InspectTarget,
    office: OfficeState, actors: Map<Long, ActorState>,
    messages: List<AgentMessage>, vm: NexusViewModel, reducedMotion: Boolean,
    onOpenAgent: (OfficeAgent) -> Unit,
    onRunReady: () -> Unit, onSummon: (String) -> Unit,
    onOpenRoute: (String) -> Unit, onCommand: () -> Unit,
    onToggleMotion: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss,
        containerColor = NexusColors.Surface) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState())) {
            when (target) {
                is InspectTarget.Furniture -> FurnSheetBody(target.f, office, actors,
                    messages, vm, reducedMotion, onOpenAgent, onRunReady,
                    onOpenRoute, onToggleMotion)
                is InspectTarget.Room -> RoomSheetBody(target.room, office, actors,
                    onOpenAgent, onSummon, onOpenRoute, onCommand)
            }
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Tutup", onDismiss,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SheetTag(text: String, color: Color = NexusColors.Warning) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
}

/** Agent standing/sitting within ~1.8 tiles of a desk slot. */
private fun occupantAt(
    slot: OfficeMap.DeskSlot?, office: OfficeState, actors: Map<Long, ActorState>,
): OfficeAgent? {
    if (slot == null) return null
    return actors.entries.firstOrNull { (_, a) ->
        val dx = a.x - slot.x; val dy = a.y - slot.y
        dx * dx + dy * dy < 3.2f
    }?.let { (id, _) -> office.agents.firstOrNull { it.agent.id == id } }
}

/** Agents whose actor tile is inside a zone (zoneGrid-accurate). */
private fun occupantsOf(
    roomId: String, office: OfficeState, actors: Map<Long, ActorState>,
): List<OfficeAgent> {
    return office.agents.filter { oa ->
        val a = actors[oa.agent.id] ?: return@filter false
        OfficeMap.roomIdAt(a.x.toInt(), a.y.toInt()) == roomId
    }
}

@Composable
private fun AgentPickRow(oa: OfficeAgent, onOpenAgent: (OfficeAgent) -> Unit) {
    Row(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .background(NexusColors.Background)
        .border(1.dp, NexusColors.Border, RoundedCornerShape(10.dp))
        .clickable { onOpenAgent(oa) }
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(oa.agent.name, fontWeight = FontWeight.SemiBold,
                color = NexusColors.TextPrimary)
            Text("${oa.archetype.job} · ${oa.status.label}",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
        }
        NexusStatusIndicator(officeNexusStatus(oa.status))
    }
}

@Composable
private fun FurnSheetBody(
    f: OfficeMap.Furniture, office: OfficeState, actors: Map<Long, ActorState>,
    messages: List<AgentMessage>, vm: NexusViewModel, reducedMotion: Boolean,
    onOpenAgent: (OfficeAgent) -> Unit, onRunReady: () -> Unit,
    onOpenRoute: (String) -> Unit, onToggleMotion: () -> Unit,
) {
    val roomName = OfficeMap.room(f.room)?.name ?: "OPEN FLOOR"
    Text(furnKindLabel(f.kind), color = NexusColors.Primary,
        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    Text(roomName, style = MaterialTheme.typography.bodySmall,
        color = NexusColors.TextSecondary)
    Spacer(Modifier.height(8.dp))
    Text(furnFlavor(f.kind), style = MaterialTheme.typography.bodyMedium,
        color = NexusColors.TextPrimary)

    when (f.kind) {
        // ---- workstation: occupant agent ----
        OfficeMap.FurnKind.DESK, OfficeMap.FurnKind.CHAIR -> {
            val slot = if (f.kind == OfficeMap.FurnKind.DESK)
                OfficeMap.deskSlots.firstOrNull { s ->
                    s.deskX in f.x until f.x + f.w && s.deskY in f.y until f.y + f.h
                }
            else OfficeMap.deskSlots.firstOrNull { it.x == f.x && it.y == f.y }
            val occupant = occupantAt(slot, office, actors)
            Spacer(Modifier.height(10.dp))
            if (occupant != null) {
                NexusCard {
                    SheetTag("PENGHUNI")
                    Text("${occupant.agent.name} · ${occupant.status.label}",
                        fontWeight = FontWeight.SemiBold, color = NexusColors.TextPrimary)
                    occupant.task?.let {
                        Text(it.title.take(60), style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                com.nexus.studio.ui.NexusPrimaryButton("Lihat Agent",
                    { onOpenAgent(occupant) }, modifier = Modifier.fillMaxWidth())
            } else {
                Text("Belum ada agent di workstation ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
        }
        // ---- task board: live counts + run queue ----
        OfficeMap.FurnKind.BOARD -> {
            val running = office.tasks.count { it.status == "running" }
            val queued = office.tasks.count { it.status == "queued" || it.status == "planned" }
            val done = office.tasks.count { it.status == "completed" }
            val failed = office.tasks.count { it.status == "failed" }
            Spacer(Modifier.height(10.dp))
            NexusCard {
                SheetTag("STATUS PAPAN")
                Text("$running berjalan · $queued antre · $done selesai · $failed gagal",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextPrimary)
                office.tasks.firstOrNull { it.status == "running" }?.let {
                    Text("Aktif: ${it.title.take(60)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
            }
            if (queued > 0) {
                Spacer(Modifier.height(8.dp))
                com.nexus.studio.ui.NexusPrimaryButton("Jalankan Antrean ($queued)",
                    onRunReady, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Task Board",
                { onOpenRoute("tasks") }, modifier = Modifier.fillMaxWidth())
        }
        // ---- shelf: projects ----
        OfficeMap.FurnKind.SHELF -> {
            Spacer(Modifier.height(10.dp))
            SheetTag("PROJECTS · ${office.projects.size}")
            office.projects.take(5).forEach { p ->
                Spacer(Modifier.height(4.dp))
                Text("• ${p.name}  (${p.language})",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextPrimary)
            }
            if (office.projects.isEmpty())
                Text("Belum ada project.", style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Projects",
                { onOpenRoute("projects") }, modifier = Modifier.fillMaxWidth())
        }
        // ---- server rack: build history ----
        OfficeMap.FurnKind.SERVER -> {
            Spacer(Modifier.height(10.dp))
            SheetTag("BUILD TERAKHIR · ${office.builds.size}")
            office.builds.take(5).forEach { b ->
                val st = if (b.conclusion.isNotBlank()) b.conclusion else b.status
                val col = if (st == "success") NexusColors.Success
                          else if (st == "failure") NexusColors.Error
                          else NexusColors.TextSecondary
                Spacer(Modifier.height(4.dp))
                Text("• run #${if (b.runNumber > 0) b.runNumber else b.id.toInt()} · $st",
                    style = MaterialTheme.typography.bodySmall, color = col)
            }
            if (office.builds.isEmpty())
                Text("Belum ada build.", style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Console",
                { onOpenRoute("console") }, modifier = Modifier.fillMaxWidth())
        }
        // ---- monitor: CEO screen shows ready APKs; others show comms ----
        OfficeMap.FurnKind.SCREEN -> {
            if (f.room == "exec") {
                ApksPanel(office, vm)
            } else {
            Spacer(Modifier.height(10.dp))
            SheetTag("COMMS TERAKHIR")
            messages.take(4).forEach { m ->
                Spacer(Modifier.height(5.dp))
                Text("${m.role.ifBlank { "agent" }} · ${commsText(m.content)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            if (messages.isEmpty())
                Text("Belum ada pesan.", style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Agents",
                { onOpenRoute("agents") }, modifier = Modifier.fillMaxWidth())
            }
        }
        // ---- locker: agent roster ----
        OfficeMap.FurnKind.LOCKER -> {
            Spacer(Modifier.height(10.dp))
            SheetTag("ROSTER · ${office.agents.size}")
            office.agents.forEach { oa ->
                Spacer(Modifier.height(5.dp))
                AgentPickRow(oa, onOpenAgent)
            }
        }
        // ---- whiteboard: live activity feed ----
        OfficeMap.FurnKind.WHITEBOARD -> {
            Spacer(Modifier.height(10.dp))
            SheetTag("LIVE ACTIVITY")
            office.events.take(10).forEach { e ->
                Spacer(Modifier.height(5.dp))
                Text("${e.agentName}: ${e.text}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            if (office.events.isEmpty())
                Text("Belum ada event.", style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
        }
        // ---- holo table: office stats ----
        OfficeMap.FurnKind.HOLO -> {
            Spacer(Modifier.height(10.dp))
            NexusCard {
                SheetTag("STATISTIK KANTOR")
                Text("${office.agents.size} agent · ${office.runningCount} aktif · " +
                    "${office.doneCount} selesai · ${office.failCount} gagal",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextPrimary)
                Text("${office.tasks.size} total task · ${office.projects.size} project",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
        }
        // ---- communal table / sofa: who is hanging out in this room ----
        OfficeMap.FurnKind.TABLE, OfficeMap.FurnKind.SOFA -> {
            val here = occupantsOf(f.room, office, actors)
            Spacer(Modifier.height(10.dp))
            SheetTag("PENGHUNI RUANGAN · ${here.size}")
            if (here.isEmpty())
                Text("Tidak ada agent di sini.", style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            here.forEach { oa ->
                Spacer(Modifier.height(5.dp))
                AgentPickRow(oa, onOpenAgent)
            }
        }
        // ---- coffee machine: morale fuel counter ----
        OfficeMap.FurnKind.COFFEE -> {
            Spacer(Modifier.height(10.dp))
            NexusCard {
                SheetTag("Stok Kopi")
                Text("${office.doneCount} cangkir hari ini — semua task selesai " +
                    "dibiayai oleh mesin ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextPrimary)
            }
        }
        // ---- neon: real settings toggle ----
        OfficeMap.FurnKind.NEON -> {
            Spacer(Modifier.height(10.dp))
            Text("Reduced Motion: ${if (reducedMotion) "ON" else "OFF"}",
                style = MaterialTheme.typography.bodyMedium,
                color = NexusColors.TextPrimary)
            Spacer(Modifier.height(6.dp))
            com.nexus.studio.ui.NexusSecondaryButton(
                if (reducedMotion) "Matikan Reduced Motion" else "Aktifkan Reduced Motion",
                onToggleMotion, modifier = Modifier.fillMaxWidth())
        }
        else -> { /* PLANT, RUG → flavor only */ }
    }
}

/** Strip ===FILE:…===…===END=== payloads so comms show readable text. */
private fun commsText(raw: String): String {
    val t = Regex("""===FILE:[\s\S]*?===END===""").replace(raw, "[file]")
    return t.replace(Regex("\\n{3,}"), "\n\n").trim()
}

/** CEO monitor: latest successful APK per project + download/install. */
@Composable
private fun ApksPanel(office: OfficeState, vm: NexusViewModel) {
    val ctx = LocalContext.current
    val busy by vm.busy.collectAsState()
    val apkPct by vm.apkProgress.collectAsState()
    // newest successful build per project
    val apks = office.projects.mapNotNull { p ->
        office.builds
            .filter { it.projectId == p.id && it.conclusion == "success" }
            .maxByOrNull { it.runNumber }
            ?.let { p to it }
    }
    Spacer(Modifier.height(10.dp))
    SheetTag("APPS SIAP · ${apks.size}")
    if (apks.isEmpty()) {
        Text("Belum ada APK jadi — selesaikan task project dulu.",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
    }
    apks.forEach { (p, b) ->
        Spacer(Modifier.height(8.dp))
        NexusCard {
            Text(p.name, fontWeight = FontWeight.SemiBold,
                color = NexusColors.TextPrimary)
            Text("APK run #${b.runNumber} · ${b.apkFileName.ifBlank { "belum didownload" }}",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
            Spacer(Modifier.height(6.dp))
            val downloaded = vm.apkFile(b) != null
            if (downloaded) {
                com.nexus.studio.ui.NexusPrimaryButton("Install APK",
                    { vm.apkContentUri(b)?.let { launchApkInstall(ctx, it) } },
                    modifier = Modifier.fillMaxWidth())
            } else {
                if (busy == "download-apk") {
                    Spacer(Modifier.height(6.dp))
                    NexusProgressBar(apkPct.coerceIn(0, 100),
                        color = NexusColors.Primary, indeterminate = apkPct < 0,
                        modifier = Modifier.fillMaxWidth())
                    Text(if (apkPct >= 0) "Downloading… $apkPct%" else "Downloading…",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary)
                }
                com.nexus.studio.ui.NexusPrimaryButton(
                    "Download APK",
                    enabled = busy != "download-apk",
                    onClick = { vm.downloadApk(b, p) { } },
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun RoomSheetBody(
    room: OfficeMap.Room?, office: OfficeState, actors: Map<Long, ActorState>,
    onOpenAgent: (OfficeAgent) -> Unit, onSummon: (String) -> Unit,
    onOpenRoute: (String) -> Unit, onCommand: () -> Unit,
) {
    val name = room?.name ?: "OPEN FLOOR"
    Text(name, color = NexusColors.Primary,
        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    Spacer(Modifier.height(6.dp))
    Text(roomPurpose(room?.id), style = MaterialTheme.typography.bodyMedium,
        color = NexusColors.TextPrimary)
    Spacer(Modifier.height(10.dp))
    val occupants = office.agents.filter { oa ->
        val a = actors[oa.agent.id] ?: return@filter false
        OfficeMap.roomIdAt(a.x.toInt(), a.y.toInt()) == room?.id
    }
    Text("PENGHUNI · ${occupants.size}", style = MaterialTheme.typography.labelSmall,
        color = NexusColors.TextSecondary)
    if (occupants.isEmpty()) {
        Text("Kosong — tidak ada agent di sini.",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
    } else {
        Spacer(Modifier.height(6.dp))
        occupants.forEach { oa ->
            Row(Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(NexusColors.Background)
                .border(1.dp, NexusColors.Border, RoundedCornerShape(10.dp))
                .clickable { onOpenAgent(oa) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(oa.agent.name, fontWeight = FontWeight.SemiBold,
                        color = NexusColors.TextPrimary)
                    Text("${oa.archetype.job} · ${oa.status.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
                NexusStatusIndicator(officeNexusStatus(oa.status))
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    // room shortcuts — every button opens a real NEXUS surface
    when (room?.id) {
        "plaza" -> {
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusPrimaryButton("Buka Command Center",
                onCommand, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Task Board",
                { onOpenRoute("tasks") }, modifier = Modifier.fillMaxWidth())
        }
        "obs" -> {
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusPrimaryButton("Buka Observer",
                { onOpenRoute("observer") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Console",
                { onOpenRoute("console") }, modifier = Modifier.fillMaxWidth())
        }
        "display" -> {
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusPrimaryButton("Buka Projects",
                { onOpenRoute("projects") }, modifier = Modifier.fillMaxWidth())
        }
        "meeting" -> {
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Agents",
                { onOpenRoute("agents") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Lihat Task Board",
                { onOpenRoute("tasks") }, modifier = Modifier.fillMaxWidth())
        }
        "server" -> {
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusPrimaryButton("Buka Observer",
                { onOpenRoute("observer") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Console",
                { onOpenRoute("console") }, modifier = Modifier.fillMaxWidth())
        }
        else -> {
            Spacer(Modifier.height(10.dp))
            com.nexus.studio.ui.NexusSecondaryButton("Buka Observer",
                { onOpenRoute("observer") }, modifier = Modifier.fillMaxWidth())
        }
    }

    // summon: pull every agent into this room for ~45 s (visual)
    if (room != null && office.agents.size > 1) {
        Spacer(Modifier.height(10.dp))
        com.nexus.studio.ui.NexusPrimaryButton(
            "Panggil Semua Agent ke Sini", { onSummon(room.id) },
            modifier = Modifier.fillMaxWidth())
        Text("Semua agent akan berjalan ke ruangan ini selama ~45 detik.",
            style = MaterialTheme.typography.bodySmall,
            color = NexusColors.TextSecondary)
    }
}

// ================= SIDE PANEL (feed + comms) =================

@Composable
private fun FeedPeekCard(
    latest: OfficeEvent?, modifier: Modifier = Modifier, onExpand: () -> Unit,
) {
    Column(
        modifier
            .width(210.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NexusColors.Surface.copy(alpha = 0.92f))
            .border(1.dp, NexusColors.Border, RoundedCornerShape(12.dp))
            .clickable(onClick = onExpand)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LIVE ACTIVITY", style = MaterialTheme.typography.labelSmall,
                color = NexusColors.Primary, letterSpacing = 1.sp,
                modifier = Modifier.weight(1f))
            Text("▲", color = NexusColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall)
        }
        if (latest != null) {
            Spacer(Modifier.height(4.dp))
            Text("${latest.agentName.ifBlank { "system" }}: ${latest.text.take(90)}",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary, maxLines = 3)
        } else {
            Spacer(Modifier.height(4.dp))
            Text("Belum ada aktivitas.", style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
        }
    }
}

@Composable
private fun OfficeSidePanel(
    office: OfficeState,
    messages: List<AgentMessage>,
    modifier: Modifier = Modifier,
    onCollapse: () -> Unit = {},
) {
    val agentNames = office.agents.associate { it.agent.id to it.agent.name }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(NexusColors.Surface.copy(alpha = 0.94f))
            .border(1.dp, NexusColors.Border, RoundedCornerShape(14.dp))
            .padding(10.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        NexusSectionHeader("Live Activity")
        TextButton(onClick = onCollapse,
            modifier = Modifier.align(Alignment.End)) {
            Text("Tutup ▼", style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary)
        }
        Spacer(Modifier.height(2.dp))
        office.events.take(30).forEach { e ->
            val color = when (e.kind) {
                EventKind.DONE -> NexusColors.Success
                EventKind.FAIL -> NexusColors.Error
                EventKind.ASSIGN -> NexusColors.Primary
                EventKind.BUILD -> NexusColors.Secondary
                else -> NexusColors.TextSecondary
            }
            Row {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color)
                    .padding(top = 5.dp))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(clockFmt.format(Date(e.time)),
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.TextSecondary)
                    Text(if (e.agentName.isNotBlank()) "${e.agentName}: ${e.text}" else e.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextPrimary)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (office.events.isEmpty()) {
            Text("Belum ada aktivitas.", color = NexusColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider(color = NexusColors.Border, modifier = Modifier.padding(vertical = 8.dp))
        Text("COMMS", style = MaterialTheme.typography.labelSmall,
            color = NexusColors.TextSecondary)
        Spacer(Modifier.height(6.dp))
        messages.take(20).forEach { m ->
            Column {
                Text("${agentNames[m.agentId] ?: "agent"} · ${m.role} · ${clockFmt.format(Date(m.timestamp))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.Secondary)
                Text(commsText(m.content),
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            Spacer(Modifier.height(6.dp))
        }
        if (messages.isEmpty()) {
            Text("Belum ada pesan agent.", color = NexusColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ================= BOTTOM TASK STRIP =================

@Composable
private fun OfficeTaskStrip(
    tasks: List<AgentTask>,
    agents: List<OfficeAgent>,
    onTaskClick: (AgentTask) -> Unit,
    modifier: Modifier = Modifier,
) {
    val agentName = { id: Long -> agents.firstOrNull { it.agent.id == id }?.agent?.name ?: "unassigned" }
    val active = tasks.filter { it.status != "completed" && it.status != "failed" && it.status != "cancelled" }
        .sortedBy { it.status != "running" }
        .take(12)
    Column(
        modifier
            .fillMaxWidth()
            .background(NexusColors.Surface)
            .border(width = 1.dp, color = NexusColors.Border),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("TASKS", style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary)
            Spacer(Modifier.width(8.dp))
            Text("${active.size} aktif", style = MaterialTheme.typography.labelSmall,
                color = NexusColors.Warning)
        }
        if (active.isEmpty()) {
            Text("Tidak ada task aktif — kirim Perintah untuk mulai.",
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp))
        } else {
            LazyRow(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            ) {
                items(active) { t ->
                    val (_, sc) = nexusStatus(t.status)
                    Column(
                        Modifier.width(180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NexusColors.Elevated)
                            .border(1.dp, NexusColors.Border, RoundedCornerShape(10.dp))
                            .clickable { onTaskClick(t) }
                            .padding(8.dp),
                    ) {
                        Text(t.title, style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextPrimary, maxLines = 1,
                            fontWeight = FontWeight.SemiBold)
                        Text("${agentName(t.agentId)} · ${t.status}",
                            style = MaterialTheme.typography.labelSmall,
                            color = sc, maxLines = 1)
                        if (t.status == "running") {
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NexusProgressBar(t.progress.coerceIn(0, 100),
                                    color = NexusColors.Warning,
                                    modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(6.dp))
                                Text("${t.progress.coerceIn(0, 100)}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NexusColors.Warning)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ================= AGENT DETAIL SHEET =================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentDetailSheet(
    oa: OfficeAgent, ovm: OfficeViewModel, lastMessage: AgentMessage?,
    onOpenChat: () -> Unit, onOpenRoute: (String) -> Unit, onDismiss: () -> Unit,
) {
    val a = oa.agent
    ModalBottomSheet(onDismissRequest = onDismiss,
        containerColor = NexusColors.Surface) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(oa.archetype.label, color = NexusColors.Primary,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text(oa.archetype.job, style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
                NexusStatusIndicator(officeNexusStatus(oa.status))
            }
            Spacer(Modifier.height(12.dp))
            Text(a.name, style = MaterialTheme.typography.titleMedium,
                color = NexusColors.TextPrimary)
            Text("${providerOf(a.baseUrl)} · ${modelLabel(a.model)}" +
                (a.role.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
            if (oa.task != null) {
                Spacer(Modifier.height(10.dp))
                NexusCard {
                    Text("TASK AKTIF", style = MaterialTheme.typography.labelSmall,
                        color = NexusColors.Warning)
                    Text(oa.task.title, fontWeight = FontWeight.SemiBold,
                        color = NexusColors.TextPrimary)
                    Text("status ${oa.task.status} · progress ${oa.task.progress}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
            }
            if (lastMessage != null) {
                Spacer(Modifier.height(10.dp))
                Text("LAST MESSAGE · ${clockFmt.format(Date(lastMessage.timestamp))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusColors.TextSecondary)
                Text(lastMessage.content.take(400),
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            SheetTag("EKSPRESI")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("😀", "😎", "🤔", "😴", "🔥", "❤️", "😤", "🎉").forEach { e ->
                    TextButton(onClick = { ovm.emote(oa.agent.id, e); onDismiss() },
                        modifier = Modifier.size(40.dp)) {
                        Text(e, fontSize = 20.sp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.nexus.studio.ui.NexusPrimaryButton("Open Chat", onOpenChat,
                    modifier = Modifier.weight(1f))
                com.nexus.studio.ui.NexusSecondaryButton("Tutup", onDismiss,
                    modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.nexus.studio.ui.NexusSecondaryButton("Task Board",
                    { onOpenRoute("tasks") }, modifier = Modifier.weight(1f))
                com.nexus.studio.ui.NexusSecondaryButton("Observer",
                    { onOpenRoute("observer") }, modifier = Modifier.weight(1f))
            }
        }
    }
}

private fun officeNexusStatus(s: OfficeStatus): String = when {
    s == OfficeStatus.COMPLETED -> "completed"
    s == OfficeStatus.FAILED -> "failed"
    s == OfficeStatus.OFFLINE -> "cancelled"
    s.isBusy -> "working"
    else -> "idle"
}

private fun providerOf(baseUrl: String): String {
    val host = runCatching { java.net.URI(baseUrl.trim()).host ?: baseUrl.trim() }
        .getOrDefault(baseUrl.trim())
    return when {
        host.contains("openai", true) -> "OpenAI"
        host.contains("anthropic", true) -> "Anthropic"
        host.contains("google", true) || host.contains("gemini", true) -> "Google"
        host.contains("groq", true) -> "Groq"
        host.contains("openrouter", true) -> "OpenRouter"
        host.contains("localhost") || host.contains("127.0.0.1") -> "Local bridge"
        else -> host
    }
}

// ================= SETTINGS DIALOG =================

@Composable
private fun OfficeSettingsDialog(ovm: OfficeViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI Office Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OfficeSwitch("Animasi", "Frame idle/walk/work", ovm.animations) { ovm.updateAnimations(it) }
                OfficeSwitch("Reduced motion", "Hanya pose statis", ovm.reducedMotion) { ovm.updateReducedMotion(it) }
                OfficeSwitch("Label agent", "Nama + status di atas karakter", ovm.showLabels) { ovm.updateShowLabels(it) }
                OfficeSwitch("Label ruangan", "Nama ruangan di lantai", ovm.showRoomLabels) { ovm.updateShowRoomLabels(it) }
                OfficeSwitch("Panel aktivitas", "Feed + komunikasi", ovm.showFeed) { ovm.updateShowFeed(it) }
                OfficeSwitch("Task strip", "Bar task aktif di bawah", ovm.showTasks) { ovm.updateShowTasks(it) }
                OfficeSwitch("Sound FX", "Bunyi saat ada event", ovm.sfx) { ovm.updateSfx(it) }
                OfficeSwitch("Performance mode", "Tick lebih lambat, animasi minimal", ovm.perfMode) { ovm.updatePerfMode(it) }
                Spacer(Modifier.height(8.dp))
                Text("Zoom peta diatur lewat tombol +/− di kanvas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

@Composable
private fun OfficeSwitch(label: String, hint: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium,
                color = NexusColors.TextPrimary)
            Text(hint, style = MaterialTheme.typography.labelSmall,
                color = NexusColors.TextSecondary)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}

// ================= COMMAND DIALOG (Gemini supervisor) =================

@Composable
private fun OfficeCommandDialog(vm: NexusViewModel, ovm: OfficeViewModel,
                                office: OfficeState, busy: String,
                                onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var skipMeeting by remember { mutableStateOf(false) }
    var showManagerPicker by remember { mutableStateOf(false) }
    var showProjectPicker by remember { mutableStateOf(false) }
    var projectId by remember { mutableStateOf(0L) }
    val meeting = ovm.meeting
    val agents = office.agents.map { it.agent }
    val projects = office.projects
    val enabled = agents.filter { it.enabled }
    val boss = enabled.firstOrNull { it.id == ovm.managerId }
        ?: enabled.firstOrNull { it.role == "architect" }
        ?: enabled.firstOrNull { it.name.contains("gemini", true) }
        ?: enabled.firstOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Perintah ke Manager") },
        text = {
            Column {
                // manager picker — user chooses who runs the office
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Manager:", style = MaterialTheme.typography.bodyMedium,
                        color = NexusColors.TextSecondary)
                    Spacer(Modifier.width(8.dp))
                    Box {
                        Text(boss?.name ?: "—", fontWeight = FontWeight.SemiBold,
                            color = NexusColors.Primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NexusColors.Elevated)
                                .border(1.dp, NexusColors.Border, RoundedCornerShape(6.dp))
                                .clickable { showManagerPicker = true }
                                .padding(horizontal = 10.dp, vertical = 4.dp))
                        DropdownMenu(expanded = showManagerPicker,
                            onDismissRequest = { showManagerPicker = false }) {
                            DropdownMenuItem(
                                text = { Text("Otomatis (architect/Gemini)") },
                                onClick = { ovm.updateManager(0); showManagerPicker = false })
                            enabled.forEach { a ->
                                DropdownMenuItem(
                                    text = { Text("${a.name} · ${a.role.ifBlank { "agent" }}") },
                                    onClick = { ovm.updateManager(a.id); showManagerPicker = false })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // project binding — without one, tasks are chat-only and
                // nothing is committed to a repo or built on GitHub
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Project:", style = MaterialTheme.typography.bodyMedium,
                        color = NexusColors.TextSecondary)
                    Spacer(Modifier.width(8.dp))
                    Box {
                        Text(projects.firstOrNull { it.id == projectId }?.name
                            ?: "— tanpa project —",
                            fontWeight = FontWeight.SemiBold,
                            color = if (projectId != 0L) NexusColors.Primary
                                else NexusColors.TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NexusColors.Elevated)
                                .border(1.dp, NexusColors.Border, RoundedCornerShape(6.dp))
                                .clickable { showProjectPicker = true }
                                .padding(horizontal = 10.dp, vertical = 4.dp))
                        DropdownMenu(expanded = showProjectPicker,
                            onDismissRequest = { showProjectPicker = false }) {
                            DropdownMenuItem(
                                text = { Text("— tanpa project (chat saja) —") },
                                onClick = { projectId = 0; showProjectPicker = false })
                            projects.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} · ${p.repoFullName}") },
                                    onClick = { projectId = p.id; showProjectPicker = false })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (meeting) "Rapat tim sedang berlangsung — agent berdiskusi soal project."
                    else if (boss != null && !skipMeeting)
                        "${boss.name} akan mengumpulkan tim untuk rapat dulu — tiap agent " +
                            "memberi pendapat asli — lalu memecah jadi task (Auto-plan + Run)."
                    else if (boss != null)
                        "${boss.name} akan langsung memecah instruksi jadi task (Auto-plan + Run)."
                    else "Belum ada agent aktif — tambahkan agent dulu di tab Agents.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                if (boss != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Langsung eksekusi (skip rapat)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NexusColors.TextPrimary)
                            Text("Tanpa diskusi tim dulu",
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusColors.TextSecondary)
                        }
                        Switch(checked = skipMeeting, onCheckedChange = { skipMeeting = it },
                            enabled = !meeting)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(text, { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("cth: Buat aplikasi catatan dengan dark mode",
                        color = NexusColors.TextSecondary) },
                    maxLines = 4)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (boss != null && text.isNotBlank() && !meeting) {
                    // persisted command → meeting → plan options → user picks
                    ovm.submitCommand(text.trim(), projectId, boss.id, skipMeeting)
                }
                onDismiss()
            }, enabled = boss != null && text.isNotBlank() &&
                busy != "autoplan" && !meeting) {
                Text(if (meeting) "Rapat…" else "Kirim")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

// ================= PLAN OPTIONS DIALOG =================

private data class MockElement(val type: String, val label: String, val pos: String)
private data class MockScreen(val name: String, val elements: List<MockElement>)

private data class PlanOption(
    val key: String, val title: String, val vision: String,
    val stages: List<Pair<String, String>>,   // title to role
    val appName: String = "", val features: List<String> = emptyList(),
    val screens: List<MockScreen> = emptyList(), val style: String = "",
    val agentPrompt: String = "",
)

private fun jstr(o: com.google.gson.JsonObject, k: String): String =
    o.get(k)?.takeIf { it.isJsonPrimitive }?.asString ?: ""

/** Parse the manager's optionsJson into displayable plan cards. */
private fun parseOptions(json: String): List<PlanOption> {
    return try {
        val arr = JsonParser.parseString(json).asJsonArray
        (0 until arr.size()).mapNotNull { i ->
            val o = arr.get(i).asJsonObject
            val stages = o.getAsJsonArray("stages")?.let { sa ->
                (0 until sa.size()).mapNotNull { j ->
                    val s = sa.get(j).asJsonObject
                    val t = jstr(s, "title").ifBlank { return@mapNotNull null }
                    t to jstr(s, "role")
                }
            } ?: emptyList()
            val screens = o.getAsJsonArray("screens")?.let { sa ->
                (0 until sa.size()).mapNotNull { j ->
                    val sc = sa.get(j).asJsonObject
                    val elems = sc.getAsJsonArray("elements")?.let { ea ->
                        (0 until ea.size()).mapNotNull { k ->
                            val e = ea.get(k).asJsonObject
                            MockElement(jstr(e, "type").ifBlank { "text" },
                                jstr(e, "label"), jstr(e, "pos").ifBlank { "center" })
                        }
                    } ?: emptyList()
                    MockScreen(jstr(sc, "name").ifBlank { "Layar ${j + 1}" }, elems)
                }
            } ?: emptyList()
            val features = o.getAsJsonArray("features")?.let { fa ->
                (0 until fa.size()).mapNotNull {
                    fa.get(it).takeIf { v -> v.isJsonPrimitive }?.asString }
            } ?: emptyList()
            PlanOption(
                key = jstr(o, "key").ifBlank { "${'A' + i}" },
                title = jstr(o, "title").ifBlank { "Opsi ${'A' + i}" },
                vision = jstr(o, "vision"),
                stages = stages,
                appName = jstr(o, "appName"),
                features = features,
                screens = screens,
                style = jstr(o, "style"),
                agentPrompt = jstr(o, "agentPrompt"),
            )
        }
    } catch (_: Exception) { emptyList() }
}

/**
 * "Pilih rencana" — the manager presents 2-3 plan options after the meeting;
 * the user picks one and only then does execution start.
 */
@Composable
private fun PlanOptionsDialog(cmd: OfficeCommand, ovm: OfficeViewModel,
                              onChoose: (Int) -> Unit) {
    val options = remember(cmd.optionsJson) { parseOptions(cmd.optionsJson) }
    var postponed by remember(cmd.id) { mutableStateOf(false) }
    var detailIdx by remember { mutableStateOf(-1) }
    if (postponed) return
    AlertDialog(
        onDismissRequest = {},   // must pick — "Nanti" just hides for now
        title = { Text("Pilih Rencana — ${cmd.request.take(40)}") },
        text = {
            Column(Modifier.height(460.dp).verticalScroll(rememberScrollState())) {
                Text("Manager sudah menyiapkan opsi. Pilih yang mau dikerjakan:",
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextSecondary)
                Spacer(Modifier.height(10.dp))
                options.forEachIndexed { i, opt ->
                    NexusCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("OPSI ${opt.key}",
                                color = NexusColors.Primary,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.width(8.dp))
                            Text(opt.title, fontWeight = FontWeight.SemiBold,
                                color = NexusColors.TextPrimary,
                                modifier = Modifier.weight(1f))
                        }
                        if (opt.appName.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text("📱 ${opt.appName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusColors.Primary)
                        }
                        if (opt.vision.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(opt.vision, style = MaterialTheme.typography.bodySmall,
                                color = NexusColors.TextSecondary)
                        }
                        // live wireframe preview of the first screen
                        opt.screens.firstOrNull()?.let { sc ->
                            Spacer(Modifier.height(6.dp))
                            MockupPhone(sc, modifier = Modifier.fillMaxWidth())
                            Text("mockup: ${sc.name}" +
                                if (opt.screens.size > 1) " (+${opt.screens.size - 1} layar)" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusColors.TextSecondary)
                        }
                        if (opt.features.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(opt.features.take(3).joinToString("  •  ") +
                                if (opt.features.size > 3) "  •…" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusColors.TextSecondary, maxLines = 2)
                        }
                        if (opt.stages.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            opt.stages.forEachIndexed { j, (t, role) ->
                                Text("${j + 1}. $t${if (role.isNotBlank()) " · $role" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NexusColors.TextPrimary)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            if (opt.screens.isNotEmpty() || opt.agentPrompt.isNotBlank()) {
                                com.nexus.studio.ui.NexusSecondaryButton(
                                    "Visual", { detailIdx = i },
                                    modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                            }
                            com.nexus.studio.ui.NexusPrimaryButton(
                                "Pilih Opsi ${opt.key}", { onChoose(i) },
                                modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (options.isEmpty()) {
                    Text("Opsi tidak terbaca — jalankan ulang Perintah.",
                        color = NexusColors.Error,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { postponed = true }) { Text("Nanti") }
        },
    )
    // full blueprint detail: every screen as a wireframe + spec + agent prompt
    if (detailIdx in options.indices) {
        PlanDetailDialog(options[detailIdx],
            onChoose = { onChoose(detailIdx); detailIdx = -1 },
            onClose = { detailIdx = -1 })
    }
}

// ================= BLUEPRINT MOCKUP + DETAIL =================

/** pos → vertical zone rank so elements cluster like a real layout. */
private fun zoneRank(pos: String): Int = when (pos) {
    "top" -> 0; "upper" -> 1; "left" -> 1; "right" -> 1
    "center" -> 2; "lower" -> 3; "bottom" -> 4; else -> 2
}

private fun elemColor(type: String): Color = when (type) {
    "button" -> NexusColors.Primary
    "field", "input" -> NexusColors.Warning
    "card", "list" -> NexusColors.Success
    "image", "icon" -> NexusColors.TextSecondary
    else -> NexusColors.TextSecondary
}

/** Phone-frame wireframe of one screen's elements, grouped by pos zone. */
@Composable
private fun MockupPhone(sc: MockScreen, modifier: Modifier = Modifier) {
    val ordered = remember(sc) {
        sc.elements.sortedBy { zoneRank(it.pos) }
    }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(NexusColors.Background)
            .border(1.5.dp, NexusColors.Primary.copy(alpha = 0.5f),
                RoundedCornerShape(14.dp))
            .padding(8.dp),
    ) {
        Text(sc.name, style = MaterialTheme.typography.labelSmall,
            color = NexusColors.Primary, fontWeight = FontWeight.Bold,
            maxLines = 1)
        Spacer(Modifier.height(6.dp))
        ordered.forEach { e ->
            Row(
                Modifier.fillMaxWidth()
                    .padding(vertical = 1.5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(elemColor(e.type).copy(alpha = 0.14f))
                    .border(1.dp, elemColor(e.type).copy(alpha = 0.45f),
                        RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(e.type.take(1).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = elemColor(e.type), fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(5.dp))
                Text(e.label.ifBlank { e.type },
                    style = MaterialTheme.typography.bodySmall,
                    color = NexusColors.TextPrimary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            }
        }
        if (ordered.isEmpty())
            Text("(layar kosong)", style = MaterialTheme.typography.bodySmall,
                color = NexusColors.TextSecondary)
    }
}

/** Big scrollable blueprint: all screens, features, style, agent prompt, stages. */
@Composable
private fun PlanDetailDialog(opt: PlanOption, onChoose: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("OPSI ${opt.key} — ${opt.title}") },
        text = {
            Column(Modifier.height(480.dp).verticalScroll(rememberScrollState())) {
                if (opt.appName.isNotBlank())
                    Text("Aplikasi: ${opt.appName}", fontWeight = FontWeight.SemiBold,
                        color = NexusColors.Primary)
                if (opt.vision.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(opt.vision, style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
                if (opt.features.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SheetTag("FITUR")
                    opt.features.forEach {
                        Text("• $it", style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextPrimary)
                    }
                }
                if (opt.screens.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    SheetTag("WIREFRAME · ${opt.screens.size} LAYAR")
                    opt.screens.forEach {
                        MockupPhone(it, Modifier.fillMaxWidth()
                            .padding(vertical = 4.dp))
                    }
                }
                if (opt.style.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    SheetTag("GAYA VISUAL")
                    Text(opt.style, style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextSecondary)
                }
                if (opt.agentPrompt.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    SheetTag("PROMPT AGENT")
                    Text(opt.agentPrompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = NexusColors.TextPrimary)
                }
                if (opt.stages.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SheetTag("TAHAPAN")
                    opt.stages.forEachIndexed { j, (t, role) ->
                        Text("${j + 1}. $t${if (role.isNotBlank()) " · $role" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NexusColors.TextPrimary)
                    }
                }
            }
        },
        confirmButton = {
            com.nexus.studio.ui.NexusPrimaryButton("Pilih Opsi ${opt.key}", onChoose)
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Kembali") } },
    )
}
