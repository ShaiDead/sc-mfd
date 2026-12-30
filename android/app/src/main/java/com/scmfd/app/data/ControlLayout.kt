package com.scmfd.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal val appJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

class JsonFileStore(private val dir: File) {
    @Synchronized
    fun read(name: String): String? {
        val f = File(dir, name)
        return if (f.exists()) f.readText(Charsets.UTF_8) else null
    }

    @Synchronized
    fun write(name: String, text: String) {
        dir.mkdirs()
        val target = File(dir, name)
        val tmp = File(dir, name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

@Serializable
data class ControlButton(
    val id: String = UUID.randomUUID().toString(),
    val action: String,
    val label: String = ActionLabels.formatName(action),
    val color: Long = 0xFF4FD1C5,
    val icon: String = "none"
)

@Serializable
data class ControlPage(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val buttons: List<ControlButton> = emptyList()
)

@Serializable
data class ControlLayout(
    val format: String = "scmfd-controls",
    val version: Int = 1,
    val pages: List<ControlPage> = listOf(ControlPage(name = "Page 1")),
    val selectedPageId: String = pages.firstOrNull()?.id ?: ""
) {
    fun selectedPage(): ControlPage = pages.firstOrNull { it.id == selectedPageId } ?: pages.first()

    fun select(id: String): ControlLayout =
        if (pages.any { it.id == id }) copy(selectedPageId = id) else this

    fun updatePage(id: String, change: (ControlPage) -> ControlPage): ControlLayout =
        copy(pages = pages.map { if (it.id == id) change(it) else it })

    fun addPage(name: String): ControlLayout {
        require(pages.size < ControlLayouts.MAX_PAGES) { "Maximum of " + ControlLayouts.MAX_PAGES + " pages reached." }
        val p = ControlPage(name = name.trim().take(32).ifEmpty { "Page " + (pages.size + 1) })
        return copy(pages = pages + p, selectedPageId = p.id)
    }

    fun deletePage(id: String): ControlLayout {
        require(pages.size > 1) { "Keep at least one page." }
        val remaining = pages.filterNot { it.id == id }
        return copy(pages = remaining, selectedPageId = if (selectedPageId == id) remaining.first().id else selectedPageId)
    }

    fun movePage(id: String, delta: Int): ControlLayout {
        val from = pages.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in pages.indices) return this
        val list = pages.toMutableList()
        list.add(to, list.removeAt(from))
        return copy(pages = list)
    }

    fun moveButton(pageId: String, buttonId: String, delta: Int): ControlLayout = updatePage(pageId) { p ->
        val from = p.buttons.indexOfFirst { it.id == buttonId }
        val to = from + delta
        if (from < 0 || to !in p.buttons.indices) p
        else {
            val list = p.buttons.toMutableList()
            list.add(to, list.removeAt(from))
            p.copy(buttons = list)
        }
    }

    fun moveButtonToPage(fromId: String, toId: String, buttonId: String): ControlLayout {
        if (fromId == toId) return this
        val b = pages.firstOrNull { it.id == fromId }?.buttons?.firstOrNull { it.id == buttonId } ?: return this
        val target = pages.firstOrNull { it.id == toId } ?: return this
        require(target.buttons.size < ControlLayouts.MAX_BUTTONS) { "Target page is full." }
        return copy(pages = pages.map {
            when (it.id) {
                fromId -> it.copy(buttons = it.buttons.filterNot { x -> x.id == buttonId })
                toId -> it.copy(buttons = it.buttons + b)
                else -> it
            }
        })
    }
}

object ControlLayouts {
    const val MAX_PAGES = 12
    const val MAX_BUTTONS = 60
    const val MAX_IMPORT_BYTES = 256 * 1024

    val icons = listOf("none", "power", "light", "shield", "rocket", "flight", "door", "person",
        "map", "radar", "star", "warning", "build", "mining", "target", "home")

    fun defaults(): ControlLayout {
        val allowed = DefaultActionCatalog.all.map { it.name }.toSet()
        fun page(name: String, names: List<String>) =
            ControlPage(name = name, buttons = names.filter { it in allowed }.map { ControlButton(action = it) })
        val pages = listOf(
            page("Ship", listOf("v_flightready", "v_toggle_landing_system", "v_lights", "v_vtol_toggle",
                "v_power_toggle_shields", "v_power_toggle_thrusters", "v_power_toggle_weapons", "v_invoke_ping")),
            page("On foot", listOf("mobiglas", "v_starmap", "toggle_flashlight", "toggleEquipHelmet",
                "visor_wipe", "pc_pit_inventory"))
        )
        return ControlLayout(pages = pages, selectedPageId = pages.first().id)
    }

    fun encode(layout: ControlLayout): String {
        val pretty = appJson.encodeToString(layout)
        if (pretty.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) return pretty
        // Keep exports of large valid layouts small enough to import again.
        return compactJson.encodeToString(layout)
    }

    private val compactJson = Json(appJson) { prettyPrint = false }

    fun validate(layout: ControlLayout, allowed: Set<String>): ControlLayout {
        require(layout.format == "scmfd-controls") { "This is not an SC MFD controls layout." }
        require(layout.version == 1) { "Unsupported layout version: " + layout.version }
        require(layout.pages.size in 1..MAX_PAGES) { "A layout must have 1–" + MAX_PAGES + " pages." }
        val ids = mutableSetOf<String>()
        fun id(value: String) {
            require(value.isNotBlank() && value.length <= 100 && ids.add(value)) { "Invalid or duplicate item ID." }
        }
        for (p in layout.pages) {
            id(p.id)
            require(p.name.isNotBlank() && p.name.length <= 32) { "Page names must be 1–32 characters." }
            require(p.buttons.size <= MAX_BUTTONS) { "Too many buttons on page " + p.name }
            for (b in p.buttons) {
                id(b.id)
                require(b.action in allowed) { "Action is not in the allow-list: " + b.action.take(80) }
                require(b.label.isNotBlank() && b.label.length <= 40) { "Button labels must be 1–40 characters." }
                require(b.color in 0xFF000000L..0xFFFFFFFFL) { "Button color must be an opaque color." }
                require(b.icon in icons) { "Unknown button icon: " + b.icon.take(40) }
            }
        }
        return layout.copy(selectedPageId = layout.selectedPage().id)
    }

    fun decode(text: String, allowed: Set<String>): ControlLayout {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "Layout file is too large." }
        return decodeLayout(text, allowed)
    }

    // Local storage is bounded by the same page, button and field limits, but pretty-printed
    // output can exceed the external import limit. Do not discard a layout saved by this app.
    fun decodeSaved(text: String, allowed: Set<String>): ControlLayout = decodeLayout(text, allowed)

    private fun decodeLayout(text: String, allowed: Set<String>): ControlLayout {
        // Require identifying fields rather than accepting an unrelated JSON object as defaults.
        val obj = appJson.parseToJsonElement(text)
        require(obj is kotlinx.serialization.json.JsonObject &&
            obj.containsKey("format") && obj.containsKey("version") && obj.containsKey("pages")) {
            "This is not an SC MFD controls layout."
        }
        return validate(appJson.decodeFromString(ControlLayout.serializer(), text), allowed)
    }
}
