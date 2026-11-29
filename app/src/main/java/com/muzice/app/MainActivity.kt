package com.muzice.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.components.Backdrop
import com.muzice.app.ui.components.glass
import com.muzice.app.ui.theme.rememberArtworkAccent
import com.muzice.app.ui.components.DownloadSheet
import com.muzice.app.ui.screens.HomeScreen
import com.muzice.app.ui.screens.LibraryScreen
import com.muzice.app.ui.screens.MiniPlayer
import com.muzice.app.ui.screens.PlayerScreen
import com.muzice.app.ui.screens.PlaylistScreen
import com.muzice.app.ui.screens.SettingsScreen
import com.muzice.app.ui.theme.MuziceTheme
import com.muzice.app.vm.AppViewModel

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestPermissionsIfNeeded()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val mode by vm.themeMode.collectAsState()
            MuziceTheme(mode) {
                Box(Modifier.fillMaxSize()) {
                    // The whole app glows with the colour of what's playing.
                    val playing by PlayerConnection.current.collectAsState()
                    val accent by rememberArtworkAccent(playing?.thumbUrl)
                    Backdrop(accent = accent)
                    MuziceAppUi(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** "Share → Muzice" from YouTube / YouTube Music, and taps on download notifications. */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val link = YT.extractLink(text)
            if (link != null) vm.openLink(link) else vm.say("That share didn't contain a YouTube link")
        }
        intent.getStringExtra(EXTRA_OPEN)?.let { vm.openRoute(it) }
    }

    private fun requestPermissionsIfNeeded() {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
    }

    companion object {
        const val EXTRA_OPEN = "open"
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Outlined.Home, Icons.Filled.Home),
    Tab("library", "Library", Icons.Outlined.LibraryMusic, Icons.Filled.LibraryMusic),
    Tab("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings)
)

private fun NavHostController.openTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun MuziceAppUi(vm: AppViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route.orEmpty()
    val snackbar = remember { SnackbarHostState() }
    val downloadRequest by vm.downloadRequest.collectAsState()
    val defaultFormat by vm.downloadFormat.collectAsState()
    val isPlayer = route == "player"
    var lastTabIndex by remember { mutableIntStateOf(0) }
    val matchedTabIndex = tabs.indexOfFirst { it.route == route }
    if (matchedTabIndex >= 0) lastTabIndex = matchedTabIndex
    val activeTabIndex = if (matchedTabIndex >= 0) matchedTabIndex else lastTabIndex

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.navigation.collect { target ->
            when (target) {
                "library", "home", "settings" -> nav.openTab(target)
                else -> nav.navigate(target)
            }
        }
    }
    val openPlaylist: (PlaylistSummary) -> Unit = { p ->
        nav.navigate(AppViewModel.playlistRoute(p.url, p.name, p.thumbUrl))
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!isPlayer) {
                Column {
                    MiniPlayer(onExpand = { nav.navigate("player") })
                    FloatingNavBar(
                        tabs = tabs,
                        selectedIndex = activeTabIndex,
                        onSelect = { tab -> if (route != tab.route) nav.openTab(tab.route) }
                    )
                }
            }
        }
    ) { padding ->
        // Padding is applied per destination: the player draws behind the system bars
        // and handles its own insets.
        NavHost(navController = nav, startDestination = "home") {
            composable("home") { Box(Modifier.padding(padding)) { HomeScreen(vm, openPlaylist) } }
            composable("library") { Box(Modifier.padding(padding)) { LibraryScreen(vm, openPlaylist) } }
            composable("settings") { Box(Modifier.padding(padding)) { SettingsScreen(vm) } }
            composable(
                "playlist?url={url}&title={title}&thumb={thumb}",
                arguments = listOf(
                    navArgument("url") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("thumb") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                val args = entry.arguments
                Box(Modifier.padding(padding)) {
                    PlaylistScreen(
                        vm,
                        url = args?.getString("url").orEmpty(),
                        hintTitle = args?.getString("title").orEmpty(),
                        hintThumb = args?.getString("thumb").orEmpty(),
                        onBack = { nav.popBackStack() }
                    )
                }
            }
            composable(
                "player",
                enterTransition = { slideInVertically { it } },
                exitTransition = { slideOutVertically { it } }
            ) { PlayerScreen(vm, onCollapse = { nav.popBackStack() }) }
        }
    }

    downloadRequest?.let { req ->
        DownloadSheet(
            tracks = req.tracks,
            title = req.title,
            initialFormat = defaultFormat,
            onDismiss = { vm.downloadRequest.value = null },
            onConfirm = { vm.download(req.tracks, it) }
        )
    }
}

