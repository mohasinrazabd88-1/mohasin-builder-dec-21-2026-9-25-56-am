package com.example

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.components.AppUpdateDialog
import com.example.ui.screens.BackupFileManagerScreen
import com.example.ui.screens.BuildStatusScreen
import com.example.ui.screens.DirectApkEditorScreen
import com.example.ui.screens.FileEditorScreen
import com.example.ui.screens.GitHubApiScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.KeystoreGeneratorScreen
import com.example.ui.screens.NewBuildScreen
import com.example.ui.screens.OfflineBuilderScreen
import com.example.ui.screens.ResultScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.ThemePickerScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.viewmodel.ApiKeysViewModel
import com.example.ui.viewmodel.AppUpdateViewModel
import com.example.ui.viewmodel.BackupFileManagerViewModel
import com.example.ui.viewmodel.BackupManagerTab
import com.example.ui.viewmodel.BuildStatusViewModel
import com.example.ui.viewmodel.DirectApkEditorViewModel
import com.example.ui.viewmodel.DirectApkTab
import com.example.ui.viewmodel.EditTab
import com.example.ui.viewmodel.FileCategoryFilter
import com.example.ui.viewmodel.FileEditorViewModel
import com.example.ui.viewmodel.KeystoreGeneratorViewModel
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.NewBuildViewModel
import com.example.ui.viewmodel.OfflineBuilderViewModel
import com.example.ui.viewmodel.OfflineTab

object Routes {
    const val SPLASH = "splash"
    const val HOME = "home"
    const val NEW_BUILD = "new_build?projectId={projectId}"
    const val BUILD_STATUS = "build_status/{projectId}/{buildId}"
    const val RESULT = "result/{projectId}/{buildId}"
    const val FILE_EDITOR = "file_editor/{projectId}?tab={tab}&cat={cat}"
    const val DIRECT_APK_EDITOR = "direct_apk_editor?tab={tab}&apkPath={apkPath}"
    const val BACKUP_MANAGER = "backup_manager?tab={tab}"
    const val OFFLINE_BUILDER = "offline_builder?tab={tab}"
    const val GITHUB_API = "github_api"
    const val TOOLS_HUB = "tools_hub"
    const val KEYSTORE_GENERATOR = "keystore_generator"
    const val THEME_PICKER = "theme_picker"

    fun newBuild(projectId: Long? = null): String =
        if (projectId != null && projectId > 0L) "new_build?projectId=$projectId" else "new_build?projectId=0"

    fun buildStatus(projectId: Long, buildId: Long): String = "build_status/$projectId/$buildId"
    fun result(projectId: Long, buildId: Long): String = "result/$projectId/$buildId"
    fun directApkEditor(tab: DirectApkTab = DirectApkTab.INFO, apkPath: String = ""): String {
        val encoded = if (apkPath.isNotBlank()) Uri.encode(apkPath) else ""
        return "direct_apk_editor?tab=${tab.name}&apkPath=$encoded"
    }
    fun backupManager(tab: BackupManagerTab = BackupManagerTab.APPS): String = "backup_manager?tab=${tab.name}"
    fun offlineBuilder(tab: OfflineTab = OfflineTab.BUILD_APK): String = "offline_builder?tab=${tab.name}"
    fun fileEditor(
        projectId: Long,
        tab: EditTab = EditTab.QUICK_EDIT,
        category: FileCategoryFilter = FileCategoryFilter.ALL
    ): String = "file_editor/$projectId?tab=${tab.name}&cat=${category.name}"
}

private inline fun <reified VM : ViewModel> simpleFactory(crossinline create: () -> VM): ViewModelProvider.Factory {
    return object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    }
}

