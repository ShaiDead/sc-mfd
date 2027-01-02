package com.scmfd.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.scmfd.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private fun controlIcon(name: String): ImageVector? = when (name) {
    "power" -> Icons.Filled.PowerSettingsNew
    "light" -> Icons.Filled.Lightbulb
    "shield" -> Icons.Filled.Shield
    "rocket" -> Icons.Filled.RocketLaunch
    "flight" -> Icons.Filled.Flight
    "door" -> Icons.Filled.MeetingRoom
    "person" -> Icons.Filled.Person
    "map" -> Icons.Filled.Map
    "radar" -> Icons.Filled.Radar
    "star" -> Icons.Filled.Star
    "warning" -> Icons.Filled.Warning
    "build" -> Icons.Filled.Build
    "mining" -> Icons.Filled.Hardware
    "target" -> Icons.Filled.GpsFixed
    "home" -> Icons.Filled.Home
    else -> null
}

@Composable
fun CustomControlsScreen(state: MfdUiState, vm: MfdViewModel) {
    val layout = state.controlLayout
    val page = layout.selectedPage()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var browseAll by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var pageMenu by remember { mutableStateOf(false) }
    var editButton by remember { mutableStateOf<ControlButton?>(null) }
    var adding by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf<String?>(null) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<ControlLayout?>(null) }

    fun update(change: (ControlLayout) -> ControlLayout) = vm.updateControlLayout(change)

    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val text = ControlLayouts.encode(vm.state.value.controlLayout)
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot open file.")
                        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    }
                }
                vm.showMessage(if (result.isSuccess) "Controls exported." else "Export failed: " + result.exceptionOrNull()?.message)
            }
        }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val allowed = vm.allowedControlActions()
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open file.")
                        val text = input.use {
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            while (true) {
                                val n = it.read(buf)
                                if (n < 0) break
                                require(out.size() + n <= ControlLayouts.MAX_IMPORT_BYTES) { "Layout file is too large." }
                                out.write(buf, 0, n)
                            }
                            out.toString("UTF-8")
                        }
                        ControlLayouts.decode(text, allowed)
                    }
                }
                result.onSuccess { pendingImport = it }
                    .onFailure { vm.showMessage("Import failed: " + (it.message ?: "Invalid JSON").take(140)) }
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (browseAll) {
                Text("All actions", color = HudColors.Accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                SmallAction("My controls") { browseAll = false }
            } else {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    layout.pages.forEach { p ->
                        FilterChip(
                            selected = p.id == page.id,
                            onClick = { update { it.select(p.id) } },
                            label = { Text(p.name, fontSize = 12.sp) }
                        )
                    }
                    SmallAction("+ Page", enabled = layout.pages.size < ControlLayouts.MAX_PAGES) { nameDialog = "add" }
                }
                if (editing) {
                    SmallAction("+ Button", enabled = page.buttons.size < ControlLayouts.MAX_BUTTONS) {
                        adding = true
                        editButton = null
                    }
                    Box {
                        SmallAction("Page") { pageMenu = true }
                        DropdownMenu(expanded = pageMenu, onDismissRequest = { pageMenu = false }) {
                            DropdownMenuItem(text = { Text("Rename page") }, onClick = { pageMenu = false; nameDialog = "rename" })
                            DropdownMenuItem(text = { Text("Move page left") }, enabled = layout.pages.indexOf(page) > 0,
                                onClick = { pageMenu = false; update { it.movePage(page.id, -1) } })
                            DropdownMenuItem(text = { Text("Move page right") }, enabled = layout.pages.indexOf(page) < layout.pages.lastIndex,
                                onClick = { pageMenu = false; update { it.movePage(page.id, 1) } })
                            DropdownMenuItem(text = { Text("Delete page") }, enabled = layout.pages.size > 1,
                                onClick = { pageMenu = false; confirmation = "delete" })
                        }
                    }
                }
                SmallAction(if (editing) "Done" else "Edit") { editing = !editing }
                Box {
                    SmallAction("More") { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Browse all actions") }, onClick = { menu = false; browseAll = true })
                        DropdownMenuItem(text = { Text("Export to file…") }, onClick = { menu = false; exportFile.launch("scmfd-controls.json") })
                        DropdownMenuItem(text = { Text("Share layout…") }, onClick = {
                            menu = false
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "SC MFD controls")
                                    putExtra(Intent.EXTRA_TEXT, ControlLayouts.encode(layout))
                                }
                                context.startActivity(Intent.createChooser(send, "Share SC MFD controls"))
                            }.onFailure { vm.showMessage("Sharing failed. Use Export to file instead.") }
                        })
                        DropdownMenuItem(text = { Text("Import from file…") }, onClick = {
                            menu = false
                            importFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        })
                        DropdownMenuItem(text = { Text("Import pasted JSON…") }, onClick = { menu = false; confirmation = "paste" })
                        DropdownMenuItem(text = { Text("Restore default layout") }, onClick = { menu = false; confirmation = "reset" })
                    }
                }
            }
        }

        if (browseAll) {
            ControlsScreen(state) { a, h -> vm.triggerAction(a, h) }
        } else {
            if (editing) Note("Tap a button to edit it. Use the arrows to reorder. Changes are saved automatically on this phone.")
            if (page.buttons.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { editing = true; editButton = null; adding = true }) { Text("Add your first button") }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (editing) 210.dp else 150.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(page.buttons, key = { it.id }) { b ->
                        val action = state.actions.firstOrNull { it.name == b.action }
                        val color = Color(b.color.toInt())
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(HudColors.Panel2)
                                .border(1.dp, color.copy(alpha = if (action == null) 0.3f else 0.8f), RoundedCornerShape(6.dp))
                        ) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = editing || action != null) {
                                        if (editing) editButton = b
                                        else if (action != null) vm.triggerAction(action.name, if (action.holdable) 1400 else null)
                                    }
                                    .padding(10.dp)
                                    .heightIn(min = 48.dp)
                                    .alpha(if (action == null && !editing) 0.45f else 1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                controlIcon(b.icon)?.let { Icon(it, contentDescription = null, tint = color, modifier = Modifier.size(24.dp)) }
                                Column(Modifier.weight(1f)) {
                                    Text(b.label, color = HudColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    if (editing || action == null) {
                                        Text(if (action == null) b.action + " (unavailable)" else b.action,
                                            color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace,
                                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    } else if (action.holdable && action.name != "v_invoke_ping") {
                                        Text("HOLD 1.4s", color = HudColors.Amber, fontSize = 11.1.sp)
                                    }
                                }
                            }
                            if (editing) {
                                val index = page.buttons.indexOfFirst { it.id == b.id }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    IconButton(enabled = index > 0, onClick = { update { it.moveButton(page.id, b.id, -1) } }) {
                                        Icon(Icons.Filled.ChevronLeft, "Move earlier")
                                    }
                                    IconButton(onClick = {
                                        update { l -> l.updatePage(page.id) { p -> p.copy(buttons = p.buttons.filterNot { it.id == b.id }) } }
                                    }) { Icon(Icons.Filled.Delete, "Remove button", tint = HudColors.Red) }
                                    IconButton(enabled = index < page.buttons.lastIndex, onClick = { update { it.moveButton(page.id, b.id, 1) } }) {
                                        Icon(Icons.Filled.ChevronRight, "Move later")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding || editButton != null) {
        val initial = editButton
        ButtonEditor(
            initial = initial,
            actions = state.actions,
            pages = layout.pages,
            currentPageId = page.id,
            onDismiss = { adding = false; editButton = null },
            onSave = { button, targetPage ->
                val ok = vm.updateControlLayout { l ->
                    if (initial == null) {
                        l.updatePage(targetPage) { p ->
                            require(p.buttons.size < ControlLayouts.MAX_BUTTONS) { "This page is full." }
                            p.copy(buttons = p.buttons + button)
                        }
                    } else {
                        l.updatePage(page.id) { p -> p.copy(buttons = p.buttons.map { if (it.id == initial.id) button else it }) }
                            .moveButtonToPage(page.id, targetPage, button.id)
                    }
                }
                if (ok) { adding = false; editButton = null }
            }
        )
    }

    nameDialog?.let { kind ->
        NameDialog(
            title = if (kind == "add") "Add page" else "Rename page",
            initial = if (kind == "add") "Page " + (layout.pages.size + 1) else page.name,
            maxLength = 32,
            onDismiss = { nameDialog = null },
            onConfirm = { name ->
                val ok = update { if (kind == "add") it.addPage(name) else it.updatePage(page.id) { p -> p.copy(name = name) } }
                if (ok) nameDialog = null
            }
        )
    }

    when (confirmation) {
        "delete", "reset" -> {
            val deleting = confirmation == "delete"
            AlertDialog(
                onDismissRequest = { confirmation = null },
                containerColor = HudColors.Panel,
                title = { Text(if (deleting) "Delete page " + page.name + "?" else "Restore default layout?") },
                text = { Text(if (deleting) "All buttons on this page will be removed." else "Your current custom pages will be replaced.") },
                confirmButton = {
                    TextButton(onClick = {
                        update { if (deleting) it.deletePage(page.id) else ControlLayouts.defaults() }
                        confirmation = null
                    }) { Text(if (deleting) "Delete" else "Restore") }
                },
                dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } }
            )
        }
        "paste" -> {
            var text by remember { mutableStateOf("") }
            var error by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { confirmation = null },
                containerColor = HudColors.Panel,
                title = { Text("Import pasted JSON") },
                text = {
                    Column {
                        OutlinedTextField(value = text, onValueChange = { text = it; error = null },
                            modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp), label = { Text("Shared layout JSON") })
                        error?.let { Text(it, color = HudColors.Red, fontSize = 11.1.sp) }
                    }
                },
                confirmButton = {
                    TextButton(enabled = text.isNotBlank(), onClick = {
                        runCatching { ControlLayouts.decode(text, vm.allowedControlActions()) }
                            .onSuccess { pendingImport = it; confirmation = null }
                            .onFailure { error = (it.message ?: "Invalid JSON").take(180) }
                    }) { Text("Import") }
                },
                dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } }
            )
        }
    }

    pendingImport?.let { imported ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            containerColor = HudColors.Panel,
            title = { Text("Replace current controls?") },
            text = { Text("Import " + imported.pages.size + " page(s) with " + imported.pages.sumOf { it.buttons.size } + " button(s). This replaces your current layout.") },
            confirmButton = {
                TextButton(onClick = {
                    if (vm.updateControlLayout { imported }) vm.showMessage("Controls imported.")
                    pendingImport = null
                }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ButtonEditor(
    initial: ControlButton?,
    actions: List<ActionItem>,
    pages: List<ControlPage>,
    currentPageId: String,
    onDismiss: () -> Unit,
    onSave: (ControlButton, String) -> Unit
) {
    var action by remember { mutableStateOf(initial?.action ?: "") }
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var color by remember { mutableLongStateOf(initial?.color ?: 0xFF4FD1C5) }
    var hex by remember { mutableStateOf(String.format(java.util.Locale.US, "%06X", color and 0xFFFFFF)) }
    var icon by remember { mutableStateOf(initial?.icon ?: "none") }
    var target by remember { mutableStateOf(currentPageId) }
    var picking by remember { mutableStateOf(initial == null) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("ALL") }

    val validHex = Regex("^[0-9a-fA-F]{6}$").matches(hex)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HudColors.Panel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.88f),
        title = { Text(if (picking && initial == null) "Choose an action" else if (initial == null) "Add button" else "Edit button") },
        text = {
            if (picking) {
                val unique = remember(actions) { actions.distinctBy { it.name } }
                val cats = remember(unique) { listOf("ALL") + unique.map { it.category }.distinct().sorted() }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("Search allowed actions") })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        cats.forEach { c ->
                            FilterChip(selected = category == c, onClick = { category = c },
                                label = { Text(if (c == "ALL") "All" else ActionLabels.formatCategory(c), fontSize = 11.1.sp) })
                        }
                    }
                    val filtered = unique.filter {
                        (category == "ALL" || it.category == category) &&
                            (query.isBlank() || it.name.contains(query, true) || ActionLabels.formatName(it.name).contains(query, true))
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 210.dp)) {
                        items(filtered, key = { it.name }) { a ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (label.isBlank() || (action.isNotBlank() && label == ActionLabels.formatName(action).take(40))) {
                                        label = ActionLabels.formatName(a.name).take(40)
                                    }
                                    action = a.name
                                    picking = false
                                }.padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(ActionLabels.formatName(a.name), color = HudColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Text(a.name, color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Action: " + action, fontSize = 12.sp)
                        }
                        OutlinedTextField(value = label, onValueChange = { label = it.take(40) },
                            label = { Text("Button label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        PickerField(
                            label = "Page",
                            selected = pages.firstOrNull { it.id == target }?.name ?: "",
                            options = pages,
                            optionLabel = { it.name },
                            onSelect = { target = it.id },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Column(Modifier.weight(1f).heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Color", color = HudColors.Dim, fontSize = 12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(0xFF4FD1C5, 0xFFF2B84B, 0xFFFF5D5D, 0xFF5FD18B, 0xFF5AA9FF, 0xFFB794F4, 0xFFFF8CC6, 0xFFE8F0F8).forEach { c ->
                                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c.toInt()))
                                    .border(if (c == color) 3.dp else 1.dp, if (c == color) Color.White else HudColors.Line, CircleShape)
                                    .clickable {
                                        color = c
                                        hex = String.format(java.util.Locale.US, "%06X", c and 0xFFFFFF)
                                    })
                            }
                        }
                        OutlinedTextField(
                            value = hex,
                            onValueChange = { v ->
                                hex = v.removePrefix("#").take(6)
                                if (Regex("^[0-9a-fA-F]{6}$").matches(hex)) color = 0xFF000000L or hex.toLong(16)
                            },
                            label = { Text("Custom color (RRGGBB)") },
                            isError = !validHex,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Icon", color = HudColors.Dim, fontSize = 12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ControlLayouts.icons.forEach { name ->
                                FilterChip(
                                    selected = icon == name,
                                    onClick = { icon = name },
                                    label = {
                                        val vector = controlIcon(name)
                                        if (vector != null) Icon(vector, contentDescription = name, modifier = Modifier.size(20.dp))
                                        else Text("None", fontSize = 11.1.sp)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!picking) {
                val allowed = actions.any { it.name == action } || (initial != null && action == initial.action)
                TextButton(
                    enabled = action.isNotBlank() && allowed && label.isNotBlank() && validHex,
                    onClick = {
                        val b = (initial ?: ControlButton(action = action)).copy(
                            action = action, label = label.trim(), color = color, icon = icon)
                        onSave(b, target)
                    }
                ) { Text("Save") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (picking && action.isNotBlank()) picking = false else onDismiss()
            }) { Text(if (picking && action.isNotBlank()) "Back" else "Cancel") }
        }
    )
}
