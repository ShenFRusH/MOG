package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.game.CATACOMB_DEFAULT_CONFIG
import com.example.game.CatacombDebugConfig
import com.example.game.CatacombRoomType
import com.example.game.Level1RuntimeDebugState
import com.example.model.CatacombMapSnapshot
import com.example.model.Level1DebugSnapshot
import com.example.model.PerfMetricsSnapshot
import com.example.ui.theme.AntiqueBrass
import com.example.ui.theme.AshLinen
import com.example.ui.theme.BrassBright
import com.example.ui.theme.BrassDim
import com.example.ui.theme.CharcoalIron
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.PositiveGreen
import com.example.ui.theme.TorchEmber
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Compact collapsible HUD debug drawer cleaned of legacy locomotion/FOG sliders.
 * Underlying DevTuningConfig / Level1RuntimeDebugState structs remain intact in code.
 */
@Composable
fun Level1DebugPanel(
    snapshot: Level1DebugSnapshot,
    debugState: Level1RuntimeDebugState,
    stressTestStatus: String?,
    isCompactPortrait: Boolean,
    onUpdateDebugState: (Level1RuntimeDebugState) -> Unit,
    onResetDebugState: () -> Unit,
    onRegenerateLevel1: (Long?) -> Unit,
    onRunStressTest: () -> Unit,
    soakActive: Boolean = false,
    onToggleSoakTest: () -> Unit = {},
    catacombConfig: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG,
    catacombSeed: Long = snapshot.seed,
    onUpdateCatacombConfig: (CatacombDebugConfig) -> Unit = {},
    onResetCatacombConfig: () -> Unit = {},
    onRegenerateCatacomb: (Long?) -> Unit = {},
    onJumpToLevel2: (Long?) -> Unit = {},
    onShowCatacombMap: () -> Unit = {},
    godMode: Boolean = false,
    onToggleGodMode: (Boolean) -> Unit = {},
    floorNumber: Int = 1,
    perfMetrics: PerfMetricsSnapshot? = null,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val titleRes = when {
        snapshot.isSandbox || floorNumber == 0 -> R.string.debug_sandbox_title
        floorNumber == 2 -> R.string.debug_catacomb_title
        else -> R.string.debug_cemetery_title
    }

    Surface(
        color = ObsidianVoid.copy(alpha = 0.90f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.90f)),
        modifier = modifier
            .widthIn(max = if (isCompactPortrait) 304.dp else 380.dp)
            .testTag("level1_debug_panel")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 34.dp)
                    .clickable { expanded = !expanded }
                    .testTag("debug_panel_toggle_expand"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.BugReport,
                        contentDescription = null,
                        tint = TorchEmber,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(titleRes),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = BrassBright,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.level1_debug_collapse_cd else R.string.level1_debug_expand_cd
                    ),
                    tint = AshLinen,
                    modifier = Modifier.size(18.dp)
                )
            }

            if (expanded) {
                CatacombUnifiedDebugContent(
                    seed = if (floorNumber == 2) catacombSeed else snapshot.seed,
                    catacombConfig = catacombConfig,
                    stressTestStatus = stressTestStatus,
                    maxContentHeightDp = if (isCompactPortrait) 215 else 260,
                    onUpdateConfig = onUpdateCatacombConfig,
                    onResetConfig = onResetCatacombConfig,
                    onRegenerate = onRegenerateCatacomb,
                    onRegenerateLevel1 = onRegenerateLevel1,
                    onResetLevel1State = onResetDebugState,
                    onJumpToLevel2 = onJumpToLevel2,
                    onShowMap = onShowCatacombMap,
                    onRunStressTest = onRunStressTest,
                    soakActive = soakActive,
                    onToggleSoakTest = onToggleSoakTest,
                    godMode = godMode,
                    onToggleGodMode = onToggleGodMode,
                    level1DebugState = debugState,
                    onUpdateLevel1DebugState = onUpdateDebugState,
                    floorNumber = floorNumber,
                    perfMetrics = perfMetrics,
                    level1Snapshot = snapshot
                )
            }
        }
    }
}

/**
 * Shared compact location-aware debug menu used by both [Level1DebugPanel] and [DevTuningOverlay].
 * Displays Cemetery/Sandbox controls when not on floor 2, and Catacombs controls on floor 2.
 */
