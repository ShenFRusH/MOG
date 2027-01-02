package com.example

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.ScreenRoute
import com.example.ui.components.DevTuningOverlay
import com.example.ui.components.UpdateDialog
import com.example.ui.screens.CampScreen
import com.example.ui.screens.ChronicleScreen
import com.example.ui.screens.ForgeScreen
import com.example.ui.screens.GameScreen
import com.example.ui.screens.MainMenuScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.IronVowTheme
import com.example.viewmodel.GameViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            IronVowTheme {
                IronVowApp(viewModel = viewModel)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        viewModel.onHostPaused()
    }
}

@Composable
private fun IronVowApp(viewModel: GameViewModel) {
    val route by viewModel.route.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val upgrades by viewModel.upgradeUiList.collectAsStateWithLifecycle()
    val records by viewModel.runRecords.collectAsStateWithLifecycle()
    val activeRun by viewModel.activeRunMeta.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val overlay by viewModel.overlay.collectAsStateWithLifecycle()
    val anvilNotice by viewModel.anvilNotice.collectAsStateWithLifecycle()
    val devTuning by viewModel.devTuning.collectAsStateWithLifecycle()
    val devMenuOpen by viewModel.devMenuOpen.collectAsStateWithLifecycle()
    val updateDialogOpen by viewModel.updateDialogOpen.collectAsStateWithLifecycle()
    val updateRepoSlug by viewModel.updateRepoSlug.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val availableUpdateVersion by viewModel.availableUpdateVersion.collectAsStateWithLifecycle()
    val debugLevel1Enabled by viewModel.debugLevel1Enabled.collectAsStateWithLifecycle()
    val level1DebugState by viewModel.level1DebugState.collectAsStateWithLifecycle()
    val qualityMode by viewModel.qualityMode.collectAsStateWithLifecycle()
    val soakActive by viewModel.soakActive.collectAsStateWithLifecycle()
    val stressTestStatus by viewModel.stressTestStatus.collectAsStateWithLifecycle()
    val catacombConfig by viewModel.catacombConfig.collectAsStateWithLifecycle()
    val catacombMapSnapshot by viewModel.catacombMapSnapshot.collectAsStateWithLifecycle()
    val gles3UnsupportedReason by viewModel.gles3UnsupportedReason.collectAsStateWithLifecycle()

    // Keep screen awake during active 3D descent
    val view = LocalView.current
    DisposableEffect(route, view) {
        val window = (view.context as? ComponentActivity)?.window
        if (route == ScreenRoute.GAME) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = route,
            animationSpec = tween(durationMillis = 220),
            label = "screen_route"
        ) { current ->
            when (current) {
                ScreenRoute.MENU -> MainMenuScreen(
                    activeRun = activeRun,
                    availableUpdateVersion = availableUpdateVersion,
                    onPlay = viewModel::playFromMenu,
                    onOpenCamp = viewModel::openCampFromMenu,
                    onOpenSettings = { viewModel.openSettingsFrom(ScreenRoute.MENU) },
                    onOpenUpdate = viewModel::openUpdateDialog
                )
                ScreenRoute.CAMP -> CampScreen(
                    profile = profile,
                    activeRun = activeRun,
                    onSelectOrigin = viewModel::selectOrigin,
                    onStartNewRun = viewModel::startNewRun,
                    onContinueRun = viewModel::continueSavedRun,
                    onOpenForge = { viewModel.navigateTo(ScreenRoute.FORGE) },
                    onOpenChronicle = { viewModel.navigateTo(ScreenRoute.CHRONICLE) },
                    onOpenSettings = { viewModel.openSettingsFrom(ScreenRoute.CAMP) },
                    onBackToMenu = viewModel::openMenu,
                    onOpenDevMenu = viewModel::openDevMenu,
                    onStartSandbox = viewModel::startSandbox,
                    availableUpdateVersion = availableUpdateVersion,
                    onOpenUpdate = viewModel::openUpdateDialog
                )
            ScreenRoute.FORGE -> ForgeScreen(
                profile = profile,
                upgrades = upgrades,
                onPurchase = viewModel::purchaseForgeUpgrade,
                onBack = { viewModel.navigateTo(ScreenRoute.CAMP) }
            )
            ScreenRoute.CHRONICLE -> ChronicleScreen(
                profile = profile,
                records = records,
                onBack = { viewModel.navigateTo(ScreenRoute.CAMP) }
            )
            ScreenRoute.SETTINGS -> SettingsScreen(
                settings = settings,
                onUpdateSettings = viewModel::updateSettings,
                onResetProgress = viewModel::resetAllProgress,
                onBack = viewModel::exitSettings,
                debugLevel1Enabled = BuildConfig.DEBUG && debugLevel1Enabled,
                onToggleDebugLevel1 = viewModel::setDebugLevel1Enabled,
                qualityMode = qualityMode,
                onUpdateQualityMode = viewModel::updateQualityMode,
                availableUpdateVersion = availableUpdateVersion,
                onOpenUpdate = viewModel::openUpdateDialog,
                cameraConfig = devTuning,
                onUpdateCamera = viewModel::updateCameraTuning,
                onPersistCamera = viewModel::persistCameraTuning,
                onResetCamera = viewModel::resetCameraTuning
            )
            ScreenRoute.GAME -> {
                val hud by viewModel.hud.collectAsStateWithLifecycle()
                GameScreen(
                simulation = viewModel.simulation,
                hud = hud,
                overlay = overlay,
                anvilNotice = anvilNotice,
                joystickDeadzone = devTuning.joystickDeadzone,
                onHudSnapshot = viewModel::onHudSnapshot,
                onMove = viewModel.inputState::setMove,
                onAttackPress = viewModel.inputState::triggerAttack,
                onAttackHold = { viewModel.inputState.attackHeld = it },
                onDash = viewModel.inputState::triggerDash,
                onSkill = viewModel.inputState::triggerSkill,
                onSkillHold = viewModel.inputState::setSkillHeld,
                onCry = viewModel.inputState::triggerCry,
                onFlask = viewModel.inputState::triggerFlask,
                onInteract = viewModel.simulation::triggerInteract,
                onOpenInventory = viewModel::openInventory,
                onOpenPause = viewModel::openPause,
                onOpenDevMenu = viewModel::openDevMenu,
                onCloseOverlay = viewModel::closeOverlay,
                onEquipItem = viewModel::equipItem,
                onUnequipSlot = viewModel::unequipSlot,
                onRepairItem = viewModel::repairItem,
                onRepairAll = viewModel::repairAllEquipped,
                onSalvageItem = viewModel::salvageItem,
                onDropItem = viewModel::dropItem,
                onConfirmLevelUp = viewModel::confirmLevelUp,
                onAnvilRest = viewModel::useAnvilRest,
                onAnvilSharpen = viewModel::useAnvilSharpen,
                onAnvilForge = viewModel::useAnvilForge,
                onSaveAndExit = viewModel::saveAndExitToCamp,
                onAbandonRun = viewModel::abandonRun,
                onSummaryToCamp = viewModel::onSummaryToCamp,
                onSummaryRetry = viewModel::onSummaryRetry,
                debugLevel1Enabled = BuildConfig.DEBUG && debugLevel1Enabled,
                level1DebugState = level1DebugState,
                stressTestStatus = stressTestStatus,
                onToggleDebugLevel1 = viewModel::setDebugLevel1Enabled,
                onUpdateLevel1DebugState = viewModel::updateLevel1DebugState,
                onResetLevel1DebugState = viewModel::resetLevel1DebugState,
                onToggleTorch = viewModel::triggerTorch,
                onRegenerateLevel1 = { viewModel.regenerateLevel1(it) },
                onRunStressTest = viewModel::run500SeedStressTest,
                onRestartLevel1 = { viewModel.regenerateLevel1() },
                qualityMode = qualityMode,
                soakTestLogger = viewModel.soakTestLogger,
                soakActive = soakActive,
                onToggleSoakTest = viewModel::toggleSoakTest,
                onJump = viewModel::triggerJump,
                onResetSandbox = viewModel::resetSandbox,
                onExitSandbox = viewModel::exitSandboxToCamp,
                catacombConfig = catacombConfig,
                catacombMapSnapshot = catacombMapSnapshot,
                onUpdateCatacombConfig = viewModel::updateCatacombConfig,
                onResetCatacombConfig = viewModel::resetCatacombConfig,
                onRegenerateCatacomb = { viewModel.regenerateLevel2(it) },
                onJumpToLevel2 = { viewModel.jumpToLevel2(it) },
                onShowCatacombMap = viewModel::openCatacombMap,
                onCloseCatacombMap = viewModel::closeCatacombMap,
                onRefreshCatacombMap = viewModel::refreshCatacombMap,
                onRestartLevel2 = { viewModel.regenerateLevel2() },
                godMode = devTuning.godMode,
                onToggleGodMode = viewModel::setGodMode,
                loadStateMachine = viewModel.locationLoadStateMachine,
                onRetryLocationLoad = viewModel::retryLocationLoad,
                gles3UnsupportedReason = gles3UnsupportedReason,
                onGles3Unsupported = viewModel::onGles3Unsupported,
                settings = settings,
                cameraConfig = devTuning,
                onUpdateSettings = viewModel::updateSettings,
                onUpdateCameraTuning = viewModel::updateCameraTuning,
                onPersistCameraTuning = viewModel::persistCameraTuning,
                onResetCameraTuning = viewModel::resetCameraTuning,
                onResetProgress = viewModel::resetAllProgress,
                onUpdateQualityMode = viewModel::updateQualityMode,
                availableUpdateVersion = availableUpdateVersion,
                onOpenUpdate = viewModel::openUpdateDialog,
                onOpenSettings = { viewModel.openSettingsFrom(ScreenRoute.GAME) },
                onExitSettings = viewModel::exitSettings
                )
            }
        }
        }

        if (BuildConfig.DEBUG) {
            val devHud by viewModel.hud.collectAsStateWithLifecycle()
            val devIsSandbox = devHud.isSandbox || viewModel.simulation.sandboxMode
            val devFloorNumber = when {
                devIsSandbox -> 0
                devHud.isLevel2 || viewModel.simulation.floor.catacomb != null -> 2
                else -> devHud.floor
            }
            val devSeed = if (devFloorNumber == 2) {
                viewModel.simulation.floor.catacomb?.seed ?: devHud.catacombSeed
            } else {
                devHud.level1Debug?.seed ?: viewModel.simulation.floor.generationId
            }
            DevTuningOverlay(
                visible = devMenuOpen,
                config = devTuning,
                isSandbox = devIsSandbox,
                onUpdate = viewModel::updateDevTuning,
                onResetCategory = viewModel::resetDevCategory,
                onResetAll = viewModel::resetAllDevTuning,
                onDismiss = viewModel::closeDevMenu,
                catacombConfig = catacombConfig,
                catacombSeed = devSeed,
                stressTestStatus = stressTestStatus,
                onUpdateCatacombConfig = viewModel::updateCatacombConfig,
                onResetCatacombConfig = viewModel::resetCatacombConfig,
                onRegenerateCatacomb = { viewModel.regenerateLevel2(it) },
                onJumpToLevel2 = { viewModel.jumpToLevel2(it) },
                onShowCatacombMap = viewModel::openCatacombMap,
                onRunCatacombStressTest = viewModel::run500SeedStressTest,
                level1DebugState = level1DebugState,
                onUpdateLevel1DebugState = viewModel::updateLevel1DebugState,
                floorNumber = devFloorNumber,
                level1Snapshot = devHud.level1Debug,
                perfMetrics = devHud.perfMetrics,
                onRegenerateLevel1 = { viewModel.regenerateLevel1(it) },
                onResetLevel1DebugState = viewModel::resetLevel1DebugState,
                soakActive = soakActive,
                onToggleSoakTest = viewModel::toggleSoakTest
            )
        }

        if (updateDialogOpen) {
            UpdateDialog(
                repoSlug = updateRepoSlug,
                state = updateState,
                onCheck = viewModel::saveAndCheckUpdates,
                onDownload = { release, ctx -> viewModel.startUpdateDownload(release, ctx) },
                onCancelDownload = viewModel::cancelUpdateDownload,
                onReturnedFromPermission = { ctx -> viewModel.onReturnedFromInstallPermission(ctx) },
                onInstallNow = { ctx -> viewModel.launchPendingInstall(ctx) },
                onDismiss = viewModel::closeUpdateDialog
            )
        }
    }
}
