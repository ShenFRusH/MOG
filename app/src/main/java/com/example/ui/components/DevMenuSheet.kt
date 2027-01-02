package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.CATACOMB_DEFAULT_CONFIG
import com.example.game.CatacombDebugConfig
import com.example.game.Level1RuntimeDebugState
import com.example.model.DevTuningCategory
import com.example.model.DevTuningConfig
import com.example.ui.theme.GreyboxHeroAmber
import com.example.ui.theme.GreyboxOutline
import com.example.ui.theme.GreyboxText
import com.example.ui.theme.GreyboxVoid
import com.example.ui.theme.ObsidianVoid

/**
 * Unified compact developer sheet cleaned of legacy sliders in the UI.
 * Legacy [DevTuningConfig] fields remain untouched in data code for simulation stability.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DevTuningOverlay(
    visible: Boolean,
    config: DevTuningConfig,
    isSandbox: Boolean,
    onUpdate: (DevTuningConfig) -> Unit,
    onResetCategory: (DevTuningCategory) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit,
    catacombConfig: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG,
    catacombSeed: Long = 1L,
    stressTestStatus: String? = null,
    onUpdateCatacombConfig: (CatacombDebugConfig) -> Unit = {},
    onResetCatacombConfig: () -> Unit = {},
    onRegenerateCatacomb: (Long?) -> Unit = {},
    onJumpToLevel2: (Long?) -> Unit = {},
    onShowCatacombMap: () -> Unit = {},
    onRunCatacombStressTest: () -> Unit = {},
    level1DebugState: Level1RuntimeDebugState = Level1RuntimeDebugState(),
    onUpdateLevel1DebugState: (Level1RuntimeDebugState) -> Unit = {},
    floorNumber: Int = 1,
    level1Snapshot: com.example.model.Level1DebugSnapshot? = null,
    perfMetrics: com.example.model.PerfMetricsSnapshot? = null,
    onRegenerateLevel1: (Long?) -> Unit = {},
    onResetLevel1DebugState: () -> Unit = {},
    soakActive: Boolean = false,
    onToggleSoakTest: () -> Unit = {}
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    var halfHeight by remember { mutableStateOf(false) }
    val activeFloorNumber = if (isSandbox) 0 else floorNumber
    val titleRes = when (activeFloorNumber) {
        2 -> R.string.debug_catacomb_title
        0 -> R.string.debug_sandbox_title
        else -> R.string.debug_cemetery_title
    }

    val heightFraction by animateFloatAsState(
        targetValue = if (halfHeight) 0.56f else 0.86f,
        animationSpec = tween(200),
        label = "dev_sheet_height"
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (halfHeight && isSandbox) 0.14f else 0.56f,
        animationSpec = tween(200),
        label = "dev_scrim_alpha"
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(160))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianVoid.copy(alpha = scrimAlpha))
                .statusBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(tween(220)) { it },
                exit = slideOutVertically(tween(180)) { it },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .fillMaxHeight(heightFraction)
                        .testTag("dev_menu_sheet"),
                    color = GreyboxVoid.copy(alpha = 0.96f),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    border = BorderStroke(1.dp, GreyboxHeroAmber.copy(alpha = 0.55f)),
                    shadowElevation = 14.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.titleMedium,
                                color = GreyboxText,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { halfHeight = !halfHeight },
                                modifier = Modifier.testTag("dev_menu_toggle_height")
                            ) {
                                Icon(
                                    imageVector = if (halfHeight) Icons.Filled.UnfoldMore else Icons.Filled.UnfoldLess,
                                    contentDescription = stringResource(R.string.dev_menu_height_cd),
                                    tint = GreyboxText,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("dev_menu_close")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.action_close),
                                    tint = GreyboxText,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = GreyboxOutline, thickness = 1.dp)

                        CatacombUnifiedDebugContent(
                            seed = catacombSeed,
                            catacombConfig = catacombConfig,
                            stressTestStatus = stressTestStatus,
                            maxContentHeightDp = 0,
                            onUpdateConfig = onUpdateCatacombConfig,
                            onResetConfig = onResetCatacombConfig,
                            onRegenerate = { parsedSeed ->
                                onRegenerateCatacomb(parsedSeed)
                            },
                            onRegenerateLevel1 = { parsedSeed ->
                                onRegenerateLevel1(parsedSeed)
                            },
                            onResetLevel1State = onResetLevel1DebugState,
                            onJumpToLevel2 = { parsedSeed ->
                                onJumpToLevel2(parsedSeed)
                                onDismiss()
                            },
                            onShowMap = onShowCatacombMap,
                            onRunStressTest = onRunCatacombStressTest,
                            soakActive = soakActive,
                            onToggleSoakTest = onToggleSoakTest,
                            godMode = config.godMode,
                            onToggleGodMode = { enabled -> onUpdate(config.copy(godMode = enabled)) },
                            level1DebugState = level1DebugState,
                            onUpdateLevel1DebugState = onUpdateLevel1DebugState,
                            floorNumber = activeFloorNumber,
                            perfMetrics = perfMetrics,
                            level1Snapshot = level1Snapshot,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}
