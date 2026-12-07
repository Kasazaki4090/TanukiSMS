package io.github.tanukisms.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import io.github.tanukisms.app.ui.common.TanukiIcons
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.tanukisms.app.ui.backup.JsonImportExportScreen
import io.github.tanukisms.app.ui.overview.OverviewScreen
import io.github.tanukisms.app.ui.records.OtpRecordsScreen
import io.github.tanukisms.app.ui.rules.FilterRulesScreen
import io.github.tanukisms.app.ui.rules.OtpRulesScreen
import io.github.tanukisms.app.ui.sandbox.RuleSandboxScreen
import io.github.tanukisms.app.ui.settings.SettingsScreen
import io.github.tanukisms.app.ui.spam.SpamBinScreen
import kotlinx.coroutines.launch

private enum class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    OVERVIEW("overview", "概览", Icons.Default.Home),
    RECORDS("records", "验证码", TanukiIcons.History),
    SPAM_BIN("spam_bin", "回收箱", TanukiIcons.DeleteSweep),
    SETTINGS("settings", "设置", Icons.Default.Settings),
}

private object SecondaryRoute {
    const val SANDBOX = "sandbox"
    const val FILTER_RULES = "filter_rules"
    const val OTP_RULES = "otp_rules"
    const val JSON_IMPORT_EXPORT = "json_import_export"
}

@Composable
fun TanukiApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val status by viewModel.moduleStatus.collectAsStateWithLifecycle()
    val otpRecords by viewModel.otpRecords.collectAsStateWithLifecycle()
    val spamRecords by viewModel.spamRecords.collectAsStateWithLifecycle()
    val otpQuery by viewModel.otpQuery.collectAsStateWithLifecycle()
    val spamQuery by viewModel.spamQuery.collectAsStateWithLifecycle()
    val todayOtpCount by viewModel.todayOtpCount.collectAsStateWithLifecycle()
    val todaySpamCount by viewModel.todaySpamCount.collectAsStateWithLifecycle()
    val totalOtpCount by viewModel.totalOtpCount.collectAsStateWithLifecycle()
    val totalSpamCount by viewModel.totalSpamCount.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val showMessage: (String) -> Unit = { msg ->
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isTopLevel = TopTab.entries.any { tab ->
        currentDestination?.hierarchy?.any { it.route == tab.route } == true
    }

    val navigateTopTab: (TopTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (isTopLevel) {
                NavigationBar {
                    TopTab.entries.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        val bottomPad = PaddingValues(bottom = innerPadding.calculateBottomPadding())

        NavHost(
            navController = navController,
            startDestination = TopTab.OVERVIEW.route,
            enterTransition = { fadeIn(tween(150)) },
            exitTransition = { fadeOut(tween(150)) },
            popEnterTransition = { fadeIn(tween(150)) },
            popExitTransition = { fadeOut(tween(150)) },
        ) {
            composable(TopTab.OVERVIEW.route) {
                OverviewScreen(
                    status = status,
                    rules = rules,
                    todayOtpCount = todayOtpCount,
                    todaySpamCount = todaySpamCount,
                    totalOtpCount = totalOtpCount,
                    totalSpamCount = totalSpamCount,
                    onRefresh = viewModel::refreshAll,
                    onOpenOtpTab = { navigateTopTab(TopTab.RECORDS) },
                    onOpenSpamTab = { navigateTopTab(TopTab.SPAM_BIN) },
                    onOpenSandbox = { navController.navigate(SecondaryRoute.SANDBOX) },
                    onOpenJsonImport = { navController.navigate(SecondaryRoute.JSON_IMPORT_EXPORT) },
                    bottomPadding = bottomPad,
                )
            }

            composable(TopTab.RECORDS.route) {
                OtpRecordsScreen(
                    records = otpRecords,
                    query = otpQuery,
                    onQueryChange = { viewModel.otpQuery.value = it },
                    onDeleteSelected = viewModel::deleteEvents,
                    onClearAll = viewModel::clearAllOtp,
                    onOpenOtpRules = { navController.navigate(SecondaryRoute.OTP_RULES) },
                    onShowMessage = showMessage,
                    bottomPadding = bottomPad,
                )
            }

            composable(TopTab.SPAM_BIN.route) {
                SpamBinScreen(
                    records = spamRecords,
                    query = spamQuery,
                    onQueryChange = { viewModel.spamQuery.value = it },
                    onRestoreAndWhitelist = viewModel::restoreSpamAndWhitelist,
                    onDeleteSelected = viewModel::deleteEvents,
                    onClearAll = viewModel::clearAllSpam,
                    onOpenFilterRules = { navController.navigate(SecondaryRoute.FILTER_RULES) },
                    bottomPadding = bottomPad,
                )
            }

            composable(TopTab.SETTINGS.route) {
                SettingsScreen(
                    rules = rules,
                    viewModel = viewModel,
                    onOpenFilterRules = { navController.navigate(SecondaryRoute.FILTER_RULES) },
                    onOpenOtpRules = { navController.navigate(SecondaryRoute.OTP_RULES) },
                    onOpenSandbox = { navController.navigate(SecondaryRoute.SANDBOX) },
                    onOpenJsonImportExport = { navController.navigate(SecondaryRoute.JSON_IMPORT_EXPORT) },
                    bottomPadding = bottomPad,
                )
            }

            composable(
                route = SecondaryRoute.SANDBOX,
                enterTransition = { slideInHorizontally(tween(200)) { it / 6 } + fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(150)) },
                popExitTransition = { slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(160)) },
            ) {
                RuleSandboxScreen(
                    onBack = { navController.popBackStack() },
                    onEvaluate = viewModel::evaluateSandbox,
                )
            }

            composable(
                route = SecondaryRoute.FILTER_RULES,
                enterTransition = { slideInHorizontally(tween(200)) { it / 6 } + fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(150)) },
                popExitTransition = { slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(160)) },
            ) {
                FilterRulesScreen(
                    filters = rules.filters,
                    onBack = { navController.popBackStack() },
                    onSaveRule = viewModel::saveFilterRule,
                    onDeleteRule = viewModel::deleteFilterRule,
                )
            }

            composable(
                route = SecondaryRoute.OTP_RULES,
                enterTransition = { slideInHorizontally(tween(200)) { it / 6 } + fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(150)) },
                popExitTransition = { slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(160)) },
            ) {
                OtpRulesScreen(
                    otpConfig = rules.otpConfig,
                    onBack = { navController.popBackStack() },
                    onUpdateKeywordsRegex = viewModel::updateOtpKeywordsRegex,
                    onSaveOtpRule = viewModel::saveOtpRule,
                    onDeleteOtpRule = viewModel::deleteOtpRule,
                )
            }

            composable(
                route = SecondaryRoute.JSON_IMPORT_EXPORT,
                enterTransition = { slideInHorizontally(tween(200)) { it / 6 } + fadeIn(tween(200)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(150)) },
                popExitTransition = { slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(160)) },
            ) {
                JsonImportExportScreen(
                    onBack = { navController.popBackStack() },
                    onExportJson = viewModel::exportTanukiJson,
                    onImportTanukiJson = viewModel::importTanukiJson,
                    onImportNekoJson = viewModel::importNekoSmsJson,
                    onImportXscJson = viewModel::importXposedSmsCodeJson,
                    onResetDefault = viewModel::resetToDefaultPreset,
                    onShowMessage = showMessage,
                )
            }
        }
    }
}
