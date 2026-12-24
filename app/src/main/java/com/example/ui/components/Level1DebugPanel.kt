package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.Level1RuntimeDebugState
import com.example.model.Level1DebugSnapshot
import com.example.ui.theme.AntiqueBrass
import com.example.ui.theme.AshLinen
import com.example.ui.theme.BrassBright
import com.example.ui.theme.BrassDim
import com.example.ui.theme.CharcoalIron
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.PositiveGreen
import com.example.ui.theme.TorchEmber

@Suppress("UNUSED_PARAMETER")
@Composable
fun Level1DebugPanel(
    snapshot: Level1DebugSnapshot,
    debugState: Level1RuntimeDebugState,
    stressTestStatus: String?,
    isCompactPortrait: Boolean,
    onUpdateDebugState: (Level1RuntimeDebugState) -> Unit,
    onResetDebugState: () -> Unit,
    onRegenerateLevel1: () -> Unit,
    onRunStressTest: () -> Unit,
    soakActive: Boolean = false,
    onToggleSoakTest: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(true) }
    var copiedNotice by remember { mutableStateOf(false) }

    val activeFogY = debugState.effectiveFogPlaneY()
    val inLowMid = activeFogY >= debugState.fogCollisionSliceLowY && activeFogY <= debugState.fogCollisionSliceMidY
    val inMidHigh = activeFogY > debugState.fogCollisionSliceMidY && activeFogY <= debugState.fogCollisionSliceHighY

    Surface(
        color = ObsidianVoid.copy(alpha = 0.86f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.90f)),
        modifier = modifier
            .widthIn(max = if (isCompactPortrait) 256.dp else 304.dp)
            .testTag("level1_debug_panel")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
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
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.level1_debug_title),
                        style = MaterialTheme.typography.labelSmall,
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
                    modifier = Modifier.size(20.dp)
                )
            }

            if (expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (isCompactPortrait) 280.dp else 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Section 1: Ground & Distance Fog
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_fog_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_fog_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_fog_enabled_toggle),
                                checked = debugState.fogGroundEnabled,
                                tag = "debug_toggle_fog_enabled",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(fogGroundEnabled = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_ground_fog_density, debugState.fogGroundDensity),
                                value = debugState.fogGroundDensity,
                                valueRange = 0.00f..2.00f,
                                tag = "debug_slider_ground_fog",
                                onChange = { onUpdateDebugState(debugState.copy(fogGroundDensity = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_max_alpha, debugState.fogGroundMaxAlpha),
                                value = debugState.fogGroundMaxAlpha,
                                valueRange = 0.10f..1.00f,
                                tag = "debug_slider_fog_max_alpha",
                                onChange = { onUpdateDebugState(debugState.copy(fogGroundMaxAlpha = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_ground_fog_height, debugState.fogGroundHeight),
                                value = debugState.fogGroundHeight,
                                valueRange = 0.10f..2.00f,
                                tag = "debug_slider_ground_fog_height",
                                onChange = { onUpdateDebugState(debugState.copy(fogGroundHeight = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(
                                    R.string.debug_fog_layer_frac,
                                    debugState.fogLayerHeightFrac,
                                    activeFogY
                                ),
                                value = debugState.fogLayerHeightFrac,
                                valueRange = 0.05f..1.00f,
                                tag = "debug_slider_fog_layer_frac",
                                onChange = { onUpdateDebugState(debugState.copy(fogLayerHeightFrac = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_dist_fog_density, debugState.distFogDensity),
                                value = debugState.distFogDensity,
                                valueRange = 0.00f..4.00f,
                                tag = "debug_slider_dist_fog",
                                onChange = { onUpdateDebugState(debugState.copy(distFogDensity = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_start_dim, debugState.fogStartDim),
                                value = debugState.fogStartDim,
                                valueRange = 5.0f..60.0f,
                                tag = "debug_slider_fog_start_dim",
                                onChange = {
                                    val nextEnd = maxOf(debugState.fogEndDim, it + 2.0f)
                                    onUpdateDebugState(debugState.copy(fogStartDim = it, fogEndDim = nextEnd))
                                }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_end_dim, debugState.fogEndDim),
                                value = debugState.fogEndDim,
                                valueRange = 10.0f..80.0f,
                                tag = "debug_slider_fog_end_dim",
                                onChange = {
                                    val safeEnd = maxOf(it, debugState.fogStartDim + 2.0f)
                                    onUpdateDebugState(debugState.copy(fogEndDim = safeEnd))
                                }
                            )
                        }
                    }

                    // Section 2: Hero Fog Cutout & Movement Wake Trail
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_hero_fog_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_hero_fog_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_clear_radius, debugState.heroClearRadiusCells),
                                value = debugState.heroClearRadiusCells,
                                valueRange = 0.00f..4.00f,
                                tag = "debug_slider_hero_clear_radius",
                                onChange = { onUpdateDebugState(debugState.copy(heroClearRadiusCells = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_clear_inner_frac, debugState.heroClearInnerFrac),
                                value = debugState.heroClearInnerFrac,
                                valueRange = 0.00f..0.95f,
                                tag = "debug_slider_hero_clear_inner_frac",
                                onChange = { onUpdateDebugState(debugState.copy(heroClearInnerFrac = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_clear_min_vis, debugState.heroClearMinVisibility),
                                value = debugState.heroClearMinVisibility,
                                valueRange = 0.00f..0.80f,
                                tag = "debug_slider_hero_clear_min_vis",
                                onChange = { onUpdateDebugState(debugState.copy(heroClearMinVisibility = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_hero_trail_enabled),
                                checked = debugState.heroTrailEnabled,
                                tag = "debug_toggle_hero_trail",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(heroTrailEnabled = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_trail_radius, debugState.heroTrailRadiusM),
                                value = debugState.heroTrailRadiusM,
                                valueRange = 0.15f..1.50f,
                                tag = "debug_slider_hero_trail_radius",
                                onChange = { onUpdateDebugState(debugState.copy(heroTrailRadiusM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_trail_fade_sec, debugState.heroTrailFadeSec),
                                value = debugState.heroTrailFadeSec,
                                valueRange = 0.30f..8.00f,
                                tag = "debug_slider_hero_trail_fade",
                                onChange = { onUpdateDebugState(debugState.copy(heroTrailFadeSec = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_trail_edge_soft, debugState.heroTrailEdgeSoftnessM),
                                value = debugState.heroTrailEdgeSoftnessM,
                                valueRange = 0.05f..1.50f,
                                tag = "debug_slider_hero_trail_softness",
                                onChange = { onUpdateDebugState(debugState.copy(heroTrailEdgeSoftnessM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_trail_min_vis, debugState.heroTrailMinVisibility),
                                value = debugState.heroTrailMinVisibility,
                                valueRange = 0.00f..0.60f,
                                tag = "debug_slider_hero_trail_min_vis",
                                onChange = { onUpdateDebugState(debugState.copy(heroTrailMinVisibility = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_hero_trail_step, debugState.heroTrailSampleStepM),
                                value = debugState.heroTrailSampleStepM,
                                valueRange = 0.20f..1.00f,
                                tag = "debug_slider_hero_trail_step",
                                onChange = { onUpdateDebugState(debugState.copy(heroTrailSampleStepM = it)) }
                            )
                        }
                    }

                    // Section 3: 3-Slice 3D Object Collision & Soft Cutout
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_fog_collision_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_fog_collision_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when {
                                    inLowMid -> stringResource(
                                        R.string.debug_fog_collision_readout_low_mid,
                                        activeFogY,
                                        debugState.fogCollisionSliceLowY,
                                        debugState.fogCollisionSliceMidY
                                    )
                                    inMidHigh -> stringResource(
                                        R.string.debug_fog_collision_readout_mid_high,
                                        activeFogY,
                                        debugState.fogCollisionSliceMidY,
                                        debugState.fogCollisionSliceHighY
                                    )
                                    else -> stringResource(
                                        R.string.debug_fog_collision_readout_out,
                                        activeFogY,
                                        debugState.fogCollisionSliceLowY,
                                        debugState.fogCollisionSliceHighY
                                    )
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (inLowMid || inMidHigh) PositiveGreen else TorchEmber
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_fog_collision_enabled),
                                checked = debugState.fogCollisionEnabled,
                                tag = "debug_toggle_fog_collision",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(fogCollisionEnabled = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_fog_collision_vis),
                                checked = debugState.fogCollisionVisualize,
                                tag = "debug_toggle_fog_collision_vis",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(fogCollisionVisualize = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_slice_low_y, debugState.fogCollisionSliceLowY),
                                value = debugState.fogCollisionSliceLowY,
                                valueRange = 0.02f..0.75f,
                                tag = "debug_slider_slice_low_y",
                                onChange = { low ->
                                    val mid = maxOf(debugState.fogCollisionSliceMidY, low + 0.05f)
                                    val high = maxOf(debugState.fogCollisionSliceHighY, mid + 0.05f)
                                    onUpdateDebugState(
                                        debugState.copy(
                                            fogCollisionSliceLowY = low,
                                            fogCollisionSliceMidY = mid,
                                            fogCollisionSliceHighY = high
                                        )
                                    )
                                }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_slice_mid_y, debugState.fogCollisionSliceMidY),
                                value = debugState.fogCollisionSliceMidY,
                                valueRange = 0.08f..1.40f,
                                tag = "debug_slider_slice_mid_y",
                                onChange = { midRaw ->
                                    val mid = midRaw.coerceIn(
                                        debugState.fogCollisionSliceLowY + 0.05f,
                                        debugState.fogCollisionSliceHighY - 0.05f
                                    )
                                    onUpdateDebugState(debugState.copy(fogCollisionSliceMidY = mid))
                                }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_slice_high_y, debugState.fogCollisionSliceHighY),
                                value = debugState.fogCollisionSliceHighY,
                                valueRange = 0.25f..2.20f,
                                tag = "debug_slider_slice_high_y",
                                onChange = { high ->
                                    val safeHigh = maxOf(high, debugState.fogCollisionSliceMidY + 0.05f)
                                    onUpdateDebugState(debugState.copy(fogCollisionSliceHighY = safeHigh))
                                }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_cut_fade_width, debugState.fogCutFadeWidthM),
                                value = debugState.fogCutFadeWidthM,
                                valueRange = 0.05f..2.50f,
                                tag = "debug_slider_cut_fade_width",
                                onChange = { onUpdateDebugState(debugState.copy(fogCutFadeWidthM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_cut_inner_offset, debugState.fogCutInnerOffsetM),
                                value = debugState.fogCutInnerOffsetM,
                                valueRange = -0.25f..0.50f,
                                tag = "debug_slider_cut_inner_offset",
                                onChange = { onUpdateDebugState(debugState.copy(fogCutInnerOffsetM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_cut_noise_breakup, debugState.fogCutNoiseBreakup),
                                value = debugState.fogCutNoiseBreakup,
                                valueRange = 0.00f..1.00f,
                                tag = "debug_slider_cut_noise_breakup",
                                onChange = { onUpdateDebugState(debugState.copy(fogCutNoiseBreakup = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_fog_cut_min_vis, debugState.fogCutMinVisibility),
                                value = debugState.fogCutMinVisibility,
                                valueRange = 0.00f..0.80f,
                                tag = "debug_slider_cut_min_vis",
                                onChange = { onUpdateDebugState(debugState.copy(fogCutMinVisibility = it)) }
                            )
                        }
                    }

                    // Section 4: Active Env Torches in FOV (shared single-torch fire calculation)
                    val envTorchesCount = (debugState.maxDynamicLights - 1).coerceIn(0, 7)
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_torch_fov_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_torch_fov_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_max_env_torches_fov, envTorchesCount),
                                value = envTorchesCount.toFloat(),
                                valueRange = 0f..7f,
                                steps = 6,
                                tag = "debug_slider_env_torches_fov",
                                onChange = { raw ->
                                    val clamped = (raw + 0.5f).toInt().coerceIn(0, 7)
                                    onUpdateDebugState(debugState.copy(maxDynamicLights = clamped + 1))
                                }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_env_torch_radius, debugState.envTorchRadiusCells),
                                value = debugState.envTorchRadiusCells,
                                valueRange = 3.0f..12.0f,
                                tag = "debug_slider_env_torch_radius",
                                onChange = { onUpdateDebugState(debugState.copy(envTorchRadiusCells = it)) }
                            )
                        }
                    }

                    // Section 5: Solid Cross-Section Cutaway, Room Fog of War & Wall Light Occlusion
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_cut_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_cut_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(
                                    R.string.debug_cut_readout,
                                    snapshot.activeCutRInner,
                                    snapshot.activeCutROuter,
                                    stringResource(
                                        if (snapshot.insideBuilding) R.string.debug_cut_state_inside
                                        else R.string.debug_cut_state_outside
                                    ),
                                    snapshot.cryptRoofHide,
                                    snapshot.storeRoofHide
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (snapshot.insideBuilding) PositiveGreen else AshLinen
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_cut_enabled_toggle),
                                checked = debugState.cutEnabled,
                                tag = "debug_toggle_cut_enabled",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(cutEnabled = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_room_fog_toggle),
                                checked = debugState.roomFogEnabled,
                                tag = "debug_toggle_room_fog",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(roomFogEnabled = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_torch_wall_occ_toggle),
                                checked = debugState.torchWallOcclusionEnabled,
                                tag = "debug_toggle_torch_wall_occ",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(torchWallOcclusionEnabled = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_show_cut_toggle),
                                checked = debugState.showCutDebug,
                                tag = "debug_toggle_show_cut",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(showCutDebug = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_cone_hero_radius, debugState.cutConeHeroRadiusM),
                                value = debugState.cutConeHeroRadiusM,
                                valueRange = 0.20f..2.50f,
                                tag = "debug_slider_cut_cone_hero_radius",
                                onChange = { onUpdateDebugState(debugState.copy(cutConeHeroRadiusM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_cone_screen_radius, debugState.cutConeScreenRadiusM),
                                value = debugState.cutConeScreenRadiusM,
                                valueRange = 0.50f..12.00f,
                                tag = "debug_slider_cut_cone_screen_radius",
                                onChange = { onUpdateDebugState(debugState.copy(cutConeScreenRadiusM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_cone_inside_scale, debugState.cutConeInsideScale),
                                value = debugState.cutConeInsideScale,
                                valueRange = 1.00f..2.00f,
                                tag = "debug_slider_cut_cone_inside_scale",
                                onChange = { onUpdateDebugState(debugState.copy(cutConeInsideScale = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_cone_rim, debugState.cutConeRimM),
                                value = debugState.cutConeRimM,
                                valueRange = 0.00f..0.30f,
                                tag = "debug_slider_cut_cone_rim",
                                onChange = { onUpdateDebugState(debugState.copy(cutConeRimM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_behind_guard, debugState.cutBehindGuardM),
                                value = debugState.cutBehindGuardM,
                                valueRange = 0.00f..0.80f,
                                tag = "debug_slider_cut_behind_guard",
                                onChange = { onUpdateDebugState(debugState.copy(cutBehindGuardM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_fade_sec, debugState.cutFadeSec),
                                value = debugState.cutFadeSec,
                                valueRange = 0.05f..0.80f,
                                tag = "debug_slider_cut_fade_sec",
                                onChange = { onUpdateDebugState(debugState.copy(cutFadeSec = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_cut_hero_margin, debugState.cutHeroMarginM),
                                value = debugState.cutHeroMarginM,
                                valueRange = 0.00f..0.34f,
                                tag = "debug_slider_cut_hero_margin",
                                onChange = { onUpdateDebugState(debugState.copy(cutHeroMarginM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_roof_fade_sec, debugState.roofFadeSec),
                                value = debugState.roofFadeSec,
                                valueRange = 0.05f..0.80f,
                                tag = "debug_slider_roof_fade_sec",
                                onChange = { onUpdateDebugState(debugState.copy(roofFadeSec = it)) }
                            )
                        }
                    }

                    // Section 6: Procedural Arm & Elbow Obstacle Collision Bending
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_arm_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_arm_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_arm_enabled_toggle),
                                checked = debugState.armCollisionEnabled,
                                tag = "debug_toggle_arm_collision",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(armCollisionEnabled = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_arm_margin, debugState.armCollisionMarginM),
                                value = debugState.armCollisionMarginM,
                                valueRange = 0.05f..0.45f,
                                tag = "debug_slider_arm_margin",
                                onChange = { onUpdateDebugState(debugState.copy(armCollisionMarginM = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_arm_max_elbow, debugState.armMaxElbowBendDeg),
                                value = debugState.armMaxElbowBendDeg,
                                valueRange = 85f..140f,
                                tag = "debug_slider_arm_max_elbow",
                                onChange = { onUpdateDebugState(debugState.copy(armMaxElbowBendDeg = it)) }
                            )
                        }
                    }

                    // Copy config + reset defaults
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("LEVEL1_CONFIG", debugState.toConfigKotlinSnippet()))
                                copiedNotice = true
                            },
                            color = CharcoalIron,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, AntiqueBrass),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("debug_copy_config_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = null,
                                    tint = BrassBright,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (copiedNotice) R.string.debug_config_copied else R.string.debug_copy_config
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (copiedNotice) PositiveGreen else BrassBright,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                copiedNotice = false
                                onResetDebugState()
                            },
                            color = CharcoalIron,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, BrassDim),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("debug_reset_config_button")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                Text(
                                    text = stringResource(R.string.debug_reset_config),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AshLinen,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    tag: String,
    steps: Int = 0,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ParchmentInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = BrassBright,
                activeTrackColor = AntiqueBrass,
                inactiveTrackColor = CharcoalIron
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(tag)
        )
    }
}

@Composable
private fun DebugToggleRow(
    label: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ParchmentInk,
            modifier = Modifier.weight(1f).padding(end = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BrassBright,
                checkedTrackColor = AntiqueBrass.copy(alpha = 0.55f),
                uncheckedThumbColor = AshLinen,
                uncheckedTrackColor = CharcoalIron
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}
