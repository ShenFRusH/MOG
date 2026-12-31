package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.SoundSynth
import com.example.data.ActiveRunEntity
import com.example.data.AppDatabase
import com.example.data.AppSettingsEntity
import com.example.data.DevTuningRepository
import com.example.data.GameRepository
import com.example.data.PlayerProfileEntity
import com.example.data.RunRecordEntity
import com.example.game.CatacombDebugConfig
import com.example.game.CatacombGenerator
import com.example.game.DungeonSimulation
import com.example.game.InputState
import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1CemeteryGenerator
import com.example.game.Level1RuntimeDebugState
import com.example.game.LocationLoadStateMachine
import com.example.game.DungeonGenerator
import com.example.game.QualityMode
import com.example.gl.SoakTestLogger
import com.example.model.ActiveRunData
import com.example.model.AnvilState
import com.example.model.AudioEvent
import com.example.model.CatacombMapSnapshot
import com.example.model.DevTuningCategory
import com.example.model.DevTuningConfig
import com.example.model.ForgeUpgradeType
import com.example.model.ForgeUpgradeUi
import com.example.model.GameOverlay
import com.example.model.HeroOrigin
import com.example.model.HudSnapshot
import com.example.model.LevelUpOffer
import com.example.model.PerkId
import com.example.model.RunSummaryData
import com.example.model.ScreenRoute
import com.example.model.StatAttribute
import com.example.update.AppUpdateManager
import com.example.update.GitHubRelease
import com.example.update.UpdateCheckResult
import com.example.update.UpdateErrorKind
import com.example.update.UpdateUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class GameViewModel(application: Application) : AndroidViewModel(application), DungeonSimulation.Listener {
    private val repository = GameRepository(AppDatabase.getInstance(application).gameDao())
    private val tuningRepository = DevTuningRepository(application)
    private val soundSynth = SoundSynth(application)
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (application.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        application.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    val inputState = InputState()
    val simulation = DungeonSimulation(inputState).apply {
        listener = this@GameViewModel
        paused = true
    }

    @Volatile
    private var hapticsEnabled = true
    private var isStartingRun = false

    private val _route = MutableStateFlow(ScreenRoute.MENU)
    val route: StateFlow<ScreenRoute> = _route.asStateFlow()

    private val _hud = MutableStateFlow(HudSnapshot())
    val hud: StateFlow<HudSnapshot> = _hud.asStateFlow()

    private val _overlay = MutableStateFlow<GameOverlay>(GameOverlay.None)
    val overlay: StateFlow<GameOverlay> = _overlay.asStateFlow()

    private val _anvilNotice = MutableStateFlow<String?>(null)
    val anvilNotice: StateFlow<String?> = _anvilNotice.asStateFlow()

    private val _devTuning = MutableStateFlow(tuningRepository.load())
    val devTuning: StateFlow<DevTuningConfig> = _devTuning.asStateFlow()

    private val _devMenuOpen = MutableStateFlow(false)
    val devMenuOpen: StateFlow<Boolean> = _devMenuOpen.asStateFlow()

    private val _debugLevel1Enabled = MutableStateFlow(tuningRepository.loadDebugLevel1Enabled())
    val debugLevel1Enabled: StateFlow<Boolean> = _debugLevel1Enabled.asStateFlow()

    private val _level1DebugState = MutableStateFlow(Level1RuntimeDebugState())
    val level1DebugState: StateFlow<Level1RuntimeDebugState> = _level1DebugState.asStateFlow()

    private val _qualityMode = MutableStateFlow(tuningRepository.loadQualityMode())
    val qualityMode: StateFlow<QualityMode> = _qualityMode.asStateFlow()

    val soakTestLogger = SoakTestLogger()
    private val _soakActive = MutableStateFlow(false)
    val soakActive: StateFlow<Boolean> = _soakActive.asStateFlow()

    private val _stressTestStatus = MutableStateFlow<String?>(null)
    val stressTestStatus: StateFlow<String?> = _stressTestStatus.asStateFlow()

    private val _catacombConfig = MutableStateFlow(simulation.catacombConfig)
    val catacombConfig: StateFlow<CatacombDebugConfig> = _catacombConfig.asStateFlow()

    private val _catacombMapSnapshot = MutableStateFlow<CatacombMapSnapshot?>(null)
    val catacombMapSnapshot: StateFlow<CatacombMapSnapshot?> = _catacombMapSnapshot.asStateFlow()

    private var stressTestJob: Job? = null

    val locationLoadStateMachine = LocationLoadStateMachine(maxAttempts = 3)
    private var locationLoadJob: Job? = null
    private var lastLevel2RequestSeed: Long? = null
    private var lastLevel2RequestResetHero: Boolean = true
    private var lastLevel2RequestHpBonus: Float = 0f
    private var lastLevel2RequestEmitStairs: Boolean = false
    private val _gles3UnsupportedReason = MutableStateFlow<String?>(null)
    val gles3UnsupportedReason: StateFlow<String?> = _gles3UnsupportedReason.asStateFlow()

    private val _updateDialogOpen = MutableStateFlow(false)
    val updateDialogOpen: StateFlow<Boolean> = _updateDialogOpen.asStateFlow()

    private val _updateRepoSlug = MutableStateFlow(AppUpdateManager.loadRepoSlug(application))
    val updateRepoSlug: StateFlow<String> = _updateRepoSlug.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _availableUpdateVersion = MutableStateFlow<String?>(null)
    val availableUpdateVersion: StateFlow<String?> = _availableUpdateVersion.asStateFlow()

    private var updateJob: Job? = null
    private var silentCheckStarted = false

    val profile: StateFlow<PlayerProfileEntity> = repository.profile.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), PlayerProfileEntity()
    )

    val upgradeUiList: StateFlow<List<ForgeUpgradeUi>> = combine(
        repository.profile,
        repository.upgradeLevels
    ) { prof, levels ->
        ForgeUpgradeType.entries.map { type ->
            val lvl = levels[type] ?: 0
            val maxed = lvl >= type.maxLevel
            val nextGold = if (maxed) 0 else type.goldCostFor(lvl + 1)
            val nextIron = if (maxed) 0 else type.ironCostFor(lvl + 1)
            ForgeUpgradeUi(
                type = type,
                level = lvl,
                nextGoldCost = nextGold,
                nextIronCost = nextIron,
                canAfford = !maxed && prof.gold >= nextGold && prof.iron >= nextIron,
                isMaxed = maxed
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val runRecords: StateFlow<List<RunRecordEntity>> = repository.runRecords.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val activeRunMeta: StateFlow<ActiveRunEntity?> = repository.activeRunMeta.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), null
    )

    val settings: StateFlow<AppSettingsEntity> = repository.settings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettingsEntity()
    )

    init {
        simulation.updateTuning(_devTuning.value)
        simulation.asyncLevelTransitionHandler = { targetFloor, explicitSeed ->
            if (targetFloor == 2) {
                startAsyncLevel2Load(
                    explicitSeed = explicitSeed,
                    resetHeroStats = false,
                    hpBonusFrac = 0.15f,
                    emitAudioStairs = true,
                    toastMsg = "Этаж 2 · Катакомбы"
                )
            } else {
                false
            }
        }
        _hud.value = simulation.buildHudSnapshot { _, _, _ -> null }
        viewModelScope.launch {
            repository.settings.collect { s ->
                soundSynth.enabled = s.sfxEnabled
                soundSynth.volume = s.sfxVolume
                hapticsEnabled = s.hapticsEnabled
                if (!s.sfxEnabled || s.sfxVolume <= 0.01f) {
                    soundSynth.pauseTorchLoop()
                }
            }
        }
        maybeSilentUpdateCheck()
    }

    fun playFromMenu() {
        val saved = activeRunMeta.value
        if (saved != null) {
            continueSavedRun()
        } else {
            startNewRun(profile.value.originEnum())
        }
    }

    fun openCampFromMenu() {
        soundSynth.pauseTorchLoop()
        _devMenuOpen.value = false
        _overlay.value = GameOverlay.None
        _route.value = ScreenRoute.CAMP
    }

    fun openMenu() {
        soundSynth.pauseTorchLoop()
        inputState.clearAll()
        simulation.paused = true
        _devMenuOpen.value = false
        _overlay.value = GameOverlay.None
        _route.value = ScreenRoute.MENU
    }

    private var settingsReturnRoute: ScreenRoute = ScreenRoute.CAMP
    private var settingsReturnOverlay: GameOverlay = GameOverlay.None

    fun openSettingsFrom(from: ScreenRoute) {
        if (_overlay.value is GameOverlay.Settings && _route.value == ScreenRoute.GAME) return
        settingsReturnRoute = from
        settingsReturnOverlay = if (from == ScreenRoute.GAME) _overlay.value else GameOverlay.None
        simulation.paused = true
        soundSynth.pauseTorchLoop()
        inputState.clearAll()
        _devMenuOpen.value = false
        if (from != ScreenRoute.GAME) {
            _hud.value = simulation.buildHudSnapshot(
                includeLevel1Debug = _debugLevel1Enabled.value
            ) { _, _, _ -> null }
        }
        _overlay.value = GameOverlay.Settings
        _route.value = ScreenRoute.GAME
    }

    fun exitSettings() {
        _devMenuOpen.value = false
        if (settingsReturnRoute == ScreenRoute.GAME) {
            val restorePause = settingsReturnOverlay is GameOverlay.Pause
            _overlay.value = if (restorePause) GameOverlay.Pause else GameOverlay.None
            simulation.paused = restorePause
            settingsReturnOverlay = GameOverlay.None
            _route.value = ScreenRoute.GAME
        } else {
            _overlay.value = GameOverlay.None
            simulation.paused = true
            settingsReturnOverlay = GameOverlay.None
            _route.value = settingsReturnRoute
        }
    }

    fun openUpdateDialog() {
        _updateDialogOpen.value = true
        val current = _updateState.value
        val repo = _updateRepoSlug.value
        if (repo.isNotBlank() && (current is UpdateUiState.Idle || current is UpdateUiState.Error)) {
            checkForUpdates(repo)
        }
    }

    fun closeUpdateDialog() {
        _updateDialogOpen.value = false
    }

    fun saveAndCheckUpdates(rawRepo: String) {
        val normalized = AppUpdateManager.normalizeRepoSlug(rawRepo)
        if (normalized == null) {
            _updateState.value = UpdateUiState.Error(UpdateErrorKind.InvalidRepo)
            return
        }
        AppUpdateManager.saveRepoSlug(getApplication(), normalized)
        _updateRepoSlug.value = normalized
        checkForUpdates(normalized)
    }

    private fun maybeSilentUpdateCheck() {
        if (silentCheckStarted) return
        val slug = _updateRepoSlug.value
        if (slug.isBlank()) return
        silentCheckStarted = true
        viewModelScope.launch {
            AppUpdateManager.cleanupUpdateCache(getApplication())
            val result = AppUpdateManager.checkLatestRelease(slug, BuildConfig.VERSION_NAME)
            if (result is UpdateCheckResult.UpdateAvailable) {
                _availableUpdateVersion.value = result.release.effectiveVersion
                if (_updateState.value is UpdateUiState.Idle) {
                    _updateState.value = UpdateUiState.UpdateAvailable(result.release)
                }
            }
        }
    }

    fun checkForUpdates(rawRepo: String = _updateRepoSlug.value) {
        val normalized = AppUpdateManager.normalizeRepoSlug(rawRepo)
        if (normalized == null) {
            _updateState.value = UpdateUiState.Error(UpdateErrorKind.InvalidRepo)
            return
        }
        updateJob?.cancel()
        _updateState.value = UpdateUiState.Checking
        updateJob = viewModelScope.launch {
            when (val result = AppUpdateManager.checkLatestRelease(normalized, BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _availableUpdateVersion.value = result.release.effectiveVersion
                    _updateState.value = UpdateUiState.UpdateAvailable(result.release)
                }
                is UpdateCheckResult.UpToDate -> {
                    _availableUpdateVersion.value = null
                    _updateState.value = UpdateUiState.UpToDate(result.currentVersion)
                }
                is UpdateCheckResult.Error -> {
                    _updateState.value = UpdateUiState.Error(result.kind, detail = result.detail)
                }
            }
        }
    }

    fun startUpdateDownload(release: GitHubRelease, launcherContext: Context = getApplication()) {
        updateJob?.cancel()
        _updateState.value = UpdateUiState.Downloading(release, 0L, release.apkSizeBytes)
        updateJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val result = AppUpdateManager.downloadApk(app, release) { read, total ->
                _updateState.value = UpdateUiState.Downloading(release, read, total)
            }
            result.onSuccess { file ->
                if (AppUpdateManager.canInstallPackages(app)) {
                    _updateState.value = UpdateUiState.ReadyToInstall(release, file.absolutePath)
                    launchInstaller(file, release, launcherContext)
                } else {
                    _updateState.value = UpdateUiState.NeedsInstallPermission(release, file.absolutePath)
                }
            }.onFailure { err ->
                android.util.Log.e("IronVowUpdater", "Update download failed: ${err.javaClass.simpleName}: ${err.message}", err)
                val kind = when (err) {
                    is com.example.update.SignatureMismatchException -> UpdateErrorKind.SignatureMismatch
                    is com.example.update.InsufficientSpaceException -> UpdateErrorKind.InsufficientSpace
                    else -> UpdateErrorKind.Download
                }
                val detail = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
                _updateState.value = UpdateUiState.Error(kind, release, detail)
            }
        }
    }

    fun cancelUpdateDownload() {
        val current = _updateState.value
        updateJob?.cancel()
        updateJob = null
        if (current is UpdateUiState.Downloading) {
            _updateState.value = UpdateUiState.UpdateAvailable(current.release)
        }
    }

    fun onReturnedFromInstallPermission(launcherContext: Context = getApplication()) {
        val current = _updateState.value as? UpdateUiState.NeedsInstallPermission ?: return
        val app = getApplication<Application>()
        if (AppUpdateManager.canInstallPackages(app)) {
            val file = File(current.apkPath)
            if (file.exists()) {
                _updateState.value = UpdateUiState.ReadyToInstall(current.release, current.apkPath)
                launchInstaller(file, current.release, launcherContext)
            } else {
                _updateState.value = UpdateUiState.UpdateAvailable(current.release)
            }
        }
    }

    fun launchPendingInstall(launcherContext: Context = getApplication()) {
        val current = _updateState.value
        val (release, path) = when (current) {
            is UpdateUiState.ReadyToInstall -> current.release to current.apkPath
            is UpdateUiState.NeedsInstallPermission -> current.release to current.apkPath
            is UpdateUiState.Error -> if (current.kind == UpdateErrorKind.Installer && current.lastRelease != null) {
                val fallbackApk = File(File(getApplication<Application>().cacheDir, "updates"), "ironvow-update.apk")
                if (!fallbackApk.exists()) {
                    _updateState.value = UpdateUiState.UpdateAvailable(current.lastRelease)
                    return
                }
                current.lastRelease to fallbackApk.absolutePath
            } else {
                return
            }
            else -> return
        }
        val app = getApplication<Application>()
        val file = File(path)
        if (!file.exists()) {
            _updateState.value = UpdateUiState.UpdateAvailable(release)
            return
        }
        if (!AppUpdateManager.canInstallPackages(app)) {
            _updateState.value = UpdateUiState.NeedsInstallPermission(release, path)
            return
        }
        launchInstaller(file, release, launcherContext)
    }

    private fun launchInstaller(apkFile: File, release: GitHubRelease, launcherContext: Context) {
        val launchRes = AppUpdateManager.launchApkInstaller(launcherContext, apkFile)
        if (launchRes.isFailure) {
            val err = launchRes.exceptionOrNull()
            val detail = err?.message?.takeIf { it.isNotBlank() } ?: err?.javaClass?.simpleName
            _updateState.value = UpdateUiState.Error(UpdateErrorKind.Installer, release, detail)
        }
    }

    fun openDevMenu() {
        if (!BuildConfig.DEBUG) return
        inputState.clearAll()
        _devMenuOpen.value = true
    }

    fun closeDevMenu() {
        _devMenuOpen.value = false
    }

    fun updateDevTuning(config: DevTuningConfig) {
        val clean = config.sanitized()
        _devTuning.value = clean
        simulation.updateTuning(clean)
        tuningRepository.save(clean)
        if (_route.value == ScreenRoute.GAME) {
            _hud.value = simulation.buildHudSnapshot { _, _, _ -> null }
        }
    }

    fun resetDevCategory(category: DevTuningCategory) {
        updateDevTuning(_devTuning.value.resetCategory(category))
    }

    fun updateCameraTuning(config: DevTuningConfig) {
        val clean = config.sanitized()
        _devTuning.value = clean
        simulation.updateTuning(clean)
    }

    fun persistCameraTuning() {
        tuningRepository.save(_devTuning.value)
    }

    fun resetCameraTuning() {
        updateDevTuning(_devTuning.value.resetCategory(DevTuningCategory.CAMERA))
    }

    fun resetAllDevTuning() {
        updateDevTuning(DevTuningConfig.DEFAULT)
    }

    fun setGodMode(enabled: Boolean) {
        updateDevTuning(_devTuning.value.copy(godMode = enabled))
    }

    fun onGles3Unsupported(reason: String) {
        _gles3UnsupportedReason.value = reason.ifBlank {
            "Устройство не поддерживает обязательный OpenGL ES 3.0"
        }
    }

    fun setDebugLevel1Enabled(enabled: Boolean) {
        if (!BuildConfig.DEBUG && enabled) return
        _debugLevel1Enabled.value = enabled
        tuningRepository.saveDebugLevel1Enabled(enabled)
    }

    fun updateLevel1DebugState(state: Level1RuntimeDebugState) {
        _level1DebugState.value = state
    }

    fun resetLevel1DebugState() {
        _level1DebugState.value = Level1RuntimeDebugState()
    }

    fun updateQualityMode(mode: QualityMode) {
        _qualityMode.value = mode
        tuningRepository.saveQualityMode(mode)
    }

    fun toggleSoakTest() {
        if (soakTestLogger.active) {
            soakTestLogger.stop("manual")
            _soakActive.value = false
        } else {
            soakTestLogger.start(android.os.SystemClock.uptimeMillis())
            _soakActive.value = true
        }
    }

    fun triggerTorch() {
        inputState.triggerTorch()
    }

    fun startSandbox() {
        soundSynth.pauseTorchLoop()
        inputState.clearAll()
        _devMenuOpen.value = false
        simulation.startSandbox()
        _overlay.value = GameOverlay.None
        _hud.value = simulation.buildHudSnapshot(includeLevel1Debug = true) { _, _, _ -> null }
        _route.value = ScreenRoute.GAME
    }

    fun resetSandbox() {
        inputState.clearAll()
        simulation.resetSandbox()
        _hud.value = simulation.buildHudSnapshot(includeLevel1Debug = true) { _, _, _ -> null }
    }

    fun triggerJump() {
        inputState.triggerJump()
    }

    fun exitSandboxToCamp() {
        simulation.paused = true
        soundSynth.pauseTorchLoop()
        inputState.clearAll()
        _devMenuOpen.value = false
        _overlay.value = GameOverlay.None
        _route.value = ScreenRoute.CAMP
    }

    fun updateCatacombConfig(cfg: CatacombDebugConfig) {
        _catacombConfig.value = cfg
        simulation.updateCatacombConfig(cfg)
    }

    fun resetCatacombConfig() {
        val def = com.example.game.CATACOMB_DEFAULT_CONFIG
        _catacombConfig.value = def
        simulation.updateCatacombConfig(def)
    }

    private fun startAsyncLevel2Load(
        explicitSeed: Long?,
        resetHeroStats: Boolean,
        hpBonusFrac: Float = 0f,
        emitAudioStairs: Boolean = false,
        toastMsg: String = "Этаж 2 · Катакомбы"
    ): Boolean {
        val cfg = _catacombConfig.value
        val tuning = _devTuning.value
        val targetSeed = explicitSeed ?: simulation.currentRunSeed()
        val epoch = locationLoadStateMachine.beginRequest(targetFloor = 2, seed = targetSeed) ?: return false

        lastLevel2RequestSeed = targetSeed
        lastLevel2RequestResetHero = resetHeroStats
        lastLevel2RequestHpBonus = hpBonusFrac
        lastLevel2RequestEmitStairs = emitAudioStairs

        locationLoadJob?.cancel()
        simulation.paused = true
        _hud.value = _hud.value.copy(loadStatus = locationLoadStateMachine.currentStatus())
        if (_route.value != ScreenRoute.GAME) {
            _route.value = ScreenRoute.GAME
        }

        locationLoadJob = viewModelScope.launch(Dispatchers.Default) {
            var attempt = 1
            while (true) {
                if (!locationLoadStateMachine.isCurrent(epoch)) return@launch
                val t0 = System.nanoTime()
                try {
                    locationLoadStateMachine.enterGenerating(epoch, attempt = attempt)
                    _hud.value = _hud.value.copy(loadStatus = locationLoadStateMachine.currentStatus())
                    val generated = DungeonGenerator.generate(2, targetSeed, tuning, cfg)
                    if (!locationLoadStateMachine.isCurrent(epoch)) return@launch
                    val genMs = (System.nanoTime() - t0) / 1_000_000f
                    locationLoadStateMachine.recordGenerationDone(epoch, genMs)
                    simulation.installGeneratedFloor(
                        newFloor = generated,
                        toastMsg = toastMsg,
                        resetHeroHpBonusFrac = hpBonusFrac,
                        emitAudioStairs = emitAudioStairs,
                        resumeSimulation = true,
                        resetHeroStats = resetHeroStats,
                        newRunSeed = if (resetHeroStats) targetSeed else null
                    )
                    _hud.value = simulation.buildHudSnapshot(
                        includeLevel1Debug = _debugLevel1Enabled.value
                    ) { _, _, _ -> null }.copy(loadStatus = locationLoadStateMachine.currentStatus())
                    if (_catacombMapSnapshot.value != null) {
                        _catacombMapSnapshot.value = simulation.getCatacombMapSnapshot()
                    }
                    return@launch
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    if (!locationLoadStateMachine.isCurrent(epoch)) return@launch
                    if (locationLoadStateMachine.canRetry(attempt)) {
                        attempt++
                    } else {
                        val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                        locationLoadStateMachine.markFailed(
                            epoch,
                            "Не удалось сгенерировать катакомбы: $msg",
                            attempt = attempt
                        )
                        _hud.value = _hud.value.copy(loadStatus = locationLoadStateMachine.currentStatus())
                        return@launch
                    }
                }
            }
        }
        return true
    }

    fun retryLocationLoad() {
        startAsyncLevel2Load(
            explicitSeed = lastLevel2RequestSeed,
            resetHeroStats = lastLevel2RequestResetHero,
            hpBonusFrac = lastLevel2RequestHpBonus,
            emitAudioStairs = lastLevel2RequestEmitStairs
        )
    }

    fun jumpToLevel2(seed: Long? = null) {
        _devMenuOpen.value = false
        _overlay.value = GameOverlay.None
        _stressTestStatus.value = null
        startAsyncLevel2Load(
            explicitSeed = seed,
            resetHeroStats = true,
            toastMsg = "Этаж 2 · Катакомбы"
        )
    }

    fun regenerateLevel2(seed: Long? = null) {
        _overlay.value = GameOverlay.None
        _stressTestStatus.value = null
        val targetSeed = seed ?: kotlin.random.Random(
            simulation.currentRunSeed() xor System.nanoTime() xor 0x517CC1B727220A95L
        ).nextLong()
        startAsyncLevel2Load(
            explicitSeed = targetSeed,
            resetHeroStats = true,
            toastMsg = "Катакомбы перегенерированы"
        )
    }

    fun openCatacombMap() {
        if (simulation.floor.catacomb == null) {
            jumpToLevel2()
        }
        _catacombMapSnapshot.value = simulation.getCatacombMapSnapshot()
    }

    fun refreshCatacombMap() {
        _catacombMapSnapshot.value = simulation.getCatacombMapSnapshot()
    }

    fun closeCatacombMap() {
        _catacombMapSnapshot.value = null
    }

    fun runCatacomb500SeedStressTest() {
        if (stressTestJob?.isActive == true) return
        _stressTestStatus.value = getApplication<Application>().getString(com.example.R.string.debug_stress_running_500)
        val tuning = _devTuning.value
        val cfg = _catacombConfig.value
        stressTestJob = viewModelScope.launch(Dispatchers.Default) {
            val rep = CatacombGenerator.run500SeedStressTest(
                baseSeed = 1000L,
                seedCount = 500,
                tuning = tuning,
                cfg = cfg
            )
            _stressTestStatus.value = if (rep.failedSeeds == 0) {
                "500/500 OK · ср. ${"%.1f".format(rep.avgMs)} мс · макс ${rep.maxMs} мс"
            } else {
                "Провал: ${rep.passedSeeds}/${rep.totalSeeds} · сид ${rep.firstFailureSeed}: ${rep.firstFailureReason}"
            }
        }
    }

    fun regenerateLevel1(newSeed: Long? = null) {
        _overlay.value = GameOverlay.None
        _stressTestStatus.value = null
        simulation.regenerateLevel1(newSeed)
        _hud.value = simulation.buildHudSnapshot(includeLevel1Debug = _debugLevel1Enabled.value) { _, _, _ -> null }
    }

    fun run500SeedStressTest() {
        if (simulation.floor.catacomb != null) {
            runCatacomb500SeedStressTest()
            return
        }
        if (stressTestJob?.isActive == true) return
        _stressTestStatus.value = getApplication<Application>().getString(com.example.R.string.level1_debug_stress_running)
        stressTestJob = viewModelScope.launch(Dispatchers.Default) {
            val startMs = System.currentTimeMillis()
            var viol3a = 0
            var viol3b = 0
            var viol3c = 0
            var violEntranceDir = 0
            var violReach = 0
            var otherErr = 0
            var totalGraveSectors = 0
            var totalMergedPairs = 0
            var maxSlope = 0f
            val tuning = _devTuning.value
            val cfg = LEVEL1_CONFIG
            val seedsCount = 500

            for (i in 0 until seedsCount) {
                val seed = 1000L + i * 7919L
                try {
                    val floor = Level1CemeteryGenerator.generate(seed, tuning, cfg)
                    val l1 = floor.level1 ?: error("missing Level1Data")
                    val slope = l1.maxPlayableSlopeDegrees()
                    if (slope > maxSlope) maxSlope = slope

                    val cols = l1.sectorCols
                    val rows = l1.sectorRows
                    val kinds = l1.sectorKinds
                    fun kindAt(sx: Int, sy: Int) = kinds[sy * cols + sx]

                    // 3a: orthogonal GRAVES components max size 2, no adjacent merged pairs
                    val compVisited = BooleanArray(cols * rows)
                    var seed3a = false
                    for (sy in 0 until rows) {
                        for (sx in 0 until cols) {
                            val idx = sy * cols + sx
                            if (compVisited[idx] || kindAt(sx, sy) != com.example.game.SectorKind.GRAVES) continue
                            var compSize = 0
                            val cq = ArrayDeque<Pair<Int, Int>>()
                            compVisited[idx] = true
                            cq.add(sx to sy)
                            while (cq.isNotEmpty()) {
                                val (cx, cy) = cq.removeFirst()
                                compSize++
                                for ((dx, dy) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                                    val nx = cx + dx
                                    val ny = cy + dy
                                    if (nx in 0 until cols && ny in 0 until rows) {
                                        val nIdx = ny * cols + nx
                                        if (!compVisited[nIdx] && kindAt(nx, ny) == com.example.game.SectorKind.GRAVES) {
                                            compVisited[nIdx] = true
                                            cq.add(nx to ny)
                                        }
                                    }
                                }
                            }
                            if (compSize > 2) seed3a = true
                        }
                    }
                    if (seed3a) viol3a++

                    // 3b: any 2x2 has <= 3 grave blocks
                    var seed3b = false
                    for (sy in 0 until rows - 1) {
                        for (sx in 0 until cols - 1) {
                            var c = 0
                            for (dy in 0..1) for (dx in 0..1) {
                                if (kindAt(sx + dx, sy + dy) == com.example.game.SectorKind.GRAVES) c++
                            }
                            if (c > 3) seed3b = true
                        }
                    }
                    if (seed3b) viol3b++

                    // 3c: bottom row r = 0 (sy = rows - 1) has >= 1 grave sector
                    val hasRow0Grave = (0 until cols).any { kindAt(it, rows - 1) == com.example.game.SectorKind.GRAVES }
                    if (!hasRow0Grave) viol3c++

                    totalGraveSectors += kinds.count { it == com.example.game.SectorKind.GRAVES }
                    totalMergedPairs += l1.graveBlocks.count { it.fenceMode == com.example.game.FenceMode.IRON }

                    // Entrance direction toward spawn & >= 3 free cells in front inside sector
                    val cryptDot = l1.crypt.doorFacingDirY * (l1.spawnY - l1.crypt.doorY)
                    val storeDot = l1.storehouse.doorFacingDirY * (l1.spawnY - l1.storehouse.doorY)
                    val sectorStride = l1.sectorSize + 2
                    val cryptSy = ((l1.crypt.cellY - l1.sectorOriginYCells) / sectorStride).coerceIn(0, l1.sectorRows - 1)
                    val cryptSecEndY = l1.sectorOriginYCells + cryptSy * sectorStride + l1.sectorSize
                    val storeSecEndY = l1.sectorOriginYCells + l1.sectorSize
                    val cryptFrontFree = cryptSecEndY - (l1.crypt.cellY + l1.crypt.depthCells)
                    val storeFrontFree = storeSecEndY - (l1.storehouse.cellY + l1.storehouse.depthCells)
                    if (cryptSy !in 0..1 || cryptDot <= 0f || storeDot <= 0f || cryptFrontFree < 3 || storeFrontFree < 3) {
                        violEntranceDir++
                    }

                    // Reachability BFS from spawn
                    val cs = l1.cellSize
                    val sx = (l1.spawnX / cs).toInt().coerceIn(0, l1.gridWidth - 1)
                    val sy = (l1.spawnY / cs).toInt().coerceIn(0, l1.gridHeight - 1)
                    val visited = BooleanArray(l1.gridWidth * l1.gridHeight)
                    val q = ArrayDeque<Int>()
                    val startIdx = sy * l1.gridWidth + sx
                    if (l1.walkableMask[startIdx]) {
                        visited[startIdx] = true
                        q.add(startIdx)
                    }
                    while (q.isNotEmpty()) {
                        val idx = q.removeFirst()
                        val cx = idx % l1.gridWidth
                        val cy = idx / l1.gridWidth
                        for ((dx, dy) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                            val nx = cx + dx
                            val ny = cy + dy
                            if (nx in 0 until l1.gridWidth && ny in 0 until l1.gridHeight) {
                                val nIdx = ny * l1.gridWidth + nx
                                if (!visited[nIdx] && l1.walkableMask[nIdx]) {
                                    visited[nIdx] = true
                                    q.add(nIdx)
                                }
                            }
                        }
                    }
                    val cryptDoorX = (l1.crypt.doorX / cs).toInt().coerceIn(0, l1.gridWidth - 1)
                    val cryptDoorY = ((l1.crypt.doorY + l1.crypt.doorFacingDirY * cs) / cs).toInt().coerceIn(0, l1.gridHeight - 1)
                    val storeDoorX = (l1.storehouse.doorX / cs).toInt().coerceIn(0, l1.gridWidth - 1)
                    val storeDoorY = ((l1.storehouse.doorY + l1.storehouse.doorFacingDirY * cs) / cs).toInt().coerceIn(0, l1.gridHeight - 1)
                    val torchReachable = floor.braziers.any { b ->
                        if (!b.lit) return@any false
                        val bx = (b.x / cs).toInt()
                        val by = (b.z / cs).toInt()
                        (-2..2).any { dy ->
                            (-2..2).any { dx ->
                                val nx = bx + dx
                                val ny = by + dy
                                nx in 0 until l1.gridWidth && ny in 0 until l1.gridHeight &&
                                    visited[ny * l1.gridWidth + nx] &&
                                    kotlin.math.hypot((nx + 0.5f) * cs - b.x, (ny + 0.5f) * cs - b.z) <= cfg.torchPickupRadiusMeters
                            }
                        }
                    }
                    val cryptOk = visited[cryptDoorY * l1.gridWidth + cryptDoorX]
                    val storeOk = visited[storeDoorY * l1.gridWidth + storeDoorX]
                    if (!cryptOk || !storeOk || !torchReachable) {
                        violReach++
                    }
                    val guardGroups = floor.groupSpawns.filter { it.kind == com.example.model.EnemyKind.ARMORED_GUARD }
                    val guardTotal = guardGroups.sumOf { it.totalCount }
                    val guardKeys = guardGroups.sumOf { g -> g.members.count { it.carriesCryptKey } }
                    if (slope > cfg.maxSlopeDeg + 0.5f ||
                        floor.chests.count { it.guaranteedNextLevel } != cfg.storehouseChestCount ||
                        guardTotal != cfg.armoredGuardCount ||
                        guardKeys != 1
                    ) {
                        otherErr++
                    }
                } catch (_: Throwable) {
                    otherErr++
                }
            }
            val elapsedMs = System.currentTimeMillis() - startMs
            val graveSharePct = (totalGraveSectors * 100f) / (seedsCount * 34f)
            val totalViolations = viol3a + viol3b + viol3c + violEntranceDir + violReach + otherErr
            val app = getApplication<Application>()
            _stressTestStatus.value = if (totalViolations == 0) {
                app.getString(
                    com.example.R.string.level1_debug_stress_pass,
                    graveSharePct,
                    totalMergedPairs,
                    maxSlope,
                    elapsedMs
                )
            } else {
                app.getString(
                    com.example.R.string.level1_debug_stress_fail,
                    viol3a,
                    viol3b,
                    viol3c,
                    violEntranceDir,
                    violReach,
                    otherErr,
                    elapsedMs
                )
            }
        }
    }

    fun navigateTo(target: ScreenRoute) {
        _devMenuOpen.value = false
        _route.value = target
    }

    fun selectOrigin(origin: HeroOrigin) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setSelectedOrigin(origin)
        }
    }

    fun startNewRun(origin: HeroOrigin) {
        if (isStartingRun) return
        isStartingRun = true
        _devMenuOpen.value = false
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val upgrades = repository.getUpgradeLevelsOnce()
                repository.clearActiveRun()
                simulation.startNewRun(origin, upgrades)
                _overlay.value = GameOverlay.None
                _hud.value = simulation.buildHudSnapshot { _, _, _ -> null }
                _route.value = ScreenRoute.GAME
            } finally {
                isStartingRun = false
            }
        }
    }

    fun continueSavedRun() {
        if (isStartingRun) return
        isStartingRun = true
        _devMenuOpen.value = false
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val saved = repository.loadActiveRun()
                val upgrades = repository.getUpgradeLevelsOnce()
                if (saved != null) {
                    simulation.restoreRun(saved, upgrades)
                } else {
                    simulation.startNewRun(profile.value.originEnum(), upgrades)
                }
                _overlay.value = GameOverlay.None
                _hud.value = simulation.buildHudSnapshot { _, _, _ -> null }
                _route.value = ScreenRoute.GAME
            } finally {
                isStartingRun = false
            }
        }
    }

    fun purchaseForgeUpgrade(type: ForgeUpgradeType) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = repository.purchaseUpgrade(type)
            if (ok) {
                soundSynth.play(AudioEvent.ANVIL)
                triggerHaptic(true)
            }
        }
    }

    fun updateSettings(newSettings: AppSettingsEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSettings(newSettings)
        }
    }

    fun resetAllProgress() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.resetAllProgress()
        }
    }

    fun onHudSnapshot(snapshot: HudSnapshot) {
        _hud.value = snapshot
    }

    fun openPause() {
        if (_overlay.value is GameOverlay.None && _route.value == ScreenRoute.GAME) {
            simulation.paused = true
            soundSynth.pauseTorchLoop()
            inputState.clearAll()
            _overlay.value = GameOverlay.Pause
        }
    }

    fun openInventory() {
        if (_overlay.value is GameOverlay.None && _route.value == ScreenRoute.GAME) {
            simulation.paused = true
            soundSynth.pauseTorchLoop()
            inputState.clearAll()
            _overlay.value = GameOverlay.Inventory(simulation.getInventoryState())
        }
    }

    fun closeOverlay() {
        if (_overlay.value is GameOverlay.Settings) {
            exitSettings()
            return
        }
        if (_overlay.value is GameOverlay.LevelUp || _overlay.value is GameOverlay.Summary) return
        _anvilNotice.value = null
        _overlay.value = GameOverlay.None
        simulation.paused = false
    }

    fun equipItem(itemId: String) {
        _overlay.value = GameOverlay.Inventory(simulation.equipItem(itemId))
    }

    fun unequipSlot(slot: com.example.model.EquipSlot) {
        _overlay.value = GameOverlay.Inventory(simulation.unequipSlot(slot))
    }

    fun repairItem(itemId: String) {
        _overlay.value = GameOverlay.Inventory(simulation.repairItem(itemId))
    }

    fun repairAllEquipped() {
        _overlay.value = GameOverlay.Inventory(simulation.repairAllEquipped())
    }

    fun salvageItem(itemId: String) {
        _overlay.value = GameOverlay.Inventory(simulation.salvageItem(itemId))
    }

    fun dropItem(itemId: String) {
        _overlay.value = GameOverlay.Inventory(simulation.dropItem(itemId))
    }

    fun confirmLevelUp(attr: StatAttribute, perk: PerkId?) {
        _overlay.value = GameOverlay.None
        simulation.applyLevelUp(attr, perk)
    }

    fun useAnvilRest() {
        _anvilNotice.value = null
        _overlay.value = GameOverlay.Anvil(simulation.useAnvilRest())
    }

    fun useAnvilSharpen() {
        _anvilNotice.value = "Оружие заточено!"
        _overlay.value = GameOverlay.Anvil(simulation.useAnvilSharpen())
    }

    fun useAnvilForge() {
        val (st, msg) = simulation.useAnvilForge()
        _anvilNotice.value = msg
        _overlay.value = GameOverlay.Anvil(st)
    }

    fun saveAndExitToCamp() {
        if (simulation.sandboxMode) {
            exitSandboxToCamp()
            return
        }
        simulation.paused = true
        soundSynth.pauseTorchLoop()
        inputState.clearAll()
        _devMenuOpen.value = false
        val snap = simulation.exportSnapshot()
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveActiveRun(snap)
            _overlay.value = GameOverlay.None
            _route.value = ScreenRoute.CAMP
        }
    }

    fun abandonRun() {
        if (simulation.sandboxMode) {
            exitSandboxToCamp()
            return
        }
        soundSynth.pauseTorchLoop()
        _devMenuOpen.value = false
        val summary = simulation.abandonRun()
        onRunEnded(summary)
    }

    fun onSummaryToCamp() {
        soundSynth.pauseTorchLoop()
        _devMenuOpen.value = false
        _overlay.value = GameOverlay.None
        _route.value = ScreenRoute.CAMP
    }

    fun onSummaryRetry() {
        startNewRun(simulation.origin)
    }

    fun onHostPaused() {
        inputState.clearAll()
        soundSynth.pauseTorchLoop()
        if (_route.value == ScreenRoute.GAME && _overlay.value is GameOverlay.None) {
            simulation.paused = true
            _overlay.value = GameOverlay.Pause
        }
    }

    // --- DungeonSimulation.Listener callbacks (may arrive from GL thread) ---

    override fun onAudio(event: AudioEvent) {
        soundSynth.play(event)
    }

    override fun onAudioScaled(event: AudioEvent, gainScale: Float) {
        soundSynth.play(event, gainScale = gainScale)
    }

    override fun onLogWarning(tag: String, message: String) {
        android.util.Log.w(tag, message)
    }

    override fun onTorchLoopGain(gain: Float) {
        if (_route.value == ScreenRoute.GAME && _overlay.value is GameOverlay.None && !simulation.paused) {
            soundSynth.updateTorchLoop(gain)
        } else {
            soundSynth.pauseTorchLoop()
        }
    }

    override fun onHaptic(heavy: Boolean) {
        triggerHaptic(heavy)
    }

    override fun onLevelUp(offer: LevelUpOffer) {
        soundSynth.pauseTorchLoop()
        _overlay.value = GameOverlay.LevelUp(offer)
    }

    override fun onOpenAnvil(state: AnvilState) {
        soundSynth.pauseTorchLoop()
        _anvilNotice.value = null
        _overlay.value = GameOverlay.Anvil(state)
    }

    override fun onFloorChanged(snapshot: ActiveRunData) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveActiveRun(snapshot)
        }
    }

    override fun onRunEnded(summary: RunSummaryData) {
        _overlay.value = GameOverlay.Summary(summary)
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordRunFinished(summary)
        }
    }

    private fun triggerHaptic(heavy: Boolean) {
        if (!hapticsEnabled) return
        val v = vibrator ?: return
        try {
            val ms = if (heavy) 32L else 14L
            val amp = if (heavy) 180 else 80
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(ms, amp))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(ms)
            }
        } catch (_: Exception) {
            // Ignore devices without vibration hardware.
        }
    }

    override fun onCleared() {
        super.onCleared()
        locationLoadJob?.cancel()
        locationLoadStateMachine.cancelActive()
        updateJob?.cancel()
        soundSynth.release()
    }
}
