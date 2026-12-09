/*
 * SPDX-FileCopyrightText: 2026 NewPipe e.V. <https://newpipe-ev.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package net.newpipe.app.composable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawBehind
import androidx.compose.ui.unit.dp

/**
 * A glassmorphism container that gives content a frosted-glass appearance
 * using a semi-transparent gradient background with a subtle border.
 *
 * @param modifier Modifier applied to the container
 * @param content Content to display inside the glass container
 * @param alpha Opacity of the glass background (0f = fully transparent, 1f = opaque)
 */
@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    alpha: Float = 0.85f,
    content: @Composable () -> Unit
) {
    val glassBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFF1A1A1A).copy(alpha = 0.6f * alpha),
            Color(0xFF2A2A2A).copy(alpha = 0.45f * alpha),
            Color(0xFF1A1A1A).copy(alpha = 0.6f * alpha)
        ),
        start = androidx.compose.ui.graphics.Offset(0f, 0f),
        end = androidx.compose.ui.graphics.Offset(0f, 1f)
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                brush = glassBrush,
                shape = RoundedCornerShape(16.dp)
            )
            .border(
                BorderStroke(1.dp, Color(0x33FFFFFF).copy(alpha = alpha)),
                RoundedCornerShape(16.dp)
            )
            .drawBehind {
                // Inner highlight for top edge sheen
                val highlight = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF4A4A4A).copy(alpha = 0.2f * alpha),
                        Color(0xFF4A4A4A).copy(alpha = 0f)
                    ),
                    start = androidx.compose.ui.graphics.Offset(0f, 0f),
                    end = androidx.compose.ui.graphics.Offset(0f, 40f)
                )
                drawBehind {
                    // This is handled by the gradient above
                }
            }
    ) {
        content()
    }
}

/**
 * A lighter glass container for popups and dialogs.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    alpha: Float = 0.9f,
    content: @Composable () -> Unit
) {
    val glassBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFF1E1E1E).copy(alpha = 0.7f * alpha),
            Color(0xFF2E2E2E).copy(alpha = 0.55f * alpha),
            Color(0xFF1E1E1E).copy(alpha = 0.7f * alpha)
        ),
        start = androidx.compose.ui.graphics.Offset(0f, 0f),
        end = androidx.compose.ui.graphics.Offset(0f, 1f)
    )

    Box(
        modifier = modifier
            .background(
                brush = glassBrush,
                shape = RoundedCornerShape(20.dp)
            )
            .border(
                BorderStroke(1.2.dp, Color(0x44FFFFFF).copy(alpha = alpha)),
                RoundedCornerShape(20.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
