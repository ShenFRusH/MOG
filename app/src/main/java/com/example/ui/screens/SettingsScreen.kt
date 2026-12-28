package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.AppSettingsEntity
import com.example.game.QualityMode
import com.example.model.DevTuningConfig
import com.example.ui.components.GothicPanel
import com.example.ui.components.GothicTopBar
import com.example.ui.components.IronSecondaryButton
import com.example.ui.theme.AntiqueBrass
import com.example.ui.theme.AshLinen
import com.example.ui.theme.BloodCrimson
import com.example.ui.theme.BrassBright
import com.example.ui.theme.CharcoalIron
import com.example.ui.theme.HammeredStone
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsTab {
    CAMERA,
    OTHER
}

@Composable
fun SettingsScreen(
    settings: AppSettingsEntity,
    onUpdateSettings: (AppSettingsEntity) -> Unit,
    onResetProgress: () -> Unit,
    onBack: () -> Unit,
    debugLevel1Enabled: Boolean = false,
    onToggleDebugLevel1: (Boolean) -> Unit = {},
    qualityMode: QualityMode = QualityMode.MAX,
    onUpdateQualityMode: (QualityMode) -> Unit = {},
    availableUpdateVersion: String? = null,
    onOpenUpdate: () -> Unit = {},
    liveCameraPreview: Boolean = false,
    cameraConfig: DevTuningConfig = DevTuningConfig.DEFAULT,
    onUpdateCamera: (DevTuningConfig) -> Unit = {},
    onPersistCamera: () -> Unit = {},
    onResetCamera: () -> Unit = {}
) {
    BackHandler(onBack = onBack)
    var confirmReset by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .let { if (liveCameraPreview) it else it.background(ObsidianVoid) }
    ) {
        val aspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
        val isPortraitViewport = aspect < 0.9f

        if (liveCameraPreview) {
            var activeTab by remember { mutableStateOf(SettingsTab.CAMERA) }
            var expandedSheet by remember { mutableStateOf(false) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .testTag("settings_live_overlay")
            ) {
                // Top floating bar keeping the central 3D viewport completely open
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = ObsidianVoid.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, AntiqueBrass.copy(alpha = 0.8f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 12.dp)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("settings_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = ParchmentInk
                                )
                            }
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = ParchmentInk,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Surface(
                        color = ObsidianVoid.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BrassBright.copy(alpha = 0.8f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("settings_paused_badge")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Pause,
                                contentDescription = null,
                                tint = BrassBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_paused_badge),
                                style = MaterialTheme.typography.labelMedium,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Bottom-docked translucent panel so live camera adjustments remain clearly visible above
                val heightFraction = when {
                    expandedSheet -> 0.78f
                    activeTab == SettingsTab.CAMERA -> 0.44f
                    else -> 0.68f
                }

                Surface(
                    color = ObsidianVoid.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    border = BorderStroke(1.dp, AntiqueBrass.copy(alpha = 0.85f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .fillMaxHeight(heightFraction)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SettingsTabButton(
                                text = stringResource(R.string.settings_tab_camera),
                                selected = activeTab == SettingsTab.CAMERA,
                                onClick = { activeTab = SettingsTab.CAMERA },
                                tag = "settings_tab_camera",
                                modifier = Modifier.weight(1f)
                            )
                            SettingsTabButton(
                                text = stringResource(R.string.settings_tab_other),
                                selected = activeTab == SettingsTab.OTHER,
                                onClick = { activeTab = SettingsTab.OTHER },
                                tag = "settings_tab_other",
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = { expandedSheet = !expandedSheet },
                                color = CharcoalIron,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, AntiqueBrass.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("settings_sheet_height_toggle")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (expandedSheet) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore,
                                        contentDescription = stringResource(
                                            if (expandedSheet) R.string.settings_panel_collapse else R.string.settings_panel_expand
                                        ),
                                        tint = BrassBright,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (activeTab == SettingsTab.CAMERA) {
                                CameraSettingsContent(
                                    config = cameraConfig,
                                    isPortraitViewport = isPortraitViewport,
                                    onUpdate = onUpdateCamera,
                                    onPersist = onPersistCamera,
                                    onReset = onResetCamera,
                                    compact = true
                                )
                            } else {
                                AudioSettingsSection(settings = settings, onUpdateSettings = onUpdateSettings)
                                QualitySettingsSection(qualityMode = qualityMode, onUpdateQualityMode = onUpdateQualityMode)
                                StorageSettingsSection(onRequestReset = { confirmReset = true })
                                DebugSettingsSection(
                                    debugLevel1Enabled = debugLevel1Enabled,
                                    onToggleDebugLevel1 = onToggleDebugLevel1
                                )
                                UpdateSettingsSection(
                                    availableUpdateVersion = availableUpdateVersion,
                                    onOpenUpdate = onOpenUpdate
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp)
                ) {
                    GothicTopBar(title = stringResource(R.string.settings_title), onBack = onBack)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        GothicPanel(modifier = Modifier.fillMaxWidth()) {
                            CameraSettingsContent(
                                config = cameraConfig,
                                isPortraitViewport = isPortraitViewport,
                                onUpdate = onUpdateCamera,
                                onPersist = onPersistCamera,
                                onReset = onResetCamera,
                                compact = false
                            )
                        }
                        AudioSettingsSection(settings = settings, onUpdateSettings = onUpdateSettings)
                        QualitySettingsSection(qualityMode = qualityMode, onUpdateQualityMode = onUpdateQualityMode)
                        StorageSettingsSection(onRequestReset = { confirmReset = true })
                        DebugSettingsSection(
                            debugLevel1Enabled = debugLevel1Enabled,
                            onToggleDebugLevel1 = onToggleDebugLevel1
                        )
                        UpdateSettingsSection(
                            availableUpdateVersion = availableUpdateVersion,
                            onOpenUpdate = onOpenUpdate
                        )
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = HammeredStone,
            titleContentColor = ParchmentInk,
            textContentColor = AshLinen,
            title = { Text(stringResource(R.string.settings_reset_title), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.settings_reset_body), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetProgress()
                    },
                    modifier = Modifier.testTag("settings_confirm_reset")
                ) {
                    Text(stringResource(R.string.action_confirm), color = BloodCrimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text(stringResource(R.string.action_cancel), color = AshLinen)
                }
            }
        )
    }
}

@Composable
private fun SettingsTabButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) BloodCrimson else CharcoalIron,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) BrassBright else AntiqueBrass.copy(alpha = 0.55f)
        ),
        modifier = modifier
            .heightIn(min = 40.dp)
            .testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) BrassBright else ParchmentInk,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CameraSettingsContent(
    config: DevTuningConfig,
    isPortraitViewport: Boolean,
    onUpdate: (DevTuningConfig) -> Unit,
    onPersist: () -> Unit,
    onReset: () -> Unit,
    compact: Boolean
) {
    val activeBadge = stringResource(R.string.settings_camera_active_badge)

    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        if (!compact) {
            Text(
                text = stringResource(R.string.settings_camera_section),
                style = MaterialTheme.typography.titleLarge,
                color = AntiqueBrass
            )
        }
        Text(
            text = stringResource(R.string.settings_camera_hint),
            style = MaterialTheme.typography.bodySmall,
            color = AshLinen
        )

        CameraSliderRow(
            label = stringResource(R.string.settings_camera_zoom),
            valueText = String.format(Locale.US, "%.2f× (%d)", config.cameraZoomFactor, config.cameraZoomUnits),
            value = config.cameraZoomUnits.toFloat(),
            valueRange = 11f..40f,
            onValueChange = { onUpdate(config.copy(cameraZoomUnits = it.roundToInt())) },
            onValueChangeFinished = onPersist,
            tag = "settings_camera_zoom_slider"
        )

        CameraSliderRow(
            label = stringResource(R.string.settings_camera_dist),
            valueText = String.format(Locale.US, "%.1f кл.", config.cameraDistOffset),
            value = config.cameraDistOffset,
            valueRange = 4.0f..18.0f,
            onValueChange = { onUpdate(config.copy(cameraDistOffset = (it * 10f).roundToInt() / 10f)) },
            onValueChangeFinished = onPersist,
            tag = "settings_camera_dist_slider"
        )

        CameraSliderRow(
            label = stringResource(R.string.settings_camera_height),
            valueText = String.format(Locale.US, "%.1f кл.", config.cameraHeight),
            value = config.cameraHeight,
            valueRange = 4.0f..22.0f,
            onValueChange = { onUpdate(config.copy(cameraHeight = (it * 10f).roundToInt() / 10f)) },
            onValueChangeFinished = onPersist,
            tag = "settings_camera_height_slider"
        )

        CameraSliderRow(
            label = buildString {
                append(stringResource(R.string.settings_camera_fov_portrait))
                if (isPortraitViewport) append(" · ").append(activeBadge)
            },
            valueText = "${config.cameraFovPortrait.roundToInt()}°",
            value = config.cameraFovPortrait,
            valueRange = 24f..72f,
            onValueChange = { onUpdate(config.copy(cameraFovPortrait = it.roundToInt().toFloat())) },
            onValueChangeFinished = onPersist,
            highlightLabel = isPortraitViewport,
            tag = "settings_camera_fov_portrait_slider"
        )

        CameraSliderRow(
            label = buildString {
                append(stringResource(R.string.settings_camera_fov_landscape))
                if (!isPortraitViewport) append(" · ").append(activeBadge)
            },
            valueText = "${config.cameraFovLandscape.roundToInt()}°",
            value = config.cameraFovLandscape,
            valueRange = 20f..65f,
            onValueChange = { onUpdate(config.copy(cameraFovLandscape = it.roundToInt().toFloat())) },
            onValueChangeFinished = onPersist,
            highlightLabel = !isPortraitViewport,
            tag = "settings_camera_fov_landscape_slider"
        )

        CameraSliderRow(
            label = stringResource(R.string.settings_camera_smooth),
            valueText = "${config.cameraSmoothUnits} у.е.",
            value = config.cameraSmoothUnits.toFloat(),
            valueRange = 2f..66f,
            onValueChange = { onUpdate(config.copy(cameraSmoothUnits = it.roundToInt())) },
            onValueChangeFinished = onPersist,
            tag = "settings_camera_smooth_slider"
        )

        CameraSliderRow(
            label = stringResource(R.string.settings_camera_shake),
            valueText = "${(config.cameraShakeFactor * 100).roundToInt()}%",
            value = config.cameraShakeUnits.toFloat(),
            valueRange = 0f..50f,
            onValueChange = { onUpdate(config.copy(cameraShakeUnits = it.roundToInt())) },
            onValueChangeFinished = onPersist,
            tag = "settings_camera_shake_slider"
        )

        Spacer(Modifier.height(4.dp))
        IronSecondaryButton(
            text = stringResource(R.string.settings_camera_reset),
            onClick = onReset,
            icon = Icons.Filled.RestartAlt,
            borderColor = AntiqueBrass.copy(alpha = 0.75f),
            modifier = Modifier.fillMaxWidth(),
            tag = "settings_camera_reset_button"
        )
    }
}

