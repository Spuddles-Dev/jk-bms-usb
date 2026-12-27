package com.horse.jk_bms.ui.screen.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.horse.jk_bms.diagnostics.Diagnostics

@Composable
fun DiagnosticsCard() {
    val enabled by Diagnostics.enabled.collectAsState()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Technical diagnostics", modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = Diagnostics::setEnabled,
                    modifier = Modifier.semantics { contentDescription = "Technical diagnostics" })
            }
            Text(if (Diagnostics.remoteConfigured) "Automatically shares technical errors and screen usage with support. " +
                "Battery settings, passwords, serial numbers, and protocol payloads are excluded. " +
                "Reports wait safely while offline." else "Saved on this device. Remote reporting is not configured.")
        }
    }
}
