package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Calls [onInput] for something the viewer really did: a press on the screen, or a key or remote button going down. It watches
 * without consuming anything. What the player does by itself (showing its controls when an episode starts, say) is not input, so
 * "are you still watching?" can tell an attended session from an unattended one.
 */
internal fun Modifier.observeViewerInput(onInput: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed && !it.previousPressed }) onInput()
            }
        }
    }.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) onInput()
        false
    }
