package org.pecha.app.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.pecha.app.core.theme.wb
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon

/*
 * Audio controls without a player: they show state and report taps, and the
 * audio card wires them to Media3. Ported from Flutter `AudioControls` and
 * `AudioProgressBar`, which held a just_audio player.
 */

/** Play / pause. */
@Composable
fun AudioControls(playing: Boolean, onPlayPause: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconButton(onClick = onPlayPause) {
            PhosphorIcon(if (playing) Ph.pauseCircle else Ph.playCircle, contentDescription = null, size = 44.dp)
        }
    }
}

/**
 * A seek bar with the position and length under it. Dragging pauses
 * ([onSeekStart]), seeks while it moves ([onSeek]) and plays again when let
 * go ([onSeekEnd]), as the Flutter bar does. Times are in milliseconds.
 */
@Composable
fun AudioProgressBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (positionMs: Long) -> Unit,
    modifier: Modifier = Modifier,
    onSeekStart: () -> Unit = {},
    onSeekEnd: () -> Unit = {},
) {
    val dark = MaterialTheme.wb.isDark
    val ink = if (dark) Color.White else Color.Black
    var dragging by remember { mutableStateOf(false) }
    val max = (durationMs / 1000).toFloat().takeIf { it > 0 } ?: 1f
    Column(modifier) {
        Slider(
            value = (positionMs / 1000).toFloat().coerceIn(0f, max),
            onValueChange = {
                if (!dragging) {
                    dragging = true
                    onSeekStart()
                }
                onSeek(it.toLong() * 1000)
            },
            onValueChangeFinished = {
                dragging = false
                onSeekEnd()
            },
            valueRange = 0f..max,
            colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = Color.Gray),
            modifier = Modifier.padding(top = 16.dp, start = 8.dp, end = 8.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatAudioDuration(positionMs), Modifier.padding(start = 8.dp))
            Text(formatAudioDuration(durationMs), Modifier.padding(end = 8.dp))
        }
    }
}

/** `m:ss`, minutes not capped at 60 (`75:04`), as Flutter's `_formatDuration`. */
fun formatAudioDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
