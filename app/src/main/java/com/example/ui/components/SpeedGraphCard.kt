package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.game.MovePhaseKind
import com.example.ui.theme.AshLinen
import com.example.ui.theme.BrassBright
import com.example.ui.theme.BrassDim
import com.example.ui.theme.CharcoalIron
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PositiveGreen
import com.example.ui.theme.TorchEmber

private fun phaseColor(code: Int): Color = when (MovePhaseKind.fromCode(code)) {
    MovePhaseKind.IDLE -> Color(0xFF8F8A82)
    MovePhaseKind.FIRST_STEP -> Color(0xFFE8B84A)
    MovePhaseKind.STEPPING -> PositiveGreen
    MovePhaseKind.SETTLING -> Color(0xFF5AB8D9)
    MovePhaseKind.DASH -> TorchEmber
    MovePhaseKind.JUMP -> Color(0xFFB37CFF)
}

@Composable
private fun phaseLocalizedName(code: Int): String = when (MovePhaseKind.fromCode(code)) {
    MovePhaseKind.IDLE -> stringResource(R.string.debug_phase_idle)
    MovePhaseKind.FIRST_STEP -> stringResource(R.string.debug_phase_first_step)
    MovePhaseKind.STEPPING -> stringResource(R.string.debug_phase_stepping)
    MovePhaseKind.SETTLING -> stringResource(R.string.debug_phase_settling)
    MovePhaseKind.DASH -> stringResource(R.string.debug_phase_dash)
    MovePhaseKind.JUMP -> stringResource(R.string.debug_phase_jump)
}

@Composable
fun SpeedGraphCard(
    samples: List<Float>,
    phases: List<Int>,
    currentSpeedMps: Float,
    currentPhaseCode: Int,
    modifier: Modifier = Modifier
) {
    var peakSpeed = 0.5f
    for (i in samples.indices) {
        val v = samples[i]
        if (v > peakSpeed) peakSpeed = v
    }
    val yScaleMax = (peakSpeed * 1.15f).coerceAtLeast(4.5f)
    val currentColor = phaseColor(currentPhaseCode)
    val currentPhaseText = phaseLocalizedName(currentPhaseCode)

    Surface(
        color = CharcoalIron.copy(alpha = 0.65f),
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, BrassDim.copy(alpha = 0.60f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("debug_speed_graph_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.debug_speed_graph_title, currentSpeedMps, peakSpeed),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = BrassBright,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = currentPhaseText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = currentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(ObsidianVoid.copy(alpha = 0.78f), RoundedCornerShape(3.dp))
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 3.dp, vertical = 3.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    if (w <= 1f || h <= 1f) return@Canvas

                    val gridColor = BrassDim.copy(alpha = 0.25f)
                    drawLine(gridColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)
                    drawLine(gridColor, Offset(0f, h - 1f), Offset(w, h - 1f), strokeWidth = 1f)

                    if (samples.size >= 2 && phases.size == samples.size) {
                        val stepX = w / (samples.size - 1).coerceAtLeast(1)
                        for (i in 0 until samples.size - 1) {
                            val x0 = i * stepX
                            val x1 = (i + 1) * stepX
                            val y0 = h - ((samples[i] / yScaleMax).coerceIn(0f, 1f) * h)
                            val y1 = h - ((samples[i + 1] / yScaleMax).coerceIn(0f, 1f) * h)
                            val segColor = phaseColor(phases[i + 1])
                            drawLine(
                                color = segColor,
                                start = Offset(x0, y0),
                                end = Offset(x1, y1),
                                strokeWidth = 2.2f
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PhaseLegendChip(phaseColor(MovePhaseKind.FIRST_STEP.code), stringResource(R.string.debug_phase_first_step))
                PhaseLegendChip(phaseColor(MovePhaseKind.STEPPING.code), stringResource(R.string.debug_phase_stepping))
                PhaseLegendChip(phaseColor(MovePhaseKind.SETTLING.code), stringResource(R.string.debug_phase_settling))
                PhaseLegendChip(phaseColor(MovePhaseKind.DASH.code), stringResource(R.string.debug_phase_dash))
                PhaseLegendChip(phaseColor(MovePhaseKind.JUMP.code), stringResource(R.string.debug_phase_jump))
            }
        }
    }
}

@Composable
private fun PhaseLegendChip(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
            color = AshLinen,
            maxLines = 1
        )
    }
}