@Composable
private fun CameraSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    highlightLabel: Boolean = false,
    tag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (highlightLabel) BrassBright else ParchmentInk,
                fontWeight = if (highlightLabel) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = BrassBright,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = BrassBright,
                activeTrackColor = AntiqueBrass,
                inactiveTrackColor = CharcoalIron
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .testTag(tag)
        )
    }
}

@Composable
private fun AudioSettingsSection(
    settings: AppSettingsEntity,
    onUpdateSettings: (AppSettingsEntity) -> Unit
) {
    GothicPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_audio_section),
            style = MaterialTheme.typography.titleLarge,
            color = AntiqueBrass
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.settings_sfx_toggle), style = MaterialTheme.typography.bodyLarge, color = ParchmentInk)
            Switch(
                checked = settings.sfxEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(sfxEnabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = BrassBright,
                    checkedTrackColor = BloodCrimson,
                    uncheckedThumbColor = AshLinen,
                    uncheckedTrackColor = CharcoalIron
                ),
                modifier = Modifier.testTag("settings_sfx_switch")
            )
        }

        if (settings.sfxEnabled) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.settings_sfx_volume), style = MaterialTheme.typography.bodyMedium, color = AshLinen)
                Text("${(settings.sfxVolume * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = ParchmentInk)
            }
            Slider(
                value = settings.sfxVolume,
                onValueChange = { onUpdateSettings(settings.copy(sfxVolume = it)) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = BrassBright,
                    activeTrackColor = AntiqueBrass,
                    inactiveTrackColor = CharcoalIron
                ),
                modifier = Modifier.testTag("settings_volume_slider")
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.settings_haptics_toggle), style = MaterialTheme.typography.bodyLarge, color = ParchmentInk)
            Switch(
                checked = settings.hapticsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(hapticsEnabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = BrassBright,
                    checkedTrackColor = BloodCrimson,
                    uncheckedThumbColor = AshLinen,
                    uncheckedTrackColor = CharcoalIron
                ),
                modifier = Modifier.testTag("settings_haptics_switch")
            )
        }
    }
}

