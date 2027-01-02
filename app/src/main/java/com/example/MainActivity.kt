package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.mutableStateOf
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
import com.example.core.AppLanguage
import com.example.core.CrashReporter
import com.example.core.GoogleSignInHelper
import com.example.core.LocalAppStrings
import com.example.core.ReaderSettings
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.data.remote.AuthSettingsStatus
import com.example.data.repository.SyncState
import com.example.ui.LibraryFilter
import com.example.ui.MainViewModel
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.ErrorFallbackScreen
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
    private val pendingOAuthUri = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureOAuthIntent(intent)
        val app = application as MyMangaApp
        setContent {
            val viewModel: MainViewModel = viewModel(
                factory = MainViewModel.Factory(app.container.repository)
            )
            val language by viewModel.language.collectAsStateWithLifecycle(initialValue = AppLanguage.AR)
            val oauthUri by pendingOAuthUri

            LaunchedEffect(oauthUri) {
                val uri = oauthUri
                if (uri != null) {
                    runCatching { viewModel.handleOAuthCallbackUri(uri) }
                        .onFailure { CrashReporter.record(it, source = "oauth_callback", isFatal = false) }
                    pendingOAuthUri.value = null
                }
            }

            val crashReport by CrashReporter.activeReport.collectAsStateWithLifecycle(initialValue = null)

            MyMangaTheme(language = language) {
                val activeCrash = crashReport
                if (activeCrash != null) {
                    ErrorFallbackScreen(
                        report = activeCrash,
                        onRetry = {
                            CrashReporter.clear()
                            viewModel.checkConnection()
                        },
                        onDismiss = { CrashReporter.clear() }
                    )
                } else {
                    MyMangaAppRoot(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureOAuthIntent(intent)
    }

    private fun captureOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == SupabaseConfig.OAUTH_SCHEME && data.host == SupabaseConfig.OAUTH_HOST) {
            Log.i(
                GoogleSignInHelper.LOG_TAG,
                "MainActivity captured OAuth deep link | scheme=${data.scheme} | host=${data.host}"
            )
            pendingOAuthUri.value = data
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

    val approvedManga by viewModel.approvedManga.collectAsStateWithLifecycle(initialValue = emptyList())
    val mangaIdsWithArabicChapters by viewModel.mangaIdsWithArabicChapters.collectAsStateWithLifecycle(initialValue = emptySet())
    val allManga by viewModel.allManga.collectAsStateWithLifecycle(initialValue = emptyList())
    val latestChapters by viewModel.latestChapters.collectAsStateWithLifecycle(initialValue = emptyList())
    val arabicOnlyPreference by viewModel.arabicOnlyPreference.collectAsStateWithLifecycle(initialValue = true)
    val visibleLatestChapters = remember(latestChapters, arabicOnlyPreference) {
        if (arabicOnlyPreference) {
            latestChapters.filter { it.language.trim().equals("ar", ignoreCase = true) }
        } else {
            latestChapters
        }
    }
    val categories by viewModel.categories.collectAsStateWithLifecycle(initialValue = emptyList())
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle(initialValue = LibraryFilter())
    val catalogHasMore by viewModel.catalogHasMore.collectAsStateWithLifecycle(initialValue = false)
    val isLoadingCatalogPage by viewModel.isLoadingCatalogPage.collectAsStateWithLifecycle(initialValue = false)
    val favorites by viewModel.favorites.collectAsStateWithLifecycle(initialValue = emptyList())
    val history by viewModel.readingHistory.collectAsStateWithLifecycle(initialValue = emptyList())
    val notifications by viewModel.notifications.collectAsStateWithLifecycle(initialValue = emptyList())
    val session by viewModel.session.collectAsStateWithLifecycle(initialValue = StoredSession())
        val syncState by viewModel.syncState.collectAsStateWithLifecycle(
        initialValue = SyncState.Idle
    )

    val readerSettings by viewModel.readerSettings.collectAsStateWithLifecycle(initialValue = ReaderSettings())
    val sources by viewModel.sources.collectAsStateWithLifecycle(initialValue = emptyList())
    val pendingItems by viewModel.pendingItems.collectAsStateWithLifecycle(initialValue = emptyList())
    val importJobs by viewModel.importJobs.collectAsStateWithLifecycle(initialValue = emptyList())
    val reports by viewModel.reports.collectAsStateWithLifecycle(initialValue = emptyList())
    val chapterCounts by viewModel.chapterCountsByManga.collectAsStateWithLifecycle(initialValue = emptyMap<String, Int>())
    val profilesCount by viewModel.profilesCount.collectAsStateWithLifecycle(initialValue = 0)
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle(initialValue = 0)
    val openReportsCount by viewModel.openReportsCount.collectAsStateWithLifecycle(initialValue = 0)
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle(initialValue = false)
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle(initialValue = false)
    val isSessionLoaded by viewModel.isSessionLoaded.collectAsStateWithLifecycle(initialValue = false)
    val authSettingsStatus by viewModel.authSettingsStatus.collectAsStateWithLifecycle(initialValue = AuthSettingsStatus())
    val authError by viewModel.authError.collectAsStateWithLifecycle(initialValue = null)
    val authInfoMessage by viewModel.authInfoMessage.collectAsStateWithLifecycle(initialValue = null)
    val pendingVerificationEmail by viewModel.pendingVerificationEmail.collectAsStateWithLifecycle(initialValue = null)
    val otpCooldownSeconds by viewModel.otpCooldownSeconds.collectAsStateWithLifecycle(initialValue = 0)
    val profileSaveError by viewModel.profileSaveError.collectAsStateWithLifecycle(initialValue = null)
    val profileSavedToken by viewModel.profileSavedToken.collectAsStateWithLifecycle(initialValue = 0)
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle(initialValue = null)

    val isDeveloperAuthorized = isSessionLoaded && session.isDeveloperAuthorized

    LaunchedEffect(uiMessage) {
        val msg = uiMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val unreadAlerts = notifications.count { !it.isRead }
    val tabs = buildList {
        add(NavTabItem(Routes.HOME, "home", strings.navHome, Icons.Rounded.Home, Icons.Outlined.Home))
        add(NavTabItem(Routes.LIBRARY, "library", strings.navLibrary, Icons.Rounded.Explore, Icons.Outlined.Explore))
        add(NavTabItem(Routes.MY_LIST, "mylist", strings.navMyList, Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks, unreadAlerts))
        if (isDeveloperAuthorized) {
            add(NavTabItem(Routes.admin(0), "admin", strings.developerMode, Icons.Rounded.AdminPanelSettings, Icons.Outlined.AdminPanelSettings, pendingCount))
        }
        add(NavTabItem(Routes.PROFILE, "profile", strings.navProfile, Icons.Rounded.Person, Icons.Outlined.Person))
    }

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
            floatingActionButton = {
                if (isDeveloperAuthorized && (currentRoute == Routes.HOME || currentRoute == Routes.LIBRARY)) {
                    ExtendedFloatingActionButton(
                        onClick = { navigateTab(Routes.admin(1)) },
                        containerColor = ElectricViolet,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text(strings.developerAddContent) },
                        modifier = Modifier.testTag("developer_quick_add_fab")
                    )
                }
            },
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
                                latestChapters = visibleLatestChapters,
                                categories = categories,
                                history = history,
                                syncState = syncState,
                                isBusy = isBusy,
                                isRefreshing = isRefreshing,
                                isDeveloperAuthorized = isDeveloperAuthorized,
                                isSessionLoaded = isSessionLoaded,
                                onRetrySync = { viewModel.checkConnection() },
                                onPullToRefresh = { viewModel.pullToRefreshSync(strings.syncingComplete) },
                                onOpenManga = { navController.navigate(Routes.detail(it)) },
                                onOpenReader = { mId, cId, p -> navController.navigate(Routes.reader(mId, cId, p)) },
                                onOpenLibraryWithCategory = { slug ->
                                    viewModel.selectCategoryFilter(slug)
                                    navigateTab(Routes.LIBRARY)
                                },
                                onOpenLibraryWithOrigin = { origin ->
                                    viewModel.selectOriginCountryFilter(origin)
                                    navigateTab(Routes.LIBRARY)
                                },
                                onOpenAdminSources = { navigateTab(Routes.admin(3)) },
                                chapterCounts = chapterCounts
                            )
                        }

                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                mangaList = approvedManga,
                                mangaIdsWithArabicChapters = mangaIdsWithArabicChapters,
                                categories = categories,
                                filter = libraryFilter,
                                isRefreshing = isRefreshing,
                                isDeveloperAuthorized = isDeveloperAuthorized,
                                catalogHasMore = catalogHasMore,
                                isLoadingCatalogPage = isLoadingCatalogPage,
                                onPullToRefresh = { viewModel.pullToRefreshSync(strings.syncingComplete) },
                                onQueryChange = viewModel::updateSearchQuery,
                                onCategorySelect = viewModel::selectCategoryFilter,
                                onStatusSelect = viewModel::selectStatusFilter,
                                onContentTypeSelect = viewModel::selectContentTypeFilter,
                                onOriginSelect = viewModel::selectOriginCountryFilter,
                                onArabicOnlySelect = viewModel::selectArabicOnlyFilter,
                                onSortSelect = viewModel::selectSort,
                                onLoadMore = viewModel::loadMoreLibrary,
                                onOpenManga = { navController.navigate(Routes.detail(it)) },
                                onOpenAdminSources = { navigateTab(Routes.admin(3)) },
                                chapterCounts = chapterCounts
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
                                onMarkAllRead = viewModel::markAllNotificationsRead,
                                chapterCounts = chapterCounts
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
                                totalChapters = chapterCounts.values.sum(),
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
                                isSessionLoaded = isSessionLoaded,
                                syncState = syncState,
                                authSettingsStatus = authSettingsStatus,
                                readerSettings = readerSettings,
                                isBusy = isBusy,
                                authError = authError,
                                authInfoMessage = authInfoMessage,
                                pendingVerificationEmail = pendingVerificationEmail,
                                otpCooldownSeconds = otpCooldownSeconds,
                                profileSaveError = profileSaveError,
                                profileSavedToken = profileSavedToken,
                                onClearAuthError = viewModel::clearAuthError,
                                onClearAuthInfo = viewModel::clearAuthInfoMessage,
                                onClearPendingVerification = { viewModel.clearPendingVerification() },
                                onClearProfileError = viewModel::clearProfileSaveError,
                                onRetrySync = { viewModel.checkConnection() },
                                onSignIn = viewModel::signIn,
                                onGoogleSignIn = viewModel::signInWithGoogle,
                                onGoogleBrowserSignIn = viewModel::signInWithGoogleBrowser,
                                onSignUp = viewModel::signUp,
                                onVerifySignupOtp = viewModel::verifySignupOtp,
                                onVerifyConfirmationLink = viewModel::verifyConfirmationLink,
                                onCheckConfirmedViaEmailLink = viewModel::checkConfirmedViaEmailLink,
                                onResendSignupOtp = viewModel::resendSignupOtp,
                                onResetPassword = viewModel::resetPassword,
                                onSignOut = viewModel::signOut,
                                onUpdateProfile = viewModel::updateProfileWithAvatar,
                                onOpenDeveloperConsole = { navigateTab(Routes.admin(0)) },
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
