package com.nexus.studio

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import org.godotengine.godot.Godot
import org.godotengine.godot.GodotHost
import org.godotengine.godot.GodotFragment
import org.godotengine.godot.plugin.GodotPlugin
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nexus.studio.office.OfficeScreen
import com.nexus.studio.office.OfficeViewModel
import com.nexus.studio.ui.AgentsScreen
import com.nexus.studio.ui.AgentChatScreen
import com.nexus.studio.ui.CollabScreen
import com.nexus.studio.ui.ConsoleScreen
import com.nexus.studio.ui.ObserverScreen
import com.nexus.studio.ui.DashboardScreen
import com.nexus.studio.ui.FactoryScreen
import com.nexus.studio.core.designsystem.NexusColors
import com.nexus.studio.core.designsystem.NexusTheme
import com.nexus.studio.ui.ProjectDetailScreen
import com.nexus.studio.ui.ProjectsScreen
import com.nexus.studio.ui.SettingsScreen
import com.nexus.studio.ui.TasksScreen

class MainActivity : FragmentActivity(), GodotHost {

    /** The GodotFragment currently hosted by the office 3D view, if any. */
    internal var godotFragment: GodotFragment? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusTheme { NexusRoot() } }
    }

    override fun getActivity() = this

    override fun getGodot(): Godot? = godotFragment?.godot

    override fun getHostPlugins(godot: Godot): Set<GodotPlugin> = emptySet()

    override fun getCommandLine(): MutableList<String> =
        mutableListOf("--main-pack", "res://data.pck")
}

private data class Dest(val route: String, val label: String, val icon: ImageVector)

private val DESTS = listOf(
    Dest("dashboard", "Home", Icons.Default.Dashboard),
    Dest("office", "Office", Icons.Default.Apartment),
    Dest("agents", "Agents", Icons.Default.Code),
    Dest("factory", "Factory", Icons.Default.Build),
    Dest("projects", "Projects", Icons.Default.Folder),
    Dest("console", "Console", Icons.Default.Terminal),
    Dest("observer", "Observer", Icons.Default.Visibility),
    Dest("settings", "Settings", Icons.Default.Settings),
)

private val ROUTE_TITLES = mapOf(
    "dashboard" to "Home",
    "office" to "AI Office",
    "agents" to "AI Agents",
    "factory" to "APK Factory",
    "projects" to "Projects",
    "console" to "Console",
    "observer" to "Observer",
    "tasks" to "Task Board",
    "settings" to "Settings",
    "agent/{id}" to "Agent",
    "project/{id}" to "Project",
)

/**
 * Application-scoped ViewModels. The default viewModel() scope dies with the
 * activity — which killed in-flight meetings and agent tasks whenever the
 * app was backgrounded long enough for the system to destroy the activity.
 * Singletons keep coroutines (meetings, task execution, office ticker)
 * alive for the whole process lifetime.
 */
object ViewModelHolder {
    @Volatile private var nexus: NexusViewModel? = null
    @Volatile private var office: OfficeViewModel? = null

    fun nexus(app: android.app.Application): NexusViewModel =
        nexus ?: synchronized(this) {
            nexus ?: NexusViewModel(app).also { nexus = it }
        }

    fun office(app: android.app.Application): OfficeViewModel =
        office ?: synchronized(this) {
            office ?: OfficeViewModel(app).also { office = it }
        }
}

@Composable
fun NexusRoot() {
    val nav = rememberNavController()
    val app = LocalContext.current.applicationContext as android.app.Application
    val vm: NexusViewModel = remember { ViewModelHolder.nexus(app) }
    val officeVm: OfficeViewModel = remember { ViewModelHolder.office(app) }
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val sectionTitle = ROUTE_TITLES[current] ?: "NEXUS"
    // office goes truly fullscreen in landscape — the office screen draws
    // its own floating controls, so scaffold bars would only shrink the map
    val immersive = current == "office" &&
        androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE

    Scaffold(
        containerColor = NexusColors.Background,
        topBar = {
            if (!immersive) Column {
                Row(
                    Modifier.fillMaxWidth()
                        .background(NexusColors.Surface)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("NEXUS", color = NexusColors.Primary,
                        fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        letterSpacing = 2.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("/", color = NexusColors.Border, fontSize = 13.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(sectionTitle, color = NexusColors.TextPrimary,
                        style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider(color = NexusColors.Border, thickness = 1.dp)
            }
        },
        bottomBar = { if (!immersive) NexusBottomBar(nav, current) }
    ) { pad ->
        NavHost(nav, startDestination = "dashboard", modifier = Modifier.padding(pad)) {
            composable("dashboard") { DashboardScreen(vm, nav) }
            composable("office") { OfficeScreen(vm, officeVm, nav) }
            composable("agents") { AgentsScreen(vm, nav) }
            composable("agent/{id}") { entry ->
                AgentChatScreen(vm, entry.arguments?.getString("id")?.toLongOrNull() ?: 0, nav)
            }
            composable("factory") { FactoryScreen(vm, nav) }
            composable("projects") { ProjectsScreen(vm, nav) }
            composable("project/{id}") { entry ->
                ProjectDetailScreen(vm, entry.arguments?.getString("id")?.toLongOrNull() ?: 0, nav)
            }
            composable("console") { ConsoleScreen(vm) }
            composable("observer") { ObserverScreen(vm) }
            composable("tasks") { TasksScreen(vm, nav) }
            composable("collab") { CollabScreen(vm, nav) }
            composable("settings") { SettingsScreen(vm, nav) }
        }
    }
}

@Composable
private fun NexusBottomBar(nav: NavHostController, current: String?) {
    Column {
        HorizontalDivider(color = NexusColors.Border, thickness = 1.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .background(NexusColors.Surface)
                .navigationBarsPadding()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            DESTS.forEach { d ->
                val selected = current == d.route
                val tint by animateColorAsState(
                    if (selected) NexusColors.Primary else NexusColors.TextSecondary,
                    label = "navTint")
                val indicatorWidth by animateDpAsState(
                    if (selected) 20.dp else 0.dp, label = "navIndicator")
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            nav.navigate(d.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    Box(
                        Modifier
                            .width(indicatorWidth)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(tint),
                    )
                    Spacer(Modifier.size(6.dp))
                    Icon(d.icon, d.label, tint = tint, modifier = Modifier.size(20.dp))
                    Text(d.label, color = tint,
                        fontSize = 9.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