@Composable
private fun QualitySettingsSection(
    qualityMode: QualityMode,
    onUpdateQualityMode: (QualityMode) -> Unit
) {
    GothicPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_quality_section),
            style = MaterialTheme.typography.titleLarge,
            color = AntiqueBrass
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val options = listOf(
                Triple(QualityMode.MAX, R.string.settings_quality_max, "settings_quality_max"),
                Triple(QualityMode.ECO, R.string.settings_quality_eco, "settings_quality_eco"),
                Triple(QualityMode.AUTO, R.string.settings_quality_auto, "settings_quality_auto")
            )
            for ((mode, labelRes, tag) in options) {
                val selected = qualityMode == mode
                Surface(
                    onClick = { onUpdateQualityMode(mode) },
                    color = if (selected) BloodCrimson else CharcoalIron,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) BrassBright else AntiqueBrass.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(tag)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) BrassBright else ParchmentInk,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                when (qualityMode) {
                    QualityMode.MAX -> R.string.settings_quality_max_hint
                    QualityMode.ECO -> R.string.settings_quality_eco_hint
                    QualityMode.AUTO -> R.string.settings_quality_auto_hint
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = AshLinen
        )
    }
}

@Composable
private fun StorageSettingsSection(
    onRequestReset: () -> Unit
) {
    GothicPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_storage_section),
            style = MaterialTheme.typography.titleLarge,
            color = AntiqueBrass
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.settings_storage_note),
            style = MaterialTheme.typography.bodyMedium,
            color = AshLinen
        )
        Spacer(Modifier.height(14.dp))
        IronSecondaryButton(
            text = stringResource(R.string.settings_reset_button),
            onClick = onRequestReset,
            borderColor = BloodCrimson,
            modifier = Modifier.fillMaxWidth(),
            tag = "settings_reset_button"
        )
    }
}

