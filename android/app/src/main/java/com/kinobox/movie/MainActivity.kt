package com.kinobox.movie

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kinobox.movie.ui.screens.DetailScreen
import com.kinobox.movie.ui.screens.DownloadsScreen
import com.kinobox.movie.ui.screens.HomeScreen
import com.kinobox.movie.ui.screens.PlayerScreen
import com.kinobox.movie.ui.screens.SearchScreen
import com.kinobox.movie.ui.theme.KinoBoxTheme
import com.kinobox.movie.ui.theme.KinoGold
import com.kinobox.movie.ui.theme.KinoSlate
import com.kinobox.movie.ui.theme.KinoSurface
import com.kinobox.movie.ui.theme.KinoTechMono
import com.kinobox.movie.ui.theme.KinoVoid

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
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val showBottomBar = currentRoute in listOf("home", "search", "downloads")

    Scaffold(
        containerColor = KinoVoid,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = KinoSurface) {
                    val items = listOf(
                        Triple("home", "REEL", Icons.Default.Home),
                        Triple("search", "SEARCH", Icons.Default.Search),
                        Triple("downloads", "VAULT", Icons.Default.Download)
                    )
                    items.forEach { (route, label, icon) ->
                        val selected = currentRoute == route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navController.navigate(route) {
                                        popUpTo("home") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, style = KinoTechMono) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = KinoGold,
                                selectedTextColor = KinoGold,
                                unselectedIconColor = KinoSlate,
                                unselectedTextColor = KinoSlate,
                                indicatorColor = KinoVoid
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("home") {
                HomeScreen(
                    api = app.api,
                    watchProgressDao = app.database.watchProgressDao(),
                    onOpenDetail = { id -> navController.navigate("detail/$id") },
                    onResumePlayback = { progress ->
                        val encTitle = Uri.encode(progress.title)
                        val encCover = Uri.encode(progress.coverUrl)
                        navController.navigate(
                            "player/${progress.subjectId}?title=$encTitle&cover=$encCover" +
                                "&type=${progress.subjectType}&se=${progress.season}&ep=${progress.episode}"
                        )
                    }
                )
            }
            composable("search") {
                SearchScreen(
                    api = app.api,
                    onOpenDetail = { id -> navController.navigate("detail/$id") }
                )
            }
            composable("downloads") {
                DownloadsScreen(
                    downloadManager = app.downloadManager,
                    onPlayOffline = { dl ->
                        val encTitle = Uri.encode(dl.title)
                        val encCover = Uri.encode(dl.coverUrl)
                        val encLocal = Uri.encode(dl.localPath)
                        navController.navigate(
                            "player/${dl.subjectId}?title=$encTitle&cover=$encCover" +
                                "&type=${if (dl.season > 0) 2 else 1}&se=${dl.season}&ep=${dl.episode}&local=$encLocal"
                        )
                    }
                )
            }
            composable(
                route = "detail/{subjectId}",
                arguments = listOf(navArgument("subjectId") { type = NavType.StringType })
            ) { entry ->
                val subjectId = entry.arguments?.getString("subjectId").orEmpty()
                DetailScreen(
                    subjectId = subjectId,
                    api = app.api,
                    downloadManager = app.downloadManager,
                    onBack = { navController.popBackStack() },
                    onPlay = { id, title, cover, type, se, ep ->
                        val encTitle = Uri.encode(title)
                        val encCover = Uri.encode(cover)
                        navController.navigate(
                            "player/$id?title=$encTitle&cover=$encCover&type=$type&se=$se&ep=$ep"
                        )
                    },
                    onOpenDownloads = { navController.navigate("downloads") }
                )
            }
            composable(
                route = "player/{subjectId}?title={title}&cover={cover}&type={type}&se={se}&ep={ep}&local={local}",
                arguments = listOf(
                    navArgument("subjectId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("cover") { type = NavType.StringType; defaultValue = "" },
                    navArgument("type") { type = NavType.IntType; defaultValue = 1 },
                    navArgument("se") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("ep") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("local") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                val args = entry.arguments!!
                PlayerScreen(
                    subjectId = args.getString("subjectId").orEmpty(),
                    title = args.getString("title").orEmpty(),
                    coverUrl = args.getString("cover").orEmpty(),
                    subjectType = args.getInt("type"),
                    season = args.getInt("se"),
                    episode = args.getInt("ep"),
                    localFilePath = args.getString("local"),
                    api = app.api,
                    watchProgressDao = app.database.watchProgressDao(),
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