@Composable
fun CatacombUnifiedDebugContent(
    seed: Long,
    catacombConfig: CatacombDebugConfig,
    stressTestStatus: String?,
    maxContentHeightDp: Int = 340,
    onUpdateConfig: (CatacombDebugConfig) -> Unit,
    onResetConfig: () -> Unit,
    onRegenerate: (Long?) -> Unit,
    onJumpToLevel2: (Long?) -> Unit,
    onShowMap: () -> Unit,
    onRunStressTest: () -> Unit,
    onRegenerateLevel1: (Long?) -> Unit = { onRegenerate(it) },
    onResetLevel1State: () -> Unit = onResetConfig,
    soakActive: Boolean = false,
    onToggleSoakTest: () -> Unit = {},
    godMode: Boolean = false,
    onToggleGodMode: (Boolean) -> Unit = {},
    level1DebugState: Level1RuntimeDebugState = Level1RuntimeDebugState(),
    onUpdateLevel1DebugState: (Level1RuntimeDebugState) -> Unit = {},
    floorNumber: Int = 1,
    perfMetrics: PerfMetricsSnapshot? = null,
    level1Snapshot: Level1DebugSnapshot? = null,
    modifier: Modifier = Modifier
) {
    val isCatacombs = floorNumber == 2
    var seedText by rememberSaveable(seed, floorNumber) { mutableStateOf(seed.toString()) }
    var secGeneration by rememberSaveable { mutableStateOf(true) }
    var secEnemies by rememberSaveable { mutableStateOf(false) }
    var secAi by rememberSaveable { mutableStateOf(false) }
    var secLighting by rememberSaveable { mutableStateOf(false) }
    var secCatLighting by rememberSaveable { mutableStateOf(false) }
    var secCemFog by rememberSaveable { mutableStateOf(true) }
    var secCemCut by rememberSaveable { mutableStateOf(false) }
    var secCemLight by rememberSaveable { mutableStateOf(false) }
    var secCemAi by rememberSaveable { mutableStateOf(false) }
    var secCemRender by rememberSaveable { mutableStateOf(false) }
    var copiedCount by remember { mutableStateOf<Int?>(null) }
    var copyTrigger by remember { mutableIntStateOf(0) }
    val clipboardManager = LocalClipboardManager.current

    LaunchedEffect(copyTrigger) {
        if (copyTrigger > 0) {
            kotlinx.coroutines.delay(2200L)
            copiedCount = null
        }
    }

    val scrollState = rememberScrollState()
    var savedScrollPx by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(scrollState) {
        if (savedScrollPx > 0) {
            scrollState.scrollTo(savedScrollPx)
        }
        snapshotFlow { scrollState.value }.collect { v ->
            savedScrollPx = v
        }
    }

    val gen = catacombConfig.generation
    val rooms = catacombConfig.rooms
    val enemies = catacombConfig.enemies
    val lighting = catacombConfig.lighting

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (maxContentHeightDp > 0) Modifier.heightIn(max = maxContentHeightDp.dp)
                else Modifier
            )
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (isCatacombs) {
            CatacombPerfDiagCard(
                perfMetrics = perfMetrics,
                snapshot = level1Snapshot,
                onCopy = { text ->
                    clipboardManager.setText(AnnotatedString(text))
                }
            )
        } else {
            CemeteryDiagCard(
                snapshot = level1Snapshot,
                perfMetrics = perfMetrics,
                floorNumber = floorNumber,
                seed = seed
            )
        }

        // Seed input + quick actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${stringResource(R.string.debug_seed_label)}:",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = AshLinen
            )
            Surface(
                color = CharcoalIron,
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.8f)),
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
            ) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    BasicTextField(
                        value = seedText,
                        onValueChange = { raw ->
                            seedText = raw.filter { it.isDigit() || it == '-' }.take(14)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(
                            color = BrassBright,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        cursorBrush = SolidColor(BrassBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("debug_catacomb_seed_input")
                    )
                }
            }
            SmallActionChip(
                text = stringResource(R.string.debug_btn_regen),
                icon = Icons.Filled.Refresh,
                accent = BrassBright,
                tag = "debug_catacomb_regen",
                onClick = {
                    val parsed = seedText.toLongOrNull()
                    if (isCatacombs) {
                        onRegenerate(parsed)
                    } else {
                        val nextSeed = if (parsed != null && parsed != seed) parsed else null
                        onRegenerateLevel1(nextSeed)
                    }
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            SmallActionChip(
                text = stringResource(R.string.debug_btn_jump_l2),
                icon = Icons.Filled.PlayArrow,
                accent = TorchEmber,
                tag = "debug_catacomb_jump_l2",
                modifier = Modifier.weight(1f),
                onClick = {
                    val parsed = seedText.toLongOrNull()
                    onJumpToLevel2(parsed)
                }
            )
            if (isCatacombs) {
                SmallActionChip(
                    text = stringResource(R.string.debug_btn_show_map),
                    icon = Icons.Filled.GridView,
                    accent = BrassBright,
                    tag = "debug_catacomb_show_map",
                    modifier = Modifier.weight(1f),
                    onClick = onShowMap
                )
            } else {
                SmallActionChip(
                    text = stringResource(
                        if (soakActive) R.string.debug_soak_test_stop else R.string.debug_soak_test_start
                    ),
                    icon = Icons.Filled.PlayArrow,
                    accent = if (soakActive) TorchEmber else BrassBright,
                    tag = "debug_soak_toggle",
                    modifier = Modifier.weight(1f),
                    onClick = onToggleSoakTest
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            SmallActionChip(
                text = stringResource(R.string.debug_btn_stress_500),
                icon = Icons.Filled.BugReport,
                accent = PositiveGreen,
                tag = "debug_catacomb_stress_500",
                modifier = Modifier.weight(1f),
                onClick = onRunStressTest
            )
            SmallActionChip(
                text = stringResource(R.string.debug_reset_config),
                icon = Icons.Filled.RestartAlt,
                accent = AshLinen,
                tag = "debug_catacomb_reset",
                modifier = Modifier.weight(1f),
                onClick = {
                    if (isCatacombs) {
                        onResetConfig()
                    } else {
                        onResetLevel1State()
                        onUpdateConfig(
                            catacombConfig.copy(
                                lighting = lighting.copy(
                                    heroTorchIntensity = CATACOMB_DEFAULT_CONFIG.lighting.heroTorchIntensity
                                )
                            )
                        )
                    }
                }
            )
        }

        // Copy only changed parameters as valid Kotlin snippet for pasting into code
        val isCopied = copiedCount != null
        SmallActionChip(
            text = when {
                isCopied && (copiedCount ?: 0) > 0 -> "Скопировано ($copiedCount)"
                isCopied -> if (isCatacombs) "Нет изменений (комментарий скопирован)" else "Конфиг скопирован"
                else -> if (isCatacombs) "Копировать изменения" else stringResource(R.string.debug_copy_config)
            },
            icon = if (isCopied) Icons.Filled.CheckCircle else Icons.Filled.ContentCopy,
            accent = if (isCopied) PositiveGreen else BrassBright,
            tag = "debug_copy_changes",
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isCatacombs) {
                val activeSeed = seedText.toLongOrNull() ?: seed
                val (count, snippet) = catacombConfig.buildChangesSnippet(
                    seed = activeSeed,
                    level1State = level1DebugState,
                    godMode = godMode
                )
                clipboardManager.setText(AnnotatedString(snippet))
                copiedCount = count
            } else {
                val snippet = buildString {
                    appendLine("// seed=${seedText.toLongOrNull() ?: seed}, godMode=$godMode, heroTorchIntensity=${"%.2f".format(lighting.heroTorchIntensity)}f")
                    append(level1DebugState.toConfigKotlinSnippet())
                }
                clipboardManager.setText(AnnotatedString(snippet))
                copiedCount = 1
            }
            copyTrigger++
        }

        // Player invulnerability toggle («Неуязвимость») — preserves combat feedback, blocks HP loss
        Surface(
            color = CharcoalIron.copy(alpha = 0.72f),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(
                1.dp,
                if (godMode) PositiveGreen.copy(alpha = 0.85f) else BrassDim.copy(alpha = 0.55f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleGodMode(!godMode) }
                .testTag("debug_god_mode_row")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Неуязвимость",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = if (godMode) PositiveGreen else ParchmentInk,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Без потери HP (удары, блок и реакции работают)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                        color = AshLinen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = godMode,
                    onCheckedChange = onToggleGodMode,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PositiveGreen,
                        checkedTrackColor = PositiveGreen.copy(alpha = 0.35f),
                        uncheckedThumbColor = AshLinen,
                        uncheckedTrackColor = ObsidianVoid
                    ),
                    modifier = Modifier.testTag("debug_god_mode_switch")
                )
            }
        }

        if (!stressTestStatus.isNullOrBlank()) {
            Surface(
                color = CharcoalIron.copy(alpha = 0.85f),
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stressTestStatus,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (stressTestStatus.contains("OK")) PositiveGreen else BrassBright,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("debug_catacomb_stress_status")
                )
            }
        }

        if (isCatacombs) {
        // Section 1: Generation parameters
        CompactDebugSection(
            title = stringResource(R.string.debug_sec_generation),
            expanded = secGeneration,
            tag = "debug_catacomb_sec_gen",
            onToggle = { secGeneration = !secGeneration }
        ) {
            DebugIntSlider(
                label = "Размер карты: ${gen.mapWidth}×${gen.mapHeight}",
                value = gen.mapWidth,
                range = 64..128,
                step = 8,
                tag = "debug_gen_map_size"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(generation = gen.copy(mapWidth = v, mapHeight = v)))
            }
            DebugIntSlider(
                label = "Ширина коридора: ${gen.corridorWidth} кл.",
                value = gen.corridorWidth,
                range = 2..4,
                step = 1,
                tag = "debug_gen_corr_w"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(generation = gen.copy(corridorWidth = v)))
            }
            DebugIntSlider(
                label = "Повороты (мин): ${gen.minTurns}",
                value = gen.minTurns,
                range = 1..4,
                step = 1,
                tag = "debug_gen_min_turns"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(generation = gen.copy(minTurns = v, maxTurns = maxOf(v, gen.maxTurns))))
            }
            DebugIntSlider(
                label = "Повороты (макс): ${gen.maxTurns}",
                value = gen.maxTurns,
                range = 1..6,
                step = 1,
                tag = "debug_gen_max_turns"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(generation = gen.copy(maxTurns = maxOf(v, gen.minTurns))))
            }
            DebugIntSlider(
                label = "Тупики: ${gen.deadEndMin}–${gen.deadEndMax}",
                value = gen.deadEndMax,
                range = 1..6,
                step = 1,
                tag = "debug_gen_deadends"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(generation = gen.copy(deadEndMin = minOf(v, gen.deadEndMin), deadEndMax = v)))
            }
            DebugIntSlider(
                label = "Большие залы (макс): ${rooms.greatHallMax}",
                value = rooms.greatHallMax,
                range = 1..3,
                step = 1,
                tag = "debug_gen_great_halls"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(greatHallMin = minOf(v, rooms.greatHallMin), greatHallMax = v)))
            }
            DebugIntSlider(
                label = "Склады: ${rooms.storageMin}–${rooms.storageMax}",
                value = rooms.storageMax,
                range = 1..6,
                step = 1,
                tag = "debug_gen_storages"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(storageMin = minOf(v, rooms.storageMin), storageMax = v)))
            }
            DebugIntSlider(
                label = "Завалы: ${rooms.rubbleMin}–${rooms.rubbleMax}",
                value = rooms.rubbleMax,
                range = 1..7,
                step = 1,
                tag = "debug_gen_rubbles"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(rubbleMin = minOf(v, rooms.rubbleMin), rubbleMax = v)))
            }
            DebugIntSlider(
                label = "Туалеты: ${rooms.latrineMin}–${rooms.latrineMax}",
                value = rooms.latrineMax,
                range = 1..5,
                step = 1,
                tag = "debug_gen_latrines"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(latrineMin = minOf(v, rooms.latrineMin), latrineMax = v)))
            }
            DebugIntSlider(
                label = "Камеры тюрьмы: ${rooms.prisonCellsMin}–${rooms.prisonCellsMax}",
                value = rooms.prisonCellsMax,
                range = 6..12,
                step = 2,
                tag = "debug_gen_prison_cells"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(prisonCellsMin = minOf(v, rooms.prisonCellsMin), prisonCellsMax = v)))
            }
            DebugSliderRow(
                label = "Шанс запертого склада: ${(rooms.storageLockedChance * 100f).roundToInt()}%",
                value = rooms.storageLockedChance,
                valueRange = 0f..1f,
                tag = "debug_gen_locked_chance"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(storageLockedChance = v)))
            }
            DebugSliderRow(
                label = "Шанс сейфа в запертом складе: ${(rooms.storageLockedSafeChance * 100f).roundToInt()}%",
                value = rooms.storageLockedSafeChance,
                valueRange = 0f..1f,
                tag = "debug_gen_safe_chance"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(rooms = rooms.copy(storageLockedSafeChance = v)))
            }
        }

        // Section 2: Enemy population parameters
        CompactDebugSection(
            title = stringResource(R.string.debug_sec_enemies),
            expanded = secEnemies,
            tag = "debug_catacomb_sec_enemies",
            onToggle = { secEnemies = !secEnemies }
        ) {
            DebugIntSlider(
                label = "Патрули в коридорах: ${enemies.corridorPatrolMin}–${enemies.corridorPatrolMax}",
                value = enemies.corridorPatrolMax,
                range = 1..10,
                step = 1,
                tag = "debug_en_patrols"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(corridorPatrolMin = minOf(v, enemies.corridorPatrolMin), corridorPatrolMax = v)))
            }
            DebugIntSlider(
                label = "Склады/Завалы (макс врагов): ${enemies.storageRubbleWeakMax}",
                value = enemies.storageRubbleWeakMax,
                range = 0..4,
                step = 1,
                tag = "debug_en_storage_rubble"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(storageRubbleWeakMax = v)))
            }
            DebugSliderRow(
                label = "Шанс врага в туалете: ${(enemies.latrineWeakChance * 100f).roundToInt()}%",
                value = enemies.latrineWeakChance,
                valueRange = 0f..1f,
                tag = "debug_en_latrine_chance"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(latrineWeakChance = v)))
            }
            DebugIntSlider(
                label = "Большой зал (слабых макс): ${enemies.greatHallWeakMax}",
                value = enemies.greatHallWeakMax,
                range = 1..8,
                step = 1,
                tag = "debug_en_hall_weak"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(greatHallWeakMin = minOf(v, enemies.greatHallWeakMin), greatHallWeakMax = v)))
            }
            DebugIntSlider(
                label = "Большой зал (сильных): ${enemies.greatHallStrongCount}",
                value = enemies.greatHallStrongCount,
                range = 0..3,
                step = 1,
                tag = "debug_en_hall_strong"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(greatHallStrongCount = v)))
            }
            DebugIntSlider(
                label = "Тюрьма (слабых макс): ${enemies.prisonWeakMax}",
                value = enemies.prisonWeakMax,
                range = 4..20,
                step = 1,
                tag = "debug_en_prison_weak"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(prisonWeakMin = minOf(v, enemies.prisonWeakMin), prisonWeakMax = v)))
            }
            DebugIntSlider(
                label = "Тюрьма (сильных макс): ${enemies.prisonStrongMax}",
                value = enemies.prisonStrongMax,
                range = 1..6,
                step = 1,
                tag = "debug_en_prison_strong"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(prisonStrongMin = minOf(v, enemies.prisonStrongMin), prisonStrongMax = v)))
            }
            DebugIntSlider(
                label = "Кабинет офицера (стражей): ${enemies.officeGuardCount}",
                value = enemies.officeGuardCount,
                range = 1..3,
                step = 1,
                tag = "debug_en_office_guards"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(officeGuardCount = v)))
            }
            DebugSliderRow(
                label = "Доля сильных врагов: ${"%.2f".format(enemies.strongShareScale)}×",
                value = enemies.strongShareScale,
                valueRange = 0f..2.5f,
                tag = "debug_en_strong_share"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(strongShareScale = v)))
            }
            DebugSliderRow(
                label = "Множитель популяции: ${"%.2f".format(enemies.populationMultiplier)}×",
                value = enemies.populationMultiplier,
                valueRange = 0.25f..2.5f,
                tag = "debug_en_pop_mult"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(enemies = enemies.copy(populationMultiplier = v)))
            }
            DebugSliderRow(
                label = "Зона без врагов у старта: ${"%.1f".format(gen.safeZoneRadiusFromStartM)} м",
                value = gen.safeZoneRadiusFromStartM,
                valueRange = 6f..24f,
                tag = "debug_en_safe_radius"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(generation = gen.copy(safeZoneRadiusFromStartM = v)))
            }
        }

        // Section 3: Enemy AI & logic polling frequency
        CompactDebugSection(
            title = "ИИ врагов и частота опроса",
            expanded = secAi,
            tag = "debug_catacomb_sec_ai",
            onToggle = { secAi = !secAi }
        ) {
            DebugSliderRow(
                label = "Частота полного ИИ (рядом): ${"%.1f".format(level1DebugState.npcFullAiHz)} Гц",
                value = level1DebugState.npcFullAiHz,
                valueRange = 2f..20f,
                tag = "debug_ai_full_hz"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(npcFullAiHz = v))
            }
            DebugSliderRow(
                label = "Частота фонового ИИ (вдали): ${"%.1f".format(level1DebugState.npcIdleHz)} Гц",
                value = level1DebugState.npcIdleHz,
                valueRange = 1f..15f,
                tag = "debug_ai_idle_hz"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(npcIdleHz = v))
            }
            DebugSliderRow(
                label = "Радиус полного ИИ: ${"%.1f".format(level1DebugState.npcFullAiRadiusM)} м",
                value = level1DebugState.npcFullAiRadiusM,
                valueRange = 8f..32f,
                tag = "debug_ai_full_radius"
            ) { v ->
                val clamped = v.coerceAtMost(level1DebugState.groupActivateRadiusM)
                onUpdateLevel1DebugState(level1DebugState.copy(npcFullAiRadiusM = clamped))
            }
            DebugSliderRow(
                label = "Радиус активации групп: ${"%.1f".format(level1DebugState.groupActivateRadiusM)} м",
                value = level1DebugState.groupActivateRadiusM,
                valueRange = 12f..48f,
                tag = "debug_ai_group_activate"
            ) { v ->
                val newDeact = maxOf(level1DebugState.groupDeactivateRadiusM, v + 4f)
                val newFull = minOf(level1DebugState.npcFullAiRadiusM, v)
                onUpdateLevel1DebugState(
                    level1DebugState.copy(
                        groupActivateRadiusM = v,
                        groupDeactivateRadiusM = newDeact,
                        npcFullAiRadiusM = newFull
                    )
                )
            }
            DebugSliderRow(
                label = "Радиус деактивации групп: ${"%.1f".format(level1DebugState.groupDeactivateRadiusM)} м",
                value = level1DebugState.groupDeactivateRadiusM,
                valueRange = 18f..60f,
                tag = "debug_ai_group_deactivate"
            ) { v ->
                onUpdateLevel1DebugState(
                    level1DebugState.copy(groupDeactivateRadiusM = maxOf(v, level1DebugState.groupActivateRadiusM + 4f))
                )
            }
            DebugSliderRow(
                label = "Радиус возврата (поводок): ${"%.1f".format(level1DebugState.groupLeashRadiusM)} м",
                value = level1DebugState.groupLeashRadiusM,
                valueRange = 10f..40f,
                tag = "debug_ai_leash_radius"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(groupLeashRadiusM = v))
            }
            DebugSliderRow(
                label = "Таймаут возврата: ${"%.1f".format(level1DebugState.groupLeashTimeoutSec)} с",
                value = level1DebugState.groupLeashTimeoutSec,
                valueRange = 2f..15f,
                tag = "debug_ai_leash_timeout"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(groupLeashTimeoutSec = v))
            }
            DebugSliderRow(
                label = "Частота ИИ стаи волков: ${"%.1f".format(level1DebugState.packDecisionHz)} Гц",
                value = level1DebugState.packDecisionHz,
                valueRange = 1f..15f,
                tag = "debug_ai_pack_hz"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(packDecisionHz = v))
            }
            DebugSliderRow(
                label = "Макс. пауза атак волков: ${"%.2f".format(level1DebugState.packAttackPauseMaxSec)} с",
                value = level1DebugState.packAttackPauseMaxSec,
                valueRange = 0f..1.5f,
                tag = "debug_ai_pack_pause"
            ) { v ->
                onUpdateLevel1DebugState(
                    level1DebugState.copy(
                        packAttackPauseMinSec = minOf(level1DebugState.packAttackPauseMinSec, v),
                        packAttackPauseMaxSec = v
                    )
                )
            }
            DebugSliderRow(
                label = "Радиус кольца стаи: ${"%.2f".format(level1DebugState.packRingRadiusM)} м",
                value = level1DebugState.packRingRadiusM,
                valueRange = 1.5f..4.5f,
                tag = "debug_ai_pack_ring"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(packRingRadiusM = v))
            }
            DebugSwitchRow(
                label = "Разнесение опроса ИИ",
                checked = level1DebugState.perfStaggeredAi,
                tag = "debug_ai_staggered"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(perfStaggeredAi = enabled))
            }
            DebugSwitchRow(
                label = "Отладка ИИ и стаи",
                checked = level1DebugState.showPackDebug,
                tag = "debug_ai_pack_debug"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(showPackDebug = enabled))
            }
            DebugSwitchRow(
                label = "След собак (длинная выдержка)",
                checked = level1DebugState.houndTrailEnabled,
                tag = "debug_ai_hound_trail_enabled"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(houndTrailEnabled = enabled))
            }
            DebugIntSlider(
                label = "Точек следа собак: ${level1DebugState.houndTrailPoints}",
                value = level1DebugState.houndTrailPoints,
                range = 6..8,
                step = 1,
                tag = "debug_ai_hound_trail_points"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(houndTrailPoints = v))
            }
            DebugSliderRow(
                label = "Длительность следа собак: ${"%.2f".format(level1DebugState.houndTrailDurationSec)} с",
                value = level1DebugState.houndTrailDurationSec,
                valueRange = 0.25f..0.40f,
                tag = "debug_ai_hound_trail_duration"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(houndTrailDurationSec = v))
            }
            DebugSliderRow(
                label = "Прозрачность следа собак: ${"%.2f".format(level1DebugState.houndTrailAlpha)}",
                value = level1DebugState.houndTrailAlpha,
                valueRange = 0.10f..1.00f,
                tag = "debug_ai_hound_trail_alpha"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(houndTrailAlpha = v))
            }
            SmallActionChip(
                text = "Сброс параметров ИИ",
                icon = Icons.Filled.RestartAlt,
                accent = AshLinen,
                tag = "debug_ai_reset",
                modifier = Modifier.fillMaxWidth()
            ) {
                val defaults = Level1RuntimeDebugState()
                onUpdateLevel1DebugState(
                    level1DebugState.copy(
                        npcFullAiHz = defaults.npcFullAiHz,
                        npcIdleHz = defaults.npcIdleHz,
                        npcFullAiRadiusM = defaults.npcFullAiRadiusM,
                        groupActivateRadiusM = defaults.groupActivateRadiusM,
                        groupDeactivateRadiusM = defaults.groupDeactivateRadiusM,
                        groupLeashRadiusM = defaults.groupLeashRadiusM,
                        groupLeashTimeoutSec = defaults.groupLeashTimeoutSec,
                        packDecisionHz = defaults.packDecisionHz,
                        packAttackPauseMinSec = defaults.packAttackPauseMinSec,
                        packAttackPauseMaxSec = defaults.packAttackPauseMaxSec,
                        packRingRadiusM = defaults.packRingRadiusM,
                        perfStaggeredAi = defaults.perfStaggeredAi,
                        showPackDebug = defaults.showPackDebug,
                        houndTrailEnabled = defaults.houndTrailEnabled,
                        houndTrailPoints = defaults.houndTrailPoints,
                        houndTrailDurationSec = defaults.houndTrailDurationSec,
                        houndTrailAlpha = defaults.houndTrailAlpha
                    )
                )
            }
        }

        // Section 4: Lighting & shadow performance (matches Level 1 controls)
        CompactDebugSection(
            title = "Свет и тени (производительность)",
            expanded = secLighting,
            tag = "debug_catacomb_sec_light",
            onToggle = { secLighting = !secLighting }
        ) {
            DebugIntSlider(
                label = "Динамические источники света: ${level1DebugState.maxDynamicLights}",
                value = level1DebugState.maxDynamicLights,
                range = 1..8,
                step = 1,
                tag = "debug_light_max_dynamic"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(maxDynamicLights = v))
            }
            DebugSliderRow(
                label = "Радиус факела героя: ${"%.1f".format(level1DebugState.playerTorchRadiusCells)} м",
                value = level1DebugState.playerTorchRadiusCells,
                valueRange = 3f..14f,
                tag = "debug_light_hero_radius"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(playerTorchRadiusCells = v))
            }
            DebugSliderRow(
                label = "Радиус жаровен: ${"%.1f".format(level1DebugState.envTorchRadiusCells)} м",
                value = level1DebugState.envTorchRadiusCells,
                valueRange = 3f..12f,
                tag = "debug_light_env_radius"
            ) { v ->
                onUpdateLevel1DebugState(level1DebugState.copy(envTorchRadiusCells = v))
            }
            DebugSwitchRow(
                label = "Оптимизация шейдера света",
                checked = level1DebugState.perfLightShaderOpt,
                tag = "debug_light_shader_opt"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(perfLightShaderOpt = enabled))
            }
            DebugSwitchRow(
                label = "Перекрытие света стенами",
                checked = level1DebugState.torchWallOcclusionEnabled,
                tag = "debug_light_wall_occ"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(torchWallOcclusionEnabled = enabled))
            }
            DebugSwitchRow(
                label = "Динамические тени",
                checked = level1DebugState.perfShadowsEnabled,
                tag = "debug_light_shadows"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(perfShadowsEnabled = enabled))
            }
            DebugSwitchRow(
                label = "Кэш и троттлинг теней",
                checked = level1DebugState.perfShadowOpt,
                tag = "debug_light_shadow_opt"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(perfShadowOpt = enabled))
            }
            DebugSwitchRow(
                label = "Скиннинг врагов (1 DC)",
                checked = level1DebugState.perfEnemySkinned,
                tag = "debug_enemy_skinned"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(perfEnemySkinned = enabled))
            }
            DebugSwitchRow(
                label = "Скиннинг героя (1 DC)",
                checked = level1DebugState.perfHeroSkinned,
                tag = "debug_hero_skinned"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(perfHeroSkinned = enabled))
            }
            DebugSwitchRow(
                label = "Показать категории стен",
                checked = level1DebugState.debugShowWallCategories,
                tag = "debug_cat_wall_categories"
            ) { enabled ->
                onUpdateLevel1DebugState(level1DebugState.copy(debugShowWallCategories = enabled))
            }
            if (level1DebugState.debugShowWallCategories) {
                Text(
                    text = "Синий: 2.5м · Зелёный: 1.2м · Оранж: внеш. угол · Пурп: внутр. угол · Жёлт: cap",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                    color = BrassBright,
                    modifier = Modifier.padding(start = 2.dp, bottom = 3.dp)
                )
            }
        }

        // Section 5: Fine-tuning Catacombs lighting, SDF occlusion, shadows, flames & walls
        CompactDebugSection(
            title = "Тонкая настройка света (Катакомбы)",
            expanded = secCatLighting,
            tag = "debug_catacomb_sec_light_fine",
            onToggle = { secCatLighting = !secCatLighting }
        ) {
            DebugSliderRow(
                label = "Яркость факела героя: ${"%.2f".format(lighting.heroTorchIntensity)}",
                value = lighting.heroTorchIntensity,
                valueRange = 0.5f..3.0f,
                tag = "debug_cat_light_hero_int"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(heroTorchIntensity = v)))
            }
            DebugSliderRow(
                label = "Множитель ambient: ${"%.2f".format(lighting.ambientScale)}×",
                value = lighting.ambientScale,
                valueRange = 0.25f..3.0f,
                tag = "debug_cat_light_amb_scale"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(ambientScale = v)))
            }
            DebugSliderRow(
                label = "Экспозиция: ${"%.2f".format(lighting.exposure)}",
                value = lighting.exposure,
                valueRange = 0.6f..2.0f,
                tag = "debug_cat_light_exposure"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(exposure = v)))
            }
            DebugSliderRow(
                label = "Пол минимальной яркости: ${"%.3f".format(lighting.minBrightness)}",
                value = lighting.minBrightness,
                valueRange = 0f..0.08f,
                tag = "debug_cat_light_min_bright"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(minBrightness = v)))
            }
            DebugSliderRow(
                label = "Заполняющий свет (fill): ${"%.2f".format(lighting.fillLightScale)}",
                value = lighting.fillLightScale,
                valueRange = 0f..1.0f,
                tag = "debug_cat_light_fill"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(fillLightScale = v)))
            }
            DebugSliderRow(
                label = "Дымка (начало): ${"%.1f".format(lighting.fogStartM)} м",
                value = lighting.fogStartM,
                valueRange = 5f..30f,
                tag = "debug_cat_light_fog_start"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        lighting = lighting.copy(
                            fogStartM = v,
                            fogEndM = maxOf(lighting.fogEndM, v + 1f)
                        )
                    )
                )
            }
            DebugSliderRow(
                label = "Дымка (конец): ${"%.1f".format(lighting.fogEndM)} м",
                value = lighting.fogEndM,
                valueRange = 8f..45f,
                tag = "debug_cat_light_fog_end"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        lighting = lighting.copy(fogEndM = maxOf(v, lighting.fogStartM + 1f))
                    )
                )
            }
            DebugSliderRow(
                label = "Сила теней: ${"%.2f".format(lighting.shadowStrength)}",
                value = lighting.shadowStrength,
                valueRange = 0f..1.0f,
                tag = "debug_cat_light_shadow_str"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(shadowStrength = v)))
            }
            DebugSliderRow(
                label = "Гистерезис теневого факела: ${"%.2f".format(lighting.shadowHysteresis)}",
                value = lighting.shadowHysteresis,
                valueRange = 0f..0.25f,
                tag = "debug_cat_light_shadow_hyst"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(shadowHysteresis = v)))
            }
            DebugSliderRow(
                label = "Порог затухания для SDF: ${"%.3f".format(lighting.occMinAtt)}",
                value = lighting.occMinAtt,
                valueRange = 0f..0.15f,
                tag = "debug_cat_light_occ_att"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(occMinAtt = v)))
            }
            DebugSliderRow(
                label = "Мягкость SDF (низ): ${"%.3f".format(lighting.occSmoothLo)} м",
                value = lighting.occSmoothLo,
                valueRange = 0f..0.15f,
                tag = "debug_cat_light_occ_lo"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        lighting = lighting.copy(
                            occSmoothLo = v,
                            occSmoothHi = maxOf(lighting.occSmoothHi, v + 0.01f)
                        )
                    )
                )
            }
            DebugSliderRow(
                label = "Мягкость SDF (верх): ${"%.3f".format(lighting.occSmoothHi)} м",
                value = lighting.occSmoothHi,
                valueRange = 0.02f..0.40f,
                tag = "debug_cat_light_occ_hi"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        lighting = lighting.copy(occSmoothHi = maxOf(v, lighting.occSmoothLo + 0.01f))
                    )
                )
            }
            DebugIntSlider(
                label = "Шаги луча SDF: ${lighting.occMaxSteps}",
                value = lighting.occMaxSteps,
                range = 4..16,
                step = 1,
                tag = "debug_cat_light_occ_steps"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(occMaxSteps = v)))
            }
            DebugSwitchRow(
                label = "Штраф LOS при выборе слотов света",
                checked = lighting.losOcclusionPenalty,
                tag = "debug_cat_light_los_pen"
            ) { enabled ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(losOcclusionPenalty = enabled)))
            }
            DebugIntSlider(
                label = "Доп. видимые пламена: ${lighting.extraVisibleFlamesMax}",
                value = lighting.extraVisibleFlamesMax,
                range = 0..24,
                step = 1,
                tag = "debug_cat_light_extra_flames"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(extraVisibleFlamesMax = v)))
            }
            DebugSliderRow(
                label = "Яркость доп. пламен: ${"%.2f".format(lighting.extraFlameWeight)}",
                value = lighting.extraFlameWeight,
                valueRange = 0.2f..1.4f,
                tag = "debug_cat_light_extra_weight"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(extraFlameWeight = v)))
            }
            DebugSliderRow(
                label = "Углубление SDF колонн (авто-пересчёт): ${"%.2f".format(lighting.pillarMaskInsetM)} м",
                value = lighting.pillarMaskInsetM,
                valueRange = 0f..0.25f,
                tag = "debug_cat_light_pillar_inset"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(pillarMaskInsetM = v)))
            }
            DebugSliderRow(
                label = "Вынос факела на колонне · реген.: ${"%.2f".format(lighting.pillarTorchOffsetM)} м",
                value = lighting.pillarTorchOffsetM,
                valueRange = 0.46f..0.72f,
                tag = "debug_cat_light_pillar_off"
            ) { v ->
                onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(pillarTorchOffsetM = v)))
            }
            DebugSliderRow(
                label = "Шаг факелов мин · реген.: ${"%.1f".format(gen.torchSpacingMinM)} м",
                value = gen.torchSpacingMinM,
                valueRange = 4f..14f,
                tag = "debug_cat_gen_torch_min"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        generation = gen.copy(
                            torchSpacingMinM = v,
                            torchSpacingMaxM = maxOf(gen.torchSpacingMaxM, v + 0.5f)
                        )
                    )
                )
            }
            DebugSliderRow(
                label = "Шаг факелов макс · реген.: ${"%.1f".format(gen.torchSpacingMaxM)} м",
                value = gen.torchSpacingMaxM,
                valueRange = 5f..18f,
                tag = "debug_cat_gen_torch_max"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        generation = gen.copy(torchSpacingMaxM = maxOf(v, gen.torchSpacingMinM + 0.5f))
                    )
                )
            }
            DebugSliderRow(
                label = "Высота дальних стен · реген.: ${"%.2f".format(gen.wallHeight)} м",
                value = gen.wallHeight,
                valueRange = 1.8f..3.6f,
                tag = "debug_cat_gen_wall_h"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        generation = gen.copy(
                            wallHeight = v,
                            cameraSideWallHeight = minOf(gen.cameraSideWallHeight, v - 0.3f)
                        )
                    )
                )
            }
            DebugSliderRow(
                label = "Высота ближних стен · реген.: ${"%.2f".format(gen.cameraSideWallHeight)} м",
                value = gen.cameraSideWallHeight,
                valueRange = 0.6f..1.8f,
                tag = "debug_cat_gen_wall_low"
            ) { v ->
                onUpdateConfig(
                    catacombConfig.copy(
                        generation = gen.copy(cameraSideWallHeight = minOf(v, gen.wallHeight - 0.3f))
                    )
                )
            }
            SmallActionChip(
                text = "Сброс света",
                icon = Icons.Filled.RestartAlt,
                accent = AshLinen,
                tag = "debug_cat_light_reset",
                modifier = Modifier.fillMaxWidth()
            ) {
                val defCat = CATACOMB_DEFAULT_CONFIG
                val defL1 = Level1RuntimeDebugState()
                onUpdateConfig(
                    catacombConfig.copy(
                        lighting = defCat.lighting,
                        generation = gen.copy(
                            torchSpacingMinM = defCat.generation.torchSpacingMinM,
                            torchSpacingMaxM = defCat.generation.torchSpacingMaxM,
                            wallHeight = defCat.generation.wallHeight,
                            cameraSideWallHeight = defCat.generation.cameraSideWallHeight
                        )
                    )
                )
                onUpdateLevel1DebugState(
                    level1DebugState.copy(
                        maxDynamicLights = defL1.maxDynamicLights,
                        playerTorchRadiusCells = defL1.playerTorchRadiusCells,
                        envTorchRadiusCells = defL1.envTorchRadiusCells,
                        perfLightShaderOpt = defL1.perfLightShaderOpt,
                        torchWallOcclusionEnabled = defL1.torchWallOcclusionEnabled,
                        perfShadowsEnabled = defL1.perfShadowsEnabled,
                        perfShadowOpt = defL1.perfShadowOpt
                    )
                )
            }
        }
        } else {
            // Level 1 Cemetery & Sandbox controls
            CompactDebugSection(
                title = "${stringResource(R.string.debug_fog_section)} и след",
                expanded = secCemFog,
                tag = "debug_cem_sec_fog",
                onToggle = { secCemFog = !secCemFog }
            ) {
                DebugSwitchRow(
                    label = stringResource(R.string.debug_fog_enabled_toggle),
                    checked = level1DebugState.fogGroundEnabled,
                    tag = "debug_cem_fog_enabled"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogGroundEnabled = enabled))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_ground_fog_density, level1DebugState.fogGroundDensity),
                    value = level1DebugState.fogGroundDensity,
                    valueRange = 0f..1.5f,
                    tag = "debug_cem_fog_density"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogGroundDensity = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_fog_max_alpha, level1DebugState.fogGroundMaxAlpha),
                    value = level1DebugState.fogGroundMaxAlpha,
                    valueRange = 0f..1.0f,
                    tag = "debug_cem_fog_alpha"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogGroundMaxAlpha = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_ground_fog_height, level1DebugState.fogGroundHeight),
                    value = level1DebugState.fogGroundHeight,
                    valueRange = 0.2f..2.4f,
                    tag = "debug_cem_fog_height"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogGroundHeight = v))
                }
                DebugSliderRow(
                    label = stringResource(
                        R.string.debug_fog_layer_frac,
                        level1DebugState.fogLayerHeightFrac,
                        level1DebugState.effectiveFogPlaneY()
                    ),
                    value = level1DebugState.fogLayerHeightFrac,
                    valueRange = 0f..1.0f,
                    tag = "debug_cem_fog_frac"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogLayerHeightFrac = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_hero_clear_radius, level1DebugState.heroClearRadiusCells),
                    value = level1DebugState.heroClearRadiusCells,
                    valueRange = 1f..7f,
                    tag = "debug_cem_hero_clear"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(heroClearRadiusCells = v))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_hero_trail_enabled),
                    checked = level1DebugState.heroTrailEnabled,
                    tag = "debug_cem_trail_enabled"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(heroTrailEnabled = enabled))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_hero_trail_radius, level1DebugState.heroTrailRadiusM),
                    value = level1DebugState.heroTrailRadiusM,
                    valueRange = 0.6f..4.0f,
                    tag = "debug_cem_trail_radius"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(heroTrailRadiusM = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_hero_trail_fade_sec, level1DebugState.heroTrailFadeSec),
                    value = level1DebugState.heroTrailFadeSec,
                    valueRange = 0.5f..8.0f,
                    tag = "debug_cem_trail_fade"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(heroTrailFadeSec = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_dist_fog_density, level1DebugState.distFogDensity),
                    value = level1DebugState.distFogDensity,
                    valueRange = 0f..1.0f,
                    tag = "debug_cem_dist_fog"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(distFogDensity = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_fog_start_dim, level1DebugState.fogStartDim),
                    value = level1DebugState.fogStartDim,
                    valueRange = 5f..30f,
                    tag = "debug_cem_fog_start"
                ) { v ->
                    onUpdateLevel1DebugState(
                        level1DebugState.copy(fogStartDim = v, fogEndDim = maxOf(level1DebugState.fogEndDim, v + 2f))
                    )
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_fog_end_dim, level1DebugState.fogEndDim),
                    value = level1DebugState.fogEndDim,
                    valueRange = 12f..55f,
                    tag = "debug_cem_fog_end"
                ) { v ->
                    onUpdateLevel1DebugState(
                        level1DebugState.copy(fogEndDim = maxOf(v, level1DebugState.fogStartDim + 2f))
                    )
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_fog_opt_toggle),
                    checked = level1DebugState.perfFogOptimized,
                    tag = "debug_cem_fog_opt"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfFogOptimized = enabled))
                }
            }

            CompactDebugSection(
                title = stringResource(R.string.debug_cut_section),
                expanded = secCemCut,
                tag = "debug_cem_sec_cut",
                onToggle = { secCemCut = !secCemCut }
            ) {
                DebugSwitchRow(
                    label = stringResource(R.string.debug_fog_collision_enabled),
                    checked = level1DebugState.fogCollisionEnabled,
                    tag = "debug_cem_fog_col"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogCollisionEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_fog_collision_vis),
                    checked = level1DebugState.fogCollisionVisualize,
                    tag = "debug_cem_fog_col_vis"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogCollisionVisualize = enabled))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_fog_slice_low_y, level1DebugState.fogCollisionSliceLowY),
                    value = level1DebugState.fogCollisionSliceLowY,
                    valueRange = 0.05f..1.2f,
                    tag = "debug_cem_slice_low"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogCollisionSliceLowY = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_fog_slice_mid_y, level1DebugState.fogCollisionSliceMidY),
                    value = level1DebugState.fogCollisionSliceMidY,
                    valueRange = 0.3f..2.0f,
                    tag = "debug_cem_slice_mid"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogCollisionSliceMidY = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_fog_slice_high_y, level1DebugState.fogCollisionSliceHighY),
                    value = level1DebugState.fogCollisionSliceHighY,
                    valueRange = 0.6f..3.0f,
                    tag = "debug_cem_slice_high"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(fogCollisionSliceHighY = v))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_cut_enabled_toggle),
                    checked = level1DebugState.cutEnabled,
                    tag = "debug_cem_cut_enabled"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(cutEnabled = enabled))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_cut_cone_hero_radius, level1DebugState.cutConeHeroRadiusM),
                    value = level1DebugState.cutConeHeroRadiusM,
                    valueRange = 0.3f..2.0f,
                    tag = "debug_cem_cut_hero_r"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(cutConeHeroRadiusM = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_cut_cone_screen_radius, level1DebugState.cutConeScreenRadiusM),
                    value = level1DebugState.cutConeScreenRadiusM,
                    valueRange = 2.0f..9.0f,
                    tag = "debug_cem_cut_screen_r"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(cutConeScreenRadiusM = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_roof_fade_sec, level1DebugState.roofFadeSec),
                    value = level1DebugState.roofFadeSec,
                    valueRange = 0.05f..1.0f,
                    tag = "debug_cem_roof_fade"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(roofFadeSec = v))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_room_fog_toggle),
                    checked = level1DebugState.roomFogEnabled,
                    tag = "debug_cem_room_fog"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(roomFogEnabled = enabled))
                }
            }

            CompactDebugSection(
                title = "Освещение, факел и тени",
                expanded = secCemLight,
                tag = "debug_cem_sec_light",
                onToggle = { secCemLight = !secCemLight }
            ) {
                DebugSliderRow(
                    label = "Яркость факела героя: ${"%.2f".format(lighting.heroTorchIntensity)}",
                    value = lighting.heroTorchIntensity,
                    valueRange = 0.5f..3.0f,
                    tag = "debug_cem_hero_torch_int"
                ) { v ->
                    onUpdateConfig(catacombConfig.copy(lighting = lighting.copy(heroTorchIntensity = v)))
                }
                DebugIntSlider(
                    label = "Динамические источники света: ${level1DebugState.maxDynamicLights}",
                    value = level1DebugState.maxDynamicLights,
                    range = 1..8,
                    step = 1,
                    tag = "debug_cem_max_lights"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(maxDynamicLights = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_player_torch_radius, level1DebugState.playerTorchRadiusCells),
                    value = level1DebugState.playerTorchRadiusCells,
                    valueRange = 3f..14f,
                    tag = "debug_cem_torch_r"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(playerTorchRadiusCells = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_env_torch_radius, level1DebugState.envTorchRadiusCells),
                    value = level1DebugState.envTorchRadiusCells,
                    valueRange = 3f..12f,
                    tag = "debug_cem_env_torch_r"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(envTorchRadiusCells = v))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_torch_wall_occ_toggle),
                    checked = level1DebugState.torchWallOcclusionEnabled,
                    tag = "debug_cem_wall_occ"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(torchWallOcclusionEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_shadows_toggle),
                    checked = level1DebugState.perfShadowsEnabled,
                    tag = "debug_cem_shadows"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfShadowsEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_shadow_opt_toggle),
                    checked = level1DebugState.perfShadowOpt,
                    tag = "debug_cem_shadow_opt"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfShadowOpt = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_light_opt_toggle),
                    checked = level1DebugState.perfLightShaderOpt,
                    tag = "debug_cem_light_opt"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfLightShaderOpt = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_normal_maps_toggle),
                    checked = level1DebugState.perfNormalMapsEnabled,
                    tag = "debug_cem_normals"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfNormalMapsEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_ground_detail_toggle),
                    checked = level1DebugState.groundDetail,
                    tag = "debug_cem_ground_detail"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(groundDetail = enabled))
                }
            }

            CompactDebugSection(
                title = stringResource(R.string.debug_pack_section),
                expanded = secCemAi,
                tag = "debug_cem_sec_ai",
                onToggle = { secCemAi = !secCemAi }
            ) {
                DebugSwitchRow(
                    label = "След собак (длинная выдержка)",
                    checked = level1DebugState.houndTrailEnabled,
                    tag = "debug_cem_hound_trail"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(houndTrailEnabled = enabled))
                }
                DebugIntSlider(
                    label = "Точек следа собак: ${level1DebugState.houndTrailPoints}",
                    value = level1DebugState.houndTrailPoints,
                    range = 6..8,
                    step = 1,
                    tag = "debug_cem_hound_pts"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(houndTrailPoints = v))
                }
                DebugSliderRow(
                    label = "Длительность следа собак: ${"%.2f".format(level1DebugState.houndTrailDurationSec)} с",
                    value = level1DebugState.houndTrailDurationSec,
                    valueRange = 0.25f..0.40f,
                    tag = "debug_cem_hound_dur"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(houndTrailDurationSec = v))
                }
                DebugSliderRow(
                    label = "Прозрачность следа собак: ${"%.2f".format(level1DebugState.houndTrailAlpha)}",
                    value = level1DebugState.houndTrailAlpha,
                    valueRange = 0.10f..1.00f,
                    tag = "debug_cem_hound_alpha"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(houndTrailAlpha = v))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_pack_show_overlay),
                    checked = level1DebugState.showPackDebug,
                    tag = "debug_cem_pack_overlay"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(showPackDebug = enabled))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_npc_full_ai_hz, level1DebugState.npcFullAiHz),
                    value = level1DebugState.npcFullAiHz,
                    valueRange = 2f..20f,
                    tag = "debug_cem_ai_full_hz"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(npcFullAiHz = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_grp_activate_r, level1DebugState.groupActivateRadiusM),
                    value = level1DebugState.groupActivateRadiusM,
                    valueRange = 12f..48f,
                    tag = "debug_cem_grp_act"
                ) { v ->
                    onUpdateLevel1DebugState(
                        level1DebugState.copy(
                            groupActivateRadiusM = v,
                            groupDeactivateRadiusM = maxOf(level1DebugState.groupDeactivateRadiusM, v + 4f),
                            npcFullAiRadiusM = minOf(level1DebugState.npcFullAiRadiusM, v)
                        )
                    )
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_pack_hz, level1DebugState.packDecisionHz),
                    value = level1DebugState.packDecisionHz,
                    valueRange = 1f..15f,
                    tag = "debug_cem_pack_hz"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(packDecisionHz = v))
                }
                DebugSliderRow(
                    label = stringResource(R.string.debug_pack_ring_r, level1DebugState.packRingRadiusM),
                    value = level1DebugState.packRingRadiusM,
                    valueRange = 1.5f..4.5f,
                    tag = "debug_cem_pack_ring"
                ) { v ->
                    onUpdateLevel1DebugState(level1DebugState.copy(packRingRadiusM = v))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_staggered_ai_toggle),
                    checked = level1DebugState.perfStaggeredAi,
                    tag = "debug_cem_staggered_ai"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfStaggeredAi = enabled))
                }
            }

            CompactDebugSection(
                title = stringResource(R.string.debug_perf_section),
                expanded = secCemRender,
                tag = "debug_cem_sec_render",
                onToggle = { secCemRender = !secCemRender }
            ) {
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_hud_toggle),
                    checked = level1DebugState.perfDebugHudEnabled,
                    tag = "debug_cem_perf_hud"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfDebugHudEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_enemies_toggle),
                    checked = level1DebugState.perfEnemiesEnabled,
                    tag = "debug_cem_enemies"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfEnemiesEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_fences_toggle),
                    checked = level1DebugState.perfFencesEnabled,
                    tag = "debug_cem_fences"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfFencesEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_trees_toggle),
                    checked = level1DebugState.perfTreesEnabled,
                    tag = "debug_cem_trees"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfTreesEnabled = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_merged_fence_toggle),
                    checked = level1DebugState.perfMergedFence,
                    tag = "debug_cem_merged_fence"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfMergedFence = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_merged_trees_toggle),
                    checked = level1DebugState.perfMergedTrees,
                    tag = "debug_cem_merged_trees"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfMergedTrees = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_chunk_culling_toggle),
                    checked = level1DebugState.perfChunkCulling,
                    tag = "debug_cem_chunk_cull"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfChunkCulling = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_perf_terrain_chunks_toggle),
                    checked = level1DebugState.perfTerrainChunks,
                    tag = "debug_cem_terrain_chunks"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfTerrainChunks = enabled))
                }
                DebugSwitchRow(
                    label = "Скиннинг врагов (1 DC)",
                    checked = level1DebugState.perfEnemySkinned,
                    tag = "debug_cem_enemy_skinned"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfEnemySkinned = enabled))
                }
                DebugSwitchRow(
                    label = "Скиннинг героя (1 DC)",
                    checked = level1DebugState.perfHeroSkinned,
                    tag = "debug_cem_hero_skinned"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(perfHeroSkinned = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_show_collisions_toggle),
                    checked = level1DebugState.showCollisions,
                    tag = "debug_cem_collisions"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(showCollisions = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_show_sector_grid_toggle),
                    checked = level1DebugState.showSectorGrid,
                    tag = "debug_cem_sector_grid"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(showSectorGrid = enabled))
                }
                DebugSwitchRow(
                    label = stringResource(R.string.debug_show_auto_aim_toggle),
                    checked = level1DebugState.showAutoAimRadius,
                    tag = "debug_cem_auto_aim"
                ) { enabled ->
                    onUpdateLevel1DebugState(level1DebugState.copy(showAutoAimRadius = enabled))
                }
            }
        }
    }
}