@Composable
private fun DebugSettingsSection(
    debugLevel1Enabled: Boolean,
    onToggleDebugLevel1: (Boolean) -> Unit
) {
    GothicPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_debug_section),
            style = MaterialTheme.typography.titleLarge,
            color = AntiqueBrass
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.settings_debug_level1_toggle),
                style = MaterialTheme.typography.bodyLarge,
                color = ParchmentInk,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Switch(
                checked = debugLevel1Enabled,
                onCheckedChange = onToggleDebugLevel1,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = BrassBright,
                    checkedTrackColor = BloodCrimson,
                    uncheckedThumbColor = AshLinen,
                    uncheckedTrackColor = CharcoalIron
                ),
                modifier = Modifier.testTag("debug_level1_toggle")
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.settings_debug_level1_hint),
            style = MaterialTheme.typography.bodySmall,
            color = AshLinen
        )
    }
}

@Composable
private fun UpdateSettingsSection(
    availableUpdateVersion: String?,
    onOpenUpdate: () -> Unit
) {
    GothicPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_update_section),
            style = MaterialTheme.typography.titleLarge,
            color = AntiqueBrass
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.settings_update_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodyMedium,
            color = AshLinen
        )
        Spacer(Modifier.height(12.dp))
        val updateBtnLabel = if (availableUpdateVersion != null) {
            stringResource(R.string.settings_update_available, availableUpdateVersion)
        } else {
            stringResource(R.string.settings_update_button)
        }
        IronSecondaryButton(
            text = updateBtnLabel,
            onClick = onOpenUpdate,
            icon = Icons.Filled.Download,
            borderColor = if (availableUpdateVersion != null) BrassBright else AntiqueBrass.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth(),
            tag = "settings_update_button"
        )
    }
}
