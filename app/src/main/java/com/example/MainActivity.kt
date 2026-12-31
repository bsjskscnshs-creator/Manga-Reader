package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.LocalAppStrings
import com.example.ui.MainViewModel
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.MangaDetailScreen
import com.example.ui.screens.MyListScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.MyMangaTheme
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VoidCharcoal

private object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val MY_LIST = "mylist"
    const val ADMIN = "admin?tab={tab}"
    const val PROFILE = "profile"
    const val DETAIL = "detail/{mangaId}"
    const val READER = "reader/{mangaId}/{chapterId}/{page}"

    fun admin(tab: Int = 0) = "admin?tab=$tab"
    fun detail(mangaId: String) = "detail/$mangaId"
    fun reader(mangaId: String, chapterId: String, page: Int = 1) = "reader/$mangaId/$chapterId/$page"
}

private data class NavTabItem(
    val route: String,
    val baseKey: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as MyMangaApp
        setContent {
            val viewModel: MainViewModel = viewModel(
                factory = MainViewModel.Factory(app.container.repository)
            )
            val language by viewModel.language.collectAsStateWithLifecycle()

            MyMangaTheme(language = language) {
                MyMangaAppRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun MyMangaAppRoot(viewModel: MainViewModel) {
    val strings = LocalAppStrings.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route.orEmpty()
    val isReaderRoute = currentRoute.startsWith("reader/")
    val isDetailRoute = currentRoute.startsWith("detail/")
    val showNavigationChrome = !isReaderRoute && !isDetailRoute

    val approvedManga by viewModel.approvedManga.collectAsStateWithLifecycle()
    val allManga by viewModel.allManga.collectAsStateWithLifecycle()
    val latestChapters by viewModel.latestChapters.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val history by viewModel.readingHistory.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val readerSettings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val pendingItems by viewModel.pendingItems.collectAsStateWithLifecycle()
    val importJobs by viewModel.importJobs.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val totalChapters by viewModel.totalChaptersCount.collectAsStateWithLifecycle()
    val profilesCount by viewModel.profilesCount.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val openReportsCount by viewModel.openReportsCount.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle()

    LaunchedEffect(uiMessage) {
        val msg = uiMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val unreadAlerts = notifications.count { !it.isRead }
    val tabs = listOf(
        NavTabItem(Routes.HOME, "home", strings.navHome, Icons.Rounded.Home, Icons.Outlined.Home),
        NavTabItem(Routes.LIBRARY, "library", strings.navLibrary, Icons.Rounded.Explore, Icons.Outlined.Explore),
        NavTabItem(Routes.MY_LIST, "mylist", strings.navMyList, Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks, unreadAlerts),
        NavTabItem(Routes.admin(0), "admin", strings.navAdmin, Icons.Rounded.AdminPanelSettings, Icons.Outlined.AdminPanelSettings, pendingCount),
        NavTabItem(Routes.PROFILE, "profile", strings.navProfile, Icons.Rounded.Person, Icons.Outlined.Person)
    )

    val navigateTab: (String) -> Unit = { target ->
        navController.navigate(target) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp && showNavigationChrome

        Scaffold(
            containerColor = ObsidianBlack,
            contentWindowInsets = if (isReaderRoute) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showNavigationChrome && !useRail) {
                    NavigationBar(containerColor = VoidCharcoal) {
                        tabs.forEach { tab ->
                            val selected = currentRoute.startsWith(tab.baseKey)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    if (tab.badgeCount > 0) {
                                        BadgedBox(badge = { Badge { Text(tab.badgeCount.toString()) } }) {
                                            Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = ElectricViolet,
                                    indicatorColor = ElectricViolet,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("nav_${tab.baseKey}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = VoidCharcoal,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRoute.startsWith(tab.baseKey)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, contentDescription = tab.label)
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.baseKey}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                mangaList = approvedManga,
                                latestChapters = latestChapters,
                                categories = categories,
                                history = history,
                                syncState = syncState,
                                isBusy = isBusy,
                                onRetrySync = { viewModel.checkConnection() },
                                onOpenManga = { navController.navigate(Routes.detail(it)) },
                                onOpenReader = { mId, cId, p -> navController.navigate(Routes.reader(mId, cId, p)) },
                                onOpenLibraryWithCategory = { slug ->
                                    viewModel.selectCategoryFilter(slug)
                                    navigateTab(Routes.LIBRARY)
                                },
                                onOpenAdminSources = { navigateTab(Routes.admin(3)) }
                            )
                        }

                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                mangaList = approvedManga,
                                categories = categories,
                                filter = libraryFilter,
                                onQueryChange = viewModel::updateSearchQuery,
                                onCategorySelect = viewModel::selectCategoryFilter,
                                onStatusSelect = viewModel::selectStatusFilter,
                                onSortSelect = viewModel::selectSort,
                                onLoadMore = viewModel::loadMoreLibrary,
                                onOpenManga = { navController.navigate(Routes.detail(it)) },
                                onOpenAdminSources = { navigateTab(Routes.admin(3)) }
                            )
                        }

                        composable(Routes.MY_LIST) {
                            MyListScreen(
                                mangaList = approvedManga,
                                favorites = favorites,
                                history = history,
                                notifications = notifications,
                                onOpenManga = { navController.navigate(Routes.detail(it)) },
                                onOpenReader = { mId, cId, p -> navController.navigate(Routes.reader(mId, cId, p)) },
                                onClearHistory = viewModel::clearHistory,
                                onMarkNotificationRead = viewModel::markNotificationRead,
                                onMarkAllRead = viewModel::markAllNotificationsRead
                            )
                        }

                        composable(
                            route = Routes.ADMIN,
                            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })
                        ) { entry ->
                            val tab = entry.arguments?.getInt("tab") ?: 0
                            AdminScreen(
                                initialTab = tab,
                                viewModel = viewModel,
                                session = session,
                                allManga = allManga,
                                categories = categories,
                                sources = sources,
                                pendingItems = pendingItems,
                                importJobs = importJobs,
                                reports = reports,
                                totalChapters = totalChapters,
                                profilesCount = profilesCount,
                                pendingCount = pendingCount,
                                openReportsCount = openReportsCount,
                                isBusy = isBusy,
                                onGoToProfile = { navigateTab(Routes.PROFILE) }
                            )
                        }

                        composable(Routes.PROFILE) {
                            ProfileScreen(
                                session = session,
                                syncState = syncState,
                                readerSettings = readerSettings,
                                isBusy = isBusy,
                                onRetrySync = { viewModel.checkConnection() },
                                onSignIn = viewModel::signIn,
                                onSignUp = viewModel::signUp,
                                onResetPassword = viewModel::resetPassword,
                                onSignOut = viewModel::signOut,
                                onUpdateProfile = viewModel::updateProfileWithAvatar,
                                onSelectLanguage = viewModel::setLanguage,
                                onSelectReaderMode = viewModel::setReaderMode
                            )
                        }

                        composable(
                            route = Routes.DETAIL,
                            arguments = listOf(navArgument("mangaId") { type = NavType.StringType })
                        ) { entry ->
                            val mangaId = entry.arguments?.getString("mangaId").orEmpty()
                            MangaDetailScreen(
                                mangaId = mangaId,
                                viewModel = viewModel,
                                allManga = approvedManga,
                                onBack = { navController.popBackStack() },
                                onOpenReader = { mId, cId, p -> navController.navigate(Routes.reader(mId, cId, p)) },
                                onOpenManga = { navController.navigate(Routes.detail(it)) }
                            )
                        }

                        composable(
                            route = Routes.READER,
                            arguments = listOf(
                                navArgument("mangaId") { type = NavType.StringType },
                                navArgument("chapterId") { type = NavType.StringType },
                                navArgument("page") { type = NavType.IntType; defaultValue = 1 }
                            )
                        ) { entry ->
                            val mId = entry.arguments?.getString("mangaId").orEmpty()
                            val cId = entry.arguments?.getString("chapterId").orEmpty()
                            val page = entry.arguments?.getInt("page") ?: 1
                            ReaderScreen(
                                mangaId = mId,
                                chapterId = cId,
                                initialPage = page,
                                viewModel = viewModel,
                                onSwitchChapter = { nextChapId, startPage ->
                                    navController.navigate(Routes.reader(mId, nextChapId, startPage)) {
                                        popUpTo(Routes.READER) { inclusive = true }
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
