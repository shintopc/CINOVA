package com.shintopc.cinova.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import java.awt.Canvas

@Composable
fun MpvPlayerSurface(
    modifier: Modifier = Modifier,
    onCanvasReady: (Canvas) -> Unit = {},
) {
    val canvas = remember {
        Canvas().apply {
            background = java.awt.Color.BLACK
        }
    }
    SwingPanel(
        factory = { canvas },
        modifier = modifier,
        update = { onCanvasReady(canvas) },
    )
}