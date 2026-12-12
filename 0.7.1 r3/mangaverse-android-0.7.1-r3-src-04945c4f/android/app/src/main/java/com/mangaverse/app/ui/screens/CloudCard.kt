package com.mangaverse.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.Hairline
import com.mangaverse.app.ui.components.MvGhostButton
import com.mangaverse.app.ui.components.MvPanel
import com.mangaverse.app.ui.components.MvPrimaryButton
import com.mangaverse.app.ui.components.PhaseNotice
import com.mangaverse.app.ui.components.ValueRow
import com.mangaverse.app.ui.theme.MvColors

/**
 * Sign-in and sync controls for the backend. Same panel, type and colours as the rest of Profile:
 * this adds controls, it does not restyle anything.
 */
@Composable
fun CloudCard(state: MangaVerseAppState) {
    var server by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { state.refreshInsecureServerPref() }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val signedIn = state.signedInEmail

    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text("Cloud sync", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Library, reading progress and download records, synced between devices through your own MangaVerse server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            ValueRow(label = "Server", value = state.serverUrl)
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Server address", style = MaterialTheme.typography.bodySmall) },
                placeholder = { Text("http://192.168.1.24:8000/", style = MaterialTheme.typography.bodySmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = fieldColors()
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MvGhostButton(label = "Save address", onClick = { if (server.isNotBlank()) state.updateServerUrl(server) })
            }
            Spacer(Modifier.height(8.dp))
            // Plain http to his own PC is the normal setup, but it has to be a choice he makes, and only for a
            // local address. CleartextPolicy enforces both; this switch is the visible half of it.
            Row(
                Modifier.fillMaxWidth().testTag("allow-insecure-server"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Allow plain-HTTP local server",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Only for an address on your own network, like 192.168.1.24:8000. Off means the app " +
                            "will only talk to an https server.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.allowInsecureServer,
                    onCheckedChange = { state.allowInsecureServer(it) },
                    modifier = Modifier.testTag("allow-insecure-server-switch")
                )
            }
            Spacer(Modifier.height(10.dp))
            Hairline()
            Spacer(Modifier.height(10.dp))

            if (signedIn == null) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Email", style = MaterialTheme.typography.bodySmall) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = fieldColors()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Password (10+ characters)", style = MaterialTheme.typography.bodySmall) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = fieldColors()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MvPrimaryButton(label = if (state.cloudBusy) "Working..." else "Sign in") {
                        if (email.isNotBlank() && password.isNotBlank()) state.signIn(email.trim(), password)
                    }
                    MvGhostButton(label = "Create account") {
                        if (email.isNotBlank() && password.isNotBlank()) state.createAccount(email.trim(), password)
                    }
                }
            } else {
                ValueRow(label = "Signed in as", value = signedIn)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MvPrimaryButton(label = if (state.cloudBusy) "Syncing..." else "Sync now") { state.syncNow() }
                    MvGhostButton(label = "Sign out") { state.signOut() }
                }
            }

            Spacer(Modifier.height(10.dp))
            ValueRow(label = "Last result", value = state.cloudStatus)
            val error = state.cloudError
            if (error != null) {
                Spacer(Modifier.height(4.dp))
                PhaseNotice(text = error, tone = MvColors.Warning)
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MvColors.Gold.copy(alpha = 0.7f),
    unfocusedBorderColor = MvColors.GlassEdgeSoft,
    focusedLabelColor = MvColors.Gold,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    cursorColor = MvColors.Rose
)
