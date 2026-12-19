package app.readshelf.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.readshelf.ui.screens.DashboardScreen
import app.readshelf.ui.screens.EditItemScreen
import app.readshelf.ui.screens.ItemDetailScreen
import app.readshelf.ui.screens.LibraryScreen
import app.readshelf.ui.screens.SettingsScreen

private data class Tab(val route: String, val label: String, val icon: ImageVector)
private val tabs = listOf(
    Tab("dashboard", "Dashboard", Icons.Default.Dashboard),
    Tab("library", "Library", Icons.AutoMirrored.Filled.LibraryBooks),
    Tab("settings", "Settings", Icons.Default.Settings),
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ReadShelfNav(vm: AppViewModel = viewModel()) {
    val nav = rememberNavController()
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    Scaffold(
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (tabs.any { it.route == route }) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = {
                            nav.navigate(t.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true; restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                        modifier = Modifier.testTag("tab-${t.route}"),
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "dashboard", modifier = Modifier.padding(pad)) {
            composable("dashboard") { DashboardScreen(vm, open = { nav.navigate("item/$it") }, add = { nav.navigate("edit/new") }) }
            composable("library") {
                LibraryScreen(vm, open = { nav.navigate("item/$it") }, add = { nav.navigate("edit/new") })
            }
            composable("settings") { SettingsScreen(vm) }
            composable("item/{id}") { b ->
                val id = b.arguments?.getString("id") ?: return@composable
                LaunchedEffect(id) { vm.markViewed(id) }
                ItemDetailScreen(vm, id, back = { nav.popBackStack() }, edit = { nav.navigate("edit/$id") },
                    openFilter = { f -> vm.filter.value = f; nav.navigate("library") })
            }
            composable("edit/{id}") { b ->
                val id = b.arguments?.getString("id") ?: "new"
                EditItemScreen(vm, if (id == "new") null else id, done = { saved ->
                    nav.popBackStack()
                    if (id == "new" && saved != null) nav.navigate("item/$saved")
                })
            }
        }
    }
}
