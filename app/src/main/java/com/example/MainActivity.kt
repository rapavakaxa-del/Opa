package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.i18n.AppLanguage
import com.example.i18n.LocalAppStrings
import com.example.ui.components.StatusFeedbackBanner
import com.example.ui.screens.AntivirusScannerScreen
import com.example.ui.screens.CleanerScreen
import com.example.ui.screens.SecurityReportScreen
import com.example.ui.screens.ShieldDashboardScreen
import com.example.ui.theme.SecurityMonoFamily
import com.example.ui.theme.ShieldGuardTheme
import com.example.viewmodel.SecurityViewModel

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_SCANNER = "scanner"
const val ROUTE_CLEANER = "cleaner"
const val ROUTE_REPORT = "report"

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var isDarkMode by rememberSaveable { mutableStateOf(true) }
            val securityViewModel: SecurityViewModel = viewModel()
            val uiState by securityViewModel.uiState.collectAsStateWithLifecycle()

            ShieldGuardTheme(
                darkTheme = isDarkMode,
                language = uiState.language
            ) {
                ShieldGuardApp(
                    isDarkMode = isDarkMode,
                    onToggleTheme = { isDarkMode = !isDarkMode },
                    securityViewModel = securityViewModel
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShieldGuardApp(
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    securityViewModel: SecurityViewModel
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val uiState by securityViewModel.uiState.collectAsStateWithLifecycle()
    val scanHistory by securityViewModel.scanHistory.collectAsStateWithLifecycle()
    val quarantinedItems by securityViewModel.quarantinedItems.collectAsStateWithLifecycle()

    var languageMenuExpanded by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            securityViewModel.addAuthorizedFolder(uri)
        }
    }

    val singleFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            securityViewModel.scanSingleFile(uri)
        }
    }

    val destinations = listOf(
        NavDestinationItem(
            route = ROUTE_DASHBOARD,
            label = s.navShield,
            selectedIcon = Icons.Filled.Shield,
            unselectedIcon = Icons.Outlined.Shield,
            testTag = "nav_tab_dashboard"
        ),
        NavDestinationItem(
            route = ROUTE_SCANNER,
            label = s.navScanner,
            selectedIcon = Icons.Filled.Radar,
            unselectedIcon = Icons.Outlined.Radar,
            testTag = "nav_tab_scanner"
        ),
        NavDestinationItem(
            route = ROUTE_CLEANER,
            label = s.navCleaner,
            selectedIcon = Icons.Filled.CleaningServices,
            unselectedIcon = Icons.Outlined.CleaningServices,
            testTag = "nav_tab_cleaner"
        ),
        NavDestinationItem(
            route = ROUTE_REPORT,
            label = s.navReport,
            selectedIcon = Icons.Filled.Assessment,
            unselectedIcon = Icons.Outlined.Assessment,
            testTag = "nav_tab_report"
        )
    )

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(id = R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        Box {
                            TextButton(
                                onClick = { languageMenuExpanded = true },
                                modifier = Modifier.testTag("language_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Language,
                                    contentDescription = s.languageMenuTitle,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = uiState.language.code,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = SecurityMonoFamily)
                                )
                            }
                            DropdownMenu(
                                expanded = languageMenuExpanded,
                                onDismissRequest = { languageMenuExpanded = false }
                            ) {
                                AppLanguage.entries.forEach { langOption ->
                                    DropdownMenuItem(
                                        text = {
                                            Text("${langOption.code} • ${langOption.nativeName}")
                                        },
                                        onClick = {
                                            securityViewModel.setLanguage(langOption)
                                            languageMenuExpanded = false
                                        },
                                        trailingIcon = {
                                            if (uiState.language == langOption) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        },
                                        modifier = Modifier.testTag("language_option_${langOption.code}")
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (isDarkMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = if (isDarkMode) s.switchToLight else s.switchToDark
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    windowInsets = WindowInsets.statusBars
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            val badgeCount = when (dest.route) {
                                ROUTE_SCANNER -> uiState.threats.size
                                ROUTE_CLEANER -> uiState.junkItems.size
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge { Text("$badgeCount") }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    }
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag(dest.testTag)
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
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    StatusFeedbackBanner(
                        message = uiState.statusBannerMessage,
                        onDismiss = { securityViewModel.dismissBanner() }
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_DASHBOARD
                        ) {
                            composable(ROUTE_DASHBOARD) {
                                ShieldDashboardScreen(
                                    uiState = uiState,
                                    onStartFullScan = { securityViewModel.startFullSecurityScan() },
                                    onCancelScan = { securityViewModel.cancelScan() },
                                    onPickFolder = { folderPickerLauncher.launch(null) },
                                    onPickSingleFile = { singleFilePickerLauncher.launch(arrayOf("*/*")) },
                                    onNavigateToScanner = { navigateToTab(ROUTE_SCANNER) },
                                    onNavigateToCleaner = { navigateToTab(ROUTE_CLEANER) },
                                    onNavigateToReport = { navigateToTab(ROUTE_REPORT) }
                                )
                            }
                            composable(ROUTE_SCANNER) {
                                AntivirusScannerScreen(
                                    uiState = uiState,
                                    quarantinedItems = quarantinedItems,
                                    onStartScan = { securityViewModel.startFullSecurityScan() },
                                    onPickFolder = { folderPickerLauncher.launch(null) },
                                    onPickSingleFile = { singleFilePickerLauncher.launch(arrayOf("*/*")) },
                                    onRemoveFolder = { securityViewModel.removeAuthorizedFolder(it) },
                                    onRunEicarTest = { securityViewModel.createAndScanEicarTest() },
                                    onQuarantineThreat = { securityViewModel.quarantineThreat(it) },
                                    onDeleteThreat = { securityViewModel.deleteThreatPermanently(it) },
                                    onDeleteQuarantined = { securityViewModel.deleteQuarantinedItem(it) }
                                )
                            }
                            composable(ROUTE_CLEANER) {
                                CleanerScreen(
                                    uiState = uiState,
                                    onPickFolder = { folderPickerLauncher.launch(null) },
                                    onRefreshCleaner = { securityViewModel.refreshCleanerOnly() },
                                    onSelectCategory = { securityViewModel.selectJunkCategoryFilter(it) },
                                    onToggleItem = { securityViewModel.toggleJunkSelection(it) },
                                    onSetAllSelected = { securityViewModel.setAllJunkSelected(it) },
                                    onCleanSelected = { securityViewModel.cleanSelectedJunk() }
                                )
                            }
                            composable(ROUTE_REPORT) {
                                SecurityReportScreen(
                                    uiState = uiState,
                                    scanHistory = scanHistory,
                                    onStartScan = { securityViewModel.startFullSecurityScan() },
                                    onShareReport = {
                                        val reportText = securityViewModel.buildShareableReportText()
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, s.shareSubject)
                                            putExtra(Intent.EXTRA_TEXT, reportText)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(sendIntent, s.shareChooserTitle)
                                        )
                                    },
                                    onClearHistory = { securityViewModel.clearScanHistory() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
