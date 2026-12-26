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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var expanded by rememberSaveable { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    // Hoisted scroll state & saved offset so collapsing/expanding never resets scroll to top
    val scrollState = rememberScrollState()
    var savedScrollPx by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(scrollState, expanded) {
        if (expanded && savedScrollPx > 0) {
            scrollState.scrollTo(savedScrollPx)
        }
        snapshotFlow { scrollState.value }.collect { v ->
            if (expanded) savedScrollPx = v
        }
    }

    // Persistent collapsible section states
    var secMmPosture by rememberSaveable { mutableStateOf(true) }
    var secMmTraj by rememberSaveable { mutableStateOf(false) }
    var secMmSearch by rememberSaveable { mutableStateOf(false) }
    var secMmGait by rememberSaveable { mutableStateOf(false) }
    var secStep by rememberSaveable { mutableStateOf(false) }
    var secGait by rememberSaveable { mutableStateOf(false) }
    var secDash by rememberSaveable { mutableStateOf(false) }
    var secJump by rememberSaveable { mutableStateOf(false) }
    var secVert by rememberSaveable { mutableStateOf(false) }
    var secArm by rememberSaveable { mutableStateOf(false) }
    var secPackAi by rememberSaveable { mutableStateOf(false) }

    val vertStateText = when {
        !snapshot.heroGrounded -> stringResource(R.string.debug_vert_state_air)
        snapshot.heroOnStairs -> stringResource(R.string.debug_vert_state_stairs)
        else -> stringResource(R.string.debug_vert_state_ground)
    }

    Surface(
        color = ObsidianVoid.copy(alpha = 0.88f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.90f)),
        modifier = modifier
            .widthIn(max = if (isCompactPortrait) 292.dp else 360.dp)
            .testTag("level1_debug_panel")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.BugReport,
                        contentDescription = null,
                        tint = TorchEmber,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.level1_debug_title),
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (isCompactPortrait) 175.dp else 205.dp)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.debug_vert_readout,
                            snapshot.heroY,
                            snapshot.heroVy,
                            snapshot.heroSlopeDeg,
                            vertStateText
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = when {
                            !snapshot.heroGrounded -> TorchEmber
                            snapshot.heroOnStairs -> PositiveGreen
                            else -> AshLinen
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    SpeedGraphCard(
                        samples = snapshot.speedGraphSamples,
                        phases = snapshot.speedGraphPhases,
                        currentSpeedMps = snapshot.heroMoveSpeedMps,
                        currentPhaseCode = snapshot.heroMovePhaseCode
                    )

                    // Locomotion Model Switcher (New Motion Matching vs Preserved Step-Based)
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.75f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("debug_locomotion_mode_switcher")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_locomotion_mode_label).uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = BrassBright,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val mmActive = debugState.motionMatchingEnabled
                                Surface(
                                    onClick = {
                                        secMmPosture = true
                                        onUpdateDebugState(debugState.copy(motionMatchingEnabled = true))
                                    },
                                    color = if (mmActive) AntiqueBrass.copy(alpha = 0.42f) else ObsidianVoid.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(4.dp),
                                    border = BorderStroke(1.dp, if (mmActive) BrassBright else BrassDim.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 28.dp)
                                        .testTag("debug_mode_mm_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                        Text(
                                            text = stringResource(R.string.debug_mode_mm),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5f.sp),
                                            color = if (mmActive) BrassBright else AshLinen,
                                            fontWeight = if (mmActive) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    onClick = {
                                        secStep = true
                                        onUpdateDebugState(debugState.copy(motionMatchingEnabled = false))
                                    },
                                    color = if (!mmActive) AntiqueBrass.copy(alpha = 0.42f) else ObsidianVoid.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(4.dp),
                                    border = BorderStroke(1.dp, if (!mmActive) BrassBright else BrassDim.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 28.dp)
                                        .testTag("debug_mode_step_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                        Text(
                                            text = stringResource(R.string.debug_mode_step),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5f.sp),
                                            color = if (!mmActive) BrassBright else AshLinen,
                                            fontWeight = if (!mmActive) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (snapshot.motionMatchingActive) {
                                Text(
                                    text = stringResource(
                                        R.string.debug_mm_readout,
                                        snapshot.mmClipLabel,
                                        snapshot.mmMatchCost,
                                        snapshot.mmTrajCurvatureDeg
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5f.sp),
                                    color = PositiveGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("debug_mm_readout_text")
                                )
                            }
                        }
                    }

                    // Section 0a: Posture, Torso Limits & Foot-Lock IK
                    CompactDebugSection(
                        title = stringResource(R.string.debug_mm_posture_section),
                        expanded = secMmPosture,
                        tag = "debug_mm_posture_section",
                        onToggle = { secMmPosture = !secMmPosture }
                    ) {
                        DebugToggleRow(
                            label = stringResource(R.string.debug_mm_traj_debug),
                            checked = debugState.mmShowTrajectoryDebug,
                            tag = "debug_toggle_mm_traj_debug",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(mmShowTrajectoryDebug = it)) }
                        )
                        DebugToggleRow(
                            label = stringResource(R.string.debug_mm_foot_lock),
                            checked = debugState.mmFootLockEnabled,
                            tag = "debug_toggle_mm_foot_lock",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(mmFootLockEnabled = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_max_pitch, debugState.mmMaxTorsoPitchDeg),
                            value = debugState.mmMaxTorsoPitchDeg,
                            valueRange = 0.0f..30.0f,
                            tag = "debug_slider_mm_max_pitch",
                            onChange = { onUpdateDebugState(debugState.copy(mmMaxTorsoPitchDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_max_roll, debugState.mmMaxTorsoRollDeg),
                            value = debugState.mmMaxTorsoRollDeg,
                            valueRange = 0.0f..24.0f,
                            tag = "debug_slider_mm_max_roll",
                            onChange = { onUpdateDebugState(debugState.copy(mmMaxTorsoRollDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_max_offset, debugState.mmMaxTorsoOffsetM),
                            value = debugState.mmMaxTorsoOffsetM,
                            valueRange = 0.00f..0.22f,
                            tag = "debug_slider_mm_max_offset",
                            onChange = { onUpdateDebugState(debugState.copy(mmMaxTorsoOffsetM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_pelvis_foot_leash, debugState.mmMaxPelvisFootDistM),
                            value = debugState.mmMaxPelvisFootDistM,
                            valueRange = 0.10f..0.42f,
                            tag = "debug_slider_mm_pelvis_foot_leash",
                            onChange = { onUpdateDebugState(debugState.copy(mmMaxPelvisFootDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_auto_step_dist, debugState.mmAutoStepDistM),
                            value = debugState.mmAutoStepDistM,
                            valueRange = 0.10f..0.42f,
                            tag = "debug_slider_mm_auto_step_dist",
                            onChange = { onUpdateDebugState(debugState.copy(mmAutoStepDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_forward_lean, debugState.mmForwardLeanDeg),
                            value = debugState.mmForwardLeanDeg,
                            valueRange = -8.0f..12.0f,
                            tag = "debug_slider_mm_forward_lean",
                            onChange = { onUpdateDebugState(debugState.copy(mmForwardLeanDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_foot_stretch, debugState.mmFootLockMaxStretchM),
                            value = debugState.mmFootLockMaxStretchM,
                            valueRange = 0.10f..0.50f,
                            tag = "debug_slider_mm_foot_stretch",
                            onChange = { onUpdateDebugState(debugState.copy(mmFootLockMaxStretchM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_foot_contact, debugState.mmFootLockContactThreshold),
                            value = debugState.mmFootLockContactThreshold,
                            valueRange = 0.35f..0.88f,
                            tag = "debug_slider_mm_foot_contact",
                            onChange = { onUpdateDebugState(debugState.copy(mmFootLockContactThreshold = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_bank_lean, debugState.mmBankLeanScale),
                            value = debugState.mmBankLeanScale,
                            valueRange = 0.00f..2.00f,
                            tag = "debug_slider_mm_bank_lean",
                            onChange = { onUpdateDebugState(debugState.copy(mmBankLeanScale = it)) }
                        )
                    }

                    // Section 0b: Trajectory & Turn Physics
                    CompactDebugSection(
                        title = stringResource(R.string.debug_mm_traj_section),
                        expanded = secMmTraj,
                        tag = "debug_mm_traj_section",
                        onToggle = { secMmTraj = !secMmTraj }
                    ) {
                        DebugToggleRow(
                            label = stringResource(R.string.debug_mm_vertical_traj),
                            checked = debugState.mmVerticalTrajEnabled,
                            tag = "debug_toggle_mm_vertical_traj",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(mmVerticalTrajEnabled = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_walk_speed, debugState.mmWalkSpeedMps),
                            value = debugState.mmWalkSpeedMps,
                            valueRange = 0.80f..2.60f,
                            tag = "debug_slider_mm_walk_speed",
                            onChange = {
                                val nextRun = debugState.mmMaxRunSpeedMps.coerceAtLeast(it + 0.25f)
                                onUpdateDebugState(debugState.copy(mmWalkSpeedMps = it, mmMaxRunSpeedMps = nextRun))
                            }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_max_speed, debugState.mmMaxRunSpeedMps),
                            value = debugState.mmMaxRunSpeedMps,
                            valueRange = 1.60f..4.50f,
                            tag = "debug_slider_mm_max_speed",
                            onChange = { onUpdateDebugState(debugState.copy(mmMaxRunSpeedMps = it.coerceAtLeast(debugState.mmWalkSpeedMps + 0.25f))) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_stick_split, debugState.mmWalkRunStickSplit),
                            value = debugState.mmWalkRunStickSplit,
                            valueRange = 0.25f..0.85f,
                            tag = "debug_slider_mm_stick_split",
                            onChange = { onUpdateDebugState(debugState.copy(mmWalkRunStickSplit = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_accel, debugState.mmAccelMps2),
                            value = debugState.mmAccelMps2,
                            valueRange = 4.0f..26.0f,
                            tag = "debug_slider_mm_accel",
                            onChange = { onUpdateDebugState(debugState.copy(mmAccelMps2 = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_decel, debugState.mmDecelMps2),
                            value = debugState.mmDecelMps2,
                            valueRange = 5.0f..30.0f,
                            tag = "debug_slider_mm_decel",
                            onChange = { onUpdateDebugState(debugState.copy(mmDecelMps2 = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_turn_rate, debugState.mmTurnRateDeg),
                            value = debugState.mmTurnRateDeg,
                            valueRange = 180f..900f,
                            tag = "debug_slider_mm_turn_rate",
                            onChange = { onUpdateDebugState(debugState.copy(mmTurnRateDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_traj_horizon, debugState.mmTrajHorizonSec),
                            value = debugState.mmTrajHorizonSec,
                            valueRange = 0.30f..1.20f,
                            tag = "debug_slider_mm_traj_horizon",
                            onChange = { onUpdateDebugState(debugState.copy(mmTrajHorizonSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_vel_damp, debugState.mmVelDampRate),
                            value = debugState.mmVelDampRate,
                            valueRange = 0.5f..8.0f,
                            tag = "debug_slider_mm_vel_damp",
                            onChange = { onUpdateDebugState(debugState.copy(mmVelDampRate = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_yaw_smooth, debugState.mmYawSmoothRate),
                            value = debugState.mmYawSmoothRate,
                            valueRange = 4.0f..28.0f,
                            tag = "debug_slider_mm_yaw_smooth",
                            onChange = { onUpdateDebugState(debugState.copy(mmYawSmoothRate = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_pivot_dot, debugState.mmPivotDotThreshold),
                            value = debugState.mmPivotDotThreshold,
                            valueRange = -0.95f..0.15f,
                            tag = "debug_slider_mm_pivot_dot",
                            onChange = { onUpdateDebugState(debugState.copy(mmPivotDotThreshold = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_pivot_boost, debugState.mmPivotTurnBoost),
                            value = debugState.mmPivotTurnBoost,
                            valueRange = 0.00f..1.20f,
                            tag = "debug_slider_mm_pivot_boost",
                            onChange = { onUpdateDebugState(debugState.copy(mmPivotTurnBoost = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_bank_max, debugState.mmBankMaxDeg),
                            value = debugState.mmBankMaxDeg,
                            valueRange = 0.0f..18.0f,
                            tag = "debug_slider_mm_bank_max",
                            onChange = { onUpdateDebugState(debugState.copy(mmBankMaxDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_bank_smooth, debugState.mmBankSmoothRate),
                            value = debugState.mmBankSmoothRate,
                            valueRange = 3.0f..22.0f,
                            tag = "debug_slider_mm_bank_smooth",
                            onChange = { onUpdateDebugState(debugState.copy(mmBankSmoothRate = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_coast_yaw, debugState.mmCoastYawScale),
                            value = debugState.mmCoastYawScale,
                            valueRange = 0.00f..1.00f,
                            tag = "debug_slider_mm_coast_yaw",
                            onChange = { onUpdateDebugState(debugState.copy(mmCoastYawScale = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_wall_blend, debugState.mmWallVelBlend),
                            value = debugState.mmWallVelBlend,
                            valueRange = 0.00f..1.00f,
                            tag = "debug_slider_mm_wall_blend",
                            onChange = { onUpdateDebugState(debugState.copy(mmWallVelBlend = it)) }
                        )
                    }

                    // Section 0c: Motion Matching Pose Search
                    CompactDebugSection(
                        title = stringResource(R.string.debug_mm_search_section),
                        expanded = secMmSearch,
                        tag = "debug_mm_search_section",
                        onToggle = { secMmSearch = !secMmSearch }
                    ) {
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_traj_weight, debugState.mmTrajWeight),
                            value = debugState.mmTrajWeight,
                            valueRange = 0.20f..2.50f,
                            tag = "debug_slider_mm_traj_weight",
                            onChange = { onUpdateDebugState(debugState.copy(mmTrajWeight = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_pose_weight, debugState.mmPoseWeight),
                            value = debugState.mmPoseWeight,
                            valueRange = 0.10f..2.50f,
                            tag = "debug_slider_mm_pose_weight",
                            onChange = { onUpdateDebugState(debugState.copy(mmPoseWeight = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_cont_bias, debugState.mmContinuingBias),
                            value = debugState.mmContinuingBias,
                            valueRange = 0.00f..0.80f,
                            tag = "debug_slider_mm_cont_bias",
                            onChange = { onUpdateDebugState(debugState.copy(mmContinuingBias = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_same_clip_penalty, debugState.mmSameClipJumpPenalty),
                            value = debugState.mmSameClipJumpPenalty,
                            valueRange = 0.00f..3.50f,
                            tag = "debug_slider_mm_same_clip_penalty",
                            onChange = { onUpdateDebugState(debugState.copy(mmSameClipJumpPenalty = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_search_interval, debugState.mmSearchIntervalSec),
                            value = debugState.mmSearchIntervalSec,
                            valueRange = 0.016f..0.220f,
                            tag = "debug_slider_mm_search_interval",
                            onChange = { onUpdateDebugState(debugState.copy(mmSearchIntervalSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_run_thresh, debugState.mmRunSpeedThresholdMps),
                            value = debugState.mmRunSpeedThresholdMps,
                            valueRange = 1.40f..3.60f,
                            tag = "debug_slider_mm_run_thresh",
                            onChange = { onUpdateDebugState(debugState.copy(mmRunSpeedThresholdMps = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_run_hyst, debugState.mmRunSpeedHystMps),
                            value = debugState.mmRunSpeedHystMps,
                            valueRange = 0.05f..0.75f,
                            tag = "debug_slider_mm_run_hyst",
                            onChange = { onUpdateDebugState(debugState.copy(mmRunSpeedHystMps = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_pivot_cooldown, debugState.mmPivotCooldownSec),
                            value = debugState.mmPivotCooldownSec,
                            valueRange = 0.10f..1.20f,
                            tag = "debug_slider_mm_pivot_cooldown",
                            onChange = { onUpdateDebugState(debugState.copy(mmPivotCooldownSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_half_life, debugState.mmInertialHalfLifeSec),
                            value = debugState.mmInertialHalfLifeSec,
                            valueRange = 0.03f..0.24f,
                            tag = "debug_slider_mm_half_life",
                            onChange = { onUpdateDebugState(debugState.copy(mmInertialHalfLifeSec = it)) }
                        )
                    }

                    // Section 0d: Motion Matching Gait Shaping
                    CompactDebugSection(
                        title = stringResource(R.string.debug_mm_gait_section),
                        expanded = secMmGait,
                        tag = "debug_mm_gait_section",
                        onToggle = { secMmGait = !secMmGait }
                    ) {
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_stride_scale, debugState.mmStrideScale),
                            value = debugState.mmStrideScale,
                            valueRange = 0.55f..1.45f,
                            tag = "debug_slider_mm_stride_scale",
                            onChange = { onUpdateDebugState(debugState.copy(mmStrideScale = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_knee_scale, debugState.mmKneeLiftScale),
                            value = debugState.mmKneeLiftScale,
                            valueRange = 0.55f..1.45f,
                            tag = "debug_slider_mm_knee_scale",
                            onChange = { onUpdateDebugState(debugState.copy(mmKneeLiftScale = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_arm_scale, debugState.mmArmSwingScale),
                            value = debugState.mmArmSwingScale,
                            valueRange = 0.00f..1.70f,
                            tag = "debug_slider_mm_arm_scale",
                            onChange = { onUpdateDebugState(debugState.copy(mmArmSwingScale = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_pelvis_yaw, debugState.mmPelvisYawScale),
                            value = debugState.mmPelvisYawScale,
                            valueRange = 0.00f..1.70f,
                            tag = "debug_slider_mm_pelvis_yaw",
                            onChange = { onUpdateDebugState(debugState.copy(mmPelvisYawScale = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_mm_root_bob, debugState.mmRootBobScale),
                            value = debugState.mmRootBobScale,
                            valueRange = 0.00f..1.70f,
                            tag = "debug_slider_mm_root_bob",
                            onChange = { onUpdateDebugState(debugState.copy(mmRootBobScale = it)) }
                        )
                    }

                    // Section 1: Step-Based Floor Locomotion (Preserved)
                    CompactDebugSection(
                        title = stringResource(R.string.debug_step_section),
                        expanded = secStep,
                        tag = "debug_step_section",
                        onToggle = { secStep = !secStep }
                    ) {
                        DebugToggleRow(
                            label = stringResource(R.string.debug_step_enabled),
                            checked = debugState.stepMoveEnabled,
                            tag = "debug_toggle_step_move",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(stepMoveEnabled = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_step_len, debugState.stepLengthM),
                            value = debugState.stepLengthM,
                            valueRange = 0.30f..1.60f,
                            tag = "debug_slider_step_len",
                            onChange = { onUpdateDebugState(debugState.copy(stepLengthM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_step_dur, debugState.stepDurationSec),
                            value = debugState.stepDurationSec,
                            valueRange = 0.12f..0.60f,
                            tag = "debug_slider_step_dur",
                            onChange = { onUpdateDebugState(debugState.copy(stepDurationSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_step_ripple, debugState.stepRipple),
                            value = debugState.stepRipple,
                            valueRange = 0.00f..0.45f,
                            tag = "debug_slider_step_ripple",
                            onChange = { onUpdateDebugState(debugState.copy(stepRipple = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_step_settle, debugState.stepSettleSec),
                            value = debugState.stepSettleSec,
                            valueRange = 0.06f..0.45f,
                            tag = "debug_slider_step_settle",
                            onChange = { onUpdateDebugState(debugState.copy(stepSettleSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_step_commit, debugState.stepCommitPhase),
                            value = debugState.stepCommitPhase,
                            valueRange = 0.40f..0.95f,
                            tag = "debug_slider_step_commit",
                            onChange = { onUpdateDebugState(debugState.copy(stepCommitPhase = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_stick_start, debugState.stickStartThreshold),
                            value = debugState.stickStartThreshold,
                            valueRange = 0.15f..0.55f,
                            tag = "debug_slider_stick_start",
                            onChange = {
                                val nextStart = it.coerceAtLeast(debugState.stickHoldThreshold + 0.05f)
                                onUpdateDebugState(debugState.copy(stickStartThreshold = nextStart))
                            }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_stick_hold, debugState.stickHoldThreshold),
                            value = debugState.stickHoldThreshold,
                            valueRange = 0.05f..0.35f,
                            tag = "debug_slider_stick_hold",
                            onChange = {
                                val nextHold = it.coerceAtMost(debugState.stickStartThreshold - 0.05f)
                                onUpdateDebugState(debugState.copy(stickHoldThreshold = nextHold))
                            }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_step_turn_deg, debugState.stepTurnRateDeg),
                            value = debugState.stepTurnRateDeg,
                            valueRange = 180f..1080f,
                            tag = "debug_slider_step_turn",
                            onChange = {
                                onUpdateDebugState(
                                    debugState.copy(
                                        stepTurnRateDeg = it,
                                        stepTurnRateRad = Math.toRadians(it.toDouble()).toFloat()
                                    )
                                )
                            }
                        )
                    }

                    // Section 1b: Path-driven Gait, Pose Blend & Camera Follow
                    CompactDebugSection(
                        title = stringResource(R.string.debug_gait_section),
                        expanded = secGait,
                        tag = "debug_gait_section",
                        onToggle = { secGait = !secGait }
                    ) {
                        DebugSliderRow(
                            label = stringResource(R.string.debug_gait_k0, debugState.gaitK0Deg),
                            value = debugState.gaitK0Deg,
                            valueRange = 0f..18f,
                            tag = "debug_slider_gait_k0",
                            onChange = { onUpdateDebugState(debugState.copy(gaitK0Deg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_gait_k1, debugState.gaitK1Deg),
                            value = debugState.gaitK1Deg,
                            valueRange = 25f..80f,
                            tag = "debug_slider_gait_k1",
                            onChange = { onUpdateDebugState(debugState.copy(gaitK1Deg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_gait_bounce, debugState.gaitRootBounceM),
                            value = debugState.gaitRootBounceM,
                            valueRange = 0.000f..0.060f,
                            tag = "debug_slider_gait_bounce",
                            onChange = { onUpdateDebugState(debugState.copy(gaitRootBounceM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_gait_sway, debugState.gaitRootSwayM),
                            value = debugState.gaitRootSwayM,
                            valueRange = 0.000f..0.060f,
                            tag = "debug_slider_gait_sway",
                            onChange = { onUpdateDebugState(debugState.copy(gaitRootSwayM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_gait_pelvis, debugState.gaitPelvisYawDeg),
                            value = debugState.gaitPelvisYawDeg,
                            valueRange = 0f..16f,
                            tag = "debug_slider_gait_pelvis",
                            onChange = { onUpdateDebugState(debugState.copy(gaitPelvisYawDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_gait_arm, debugState.gaitArmSwingDeg),
                            value = debugState.gaitArmSwingDeg,
                            valueRange = 0f..30f,
                            tag = "debug_slider_gait_arm",
                            onChange = { onUpdateDebugState(debugState.copy(gaitArmSwingDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pose_blend, debugState.poseBlendSec),
                            value = debugState.poseBlendSec,
                            valueRange = 0.02f..0.18f,
                            tag = "debug_slider_pose_blend",
                            onChange = { onUpdateDebugState(debugState.copy(poseBlendSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_camera_tau, debugState.cameraFollowTauSec),
                            value = debugState.cameraFollowTauSec,
                            valueRange = 0.04f..0.30f,
                            tag = "debug_slider_camera_tau",
                            onChange = { onUpdateDebugState(debugState.copy(cameraFollowTauSec = it)) }
                        )
                    }

                    // Section 2: 3-Phase Dash (Burst editable, Prep/Recovery & seam speeds read-only)
                    CompactDebugSection(
                        title = stringResource(R.string.debug_dash_section),
                        expanded = secDash,
                        tag = "debug_dash_section",
                        onToggle = { secDash = !secDash }
                    ) {
                        DebugSliderRow(
                            label = stringResource(R.string.debug_dash_burst_dist, debugState.dashBurstDistM),
                            value = debugState.dashBurstDistM,
                            valueRange = 0.60f..4.00f,
                            tag = "debug_slider_dash_burst_dist",
                            onChange = { onUpdateDebugState(debugState.copy(dashBurstDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_dash_burst_sec, debugState.dashBurstSec),
                            value = debugState.dashBurstSec,
                            valueRange = 0.06f..0.50f,
                            tag = "debug_slider_dash_burst_sec",
                            onChange = { onUpdateDebugState(debugState.copy(dashBurstSec = it)) }
                        )
                        DebugReadoutRow(
                            text = stringResource(
                                R.string.debug_dash_computed_prep,
                                debugState.computedDashPrepDistM,
                                debugState.computedDashPrepSec
                            ),
                            tag = "debug_dash_computed_prep"
                        )
                        DebugReadoutRow(
                            text = stringResource(
                                R.string.debug_dash_computed_rec,
                                debugState.computedDashRecoveryDistM,
                                debugState.computedDashRecoverySec
                            ),
                            tag = "debug_dash_computed_rec"
                        )
                        DebugReadoutRow(
                            text = stringResource(
                                R.string.debug_dash_computed_speeds,
                                debugState.computedDashEdgeSpeedMps,
                                debugState.computedDashPeakSpeedMps
                            ),
                            tag = "debug_dash_computed_speeds"
                        )
                    }

                    // Section 3: 3-Phase Jump (Air editable, Prep/Recovery & vAir read-only)
                    CompactDebugSection(
                        title = stringResource(R.string.debug_jump_section),
                        expanded = secJump,
                        tag = "debug_jump_section",
                        onToggle = { secJump = !secJump }
                    ) {
                        DebugToggleRow(
                            label = stringResource(R.string.debug_vert_jump_enabled),
                            checked = debugState.jumpEnabled,
                            tag = "debug_toggle_jump_enabled",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(jumpEnabled = it)) }
                        )
                        DebugToggleRow(
                            label = stringResource(R.string.debug_vert_show_debug),
                            checked = debugState.showVerticalDebug,
                            tag = "debug_toggle_show_vertical_debug",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(showVerticalDebug = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_jump_air_dist, debugState.jumpAirDistM),
                            value = debugState.jumpAirDistM,
                            valueRange = 0.50f..4.00f,
                            tag = "debug_slider_jump_air_dist",
                            onChange = { onUpdateDebugState(debugState.copy(jumpAirDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_vert_jump_vel, debugState.jumpVelocity),
                            value = debugState.jumpVelocity,
                            valueRange = 3f..12f,
                            tag = "debug_slider_jump_velocity",
                            onChange = { onUpdateDebugState(debugState.copy(jumpVelocity = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_vert_gravity, debugState.verticalGravity),
                            value = debugState.verticalGravity,
                            valueRange = 8f..36f,
                            tag = "debug_slider_vertical_gravity",
                            onChange = { onUpdateDebugState(debugState.copy(verticalGravity = it)) }
                        )
                        DebugReadoutRow(
                            text = stringResource(
                                R.string.debug_jump_computed_prep,
                                debugState.computedJumpPrepDistM,
                                debugState.computedJumpPrepSec
                            ),
                            tag = "debug_jump_computed_prep"
                        )
                        DebugReadoutRow(
                            text = stringResource(
                                R.string.debug_jump_computed_rec,
                                debugState.computedJumpRecoveryDistM,
                                debugState.computedJumpRecoverySec
                            ),
                            tag = "debug_jump_computed_rec"
                        )
                        DebugReadoutRow(
                            text = stringResource(
                                R.string.debug_jump_computed_speed,
                                debugState.computedJumpAirSpeedMps
                            ),
                            tag = "debug_jump_computed_speed"
                        )
                    }

                    // Section 4: Stairs, Slopes & Polygon
                    CompactDebugSection(
                        title = stringResource(R.string.debug_vert_section),
                        expanded = secVert,
                        tag = "debug_vert_section",
                        onToggle = { secVert = !secVert }
                    ) {
                        DebugToggleRow(
                            label = stringResource(R.string.debug_vert_dummy_attacks),
                            checked = debugState.dummyAttacksEnabled,
                            tag = "debug_toggle_dummy_attacks",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(dummyAttacksEnabled = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_vert_max_step, debugState.maxStepUpHeightM),
                            value = debugState.maxStepUpHeightM,
                            valueRange = 0.10f..0.75f,
                            tag = "debug_slider_max_step_up",
                            onChange = { onUpdateDebugState(debugState.copy(maxStepUpHeightM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_vert_max_slope, debugState.maxWalkableSlopeDeg),
                            value = debugState.maxWalkableSlopeDeg,
                            valueRange = 15f..60f,
                            tag = "debug_slider_max_walkable_slope",
                            onChange = { onUpdateDebugState(debugState.copy(maxWalkableSlopeDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_vert_stair_snap, debugState.stairSnapDistM),
                            value = debugState.stairSnapDistM,
                            valueRange = 0.10f..0.70f,
                            tag = "debug_slider_stair_snap_dist",
                            onChange = { onUpdateDebugState(debugState.copy(stairSnapDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_vert_step_smooth, debugState.stepSmoothRate),
                            value = debugState.stepSmoothRate,
                            valueRange = 6f..30f,
                            tag = "debug_slider_step_smooth_rate",
                            onChange = { onUpdateDebugState(debugState.copy(stepSmoothRate = it)) }
                        )
                    }

                    // Section 5: Arm Collision Bending
                    CompactDebugSection(
                        title = stringResource(R.string.debug_arm_section),
                        expanded = secArm,
                        tag = "debug_arm_section",
                        onToggle = { secArm = !secArm }
                    ) {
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

                    // Section 6: Distance-based NPC Activation & Wolf PackBrain
                    CompactDebugSection(
                        title = stringResource(R.string.debug_pack_section),
                        expanded = secPackAi,
                        tag = "debug_pack_section",
                        onToggle = { secPackAi = !secPackAi }
                    ) {
                        DebugToggleRow(
                            label = stringResource(R.string.debug_pack_show_overlay),
                            checked = debugState.showPackDebug,
                            tag = "debug_toggle_pack_overlay",
                            onCheckedChange = { onUpdateDebugState(debugState.copy(showPackDebug = it)) }
                        )
                        Text(
                            text = stringResource(
                                R.string.debug_pack_groups_readout,
                                snapshot.activeGroupsCount,
                                snapshot.collapsedGroupsCount
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = BrassBright,
                            modifier = Modifier
                                .padding(vertical = 1.dp)
                                .testTag("debug_pack_groups_readout")
                        )
                        Text(
                            text = stringResource(R.string.debug_pack_update_ms, snapshot.updateEnemiesMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = PositiveGreen,
                            modifier = Modifier
                                .padding(bottom = 2.dp)
                                .testTag("debug_pack_update_ms")
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_grp_activate_r, debugState.groupActivateRadiusM),
                            value = debugState.groupActivateRadiusM,
                            valueRange = 14f..50f,
                            tag = "debug_slider_grp_activate_r",
                            onChange = { onUpdateDebugState(debugState.copy(groupActivateRadiusM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_grp_deactivate_r, debugState.groupDeactivateRadiusM),
                            value = debugState.groupDeactivateRadiusM,
                            valueRange = 20f..70f,
                            tag = "debug_slider_grp_deactivate_r",
                            onChange = { onUpdateDebugState(debugState.copy(groupDeactivateRadiusM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_npc_full_ai_r, debugState.npcFullAiRadiusM),
                            value = debugState.npcFullAiRadiusM,
                            valueRange = 8f..30f,
                            tag = "debug_slider_npc_full_ai_r",
                            onChange = { onUpdateDebugState(debugState.copy(npcFullAiRadiusM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_npc_full_ai_hz, debugState.npcFullAiHz),
                            value = debugState.npcFullAiHz,
                            valueRange = 2f..20f,
                            tag = "debug_slider_npc_full_ai_hz",
                            onChange = { onUpdateDebugState(debugState.copy(npcFullAiHz = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_npc_idle_hz, debugState.npcIdleHz),
                            value = debugState.npcIdleHz,
                            valueRange = 1f..10f,
                            tag = "debug_slider_npc_idle_hz",
                            onChange = { onUpdateDebugState(debugState.copy(npcIdleHz = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_grp_leash_r, debugState.groupLeashRadiusM),
                            value = debugState.groupLeashRadiusM,
                            valueRange = 12f..45f,
                            tag = "debug_slider_grp_leash_r",
                            onChange = { onUpdateDebugState(debugState.copy(groupLeashRadiusM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_grp_leash_sec, debugState.groupLeashTimeoutSec),
                            value = debugState.groupLeashTimeoutSec,
                            valueRange = 2f..15f,
                            tag = "debug_slider_grp_leash_sec",
                            onChange = { onUpdateDebugState(debugState.copy(groupLeashTimeoutSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_spatial_cell_m, debugState.spatialGridCellM),
                            value = debugState.spatialGridCellM,
                            valueRange = 4f..16f,
                            tag = "debug_slider_spatial_cell_m",
                            onChange = { onUpdateDebugState(debugState.copy(spatialGridCellM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_hz, debugState.packDecisionHz),
                            value = debugState.packDecisionHz,
                            valueRange = 1f..12f,
                            tag = "debug_slider_pack_hz",
                            onChange = { onUpdateDebugState(debugState.copy(packDecisionHz = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_alert_sec, debugState.packAlertSec),
                            value = debugState.packAlertSec,
                            valueRange = 0.1f..1.5f,
                            tag = "debug_slider_pack_alert_sec",
                            onChange = { onUpdateDebugState(debugState.copy(packAlertSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_ring_r, debugState.packRingRadiusM),
                            value = debugState.packRingRadiusM,
                            valueRange = 1.6f..4.5f,
                            tag = "debug_slider_pack_ring_r",
                            onChange = { onUpdateDebugState(debugState.copy(packRingRadiusM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_slot_min_r, debugState.packSlotMinRadiusM),
                            value = debugState.packSlotMinRadiusM,
                            valueRange = 1.2f..3.0f,
                            tag = "debug_slider_pack_slot_min_r",
                            onChange = { onUpdateDebugState(debugState.copy(packSlotMinRadiusM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_slot_nudge_deg, debugState.packSlotObstacleAngleDeg),
                            value = debugState.packSlotObstacleAngleDeg,
                            valueRange = 5f..45f,
                            tag = "debug_slider_pack_slot_nudge_deg",
                            onChange = { onUpdateDebugState(debugState.copy(packSlotObstacleAngleDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_slot_reassign, debugState.packSlotReassignSec),
                            value = debugState.packSlotReassignSec,
                            valueRange = 0.3f..4.0f,
                            tag = "debug_slider_pack_slot_reassign",
                            onChange = { onUpdateDebugState(debugState.copy(packSlotReassignSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_pause_min, debugState.packAttackPauseMinSec),
                            value = debugState.packAttackPauseMinSec,
                            valueRange = 0.2f..2.5f,
                            tag = "debug_slider_pack_pause_min",
                            onChange = { onUpdateDebugState(debugState.copy(packAttackPauseMinSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_pause_max, debugState.packAttackPauseMaxSec),
                            value = debugState.packAttackPauseMaxSec,
                            valueRange = 0.4f..3.5f,
                            tag = "debug_slider_pack_pause_max",
                            onChange = { onUpdateDebugState(debugState.copy(packAttackPauseMaxSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_arc_deg, debugState.packArcThresholdDeg),
                            value = debugState.packArcThresholdDeg,
                            valueRange = 15f..100f,
                            tag = "debug_slider_pack_arc_deg",
                            onChange = { onUpdateDebugState(debugState.copy(packArcThresholdDeg = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_brake_gain, debugState.packBrakeGain),
                            value = debugState.packBrakeGain,
                            valueRange = 1f..10f,
                            tag = "debug_slider_pack_brake_gain",
                            onChange = { onUpdateDebugState(debugState.copy(packBrakeGain = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_stop_dist, debugState.packSlotStopDistM),
                            value = debugState.packSlotStopDistM,
                            valueRange = 0.08f..0.60f,
                            tag = "debug_slider_pack_stop_dist",
                            onChange = { onUpdateDebugState(debugState.copy(packSlotStopDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_resume_dist, debugState.packSlotResumeDistM),
                            value = debugState.packSlotResumeDistM,
                            valueRange = 0.20f..1.40f,
                            tag = "debug_slider_pack_resume_dist",
                            onChange = { onUpdateDebugState(debugState.copy(packSlotResumeDistM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_min_sep, debugState.packWolfMinSepM),
                            value = debugState.packWolfMinSepM,
                            valueRange = 0.40f..1.60f,
                            tag = "debug_slider_pack_min_sep",
                            onChange = { onUpdateDebugState(debugState.copy(packWolfMinSepM = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_path_cd, debugState.packPathCooldownSec),
                            value = debugState.packPathCooldownSec,
                            valueRange = 0.15f..1.50f,
                            tag = "debug_slider_pack_path_cd",
                            onChange = { onUpdateDebugState(debugState.copy(packPathCooldownSec = it)) }
                        )
                        DebugSliderRow(
                            label = stringResource(R.string.debug_pack_center_smooth, debugState.packRingCenterSmoothRate),
                            value = debugState.packRingCenterSmoothRate,
                            valueRange = 1f..16f,
                            tag = "debug_slider_pack_center_smooth",
                            onChange = { onUpdateDebugState(debugState.copy(packRingCenterSmoothRate = it)) }
                        )
                    }

                    // Copy config + reset defaults
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val snippet = buildString {
                                    appendLine("motionMatchingEnabled = ${debugState.motionMatchingEnabled},")
                                    appendLine("mmWalkSpeedMps = ${"%.2f".format(debugState.mmWalkSpeedMps)}f,")
                                    appendLine("mmMaxRunSpeedMps = ${"%.2f".format(debugState.mmMaxRunSpeedMps)}f,")
                                    appendLine("mmWalkRunStickSplit = ${"%.2f".format(debugState.mmWalkRunStickSplit)}f,")
                                    appendLine("mmAccelMps2 = ${"%.1f".format(debugState.mmAccelMps2)}f,")
                                    appendLine("mmDecelMps2 = ${"%.1f".format(debugState.mmDecelMps2)}f,")
                                    appendLine("mmTurnRateDeg = ${"%.0f".format(debugState.mmTurnRateDeg)}f,")
                                    appendLine("mmTrajHorizonSec = ${"%.2f".format(debugState.mmTrajHorizonSec)}f,")
                                    appendLine("mmVelDampRate = ${"%.1f".format(debugState.mmVelDampRate)}f,")
                                    appendLine("mmYawSmoothRate = ${"%.1f".format(debugState.mmYawSmoothRate)}f,")
                                    appendLine("mmPivotDotThreshold = ${"%.2f".format(debugState.mmPivotDotThreshold)}f,")
                                    appendLine("mmPivotTurnBoost = ${"%.2f".format(debugState.mmPivotTurnBoost)}f,")
                                    appendLine("mmBankMaxDeg = ${"%.1f".format(debugState.mmBankMaxDeg)}f,")
                                    appendLine("mmBankSmoothRate = ${"%.1f".format(debugState.mmBankSmoothRate)}f,")
                                    appendLine("mmCoastYawScale = ${"%.2f".format(debugState.mmCoastYawScale)}f,")
                                    appendLine("mmWallVelBlend = ${"%.2f".format(debugState.mmWallVelBlend)}f,")
                                    appendLine("mmTrajWeight = ${"%.2f".format(debugState.mmTrajWeight)}f,")
                                    appendLine("mmPoseWeight = ${"%.2f".format(debugState.mmPoseWeight)}f,")
                                    appendLine("mmContinuingBias = ${"%.2f".format(debugState.mmContinuingBias)}f,")
                                    appendLine("mmSameClipJumpPenalty = ${"%.2f".format(debugState.mmSameClipJumpPenalty)}f,")
                                    appendLine("mmSearchIntervalSec = ${"%.3f".format(debugState.mmSearchIntervalSec)}f,")
                                    appendLine("mmRunSpeedThresholdMps = ${"%.2f".format(debugState.mmRunSpeedThresholdMps)}f,")
                                    appendLine("mmRunSpeedHystMps = ${"%.2f".format(debugState.mmRunSpeedHystMps)}f,")
                                    appendLine("mmPivotCooldownSec = ${"%.2f".format(debugState.mmPivotCooldownSec)}f,")
                                    appendLine("mmInertialHalfLifeSec = ${"%.3f".format(debugState.mmInertialHalfLifeSec)}f,")
                                    appendLine("mmFootLockEnabled = ${debugState.mmFootLockEnabled},")
                                    appendLine("mmFootLockMaxStretchM = ${"%.2f".format(debugState.mmFootLockMaxStretchM)}f,")
                                    appendLine("mmFootLockContactThreshold = ${"%.2f".format(debugState.mmFootLockContactThreshold)}f,")
                                    appendLine("mmBankLeanScale = ${"%.2f".format(debugState.mmBankLeanScale)}f,")
                                    appendLine("mmMaxTorsoPitchDeg = ${"%.1f".format(debugState.mmMaxTorsoPitchDeg)}f,")
                                    appendLine("mmMaxTorsoRollDeg = ${"%.1f".format(debugState.mmMaxTorsoRollDeg)}f,")
                                    appendLine("mmMaxTorsoOffsetM = ${"%.2f".format(debugState.mmMaxTorsoOffsetM)}f,")
                                    appendLine("mmMaxPelvisFootDistM = ${"%.2f".format(debugState.mmMaxPelvisFootDistM)}f,")
                                    appendLine("mmAutoStepDistM = ${"%.2f".format(debugState.mmAutoStepDistM)}f,")
                                    appendLine("mmForwardLeanDeg = ${"%.1f".format(debugState.mmForwardLeanDeg)}f,")
                                    appendLine("mmStrideScale = ${"%.2f".format(debugState.mmStrideScale)}f,")
                                    appendLine("mmKneeLiftScale = ${"%.2f".format(debugState.mmKneeLiftScale)}f,")
                                    appendLine("mmArmSwingScale = ${"%.2f".format(debugState.mmArmSwingScale)}f,")
                                    appendLine("mmPelvisYawScale = ${"%.2f".format(debugState.mmPelvisYawScale)}f,")
                                    appendLine("mmRootBobScale = ${"%.2f".format(debugState.mmRootBobScale)}f,")
                                    appendLine("mmVerticalTrajEnabled = ${debugState.mmVerticalTrajEnabled},")
                                    appendLine("mmShowTrajectoryDebug = ${debugState.mmShowTrajectoryDebug},")
                                    appendLine("stepMoveEnabled = ${debugState.stepMoveEnabled},")
                                    appendLine("stepLengthM = ${"%.2f".format(debugState.stepLengthM)}f,")
                                    appendLine("stepDurationSec = ${"%.2f".format(debugState.stepDurationSec)}f,")
                                    appendLine("stepRipple = ${"%.2f".format(debugState.stepRipple)}f,")
                                    appendLine("stepSettleSec = ${"%.2f".format(debugState.stepSettleSec)}f,")
                                    appendLine("stepCommitPhase = ${"%.2f".format(debugState.stepCommitPhase)}f,")
                                    appendLine("stickStartThreshold = ${"%.2f".format(debugState.stickStartThreshold)}f,")
                                    appendLine("stickHoldThreshold = ${"%.2f".format(debugState.stickHoldThreshold)}f,")
                                    appendLine("stepTurnRateDeg = ${"%.0f".format(debugState.stepTurnRateDeg)}f,")
                                    appendLine("gaitK0Deg = ${"%.0f".format(debugState.gaitK0Deg)}f,")
                                    appendLine("gaitK1Deg = ${"%.0f".format(debugState.gaitK1Deg)}f,")
                                    appendLine("gaitRootBounceM = ${"%.3f".format(debugState.gaitRootBounceM)}f,")
                                    appendLine("gaitRootSwayM = ${"%.3f".format(debugState.gaitRootSwayM)}f,")
                                    appendLine("gaitPelvisYawDeg = ${"%.1f".format(debugState.gaitPelvisYawDeg)}f,")
                                    appendLine("gaitArmSwingDeg = ${"%.1f".format(debugState.gaitArmSwingDeg)}f,")
                                    appendLine("poseBlendSec = ${"%.2f".format(debugState.poseBlendSec)}f,")
                                    appendLine("cameraFollowTauSec = ${"%.2f".format(debugState.cameraFollowTauSec)}f,")
                                    appendLine("dashBurstDistM = ${"%.2f".format(debugState.dashBurstDistM)}f,")
                                    appendLine("dashBurstSec = ${"%.2f".format(debugState.dashBurstSec)}f,")
                                    appendLine("jumpEnabled = ${debugState.jumpEnabled},")
                                    appendLine("jumpAirDistM = ${"%.2f".format(debugState.jumpAirDistM)}f,")
                                    appendLine("jumpVelocity = ${"%.1f".format(debugState.jumpVelocity)}f,")
                                    appendLine("verticalGravity = ${"%.1f".format(debugState.verticalGravity)}f,")
                                    appendLine("maxStepUpHeightM = ${"%.2f".format(debugState.maxStepUpHeightM)}f,")
                                    appendLine("maxWalkableSlopeDeg = ${"%.0f".format(debugState.maxWalkableSlopeDeg)}f,")
                                    appendLine("stairSnapDistM = ${"%.2f".format(debugState.stairSnapDistM)}f,")
                                    appendLine("stepSmoothRate = ${"%.1f".format(debugState.stepSmoothRate)}f,")
                                    appendLine("dummyAttacksEnabled = ${debugState.dummyAttacksEnabled},")
                                    appendLine("showVerticalDebug = ${debugState.showVerticalDebug},")
                                    appendLine("armCollisionEnabled = ${debugState.armCollisionEnabled},")
                                    appendLine("armCollisionMarginM = ${"%.2f".format(debugState.armCollisionMarginM)}f,")
                                    appendLine("armMaxElbowBendDeg = ${"%.0f".format(debugState.armMaxElbowBendDeg)}f,")
                                    appendLine("groupActivateRadiusM = ${"%.1f".format(debugState.groupActivateRadiusM)}f,")
                                    appendLine("groupDeactivateRadiusM = ${"%.1f".format(debugState.groupDeactivateRadiusM)}f,")
                                    appendLine("npcFullAiRadiusM = ${"%.1f".format(debugState.npcFullAiRadiusM)}f,")
                                    appendLine("npcFullAiHz = ${"%.1f".format(debugState.npcFullAiHz)}f,")
                                    appendLine("npcIdleHz = ${"%.1f".format(debugState.npcIdleHz)}f,")
                                    appendLine("groupLeashRadiusM = ${"%.1f".format(debugState.groupLeashRadiusM)}f,")
                                    appendLine("groupLeashTimeoutSec = ${"%.1f".format(debugState.groupLeashTimeoutSec)}f,")
                                    appendLine("spatialGridCellM = ${"%.1f".format(debugState.spatialGridCellM)}f,")
                                    appendLine("packDecisionHz = ${"%.1f".format(debugState.packDecisionHz)}f,")
                                    appendLine("packAlertSec = ${"%.2f".format(debugState.packAlertSec)}f,")
                                    appendLine("packRingRadiusM = ${"%.2f".format(debugState.packRingRadiusM)}f,")
                                    appendLine("packSlotMinRadiusM = ${"%.2f".format(debugState.packSlotMinRadiusM)}f,")
                                    appendLine("packSlotObstacleAngleDeg = ${"%.0f".format(debugState.packSlotObstacleAngleDeg)}f,")
                                    appendLine("packSlotReassignSec = ${"%.2f".format(debugState.packSlotReassignSec)}f,")
                                    appendLine("packAttackPauseMinSec = ${"%.2f".format(debugState.packAttackPauseMinSec)}f,")
                                    appendLine("packAttackPauseMaxSec = ${"%.2f".format(debugState.packAttackPauseMaxSec)}f,")
                                    appendLine("packArcThresholdDeg = ${"%.0f".format(debugState.packArcThresholdDeg)}f,")
                                    appendLine("packBrakeGain = ${"%.1f".format(debugState.packBrakeGain)}f,")
                                    appendLine("packSlotStopDistM = ${"%.2f".format(debugState.packSlotStopDistM)}f,")
                                    appendLine("packSlotResumeDistM = ${"%.2f".format(debugState.packSlotResumeDistM)}f,")
                                    appendLine("packWolfMinSepM = ${"%.2f".format(debugState.packWolfMinSepM)}f,")
                                    appendLine("packPathCooldownSec = ${"%.2f".format(debugState.packPathCooldownSec)}f,")
                                    appendLine("packRingCenterSmoothRate = ${"%.1f".format(debugState.packRingCenterSmoothRate)}f,")
                                    append("showPackDebug = ${debugState.showPackDebug}")
                                }
                                cm?.setPrimaryClip(ClipData.newPlainText("LOCOMOTION_CONFIG", snippet))
                                copiedNotice = true
                            },
                            color = CharcoalIron,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, AntiqueBrass),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 32.dp)
                                .testTag("debug_copy_config_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = null,
                                    tint = BrassBright,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (copiedNotice) R.string.debug_config_copied else R.string.debug_copy_config
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (copiedNotice) PositiveGreen else BrassBright,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 3.dp)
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
                                .heightIn(min = 32.dp)
                                .testTag("debug_reset_config_button")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 7.dp)) {
                                Text(
                                    text = stringResource(R.string.debug_reset_config),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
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
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 24.dp)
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
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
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
                .height(22.dp)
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
            .height(26.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = ParchmentInk,
            modifier = Modifier.weight(1f).padding(end = 4.dp),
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
            modifier = Modifier
                .scale(0.68f)
                .testTag(tag)
        )
    }
}

@Composable
private fun DebugReadoutRow(
    text: String,
    tag: String
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
        color = AshLinen,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .testTag(tag)
    )
}
