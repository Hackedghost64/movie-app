package com.kinobox.movie

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.kinobox.movie.ui.screens.DetailScreen
import com.kinobox.movie.ui.screens.DownloadsScreen
import com.kinobox.movie.ui.screens.HomeScreen
import com.kinobox.movie.ui.screens.PlayerScreen
import com.kinobox.movie.ui.screens.SearchScreen
import com.kinobox.movie.ui.theme.KinoBoxTheme
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoIvory
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoTypography
import com.kinobox.movie.ui.theme.KinoVoid
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as KinoApp
        setContent {
            KinoBoxTheme {
                KinoNavigationRoot(app)
            }
        }
    }
}

@Composable
private fun KinoNavigationRoot(app: KinoApp) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Request runtime notification permission on Android 13+ so Foreground DownloadService shows progress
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

    // Startup-only splash overlay (never re-triggered on tab switches or back navigation)
    var showSplash by remember { mutableStateOf(!app.hasShownLaunchSplash) }

    // Hoisted tab pager & scroll state preserved across detail/vault/home transitions
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val homeListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val showBottomBar = currentRoute == "tabs"

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = KinoVoid,
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(containerColor = KinoSurface) {
                        val items = listOf(
                            Triple(0, "Home", Icons.Default.Home),
                            Triple(1, "Search", Icons.Default.Search),
                            Triple(2, "Downloads", Icons.Default.Download)
                        )
                        items.forEach { (idx, label, icon) ->
                            val selected = pagerState.currentPage == idx
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        scope.launch {
                                            pagerState.animateScrollToPage(
                                                page = idx,
                                                animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)
                                            )
                                        }
                                    }
                                },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label, style = KinoTypography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = KinoIvory,
                                    selectedTextColor = KinoIvory,
                                    unselectedIconColor = KinoSlate,
                                    unselectedTextColor = KinoSlate,
                                    indicatorColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f)
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = "tabs",
                modifier = Modifier.padding(innerPadding),
                enterTransition = {
                    slideInHorizontally(
                        initialOffsetX = { it },
                        animationSpec = tween(180, easing = FastOutSlowInEasing)
                    )
                },
                exitTransition = {
                    slideOutHorizontally(
                        targetOffsetX = { -it / 4 },
                        animationSpec = tween(180, easing = FastOutSlowInEasing)
                    )
                },
                popEnterTransition = {
                    slideInHorizontally(
                        initialOffsetX = { -it / 4 },
                        animationSpec = tween(180, easing = FastOutSlowInEasing)
                    )
                },
                popExitTransition = {
                    slideOutHorizontally(
                        targetOffsetX = { it },
                        animationSpec = tween(180, easing = FastOutSlowInEasing)
                    )
                }
            ) {
                composable("tabs") {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 2,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        when (page) {
                            0 -> HomeScreen(
                                repository = app.repository,
                                watchProgressDao = app.database.watchProgressDao(),
                                listState = homeListState,
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onPlayHero = { hero ->
                                    scope.launch {
                                        val latest = runCatching {
                                            app.database.watchProgressDao().getLatestForSubject(hero.subjectId)
                                        }.getOrNull()
                                        val se = latest?.season ?: if (hero.isSeries) 1 else 0
                                        val ep = latest?.episode ?: if (hero.isSeries) 1 else 0
                                        val encTitle = Uri.encode(hero.title)
                                        val encCover = Uri.encode(hero.coverUrl)
                                        navController.navigate("detail/${hero.subjectId}") {
                                            launchSingleTop = true
                                        }
                                        navController.navigate(
                                            "player/${hero.subjectId}?title=$encTitle&cover=$encCover" +
                                                "&type=${hero.subjectType}&se=$se&ep=$ep"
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
                            1 -> SearchScreen(
                                api = app.api,
                                repository = app.repository,
                                onOpenDetail = { id -> navController.navigate("detail/$id") }
                            )
                            else -> DownloadsScreen(
                                downloadManager = app.downloadManager,
                                repository = app.repository,
                                onPlayOffline = { dl ->
                                    val encTitle = Uri.encode(dl.title)
                                    val encCover = Uri.encode(dl.coverUrl)
                                    val encDlId = Uri.encode(dl.id)
                                    val type = if (dl.season > 0 || dl.episode > 0) 2 else 1
                                    navController.navigate("detail/${dl.subjectId}") {
                                        launchSingleTop = true
                                    }
                                    navController.navigate(
                                        "player/${dl.subjectId}?title=$encTitle&cover=$encCover" +
                                            "&type=$type&se=${dl.season}&ep=${dl.episode}&downloadId=$encDlId"
                                    )
                                },
                                onOpenDetail = { id -> navController.navigate("detail/$id") },
                                onBrowseMovies = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(0, animationSpec = tween(190))
                                    }
                                }
                            )
                        }
                    }
                }

                composable(
                    route = "detail/{subjectId}",
                    arguments = listOf(navArgument("subjectId") { type = NavType.StringType })
                ) { entry ->
                    val subjectId = entry.arguments?.getString("subjectId") ?: ""
                    DetailScreen(
                        subjectId = subjectId,
                        api = app.api,
                        repository = app.repository,
                        downloadManager = app.downloadManager,
                        onBack = { navController.popBackStack() },
                        onOpenDetail = { id -> navController.navigate("detail/$id") },
                        onPlay = { id, title, cover, type, se, ep ->
                            val encTitle = Uri.encode(title)
                            val encCover = Uri.encode(cover)
                            navController.navigate(
                                "player/$id?title=$encTitle&cover=$encCover&type=$type&se=$se&ep=$ep"
                            )
                        },
                        onOpenDownloads = {
                            navController.popBackStack("tabs", inclusive = false)
                            scope.launch {
                                pagerState.animateScrollToPage(2, animationSpec = tween(190))
                            }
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
                        navArgument("downloadId") { type = NavType.StringType; defaultValue = "" }
                    )
                ) { entry ->
                    val args = entry.arguments!!
                    PlayerScreen(
                        subjectId = args.getString("subjectId").orEmpty(),
                        title = args.getString("title").orEmpty(),
                        coverUrl = args.getString("cover").orEmpty(),
                        subjectType = args.getInt("type", 1),
                        season = args.getInt("se", 0),
                        episode = args.getInt("ep", 0),
                        downloadId = args.getString("downloadId").orEmpty().takeIf { it.isNotBlank() },
                        api = app.api,
                        watchProgressDao = app.database.watchProgressDao(),
                        downloadDao = app.database.downloadDao(),
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        if (showSplash) {
            KinoSplashOverlay(
                onFinished = {
                    app.hasShownLaunchSplash = true
                    showSplash = false
                }
            )
        }
    }
}