/** Floating liquid-glass dock with a spring-animated, draggable pill indicator. */
@Composable
private fun FloatingNavBar(
    tabs: List<Tab>,
    selectedIndex: Int,
    onSelect: (Tab) -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val haptic = LocalHapticFeedback.current
    val currentOnSelect by rememberUpdatedState(onSelect)

    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var lastHapticSlot by remember { mutableIntStateOf(selectedIndex) }
    val targetFraction = dragFraction ?: selectedIndex.toFloat()

    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (dragFraction != null) {
            spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = 0.78f, stiffness = 420f)
        },
        label = "nav-slider"
    )
    val pillScale by animateFloatAsState(
        targetValue = if (dragFraction != null) 1.03f else 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "nav-pill-scale"
    )

    val activeSlot = (dragFraction?.roundToInt() ?: selectedIndex).coerceIn(0, tabs.lastIndex)

    Box(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 2.dp, bottom = 10.dp)
            .fillMaxWidth()
            .height(60.dp)
            .shadow(
                elevation = if (dark) 22.dp else 14.dp,
                shape = CircleShape,
                ambientColor = if (dark) primary.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.14f),
                spotColor = if (dark) Color.Black.copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.18f)
            )
            .glass(CircleShape, strong = true)
            .padding(5.dp)
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .pointerInput(tabs.size) {
                    val count = tabs.size
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val f = ((offset.x / w) * count - 0.5f).coerceIn(0f, (count - 1).toFloat())
                            dragFraction = f
                            lastHapticSlot = f.roundToInt().coerceIn(0, count - 1)
                        },
                        onHorizontalDrag = { change, _ ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val f = ((change.position.x / w) * count - 0.5f).coerceIn(0f, (count - 1).toFloat())
                            dragFraction = f
                            val slot = f.roundToInt().coerceIn(0, count - 1)
                            if (slot != lastHapticSlot) {
                                lastHapticSlot = slot
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            val target = (dragFraction?.roundToInt() ?: selectedIndex).coerceIn(0, count - 1)
                            dragFraction = null
                            currentOnSelect(tabs[target])
                        },
                        onDragCancel = {
                            dragFraction = null
                        }
                    )
                }
        ) {
            val slotWidth = maxWidth / tabs.size
            val pillFill = if (dark) {
                Brush.verticalGradient(listOf(primary.copy(alpha = 0.26f), primary.copy(alpha = 0.13f)))
            } else {
                Brush.verticalGradient(listOf(primary.copy(alpha = 0.20f), primary.copy(alpha = 0.10f)))
            }
            val pillBorder = if (dark) {
                Brush.verticalGradient(listOf(primary.copy(alpha = 0.55f), primary.copy(alpha = 0.14f)))
            } else {
                Brush.verticalGradient(listOf(primary.copy(alpha = 0.45f), primary.copy(alpha = 0.14f)))
            }

            // Sliding liquid-glass pill indicator.
            Box(
                Modifier
                    .offset(x = slotWidth * animatedFraction)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = pillScale
                        scaleY = pillScale
                    }
                    .clip(CircleShape)
                    .background(pillFill)
                    .border(1.dp, pillBorder, CircleShape)
            )

            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    val highlighted = index == activeSlot
                    val iconColor by animateColorAsState(
                        targetValue = if (highlighted) primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        animationSpec = tween(180),
                        label = "nav-icon-$index"
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (highlighted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        animationSpec = tween(180),
                        label = "nav-label-$index"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (highlighted) 1.06f else 1f,
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                        label = "nav-icon-scale-$index"
                    )

                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .selectable(
                                selected = index == selectedIndex,
                                role = Role.Tab,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    if (index != selectedIndex) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelect(tab)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (highlighted) tab.selectedIcon else tab.icon,
                                contentDescription = null,
                                tint = iconColor,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Text(
                                text = tab.label,
                                color = labelColor,
                                fontSize = 13.sp,
                                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = (-0.1).sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip
                            )
                        }
                    }
                }
            }
        }
    }
}