@Composable
fun MohasinBuilderApp(container: AppContainer) {
    val navController = rememberNavController()
    val appUpdateVm: AppUpdateViewModel = viewModel(
        factory = remember { simpleFactory { AppUpdateViewModel(container) } }
    )
    val updateState by appUpdateVm.uiState.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = Routes.SPLASH
    ) {
        composable(Routes.SPLASH) {
            SplashScreen(
                onFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.SPLASH) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.HOME) {
            LaunchedEffect(Unit) {
                appUpdateVm.autoCheckOnLaunch()
            }
            val vm: MainViewModel = viewModel(factory = remember { simpleFactory { MainViewModel(container) } })
            HomeScreen(
                viewModel = vm,
                onNewBuild = { navController.navigate(Routes.newBuild()) },
                onRepushProject = { projectId -> navController.navigate(Routes.newBuild(projectId)) },
                onOpenProject = { projectId, buildId ->
                    navController.navigate(Routes.buildStatus(projectId, buildId))
                },
                onOpenResult = { projectId, buildId ->
                    navController.navigate(Routes.result(projectId, buildId))
                },
                onOpenFileEditor = { projectId, tab, category ->
                    navController.navigate(Routes.fileEditor(projectId, tab, category))
                },
                onOpenDirectApkEditor = { tab ->
                    navController.navigate(Routes.directApkEditor(tab))
                },
                onOpenBackupManager = { tab ->
                    navController.navigate(Routes.backupManager(tab))
                },
                onOpenOfflineBuilder = { tab ->
                    navController.navigate(Routes.offlineBuilder(tab))
                },
                onOpenGitHubApi = { navController.navigate(Routes.GITHUB_API) },
                onOpenToolsHub = { navController.navigate(Routes.TOOLS_HUB) }
            )
        }

        composable(
            route = Routes.NEW_BUILD,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType; defaultValue = 0L })
        ) { entry ->
            val preselectId = entry.arguments?.getLong("projectId")?.takeIf { it > 0L }
            val vm: NewBuildViewModel = viewModel(
                factory = remember { simpleFactory { NewBuildViewModel(container) } }
            )
            NewBuildScreen(
                viewModel = vm,
                preselectProjectId = preselectId,
                onBack = { navController.popBackStack() },
                onOpenGitHubApi = { navController.navigate(Routes.GITHUB_API) },
                onBuildStarted = { projectId, buildId ->
                    navController.navigate(Routes.buildStatus(projectId, buildId)) {
                        popUpTo(Routes.HOME)
                    }
                }
            )
        }

        composable(
            route = Routes.BUILD_STATUS,
            arguments = listOf(
                navArgument("projectId") { type = NavType.LongType },
                navArgument("buildId") { type = NavType.LongType }
            )
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: 0L
            val buildId = entry.arguments?.getLong("buildId") ?: 0L
            val vm: BuildStatusViewModel = viewModel(
                key = "bs_${projectId}_$buildId",
                factory = remember(projectId, buildId) {
                    simpleFactory { BuildStatusViewModel(container, projectId, buildId) }
                }
            )
            BuildStatusScreen(
                viewModel = vm,
                onBack = {
                    if (!navController.popBackStack()) {
                        navController.navigate(Routes.HOME)
                    }
                },
                onOpenResult = { pId, bId -> navController.navigate(Routes.result(pId, bId)) },
                onOpenFileEditor = { pId -> navController.navigate(Routes.fileEditor(pId)) },
                onRepushZip = { pId -> navController.navigate(Routes.newBuild(pId)) }
            )
        }

        composable(
            route = Routes.RESULT,
            arguments = listOf(
                navArgument("projectId") { type = NavType.LongType },
                navArgument("buildId") { type = NavType.LongType }
            )
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: 0L
            val buildId = entry.arguments?.getLong("buildId") ?: 0L
            val vm: BuildStatusViewModel = viewModel(
                key = "res_${projectId}_$buildId",
                factory = remember(projectId, buildId) {
                    simpleFactory { BuildStatusViewModel(container, projectId, buildId) }
                }
            )
            ResultScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenFileEditor = { pId -> navController.navigate(Routes.fileEditor(pId)) },
                onRepushZip = { pId -> navController.navigate(Routes.newBuild(pId)) },
                onRebuild = { target ->
                    vm.enqueueRebuild(target) { newBuildId ->
                        navController.navigate(Routes.buildStatus(projectId, newBuildId)) {
                            popUpTo(Routes.HOME)
                        }
                    }
                }
            )
        }

        composable(
            route = Routes.FILE_EDITOR,
            arguments = listOf(
                navArgument("projectId") { type = NavType.LongType },
                navArgument("tab") { type = NavType.StringType; defaultValue = EditTab.QUICK_EDIT.name },
                navArgument("cat") { type = NavType.StringType; defaultValue = FileCategoryFilter.ALL.name }
            )
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: 0L
            val tabName = entry.arguments?.getString("tab").orEmpty()
            val catName = entry.arguments?.getString("cat").orEmpty()
            val initialTab = runCatching { EditTab.valueOf(tabName) }.getOrDefault(EditTab.QUICK_EDIT)
            val initialCategory = runCatching { FileCategoryFilter.valueOf(catName) }.getOrDefault(FileCategoryFilter.ALL)
            val vm: FileEditorViewModel = viewModel(
                key = "fe_${projectId}_${initialTab.name}_${initialCategory.name}",
                factory = remember(projectId, initialTab, initialCategory) {
                    simpleFactory { FileEditorViewModel(container, projectId, initialTab, initialCategory) }
                }
            )
            FileEditorScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onCommittedAndRebuild = { pId, newBuildId ->
                    navController.navigate(Routes.buildStatus(pId, newBuildId)) {
                        popUpTo(Routes.HOME)
                    }
                }
            )
        }

        composable(
            route = Routes.DIRECT_APK_EDITOR,
            arguments = listOf(
                navArgument("tab") { type = NavType.StringType; defaultValue = DirectApkTab.INFO.name },
                navArgument("apkPath") { type = NavType.StringType; defaultValue = "" }
            )
        ) { entry ->
            val tabName = entry.arguments?.getString("tab").orEmpty()
            val encodedPath = entry.arguments?.getString("apkPath").orEmpty()
            val decodedPath = remember(encodedPath) {
                if (encodedPath.isNotBlank()) Uri.decode(encodedPath) else ""
            }
            val initialTab = runCatching { DirectApkTab.valueOf(tabName) }.getOrDefault(DirectApkTab.INFO)
            val vm: DirectApkEditorViewModel = viewModel(
                key = "direct_apk_${initialTab.name}_${decodedPath.hashCode()}",
                factory = remember(initialTab, decodedPath) {
                    simpleFactory { DirectApkEditorViewModel(container, initialTab) }
                }
            )
            LaunchedEffect(decodedPath) {
                if (decodedPath.isNotBlank()) vm.importApkFromPath(decodedPath)
            }
            DirectApkEditorScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.BACKUP_MANAGER,
            arguments = listOf(
                navArgument("tab") { type = NavType.StringType; defaultValue = BackupManagerTab.APPS.name }
            )
        ) { entry ->
            val tabName = entry.arguments?.getString("tab").orEmpty()
            val initialTab = runCatching { BackupManagerTab.valueOf(tabName) }.getOrDefault(BackupManagerTab.APPS)
            val vm: BackupFileManagerViewModel = viewModel(
                key = "backup_mgr_${initialTab.name}",
                factory = remember(initialTab) {
                    simpleFactory { BackupFileManagerViewModel(container, initialTab) }
                }
            )
            BackupFileManagerScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEditApkPath = { apkPath ->
                    navController.navigate(Routes.directApkEditor(DirectApkTab.INFO, apkPath))
                }
            )
        }

        composable(
            route = Routes.OFFLINE_BUILDER,
            arguments = listOf(
                navArgument("tab") { type = NavType.StringType; defaultValue = OfflineTab.BUILD_APK.name }
            )
        ) { entry ->
            val tabName = entry.arguments?.getString("tab").orEmpty()
            val initialTab = runCatching { OfflineTab.valueOf(tabName) }.getOrDefault(OfflineTab.BUILD_APK)
            val vm: OfflineBuilderViewModel = viewModel(
                key = "offline_builder_${initialTab.name}",
                factory = remember(initialTab) {
                    simpleFactory { OfflineBuilderViewModel(container, initialTab) }
                }
            )
            OfflineBuilderScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.GITHUB_API) {
            val vm: ApiKeysViewModel = viewModel(
                factory = remember { simpleFactory { ApiKeysViewModel(container) } }
            )
            GitHubApiScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.TOOLS_HUB) {
            val vm: MainViewModel = viewModel(
                factory = remember { simpleFactory { MainViewModel(container) } }
            )
            ToolsHubScreen(
                mainViewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenGitHubApi = { navController.navigate(Routes.GITHUB_API) },
                onOpenOfflineBuilder = { tab -> navController.navigate(Routes.offlineBuilder(tab)) },
                onOpenDirectApkEditor = { tab -> navController.navigate(Routes.directApkEditor(tab)) },
                onOpenKeystoreGenerator = { navController.navigate(Routes.KEYSTORE_GENERATOR) },
                onOpenBackupManager = { tab -> navController.navigate(Routes.backupManager(tab)) },
                onOpenThemePicker = { navController.navigate(Routes.THEME_PICKER) }
            )
        }

        composable(Routes.KEYSTORE_GENERATOR) {
            val vm: KeystoreGeneratorViewModel = viewModel(
                factory = remember { simpleFactory { KeystoreGeneratorViewModel(container) } }
            )
            KeystoreGeneratorScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.THEME_PICKER) {
            ThemePickerScreen(
                themePreferences = container.themePreferences,
                onBack = { navController.popBackStack() }
            )
        }
    }

    AppUpdateDialog(
        state = updateState,
        onUpdateClick = appUpdateVm::startDownloadAndInstall,
        onInstallClick = appUpdateVm::installDownloadedApk,
        onOpenPermissionSettings = appUpdateVm::openInstallPermissionSettings,
        onOpenBrowser = appUpdateVm::openReleaseInBrowser,
        onDismiss = appUpdateVm::dismissDialog,
        onSkipVersion = appUpdateVm::skipThisVersion
    )
}
