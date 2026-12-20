package com.ljt.news.ui.nav

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ljt.news.NewsGraph
import com.ljt.news.R
import com.ljt.news.ui.adaptive.AdaptiveLayoutPolicy
import com.ljt.news.ui.adaptive.FoldableListDetail
import com.ljt.news.ui.adaptive.PaneMode
import com.ljt.news.ui.adaptive.ReaderEmptyPane
import com.ljt.news.ui.adaptive.ReadingSessionViewModel
import com.ljt.news.ui.adaptive.rememberReducedMotion
import com.ljt.news.ui.adaptive.windowFoldState
import com.ljt.news.ui.brief.BriefHistoryDetailScreen
import com.ljt.news.ui.brief.BriefHistoryScreen
import com.ljt.news.ui.brief.BriefScreen
import com.ljt.news.ui.events.EventScreen
import com.ljt.news.ui.history.HistoryScreen
import com.ljt.news.ui.home.HomeScreen
import com.ljt.news.ui.mine.MineScreen
import com.ljt.news.ui.onboarding.OnboardingScreen
import com.ljt.news.ui.reader.ReaderScreen
import com.ljt.news.ui.search.SearchScreen
import com.ljt.news.ui.settings.SettingsScreen
import com.ljt.news.ui.subs.SubsScreen
import com.ljt.news.ui.topics.TopicDetailScreen
import com.ljt.news.ui.topics.TopicsScreen

private data class Tab(val route: String, @StringRes val labelRes: Int, val icon: ImageVector)

// V0.3.0: 收藏 moved into 「我的」; 关注主题 got its own tab (task book §44/§86/§88)
private val tabs = listOf(
    Tab("home", R.string.nav_home, Icons.Filled.Home),
    Tab("subs", R.string.nav_subs, Icons.AutoMirrored.Filled.List),
    Tab("topics", R.string.nav_topics, Icons.Filled.Star),
    Tab("mine", R.string.nav_mine, Icons.Filled.Person),
    Tab("brief", R.string.nav_brief, Icons.Filled.Summarize),
    Tab("settings", R.string.nav_settings, Icons.Filled.Settings),
)

private val tabRoutes = tabs.map { it.route }.toSet()