@Composable
private fun DebugSwitchRow(
    label: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 28.dp)
            .clickable { onChange(!checked) }
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = if (checked) PositiveGreen else ParchmentInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PositiveGreen,
                checkedTrackColor = PositiveGreen.copy(alpha = 0.35f),
                uncheckedThumbColor = AshLinen,
                uncheckedTrackColor = ObsidianVoid
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}

/**
 * Top-down debug map modal for Catacombs showing room types, corridors, doors, key safe, exit & hero.
 */
@Composable
fun CatacombMapDialog(
    mapSnapshot: CatacombMapSnapshot,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit
) {
    var showAll by rememberSaveable { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ObsidianVoid.copy(alpha = 0.97f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.5.dp, AntiqueBrass),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .padding(8.dp)
                .testTag("catacomb_map_dialog")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.debug_map_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = BrassBright,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${stringResource(R.string.debug_seed_label)}: ${mapSnapshot.seed} · ${mapSnapshot.width}×${mapSnapshot.height} м",
                            style = MaterialTheme.typography.labelSmall,
                            color = AshLinen
                        )
                    }
                    SmallActionChip(
                        text = stringResource(if (showAll) R.string.debug_map_show_all else R.string.debug_map_only_revealed),
                        icon = Icons.Filled.GridView,
                        accent = BrassBright,
                        tag = "catacomb_map_visibility_toggle",
                        onClick = { showAll = !showAll }
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = BrassBright)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("catacomb_map_close")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = ParchmentInk)
                    }
                }

                Surface(
                    color = Color(0xFF0A0A0E),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val mapW = mapSnapshot.width.coerceAtLeast(1).toFloat()
                        val mapH = mapSnapshot.height.coerceAtLeast(1).toFloat()
                        val scaleX = size.width / mapW
                        val scaleY = size.height / mapH

                        val labelPaint = Paint().apply {
                            isAntiAlias = true
                            color = android.graphics.Color.argb(235, 240, 232, 214)
                            textAlign = Paint.Align.CENTER
                            typeface = Typeface.DEFAULT_BOLD
                            textSize = (size.minDimension * 0.023f).coerceIn(14f, 24f)
                        }

                        // Corridors
                        for (c in mapSnapshot.corridors) {
                            drawRect(
                                color = Color(0xFF393D47),
                                topLeft = Offset(c.x * scaleX, c.y * scaleY),
                                size = Size(c.w * scaleX, c.h * scaleY)
                            )
                        }

                        // Rooms
                        for (r in mapSnapshot.rooms) {
                            val vis = showAll || r.revealed
                            val fill = if (!vis) {
                                Color(0xFF1A1C22)
                            } else {
                                when (r.typeName) {
                                    CatacombRoomType.START.name -> Color(0xFF356384)
                                    CatacombRoomType.GREAT_HALL.name -> Color(0xFF8C6229)
                                    CatacombRoomType.STORAGE.name -> Color(0xFF696138)
                                    CatacombRoomType.RUBBLE.name -> Color(0xFF56514C)
                                    CatacombRoomType.LATRINE.name -> Color(0xFF355956)
                                    CatacombRoomType.PRISON.name -> Color(0xFF773335)
                                    CatacombRoomType.OFFICER_OFFICE.name -> Color(0xFFB38422)
                                    CatacombRoomType.EXIT_ALCOVE.name -> Color(0xFF287556)
                                    else -> Color(0xFF494D56)
                                }
                            }
                            val rx = r.x * scaleX
                            val ry = r.y * scaleY
                            val rw = r.w * scaleX
                            val rh = r.h * scaleY
                            drawRect(
                                color = fill.copy(alpha = if (vis) 0.88f else 0.50f),
                                topLeft = Offset(rx, ry),
                                size = Size(rw, rh)
                            )
                            drawRect(
                                color = if (r.isOffice) Color(0xFFFFD166) else Color(0xFF8D8576),
                                topLeft = Offset(rx, ry),
                                size = Size(rw, rh),
                                style = Stroke(width = if (r.isOffice) 2.2f else 1.2f)
                            )
                            if (vis) {
                                val shortLabel = when (r.typeName) {
                                    CatacombRoomType.OFFICER_OFFICE.name -> "Офицер"
                                    CatacombRoomType.GREAT_HALL.name -> "Зал"
                                    else -> r.labelRu
                                }
                                drawContext.canvas.nativeCanvas.drawText(
                                    shortLabel,
                                    rx + rw * 0.5f,
                                    ry + rh * 0.5f + labelPaint.textSize * 0.35f,
                                    labelPaint
                                )
                            }
                        }

                        // Doors
                        for (d in mapSnapshot.doors) {
                            val doorColor = when {
                                d.opened || d.broken -> Color(0xFF59C173)
                                d.isExitDoor -> Color(0xFFE63946)
                                d.lockedStorage -> Color(0xFFEC7A34)
                                d.isPrisonGate -> Color(0xFF5AC2E8)
                                else -> Color(0xFFD6A85E)
                            }
                            drawRect(
                                color = doorColor,
                                topLeft = Offset(d.x * scaleX, d.y * scaleY),
                                size = Size((d.w * scaleX).coerceAtLeast(3f), (d.h * scaleY).coerceAtLeast(3f))
                            )
                        }

                        // Start marker
                        drawCircle(
                            color = Color(0xFF5AC2E8),
                            radius = (size.minDimension * 0.015f).coerceAtLeast(4f),
                            center = Offset(mapSnapshot.startX * scaleX, mapSnapshot.startZ * scaleY)
                        )

                        // Officer key / safe marker
                        if (!mapSnapshot.hasKey) {
                            drawCircle(
                                color = Color(0xFFFFD166),
                                radius = (size.minDimension * 0.016f).coerceAtLeast(5f),
                                center = Offset(mapSnapshot.keyX * scaleX, mapSnapshot.keyZ * scaleY)
                            )
                        }

                        // Exit door / stairs marker
                        val exitCenter = Offset(mapSnapshot.exitX * scaleX, mapSnapshot.exitZ * scaleY)
                        val exitR = (size.minDimension * 0.016f).coerceAtLeast(5f)
                        drawRect(
                            color = Color(0xFF4CD97B),
                            topLeft = Offset(exitCenter.x - exitR, exitCenter.y - exitR),
                            size = Size(exitR * 2f, exitR * 2f)
                        )

                        // Hero marker
                        val heroCenter = Offset(mapSnapshot.heroX * scaleX, mapSnapshot.heroZ * scaleY)
                        val heroR = (size.minDimension * 0.018f).coerceAtLeast(5f)
                        drawCircle(
                            color = Color.White,
                            radius = heroR,
                            center = heroCenter
                        )
                        drawCircle(
                            color = Color(0xFFE07A2E),
                            radius = heroR + 2.5f,
                            center = heroCenter,
                            style = Stroke(width = 2.2f)
                        )
                    }
                }

                // Compact legend
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot("Герой", Color.White)
                    LegendDot("Старт", Color(0xFF5AC2E8))
                    LegendDot(if (mapSnapshot.hasKey) "Ключ взят" else "Ключ", Color(0xFFFFD166))
                    LegendDot("Выход", Color(0xFF4CD97B))
                    LegendDot("Дверь вых.", Color(0xFFE63946))
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, RoundedCornerShape(4.dp))
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = AshLinen
        )
    }
}

