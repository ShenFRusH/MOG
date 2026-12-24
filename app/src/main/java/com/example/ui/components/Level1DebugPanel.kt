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

    val vertStateText = when {
        !snapshot.heroGrounded -> stringResource(R.string.debug_vert_state_air)
        snapshot.heroOnStairs -> stringResource(R.string.debug_vert_state_stairs)
        else -> stringResource(R.string.debug_vert_state_ground)
    }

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
                    // Section 1: Vertical Movement & Polygon Arena
                    Surface(
                        color = CharcoalIron.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .testTag("debug_vert_section")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.debug_vert_section).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrassBright,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(
                                    R.string.debug_vert_readout,
                                    snapshot.heroY,
                                    snapshot.heroVy,
                                    snapshot.heroSlopeDeg,
                                    vertStateText
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    !snapshot.heroGrounded -> TorchEmber
                                    snapshot.heroOnStairs -> PositiveGreen
                                    else -> AshLinen
                                }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_vert_jump_enabled),
                                checked = debugState.jumpEnabled,
                                tag = "debug_toggle_jump_enabled",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(jumpEnabled = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_vert_dummy_attacks),
                                checked = debugState.dummyAttacksEnabled,
                                tag = "debug_toggle_dummy_attacks",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(dummyAttacksEnabled = it)) }
                            )
                            DebugToggleRow(
                                label = stringResource(R.string.debug_vert_show_debug),
                                checked = debugState.showVerticalDebug,
                                tag = "debug_toggle_show_vertical_debug",
                                onCheckedChange = { onUpdateDebugState(debugState.copy(showVerticalDebug = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_vert_gravity, debugState.verticalGravity),
                                value = debugState.verticalGravity,
                                valueRange = 8f..36f,
                                tag = "debug_slider_vertical_gravity",
                                onChange = { onUpdateDebugState(debugState.copy(verticalGravity = it)) }
                            )
                            DebugSliderRow(
                                label = stringResource(R.string.debug_vert_jump_vel, debugState.jumpVelocity),
                                value = debugState.jumpVelocity,
                                valueRange = 3f..12f,
                                tag = "debug_slider_jump_velocity",
                                onChange = { onUpdateDebugState(debugState.copy(jumpVelocity = it)) }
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
                    }

                    // Section 2: Procedural Arm & Elbow Obstacle Collision Bending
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
                                val snippet = buildString {
                                    appendLine("jumpEnabled = ${debugState.jumpEnabled},")
                                    appendLine("verticalGravity = ${"%.1f".format(debugState.verticalGravity)}f,")
                                    appendLine("jumpVelocity = ${"%.1f".format(debugState.jumpVelocity)}f,")
                                    appendLine("maxStepUpHeightM = ${"%.2f".format(debugState.maxStepUpHeightM)}f,")
                                    appendLine("maxWalkableSlopeDeg = ${"%.0f".format(debugState.maxWalkableSlopeDeg)}f,")
                                    appendLine("stairSnapDistM = ${"%.2f".format(debugState.stairSnapDistM)}f,")
                                    appendLine("stepSmoothRate = ${"%.1f".format(debugState.stepSmoothRate)}f,")
                                    appendLine("dummyAttacksEnabled = ${debugState.dummyAttacksEnabled},")
                                    appendLine("showVerticalDebug = ${debugState.showVerticalDebug},")
                                    appendLine("armCollisionEnabled = ${debugState.armCollisionEnabled},")
                                    appendLine("armCollisionMarginM = ${"%.2f".format(debugState.armCollisionMarginM)}f,")
                                    append("armMaxElbowBendDeg = ${"%.0f".format(debugState.armMaxElbowBendDeg)}f")
                                }
                                cm?.setPrimaryClip(ClipData.newPlainText("VERTICAL_CONFIG", snippet))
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
