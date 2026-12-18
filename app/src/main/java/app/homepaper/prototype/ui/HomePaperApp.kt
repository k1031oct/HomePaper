package app.homepaper.prototype.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.homepaper.prototype.domain.entitlement.EntitlementPolicy
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.ui.components.BottomAdPlaceholderSlot
import app.homepaper.prototype.ui.components.MinimalBottomBar
import app.homepaper.prototype.ui.components.MinimalBottomTabItem
import app.homepaper.prototype.ui.registration.RegistrationBoardScreen
import app.homepaper.prototype.ui.screens.DocumentDetailScreen
import app.homepaper.prototype.ui.screens.DocumentsScreen
import app.homepaper.prototype.ui.screens.HomeScreen
import app.homepaper.prototype.ui.screens.InfoScreen
import app.homepaper.prototype.ui.screens.OnboardingTutorialScreen
import app.homepaper.prototype.ui.screens.OpenSourceLicensesScreen
import app.homepaper.prototype.ui.screens.ReviewScreen
import app.homepaper.prototype.ui.screens.RulesScreen
import app.homepaper.prototype.ui.screens.SettingsScreen

object HomePaperRoutes {
    const val HOME = "home"
    const val CAPTURE = "capture"
    const val TEXT_INPUT = "text_input"
    const val DOCUMENTS = "documents"
    const val INFO = "info"
    const val RULES = "rules"
    const val REVIEW = "review/{documentId}"
    const val DOCUMENT_DETAIL = "document_detail/{documentId}"
    const val SETTINGS = "settings"
    const val LICENSES = "licenses"
    const val MUNICIPALITY = "municipality"
    const val TUTORIAL = "tutorial"

    fun reviewRoute(documentId: Long): String = "review/$documentId"
    fun documentDetailRoute(documentId: Long): String = "document_detail/$documentId"
}

private val DAILY_TAB_ROUTES = setOf(
    HomePaperRoutes.HOME,
    HomePaperRoutes.DOCUMENTS,
    HomePaperRoutes.INFO,
    HomePaperRoutes.RULES,
)

