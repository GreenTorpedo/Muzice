package com.muzice.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.muzice.app.ui.components.LiquidBackground
import com.muzice.app.ui.screens.LibraryScreen
import com.muzice.app.ui.screens.MiniPlayer
import com.muzice.app.ui.screens.PlayerScreen
import com.muzice.app.ui.screens.SearchScreen
import com.muzice.app.ui.screens.SettingsScreen
import com.muzice.app.ui.theme.MuziceTheme
import com.muzice.app.vm.AppViewModel

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels { AppViewModel.factory(this) }

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val mode by vm.themeMode.collectAsState()
            MuziceTheme(mode) {
                Box(Modifier.fillMaxSize()) {
                    LiquidBackground()
                    MuziceAppUi(vm)
                }
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: @Composable () -> Unit)

@Composable
fun MuziceAppUi(vm: AppViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.error.collect { message ->
            if (message != null) {
                snackbarHostState.showSnackbar(message)
                vm.clearError()
            }
        }
    }

    val tabs = listOf(
        Tab("search", "Search") { Icon(Icons.Filled.Search, null) },
        Tab("library", "Library") { Icon(Icons.Filled.LibraryMusic, null) },
        Tab("settings", "Settings") { Icon(Icons.Filled.Settings, null) }
    )
    val isPlayer = currentRoute == "player"

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                if (!isPlayer) MiniPlayer(vm, onExpand = { nav.navigate("player") })
                if (!isPlayer) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    if (currentRoute != tab.route) {
                                        nav.navigate(tab.route) {
                                            popUpTo("search") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = tab.icon,
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "search",
            modifier = Modifier.padding(padding)
        ) {
            composable("search") { SearchScreen(vm) }
            composable("library") { LibraryScreen(vm) }
            composable("settings") { SettingsScreen(vm) }
            composable("player") { PlayerScreen(vm) }
        }
    }
}
