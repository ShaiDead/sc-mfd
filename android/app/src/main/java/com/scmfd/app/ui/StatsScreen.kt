package com.scmfd.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scmfd.app.data.SessionStats

@Composable
fun StatsScreen(state: MfdUiState, vm: MfdViewModel) {
    val simulated = state.settings.demoMode || state.telemetry.simulatorMode
    val data = if (simulated) state.simulatedStats else state.sessionStats
    var confirmEnd by remember { mutableStateOf(false) }
    var clearHistory by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                HudPanel(title = if (simulated) "Current simulated session" else "Current session", compact = true, modifier = Modifier.fillMaxWidth()) {
                    if (simulated) {
                        Note("Simulated data is shown separately and is not saved to your real session history.")
                        Spacer(Modifier.height(4.dp))
                    }
                    val c = data.current
                    if (c == null) {
                        Note("No active session. A session starts when in-game player telemetry arrives.")
                    } else {
                        Note("Started " + formatDate(c.startedAtMs) + if (c.playerName.isNotBlank()) " · " + c.playerName else "")
                        Spacer(Modifier.height(4.dp))
                        StatsGrid(c)
                        Spacer(Modifier.height(4.dp))
                        Note("Balance decreases: " + formatNumber(c.auecDecreases) + " aUEC · Net: " +
                            formatNumber(c.auecEarned - c.auecDecreases) + " aUEC")
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(enabled = c != null, onClick = { confirmEnd = true }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) { Text("End session", fontSize = 12.sp) }
                }
            }
            item {
                HudPanel(title = "How these values are measured", modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Note("aUEC earned: sum of observed increases in your balance, including rewards, sales and transfers.")
                        Note("Contracts (estimated): the game telemetry has no contract-completion event. An estimate is counted when the tracked contract disappears or changes and your balance increases within 10 seconds. Untracked contracts are not detected, and other income can cause a false match.")
                        Note("Play time: time observed in-game while this app receives telemetry. Loading screens and disconnected periods are excluded.")
                        Note("Deaths: player death events (ACTOR_DEAD). Downed events are not counted as deaths.")
                        Note("Only telemetry received by this phone is counted. A session ends when the game returns to the main menu, you end it, or the app process closes.")
                    }
                }
            }
        }
        HudPanel(
            title = if (simulated) "Simulated history" else "Session history",
            modifier = Modifier.weight(1f).fillMaxHeight(),
            trailing = {
                if (data.history.isNotEmpty()) SmallAction("Clear") { clearHistory = true }
            }
        ) {
            if (data.history.isEmpty()) {
                Note("No previous sessions yet.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val h = data.history
                        Text(
                            "Total of " + h.size + " saved session(s): " + formatNumber(h.sumOf { it.auecEarned }) +
                                " aUEC · " + h.sumOf { it.estimatedContracts } + " estimated contracts · " +
                                formatDuration(h.sumOf { it.playTimeMs }) + " · " + h.sumOf { it.deaths } + " deaths",
                            color = HudColors.Accent, fontSize = 11.1.sp, lineHeight = 15.sp
                        )
                    }
                    items(data.history, key = { it.id }) { s ->
                        Surface(color = HudColors.Panel2, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(formatDate(s.startedAtMs), color = HudColors.Text, fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    SmallAction("Delete") { vm.deleteSessionHistory(s.id, simulated) }
                                }
                                StatsGrid(s)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            containerColor = HudColors.Panel,
            title = { Text("End current session?") },
            text = { Text("This session will be moved to history. The next in-game telemetry starts a new session.") },
            confirmButton = { TextButton(onClick = { vm.endCurrentSession(simulated); confirmEnd = false }) { Text("End session") } },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Cancel") } }
        )
    }
    if (clearHistory) {
        AlertDialog(
            onDismissRequest = { clearHistory = false },
            containerColor = HudColors.Panel,
            title = { Text("Clear session history?") },
            text = { Text("All saved previous sessions in this list will be deleted. The current session is kept.") },
            confirmButton = { TextButton(onClick = { vm.clearSessionHistory(simulated); clearHistory = false }) { Text("Clear", color = HudColors.Red) } },
            dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun StatsGrid(s: SessionStats) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCell("aUEC earned", formatNumber(s.auecEarned), Modifier.weight(1f))
            StatCell("Contracts (estimated)", s.estimatedContracts.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCell("Play time", formatDuration(s.playTimeMs), Modifier.weight(1f))
            StatCell("Deaths", s.deaths.toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = HudColors.Dim, fontSize = 11.1.sp)
        Text(value, color = HudColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}