@Composable
fun HomePaperApp(viewModel: HomePaperViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val entitlementState by viewModel.entitlementState.collectAsStateWithLifecycle()
    val guideState by viewModel.guideState.collectAsStateWithLifecycle()
    val homeSummary by viewModel.homeSummary.collectAsStateWithLifecycle()
    val allDocuments by viewModel.allDocuments.collectAsStateWithLifecycle()
    val confirmedContacts by viewModel.confirmedContacts.collectAsStateWithLifecycle()
    val confirmedFacts by viewModel.confirmedFacts.collectAsStateWithLifecycle()
    val confirmedRules by viewModel.confirmedRules.collectAsStateWithLifecycle()

    val startDestination = remember {
        if (guideState.hasCompletedTutorial) HomePaperRoutes.HOME else HomePaperRoutes.TUTORIAL
    }

    val showBottomBar = currentRoute in DAILY_TAB_ROUTES
    val currentZone = remember(currentRoute) { EntitlementPolicy.zoneForRoute(currentRoute) }
    val entitlementDecision = remember(entitlementState, currentZone) {
        EntitlementPolicy.evaluate(entitlementState, currentZone)
    }

    val bottomTabs = remember(
        homeSummary.todayGarbage,
        homeSummary.nextGarbage,
        allDocuments.size,
        confirmedContacts.size,
        confirmedFacts.size,
        confirmedRules.size,
    ) {
        val homeSummaryText = when {
            homeSummary.todayGarbage.isNotEmpty() ->
                "今日 ${homeSummary.todayGarbage.first().rule.name.take(4)}"
            homeSummary.nextGarbage != null ->
                "次 ${homeSummary.nextGarbage!!.date.month}/${homeSummary.nextGarbage!!.date.day}"
            else -> "予定確認"
        }
        listOf(
            MinimalBottomTabItem(
                route = HomePaperRoutes.HOME,
                title = "ホーム",
                summary = homeSummaryText,
                testTag = "nav_home",
            ),
            MinimalBottomTabItem(
                route = HomePaperRoutes.DOCUMENTS,
                title = "書類",
                summary = "${allDocuments.size}件",
                testTag = "nav_documents",
            ),
            MinimalBottomTabItem(
                route = HomePaperRoutes.INFO,
                title = "連絡",
                summary = "${confirmedContacts.size + confirmedFacts.size}件",
                testTag = "nav_info",
            ),
            MinimalBottomTabItem(
                route = HomePaperRoutes.RULES,
                title = "予定",
                summary = "${confirmedRules.size}件",
                testTag = "nav_rules",
            ),
        )
    }

    fun navigateTopTab(route: String) {
        navController.navigate(route) {
            popUpTo(HomePaperRoutes.HOME) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun navigateHomeClean() {
        navController.navigate(HomePaperRoutes.HOME) {
            popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
            launchSingleTop = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                Column {
                    // Subtle prototype placeholder shown ONLY on the 4 daily tabs in free state
                    if (entitlementDecision.shouldShowAdBanner) {
                        BottomAdPlaceholderSlot()
                    }
                    MinimalBottomBar(
                        tabs = bottomTabs,
                        currentRoute = currentRoute,
                        onSelectTab = ::navigateTopTab,
                        applyNavigationBarsPadding = true,
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            composable(HomePaperRoutes.TUTORIAL) {
                OnboardingTutorialScreen(
                    onFinish = {
                        viewModel.completeTutorial()
                        val popped = navController.popBackStack()
                        if (!popped) {
                            navController.navigate(HomePaperRoutes.HOME) {
                                popUpTo(HomePaperRoutes.TUTORIAL) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                )
            }

            composable(HomePaperRoutes.HOME) {
                HomeScreen(
                    viewModel = viewModel,
                    onNavigateCapture = { navController.navigate(HomePaperRoutes.CAPTURE) },
                    onNavigateTextInput = { navController.navigate(HomePaperRoutes.TEXT_INPUT) },
                    onNavigateMunicipality = { navController.navigate(HomePaperRoutes.MUNICIPALITY) },
                    onNavigateReview = { docId -> navController.navigate(HomePaperRoutes.reviewRoute(docId)) },
                    onNavigateRules = { navigateTopTab(HomePaperRoutes.RULES) },
                    onNavigateSettings = { navController.navigate(HomePaperRoutes.SETTINGS) },
                    onOpenTutorial = { navController.navigate(HomePaperRoutes.TUTORIAL) },
                )
            }

            composable(HomePaperRoutes.CAPTURE) {
                RegistrationBoardScreen(
                    entrance = RegistrationEntrance.CAPTURE,
                    viewModel = viewModel,
                    onCloseToHome = ::navigateHomeClean,
                    onSwitchEntrance = { next ->
                        navController.popBackStack()
                        navController.navigate(next.routeArg)
                    },
                )
            }

            composable(HomePaperRoutes.TEXT_INPUT) {
                RegistrationBoardScreen(
                    entrance = RegistrationEntrance.TEXT_INPUT,
                    viewModel = viewModel,
                    onCloseToHome = ::navigateHomeClean,
                    onSwitchEntrance = { next ->
                        navController.popBackStack()
                        navController.navigate(next.routeArg)
                    },
                )
            }

            composable(HomePaperRoutes.DOCUMENTS) {
                DocumentsScreen(
                    viewModel = viewModel,
                    onOpenDocumentDetail = { docId ->
                        navController.navigate(HomePaperRoutes.documentDetailRoute(docId))
                    },
                    onOpenReview = { docId ->
                        navController.navigate(HomePaperRoutes.reviewRoute(docId))
                    },
                    onNavigateCapture = { navController.navigate(HomePaperRoutes.CAPTURE) },
                )
            }

            composable(HomePaperRoutes.INFO) {
                InfoScreen(
                    viewModel = viewModel,
                    onOpenDocumentDetail = { docId ->
                        navController.navigate(HomePaperRoutes.documentDetailRoute(docId))
                    },
                    onNavigateCapture = { navController.navigate(HomePaperRoutes.CAPTURE) },
                )
            }

            composable(HomePaperRoutes.RULES) {
                RulesScreen(
                    viewModel = viewModel,
                    onNavigateTextInput = { navController.navigate(HomePaperRoutes.TEXT_INPUT) },
                )
            }

            composable(
                route = HomePaperRoutes.REVIEW,
                arguments = listOf(navArgument("documentId") { type = NavType.LongType }),
            ) { entry ->
                val docId = entry.arguments?.getLong("documentId") ?: return@composable
                ReviewScreen(
                    documentId = docId,
                    viewModel = viewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onConfirmedNavigateHome = ::navigateHomeClean,
                )
            }

            composable(
                route = HomePaperRoutes.DOCUMENT_DETAIL,
                arguments = listOf(navArgument("documentId") { type = NavType.LongType }),
            ) { entry ->
                val docId = entry.arguments?.getLong("documentId") ?: return@composable
                DocumentDetailScreen(
                    documentId = docId,
                    viewModel = viewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenReview = { id -> navController.navigate(HomePaperRoutes.reviewRoute(id)) },
                )
            }

            composable(HomePaperRoutes.SETTINGS) {
                SettingsScreen(
                    viewModel = viewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onOpenLicenses = { navController.navigate(HomePaperRoutes.LICENSES) },
                    onOpenTutorial = { navController.navigate(HomePaperRoutes.TUTORIAL) },
                    onOpenReview = { docId -> navController.navigate(HomePaperRoutes.reviewRoute(docId)) },
                )
            }

            composable(HomePaperRoutes.LICENSES) {
                OpenSourceLicensesScreen(
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(HomePaperRoutes.MUNICIPALITY) {
                RegistrationBoardScreen(
                    entrance = RegistrationEntrance.MUNICIPALITY,
                    viewModel = viewModel,
                    onCloseToHome = ::navigateHomeClean,
                    onSwitchEntrance = { next ->
                        navController.popBackStack()
                        navController.navigate(next.routeArg)
                    },
                )
            }
        }
    }
}
