package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.integrations.LinkableIntegration
import com.nuvio.app.features.integrations.SignInCode
import kotlinx.coroutines.launch

/**
 * Handing a sign-in to another device of the same member with a "sign-in code". It exists because a Fire TV has no keyboard or web
 * view, and a computer cannot show Letterboxd's own sign-in page: the member signs in where it is easy, copies a code, and pastes it
 * where it is needed (the Fire TV shows a page the phone can paste into). Nothing goes through any server.
 */

/** "Copy sign-in code" for a connected integration. [secretNote] says what is in the code, in the member's words. */
@Composable
internal fun SignInCodeCopyRow(
    isTablet: Boolean,
    integration: LinkableIntegration,
    profileId: Int,
    displayName: String,
    secretNote: String,
    enabled: Boolean,
) {
    val clipboard = LocalClipboardManager.current
    var asking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val tokens = MaterialTheme.nuvio
    SettingsNavigationRow(
        title = "Copy sign-in code",
        description = note ?: "Use $displayName on your TV or another computer without signing in again.",
        icon = Icons.Rounded.ContentCopy, enabled = enabled, isTablet = isTablet,
        trailingContent = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = tokens.colors.textMuted) },
        onClick = { asking = true },
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Copy sign-in code?") },
            text = {
                Text(
                    "The code lets another device use your $displayName sign-in. $secretNote Paste it only into BannerTV on your own devices, " +
                        "and don't share it. It stays on the clipboard until you copy something else.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    val payload = integration.exportLink(profileId)
                    if (payload == null) {
                        note = "Not connected."
                    } else {
                        clipboard.setText(AnnotatedString(SignInCode.encode(integration.linkId, payload)))
                        note = "Copied. Paste it into BannerTV on your TV or computer."
                    }
                }) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}

/**
 * "Paste a sign-in code": the other half. Used where the integration's own sign-in cannot run (Letterboxd on a computer). Shows what
 * went wrong in plain words when the code is damaged, for another service, or refused by the site.
 */
@Composable
internal fun SignInCodePasteDialog(
    integration: LinkableIntegration,
    profileId: Int,
    displayName: String,
    onDismiss: () -> Unit,
    onConnected: () -> Unit = {},
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text("Paste a sign-in code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "On a device where you are signed in to $displayName, open BannerTV > Settings > Integrations > $displayName and choose " +
                        "\"Copy sign-in code\". Then paste it here.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = null },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp), placeholder = { Text("BTV1.${integration.linkId}.…") },
                    enabled = !working, maxLines = 6,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !working && text.isNotBlank(),
                onClick = {
                    when (val result = SignInCode.decode(text, expectedLinkId = integration.linkId)) {
                        is SignInCode.Result.Bad -> error = result.reason
                        is SignInCode.Result.Ok -> {
                            working = true
                            scope.launch {
                                val connected = runCatching { integration.importLink(profileId, result.parsed.payload) }.getOrDefault(false)
                                working = false
                                if (connected) { onConnected(); onDismiss() }
                                else error = "$displayName did not accept that sign-in. Sign in again where you copied it from, then copy a new code."
                            }
                        }
                    }
                },
            ) { Text(if (working) "Connecting…" else "Connect") }
        },
        dismissButton = { TextButton(enabled = !working, onClick = onDismiss) { Text("Cancel") } },
    )
}
