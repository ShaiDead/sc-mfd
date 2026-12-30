package com.scmfd.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SmallAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        modifier = Modifier.heightIn(min = 36.dp)
    ) { Text(text, fontSize = 12.sp, maxLines = 1) }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, color = HudColors.Dim, fontSize = 11.1.sp, lineHeight = 15.sp, modifier = modifier)
}

@Composable
internal fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    signed: Boolean = false
) {
    val parsed = com.scmfd.app.data.MiningCalculator.parse(value)
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(20)) },
        label = { Text(label, fontSize = 11.1.sp) },
        singleLine = true,
        isError = value.isNotBlank() && (parsed == null || (!signed && parsed < 0)),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

@Composable
internal fun <T> PickerField(
    label: String,
    selected: String,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    OutlinedButton(onClick = { query = ""; open = true }, modifier = modifier) {
        Column(Modifier.fillMaxWidth()) {
            Text(label, color = HudColors.Dim, fontSize = 11.1.sp)
            Text(selected, color = HudColors.Text, fontSize = 13.sp, maxLines = 2)
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = HudColors.Panel,
            title = { Text(label) },
            text = {
                Column {
                    if (options.size > 8) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it },
                            label = { Text("Search") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                        items(options.filter { query.isBlank() || optionLabel(it).contains(query, ignoreCase = true) }) { o ->
                            TextButton(onClick = { onSelect(o); open = false }, modifier = Modifier.fillMaxWidth()) {
                                Text(optionLabel(o), modifier = Modifier.fillMaxWidth(), color = HudColors.Text)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
        )
    }
}

@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    maxLength: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HudColors.Panel,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.take(maxLength) },
                singleLine = true,
                label = { Text("Name") }
            )
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { onConfirm(value.trim()) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

internal fun formatNumber(n: Number, decimals: Int = 0): String {
    val f = NumberFormat.getNumberInstance(Locale.US)
    f.maximumFractionDigits = decimals
    f.minimumFractionDigits = 0
    return f.format(n)
}

internal fun formatDuration(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%dh %02dm %02ds", sec / 3600, (sec / 60) % 60, sec % 60)
}

internal fun formatDate(ms: Long): String =
    SimpleDateFormat("d MMM yyyy, HH:mm z", java.util.Locale.ENGLISH).format(Date(ms))
