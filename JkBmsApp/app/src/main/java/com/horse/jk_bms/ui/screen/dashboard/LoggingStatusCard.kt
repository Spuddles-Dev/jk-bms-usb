package com.horse.jk_bms.ui.screen.dashboard

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.horse.jk_bms.model.LoggingStatus

@Composable
fun LoggingStatusCard(status: LoggingStatus) {
    if (!status.isDegraded) return
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Logging incomplete", color = MaterialTheme.colorScheme.error)
            status.errors.forEach { (kind, message) -> Text("${kind.label}: $message") }
            if (status.droppedBatches > 0) Text("${status.droppedBatches} logging batches were not saved this session.")
            Text("Live monitoring continues. Storage will be retried automatically.")
        }
    }
}