@Composable
fun AppRoot(
    initialArticleId: Long? = null,
    initialCategory: String? = null,
    forceReducedMotion: Boolean? = null,
) {
    val navController = rememberNavController()
    val onboarded by NewsGraph.settingsRepository.onboarded
        .collectAsStateWithLifecycle(initialValue = null)
    val sessionVm: ReadingSessionViewModel = viewModel()
    val sessionHeader by sessionVm.sessionHeader.collectAsStateWithLifecycle()
    val selectedArticleId = sessionHeader.first
    val sessionCategory = sessionHeader.second

    LaunchedEffect(initialCategory, initialArticleId) {
        if (!initialCategory.isNullOrBlank()) sessionVm.setCategory(initialCategory)
        if (initialArticleId != null && initialArticleId > 0L) {
            sessionVm.select(initialArticleId)
            val route = navController.currentDestination?.route
            if (route != null && route != "home") {
                navigateTab(navController, "home")
            }
        }
    }

    LaunchedEffect(selectedArticleId) {
        if (selectedArticleId == null) {
            // Wait for SinglePane's 180ms exit animation before clearing the reader store.
            delay(250L)
        }
        sessionVm.releaseUnusedReaderStores(selectedArticleId)
    }

    when (onboarded) {
        null -> Unit // still loading settings
        false -> OnboardingScreen(onDone = { /* navigation happens via recomposition */ })
        true -> {
            val backStack by navController.currentBackStackEntryAsState()
            val currentRoute = backStack?.destination?.route
            val fold by windowFoldState()
            val systemReducedMotion = rememberReducedMotion()
            val reducedMotion = forceReducedMotion ?: systemReducedMotion

            BoxWithConstraints(Modifier.fillMaxSize()) {
                val paneMode = AdaptiveLayoutPolicy.mode(maxWidth.value, maxHeight.value)
                val isTopLevel = currentRoute in tabRoutes
                val readerCoversSinglePane =
                    paneMode == PaneMode.SINGLE && currentRoute == "home" && selectedArticleId != null

                // Unified outer shell keeps AppNavHost at the exact same composition slot when
                // crossing the 600dp fold/unfold threshold, preserving navigation & UI state.
                Scaffold(
                    bottomBar = {
                        if (paneMode != PaneMode.LIST_DETAIL && isTopLevel && !readerCoversSinglePane) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                for (tab in tabs) {
                                    NavigationBarItem(
                                        selected = currentRoute == tab.route,
                                        onClick = { navigateTab(navController, tab.route) },
                                        icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                        label = { Text(stringResource(tab.labelRes)) },
                                    )
                                }
                            }
                        }
                    },
                ) { padding ->
                    Row(Modifier.fillMaxSize().padding(padding)) {
                        if (paneMode == PaneMode.LIST_DETAIL && isTopLevel) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                for (tab in tabs) {
                                    NavigationRailItem(
                                        selected = currentRoute == tab.route,
                                        onClick = { navigateTab(navController, tab.route) },
                                        icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                        label = { Text(stringResource(tab.labelRes)) },
                                    )
                                }
                            }
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            AppNavHost(
                                navController = navController,
                                paneMode = paneMode,
                                reducedMotion = reducedMotion,
                                fold = fold,
                                sessionVm = sessionVm,
                                selectedArticleId = selectedArticleId,
                                sessionCategory = sessionCategory,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun navigateTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AppNavHost(
    navController: NavHostController,
    paneMode: PaneMode,
    reducedMotion: Boolean,
    fold: com.ljt.news.ui.adaptive.WindowFold?,
    sessionVm: ReadingSessionViewModel,
    selectedArticleId: Long?,
    sessionCategory: String,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = "home",
        modifier = modifier,
    ) {
        composable("home") {
            val foldableBridge = remember(paneMode, selectedArticleId, sessionCategory, sessionVm) {
                sessionVm.bridgeFor(
                    paneMode = paneMode,
                    snapshot = sessionVm.session.value.copy(
                        selectedArticleId = selectedArticleId,
                        category = sessionCategory,
                    ),
                )
            }
            FoldableListDetail(
                mode = paneMode,
                selectedId = selectedArticleId,
                reducedMotion = reducedMotion,
                fold = fold,
                onBack = { sessionVm.back(paneMode) },
                list = {
                    HomeScreen(
                        onOpenArticle = { id -> sessionVm.select(id) },
                        onOpenSubs = { navController.navigate("subs") },
                        onOpenHistory = { navController.navigate("history") },
                        onOpenSearch = { navController.navigate("search") },
                        onOpenEvent = { id -> navController.navigate("event/$id") },
                        // V0.3.2 P1: snackbar "查看" jumps to 设置 → 新闻源状态
                        onOpenSettings = { navController.navigate("settings") },
                        foldableBridge = foldableBridge,
                    )
                },
                detail = { articleId, twoPane ->
                    val owner = sessionVm.readerOwnerFor(articleId)
                    val initialAnchor = remember(articleId, paneMode) {
                        sessionVm.initialAnchorFor(articleId)
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                        ReaderScreen(
                            articleId = articleId,
                            onBack = { sessionVm.back(paneMode) },
                            twoPane = twoPane,
                            initialAnchor = initialAnchor,
                            onAnchorChanged = { anchor -> sessionVm.setAnchor(articleId, anchor) },
                        )
                    }
                },
                empty = { ReaderEmptyPane() },
            )
        }
        composable("subs") {
            SubsScreen()
        }
        composable("topics") {
            TopicsScreen(
                onOpenTopic = { id -> navController.navigate("topic/$id") },
                onOpenArticle = { id -> navController.navigate("reader/$id") },
            )
        }
        composable("topic/{topicId}") { entry ->
            val id = entry.arguments?.getString("topicId")?.toLongOrNull() ?: 0L
            TopicDetailScreen(
                topicId = id,
                onOpenArticle = { aid -> navController.navigate("reader/$aid") },
                onBack = { navController.popBackStack() },
            )
        }
        composable("mine") {
            MineScreen(onOpenArticle = { id -> navController.navigate("reader/$id") })
        }
        composable("brief") {
            BriefScreen(
                // V0.3.2 P6: brief history entry
                onOpenHistory = { navController.navigate("briefHistory") },
            )
        }
        composable("briefHistory") {
            BriefHistoryScreen(
                onOpenItem = { id -> navController.navigate("briefHistory/$id") },
                onBack = { navController.popBackStack() },
            )
        }
        composable("briefHistory/{historyId}") { entry ->
            val id = entry.arguments?.getString("historyId")?.toLongOrNull() ?: 0L
            BriefHistoryDetailScreen(
                historyId = id,
                onBack = { navController.popBackStack() },
            )
        }
        composable("settings") {
            SettingsScreen()
        }
        composable("reader/{articleId}") { entry ->
            val id = entry.arguments?.getString("articleId")?.toLongOrNull() ?: 0L
            ReaderScreen(articleId = id, onBack = { navController.popBackStack() })
        }
        composable("history") {
            HistoryScreen(
                onOpenArticle = { id -> navController.navigate("reader/$id") },
                onBack = { navController.popBackStack() },
            )
        }
        composable("search") {
            SearchScreen(
                onOpenArticle = { id -> navController.navigate("reader/$id") },
                onBack = { navController.popBackStack() },
            )
        }
        composable("event/{eventId}") { entry ->
            val id = entry.arguments?.getString("eventId")?.toLongOrNull() ?: 0L
            EventScreen(
                eventId = id,
                onOpenArticle = { aid -> navController.navigate("reader/$aid") },
                onBack = { navController.popBackStack() },
            )
        }
    }
}
