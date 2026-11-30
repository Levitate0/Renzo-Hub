package app.renzoshiori.client.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.data.model.ContentPreferencesDto
import app.renzoshiori.client.data.network.ServerSettingsApi
import kotlinx.coroutines.launch

/**
 * content-preferences-section.tsx: the caller's own languages and content
 * filters, on the Account screen so every user can reach them (they used to be
 * only on the owner's Server Settings). The server stores only what changed.
 */
@Composable
fun ColumnScope.AccountContentPreferences(snackbar: SnackbarHostState) {
    val app = ShioriRuntime.app
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf<ContentPreferencesDto?>(null) }
    var prefs by remember { mutableStateOf<ContentPreferencesDto?>(null) }
    var languages by remember { mutableStateOf<List<String>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val api = app.network.currentServiceOf<ServerSettingsApi>()
        server = runCatching { api?.contentPreferences() }.getOrNull()
        prefs = server
        languages = runCatching { api?.languages() }.getOrNull() ?: emptyList()
    }

    val current = prefs ?: return
    ContentPreferencesSection(current, { prefs = it }, languages)
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
        RenzoButton(
            text = "Save",
            busy = saving,
            enabled = current != server && !saving,
            onClick = {
                saving = true
                scope.launch {
                    runCatching { app.network.currentServiceOf<ServerSettingsApi>()?.updateContentPreferences(current) }
                        .onSuccess { saved ->
                            server = saved ?: current
                            prefs = server
                            snackbar.showSnackbar("Content preferences saved")
                        }
                        .onFailure { snackbar.showSnackbar(it.apiMessage("Couldn't save content preferences")) }
                    saving = false
                }
            },
        )
    }
}
