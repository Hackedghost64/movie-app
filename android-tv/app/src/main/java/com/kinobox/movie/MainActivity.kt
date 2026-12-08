package com.kinobox.movie

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kinobox.movie.ui.components.KinoSplashOverlay
import com.kinobox.movie.ui.components.TvNavTab
import com.kinobox.movie.ui.components.TvNavigationRail
import com.kinobox.movie.ui.screens.TvDetailScreen
import com.kinobox.movie.ui.screens.TvHomeScreen
import com.kinobox.movie.ui.screens.TvLibraryScreen
import com.kinobox.movie.ui.screens.TvPlayerScreen
import com.kinobox.movie.ui.screens.TvSearchScreen
import com.kinobox.movie.ui.theme.KinoBoxTheme
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as KinoApp
        setContent {
            KinoBoxTheme {
                ScreenplayTvRoot(app)
            }
        }
    }
}

@Composable
private fun ScreenplayTvRoot(app: KinoApp) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val scope = rememberCoroutineScope()

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )

    LaunchedEffect(Unit) {
        app.repository.ensureHomeLoaded()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    var showSplash by remember { mutableStateOf(!app.hasShownLaunchSplash) }
    var selectedTab by remember { mutableStateOf(TvNavTab.HOME) }

    val railFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }

    val isMainTabRoute = currentRoute == "tv_tabs"

    BackHandler(enabled = isMainTabRoute && selectedTab != TvNavTab.HOME) {
        selectedTab = TvNavTab.HOME
        scope.launch {
            delay(40L)
            runCatching { contentFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KinoVoid)
    ) {
        NavHost(
            navController = navController,
            startDestination = "tv_tabs",
            enterTransition = { fadeIn(tween(180, easing = FastOutSlowInEasing)) },
            exitTransition = { fadeOut(tween(150, easing = FastOutSlowInEasing)) },
            popEnterTransition = { fadeIn(tween(180, easing = FastOutSlowInEasing)) },
            popExitTransition = { fadeOut(tween(150, easing = FastOutSlowInEasing)) }
        ) {
            composable("tv_tabs") {
                Row(modifier = Modifier.fillMaxSize()) {
                    TvNavigationRail(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        railFocusRequester = railFocusRequester,
                        contentFocusRequester = contentFocusRequester
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .focusProperties { left = railFocusRequester }
                    ) {
                        when (selectedTab) {
                            TvNavTab.SEARCH -> TvSearchScreen(
                                api = app.api,
                                repository = app.repository,
                                contentFocusRequester = contentFocusRequester,
                                onOpenDetail = { id -> navController.navigate("detail/$id") }
                            )

                            TvNavTab.HOME -> TvHomeScreen(
                                repository = app.repository,
                                watchProgressDao = app.database.watchProgressDao(),
                                activeFilter = "ALL",
                                contentFocusRequester = contentFocusRequester,
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onPlaySubject = { item ->
                                    scope.launch {
                                        val latest = runCatching {
                                            app.database.watchProgressDao().getLatestForSubject(item.subjectId)
                                        }.getOrNull()
                                        val se = latest?.season ?: if (item.isSeries) 1 else 0
                                        val ep = latest?.episode ?: if (item.isSeries) 1 else 0
                                        val encTitle = Uri.encode(item.title)
                                        val encCover = Uri.encode(item.coverUrl)
                                        navController.navigate("detail/${item.subjectId}") {
                                            launchSingleTop = true
                                        }
                                        navController.navigate(
                                            "player/${item.subjectId}?title=$encTitle&cover=$encCover" +
                                                "&type=${item.subjectType}&se=$se&ep=$ep"
                                        )
                                    }
                                },
                                onResumePlayback = { progress ->
                                    val encTitle = Uri.encode(progress.title)
                                    val encCover = Uri.encode(progress.coverUrl)
                                    navController.navigate("detail/${progress.subjectId}") {
                                        launchSingleTop = true
                                    }
                                    navController.navigate(
                                        "player/${progress.subjectId}?title=$encTitle&cover=$encCover" +
                                            "&type=${progress.subjectType}&se=${progress.season}&ep=${progress.episode}"
                                    )
                                }
                            )

                            TvNavTab.MOVIES -> TvHomeScreen(
                                repository = app.repository,
                                watchProgressDao = app.database.watchProgressDao(),
                                activeFilter = "FILMS",
                                contentFocusRequester = contentFocusRequester,
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onPlaySubject = { item ->
                                    val encTitle = Uri.encode(item.title)
                                    val encCover = Uri.encode(item.coverUrl)
                                    navController.navigate("detail/${item.subjectId}") {
                                        launchSingleTop = true
                                    }
                                    navController.navigate(
                                        "player/${item.subjectId}?title=$encTitle&cover=$encCover" +
                                            "&type=${item.subjectType}&se=0&ep=0"
                                    )
                                },
                                onResumePlayback = {}
                            )

                            TvNavTab.SERIES -> TvHomeScreen(
                                repository = app.repository,
                                watchProgressDao = app.database.watchProgressDao(),
                                activeFilter = "SERIES",
                                contentFocusRequester = contentFocusRequester,
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onPlaySubject = { item ->
                                    scope.launch {
                                        val latest = runCatching {
                                            app.database.watchProgressDao().getLatestForSubject(item.subjectId)
                                        }.getOrNull()
                                        val se = latest?.season ?: 1
                                        val ep = latest?.episode ?: 1
                                        val encTitle = Uri.encode(item.title)
                                        val encCover = Uri.encode(item.coverUrl)
                                        navController.navigate("detail/${item.subjectId}") {
                                            launchSingleTop = true
                                        }
                                        navController.navigate(
                                            "player/${item.subjectId}?title=$encTitle&cover=$encCover" +
                                                "&type=${item.subjectType}&se=$se&ep=$ep"
                                        )
                                    }
                                },
                                onResumePlayback = {}
                            )

                            TvNavTab.LIBRARY -> TvLibraryScreen(
                                repository = app.repository,
                                downloadManager = app.downloadManager,
                                watchProgressDao = app.database.watchProgressDao(),
                                contentFocusRequester = contentFocusRequester,
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onResumePlayback = { progress ->
                                    val encTitle = Uri.encode(progress.title)
                                    val encCover = Uri.encode(progress.coverUrl)
                                    navController.navigate(
                                        "player/${progress.subjectId}?title=$encTitle&cover=$encCover" +
                                            "&type=${progress.subjectType}&se=${progress.season}&ep=${progress.episode}"
                                    )
                                },
                                onPlayOffline = { dl ->
                                    val encTitle = Uri.encode(dl.title)
                                    val encCover = Uri.encode(dl.coverUrl)
                                    val encDlId = Uri.encode(dl.id)
                                    val type = if (dl.season > 0 || dl.episode > 0) 2 else 1
                                    navController.navigate(
                                        "player/${dl.subjectId}?title=$encTitle&cover=$encCover" +
                                            "&type=$type&se=${dl.season}&ep=${dl.episode}&downloadId=$encDlId"
                                    )
                                },
                                onBrowseHome = { selectedTab = TvNavTab.HOME }
                            )
                        }
                    }
                }
            }

            composable(
                route = "detail/{subjectId}",
                arguments = listOf(navArgument("subjectId") { type = NavType.StringType })
            ) { entry ->
                val subjectId = entry.arguments?.getString("subjectId") ?: ""
                TvDetailScreen(
                    subjectId = subjectId,
                    api = app.api,
                    repository = app.repository,
                    downloadManager = app.downloadManager,
                    watchProgressDao = app.database.watchProgressDao(),
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { id -> navController.navigate("detail/$id") },
                    onPlay = { id, title, cover, type, se, ep ->
                        val encTitle = Uri.encode(title)
                        val encCover = Uri.encode(cover)
                        navController.navigate(
                            "player/$id?title=$encTitle&cover=$encCover&type=$type&se=$se&ep=$ep"
                        )
                    }
                )
            }

            composable(
                route = "player/{subjectId}?title={title}&cover={cover}&type={type}&se={se}&ep={ep}&downloadId={downloadId}",
                arguments = listOf(
                    navArgument("subjectId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType; defaultValue = "Screenplay" },
                    navArgument("cover") { type = NavType.StringType; defaultValue = "" },
                    navArgument("type") { type = NavType.IntType; defaultValue = 1 },
                    navArgument("se") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("ep") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("downloadId") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                TvPlayerScreen(
                    subjectId = entry.arguments?.getString("subjectId") ?: "",
                    title = Uri.decode(entry.arguments?.getString("title") ?: "Screenplay"),
                    coverUrl = Uri.decode(entry.arguments?.getString("cover") ?: ""),
                    subjectType = entry.arguments?.getInt("type") ?: 1,
                    season = entry.arguments?.getInt("se") ?: 0,
                    episode = entry.arguments?.getInt("ep") ?: 0,
                    downloadId = entry.arguments?.getString("downloadId")?.let(Uri::decode),
                    api = app.api,
                    watchProgressDao = app.database.watchProgressDao(),
                    downloadDao = app.database.downloadDao(),
                    onBack = { navController.popBackStack() }
                )
            }
        }

        // Startup-only Screenplay Play-Prism Splash Overlay
        AnimatedVisibility(
            visible = showSplash,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(240))
        ) {
            KinoSplashOverlay(
                onFinished = {
                    app.hasShownLaunchSplash = true
                    showSplash = false
                    scope.launch {
                        delay(80L)
                        runCatching { contentFocusRequester.requestFocus() }
                    }
                }
            )
        }
    }
}
