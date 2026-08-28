package com.ljt.news.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.annotation.StringRes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ljt.news.NewsGraph
import com.ljt.news.R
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
    Tab("subs", R.string.nav_subs, Icons.Filled.List),
    Tab("topics", R.string.nav_topics, Icons.Filled.Star),
    Tab("mine", R.string.nav_mine, Icons.Filled.Person),
    Tab("brief", R.string.nav_brief, Icons.Filled.Summarize),
    Tab("settings", R.string.nav_settings, Icons.Filled.Settings),
)

@Composable
fun AppRoot() {
    val navController = rememberNavController()
    val onboarded by NewsGraph.settingsRepository.onboarded
        .collectAsStateWithLifecycle(initialValue = null)

    when (onboarded) {
        null -> Unit // still loading settings
        false -> OnboardingScreen(onDone = { /* navigation happens via recomposition */ })
        true -> {
            val backStack by navController.currentBackStackEntryAsState()
            val currentRoute = backStack?.destination?.route
            Scaffold(
                bottomBar = {
                    if (currentRoute in tabs.map { it.route }) {
                        NavigationBar {
                            for (tab in tabs) {
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                    label = { Text(stringResource(tab.labelRes)) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    modifier = Modifier.padding(padding),
                ) {
                    composable("home") {
                        HomeScreen(
                            onOpenArticle = { id -> navController.navigate("reader/$id") },
                            onOpenSubs = { navController.navigate("subs") },
                            onOpenHistory = { navController.navigate("history") },
                            onOpenSearch = { navController.navigate("search") },
                            onOpenEvent = { id -> navController.navigate("event/$id") },
                            // V0.3.2 P1: snackbar "查看" jumps to 设置 → 新闻源状态
                            onOpenSettings = { navController.navigate("settings") },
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
        }
    }
}