@Composable
private fun SmallActionChip(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = CharcoalIron,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.75f)),
        modifier = modifier
            .heightIn(min = 30.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(13.dp))
            Spacer(Modifier.size(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = ParchmentInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactDebugSection(
    title: String,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        color = CharcoalIron.copy(alpha = 0.55f),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 26.dp)
                    .clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = BrassBright,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = AshLinen,
                    modifier = Modifier.size(14.dp)
                )
            }
            if (expanded) {
                content()
            }
        }
    }
}

@Composable
private fun DebugIntSlider(
    label: String,
    value: Int,
    range: IntRange,
    step: Int,
    tag: String,
    onChange: (Int) -> Unit
) {
    DebugSliderRow(
        label = label,
        value = value.toFloat(),
        valueRange = range.first.toFloat()..range.last.toFloat(),
        tag = tag,
        onChange = { raw ->
            val snapped = ((((raw - range.first) / step).roundToInt() * step) + range.first)
                .coerceIn(range.first, range.last)
            onChange(snapped)
        }
    )
}

@Composable
private fun DebugSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    tag: String,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = ParchmentInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = BrassBright,
                activeTrackColor = AntiqueBrass,
                inactiveTrackColor = CharcoalIron
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .testTag(tag)
        )
    }
}

@Composable
private fun CatacombPerfDiagCard(
    perfMetrics: PerfMetricsSnapshot?,
    snapshot: Level1DebugSnapshot?,
    onCopy: (String) -> Unit
) {
    var copied by remember { mutableStateOf(false) }
    var copyTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(copyTick) {
        if (copyTick > 0) {
            kotlinx.coroutines.delay(1800L)
            copied = false
        }
    }

    val pm = perfMetrics
    val snap = snapshot
    val diagText = if (pm != null) {
        val stagesSum = pm.prepMs + pm.shadowMs + pm.opaqueMs + pm.actorsMs + pm.transparentMs + pm.fogMs + pm.overlaysMs
        buildString {
            append(
                String.format(
                    Locale.US,
                    "CATA DIAG | FPS=%d (avg=%.1fms, stagesSum=%.1fms p95=%.1fms) | Vis=%d | DC=%d Tri=%d | L=%d\n",
                    pm.fps, pm.frameAvgMs, stagesSum, pm.frameP95Ms, pm.visibleObjects,
                    pm.totalDrawCalls, pm.totalTriangles, pm.activeDynamicLights
                )
            )
            val sumDc = pm.catacombChunkDrawCalls + pm.catacombDynamicObsDrawCalls +
                pm.catacombEnemiesDrawCalls + pm.catacombTorchDrawCalls + pm.catacombPropsDrawCalls +
                pm.catacombChestsDrawCalls + pm.catacombShovelsDrawCalls + pm.catacombHeroDrawCalls +
                pm.catacombProjPartDrawCalls + pm.catacombLootDrawCalls + pm.catacombUiDrawCalls +
                pm.shadowDrawCalls + pm.transparentDrawCalls + pm.fogDrawCalls +
                pm.overlaysDrawCalls + pm.catacombOtherDrawCalls
            val sumTri = pm.catacombChunkTris + pm.catacombDynamicObsTris +
                pm.catacombEnemiesTris + pm.catacombTorchTris + pm.catacombPropsTris +
                pm.catacombChestsTris + pm.catacombShovelsTris + pm.catacombHeroTris +
                pm.catacombProjPartTris + pm.catacombLootTris + pm.catacombUiTris +
                pm.shadowTris + pm.transparentTris + pm.fogTris +
                pm.overlaysTris + pm.catacombOtherTris
            append(
                String.format(
                    Locale.US,
                    "DC/Tri: Chunks=%d/%d(%d) Obs=%d/%d(%d) Enemies=%d/%d(%d) Torch=%d/%d(%d) Props=%d/%d(%d) Chests=%d/%d Shovels=%d/%d Hero=%d/%d Proj/Part=%d/%d Loot=%d/%d UI3D=%d/%d Shadow=%d/%d Trn=%d/%d Fog=%d/%d Ovl=%d/%d Other=%d/%d [Sum=%d/%d]\n",
                    pm.catacombChunkDrawCalls, pm.catacombChunkTris, pm.catacombChunksVisible,
                    pm.catacombDynamicObsDrawCalls, pm.catacombDynamicObsTris, pm.catacombDynamicObsVisible,
                    pm.catacombEnemiesDrawCalls, pm.catacombEnemiesTris, pm.catacombEnemiesVisible,
                    pm.catacombTorchDrawCalls, pm.catacombTorchTris, pm.catacombTorchesVisible,
                    pm.catacombPropsDrawCalls, pm.catacombPropsTris, pm.catacombPropsVisible,
                    pm.catacombChestsDrawCalls, pm.catacombChestsTris,
                    pm.catacombShovelsDrawCalls, pm.catacombShovelsTris,
                    pm.catacombHeroDrawCalls, pm.catacombHeroTris,
                    pm.catacombProjPartDrawCalls, pm.catacombProjPartTris,
                    pm.catacombLootDrawCalls, pm.catacombLootTris,
                    pm.catacombUiDrawCalls, pm.catacombUiTris,
                    pm.shadowDrawCalls, pm.shadowTris,
                    pm.transparentDrawCalls, pm.transparentTris,
                    pm.fogDrawCalls, pm.fogTris,
                    pm.overlaysDrawCalls, pm.overlaysTris,
                    pm.catacombOtherDrawCalls, pm.catacombOtherTris,
                    sumDc, sumTri
                )
            )
            append(
                String.format(
                    Locale.US,
                    "CPU ms: sim=%.2f(%d) ai=%.2f prep=%.2f opq=%.2f act=%.2f sh=%.2f(%d) fog=%.2f trn=%.2f ovl=%.2f\n",
                    pm.simMs, pm.simSteps, snap?.updateEnemiesMs ?: 0f,
                    pm.prepMs, pm.opaqueMs, pm.actorsMs,
                    pm.shadowMs, pm.shadowDrawCalls, pm.fogMs, pm.transparentMs, pm.overlaysMs
                )
            )
            append(
                String.format(
                    Locale.US,
                    "AI: groups active=%d collapsed=%d | stepAi=%d stepPaths=%d | totalEn=%d",
                    snap?.activeGroupsCount ?: 0, snap?.collapsedGroupsCount ?: 0,
                    snap?.lastStepAiUpdates ?: 0, snap?.lastStepPathCalcs ?: 0,
                    snap?.totalEnemies ?: 0
                )
            )
        }
    } else {
        "Ожидание кадра профайлера..."
    }

    Surface(
        color = CharcoalIron.copy(alpha = 0.85f),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, TorchEmber.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("debug_catacomb_diag_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Диагностика Катакомб (Шаг A)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = TorchEmber,
                    fontWeight = FontWeight.Bold
                )
                if (pm != null) {
                    Text(
                        text = if (copied) "Скопировано" else "Копировать",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (copied) PositiveGreen else BrassBright,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                onCopy(diagText)
                                copied = true
                                copyTick++
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                            .testTag("debug_catacomb_diag_copy")
                    )
                }
            }
            if (pm != null) {
                val stagesSum = pm.prepMs + pm.shadowMs + pm.opaqueMs + pm.actorsMs + pm.transparentMs + pm.fogMs + pm.overlaysMs
                val enVisCount = pm.catacombEnemiesVisible.coerceAtLeast(1)
                val dcPerEn = pm.catacombEnemiesDrawCalls.toFloat() / enVisCount
                val triPerEn = pm.catacombEnemiesTris.toFloat() / enVisCount

                Text(
                    text = String.format(
                        Locale.US,
                        "FPS %d (avg %.1fмс, sum=%.1fмс) · Vis %d · DC %d · Tri %d",
                        pm.fps, pm.frameAvgMs, stagesSum, pm.visibleObjects, pm.totalDrawCalls, pm.totalTriangles
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = BrassBright
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Враги (vis=%d): DC/en=%.1f Tri/en=%.1f (Σ %d/%d)",
                        pm.catacombEnemiesVisible, dcPerEn, triPerEn, pm.catacombEnemiesDrawCalls, pm.catacombEnemiesTris
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = TorchEmber
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Чанки %d/%d(%d) · Мебель %d/%d(%d) · Факелы %d/%d(%d)",
                        pm.catacombChunkDrawCalls, pm.catacombChunkTris, pm.catacombChunksVisible,
                        pm.catacombDynamicObsDrawCalls, pm.catacombDynamicObsTris, pm.catacombDynamicObsVisible,
                        pm.catacombTorchDrawCalls, pm.catacombTorchTris, pm.catacombTorchesVisible
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Пропы %d/%d · Сундуки %d/%d · Лопаты %d/%d · Герой %d/%d",
                        pm.catacombPropsDrawCalls, pm.catacombPropsTris,
                        pm.catacombChestsDrawCalls, pm.catacombChestsTris,
                        pm.catacombShovelsDrawCalls, pm.catacombShovelsTris,
                        pm.catacombHeroDrawCalls, pm.catacombHeroTris
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Proj/Part %d/%d · Loot %d/%d · UI3D %d/%d",
                        pm.catacombProjPartDrawCalls, pm.catacombProjPartTris,
                        pm.catacombLootDrawCalls, pm.catacombLootTris,
                        pm.catacombUiDrawCalls, pm.catacombUiTris
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
                val cardSumDc = pm.catacombChunkDrawCalls + pm.catacombDynamicObsDrawCalls +
                    pm.catacombEnemiesDrawCalls + pm.catacombTorchDrawCalls + pm.catacombPropsDrawCalls +
                    pm.catacombChestsDrawCalls + pm.catacombShovelsDrawCalls + pm.catacombHeroDrawCalls +
                    pm.catacombProjPartDrawCalls + pm.catacombLootDrawCalls + pm.catacombUiDrawCalls +
                    pm.shadowDrawCalls + pm.transparentDrawCalls + pm.fogDrawCalls +
                    pm.overlaysDrawCalls + pm.catacombOtherDrawCalls
                Text(
                    text = String.format(
                        Locale.US,
                        "Shadow %d/%d · Trn %d/%d · Fog %d/%d · Ovl %d/%d · Other %d/%d (Σ=%d)",
                        pm.shadowDrawCalls, pm.shadowTris,
                        pm.transparentDrawCalls, pm.transparentTris,
                        pm.fogDrawCalls, pm.fogTris,
                        pm.overlaysDrawCalls, pm.overlaysTris,
                        pm.catacombOtherDrawCalls, pm.catacombOtherTris,
                        cardSumDc
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "CPU мс: сим %.2f(%d) ИИ %.2f преп %.2f · непр %.2f акт %.2f",
                        pm.simMs, pm.simSteps, snap?.updateEnemiesMs ?: 0f,
                        pm.prepMs, pm.opaqueMs, pm.actorsMs
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = ParchmentInk
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "тени %.2f(%d) · туман %.2f · прозр %.2f · оверл %.2f",
                        pm.shadowMs, pm.shadowDrawCalls, pm.fogMs, pm.transparentMs, pm.overlaysMs
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = ParchmentInk
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Группы: акт %d / свёрн %d · AI/шаг %d · пути/шаг %d",
                        snap?.activeGroupsCount ?: 0, snap?.collapsedGroupsCount ?: 0,
                        snap?.lastStepAiUpdates ?: 0, snap?.lastStepPathCalcs ?: 0
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = PositiveGreen
                )
            } else {
                Text(
                    text = "Ожидание данных профайлера...",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
            }
        }
    }
}

@Composable
private fun CemeteryDiagCard(
    snapshot: Level1DebugSnapshot?,
    perfMetrics: PerfMetricsSnapshot?,
    floorNumber: Int,
    seed: Long
) {
    Surface(
        color = CharcoalIron.copy(alpha = 0.85f),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("debug_cemetery_diag_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val isSandbox = snapshot?.isSandbox == true || floorNumber == 0
            Text(
                text = stringResource(if (isSandbox) R.string.debug_sandbox_title else R.string.debug_cemetery_title),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = BrassBright,
                fontWeight = FontWeight.Bold
            )
            if (snapshot != null) {
                val totalSec = snapshot.levelTimerSec.toInt().coerceAtLeast(0)
                val timerText = String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
                Text(
                    text = stringResource(
                        R.string.level1_debug_grid_extended,
                        snapshot.gridWidth, snapshot.gridHeight,
                        snapshot.mapMetersW, snapshot.mapMetersH, snapshot.mapAreaM2
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
                if (!isSandbox) {
                    Text(
                        text = stringResource(
                            R.string.level1_debug_enemies,
                            snapshot.totalHounds, snapshot.houndPacksCount,
                            snapshot.gravediggersCount, snapshot.totalEnemies, snapshot.enemyDensityPer1000m2
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = ParchmentInk
                    )
                    Text(
                        text = stringResource(
                            R.string.level1_debug_objects,
                            snapshot.cratesCount, snapshot.chestsCount,
                            snapshot.graveBlocksCount, snapshot.treesCount
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = AshLinen
                    )
                    Text(
                        text = stringResource(
                            R.string.level1_debug_landmarks,
                            snapshot.cryptCellX, snapshot.cryptCellY,
                            snapshot.storehouseCellX, snapshot.storehouseCellY
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = AshLinen
                    )
                }
                val fpsPart = perfMetrics?.let { "FPS ${it.fps} (${"%.1f".format(Locale.US, it.frameAvgMs)} мс) · " } ?: ""
                Text(
                    text = fpsPart + stringResource(
                        R.string.level1_debug_perf,
                        timerText, snapshot.drawCalls, snapshot.vramMiB
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = TorchEmber
                )
            } else {
                Text(
                    text = stringResource(R.string.level1_debug_seed, seed),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AshLinen
                )
            }
        }
    }
}


