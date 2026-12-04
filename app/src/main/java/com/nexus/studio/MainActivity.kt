package com.nexus.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nexus.studio.ui.AgentsScreen
import com.nexus.studio.ui.AgentChatScreen
import com.nexus.studio.ui.ConsoleScreen
import com.nexus.studio.ui.DashboardScreen
import com.nexus.studio.ui.FactoryScreen
import com.nexus.studio.ui.NexusTheme
import com.nexus.studio.ui.ProjectDetailScreen
import com.nexus.studio.ui.ProjectsScreen
import com.nexus.studio.ui.SettingsScreen
import com.nexus.studio.ui.TasksScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusTheme { NexusRoot() } }
    }
}

private data class Dest(val route: String, val label: String, val icon: ImageVector)

private val DESTS = listOf(
    Dest("dashboard", "Home", Icons.Default.Dashboard),
    Dest("agents", "Agents", Icons.Default.Code),
    Dest("factory", "Factory", Icons.Default.Build),
    Dest("projects", "Projects", Icons.Default.List),
    Dest("console", "Console", Icons.Default.Terminal),
    Dest("settings", "Settings", Icons.Default.Settings),
)

@Composable
fun NexusRoot() {
    val nav = rememberNavController()
    val vm: NexusViewModel = viewModel()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                DESTS.forEach { d ->
                    NavigationBarItem(
                        selected = current == d.route,
                        onClick = {
                            nav.navigate(d.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(d.icon, d.label) },
                        label = { Text(d.label) }
                    )
                }
            }
        }
    ) { pad ->
        NavHost(nav, startDestination = "dashboard", modifier = Modifier.padding(pad)) {
            composable("dashboard") { DashboardScreen(vm, nav) }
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
            composable("tasks") { TasksScreen(vm) }
            composable("settings") { SettingsScreen(vm) }
        }
    }
}
