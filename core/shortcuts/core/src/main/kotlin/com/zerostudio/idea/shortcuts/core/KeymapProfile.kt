package com.zerostudio.idea.shortcuts.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class KeymapPreset(val profileId: String) { DEFAULT("default"), VSCODE("vscode"), VIM("vim") }

data class KeymapBinding(val commandId: ShortcutCommandId, val shortcuts: List<Shortcut>)

data class KeymapProfile(
    val id: String,
    val name: String,
    val preset: KeymapPreset? = null,
    val parentProfileId: String? = null,
    val bindings: List<KeymapBinding> = emptyList(),
) {
    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(bindings.map { it.commandId }.distinct().size == bindings.size)
    }

    /** Parent/preset bindings are copied first; explicit entries (including empty lists) override them. */
    fun resolve(base: KeymapProfile? = null): Map<ShortcutCommandId, List<Shortcut>> =
        LinkedHashMap<ShortcutCommandId, List<Shortcut>>().apply {
            base?.bindings?.forEach { put(it.commandId, it.shortcuts) }
            bindings.forEach { put(it.commandId, it.shortcuts) }
        }

    companion object {
        fun default() = KeymapProfiles.DEFAULT
        fun vscode() = KeymapProfiles.VSCODE
        fun vim() = KeymapProfiles.VIM
    }
}

object KeymapProfiles {
    private fun binding(id: String, vararg strokes: ShortcutStroke) =
        KeymapBinding(ShortcutCommandId(id), listOf(Shortcut(strokes.toList(), ShortcutScope.GLOBAL)))

    private fun key(key: ShortcutKey, vararg modifiers: ShortcutModifier) = ShortcutStroke(key, modifiers.toSet())
    private val ctrl = ShortcutModifier.CTRL
    private val shift = ShortcutModifier.SHIFT

    val DEFAULT = KeymapProfile(
        id = "default", name = "Default", preset = KeymapPreset.DEFAULT,
        bindings = listOf(
            binding("file.save", key(ShortcutKey.S, ctrl)),
            binding("edit.undo", key(ShortcutKey.Z, ctrl)),
            binding("edit.redo", key(ShortcutKey.Z, ctrl, shift)),
            binding("edit.copy", key(ShortcutKey.C, ctrl)),
            binding("edit.paste", key(ShortcutKey.V, ctrl)),
            binding("edit.find", key(ShortcutKey.F, ctrl)),
            binding("editor.comment", key(ShortcutKey.K, ctrl), key(ShortcutKey.C, ctrl)),
        ),
    )
    val VSCODE = KeymapProfile(
        id = "vscode", name = "VS Code", preset = KeymapPreset.VSCODE, parentProfileId = "default",
        bindings = listOf(
            binding("editor.comment", key(ShortcutKey.K, ctrl), key(ShortcutKey.C, ctrl)),
            binding("editor.command-palette", key(ShortcutKey.P, ctrl, shift)),
            binding("editor.quick-open", key(ShortcutKey.P, ctrl)),
            binding("editor.format-document", key(ShortcutKey.F, ctrl, shift)),
        ),
    )
    val VIM = KeymapProfile(
        id = "vim", name = "Vim", preset = KeymapPreset.VIM, parentProfileId = "default",
        bindings = listOf(
            KeymapBinding(ShortcutCommandId("file.save"), emptyList()),
            binding("editor.save", key(ShortcutKey.SEMICOLON, shift), key(ShortcutKey.W), key(ShortcutKey.ENTER)),
            binding("editor.command-line", key(ShortcutKey.SEMICOLON, shift)),
            binding("editor.search", key(ShortcutKey.SLASH)),
            binding("editor.next-buffer", key(ShortcutKey.RIGHT_BRACKET), key(ShortcutKey.B)),
            binding("editor.previous-buffer", key(ShortcutKey.LEFT_BRACKET), key(ShortcutKey.B)),
        ),
    )
    val builtIns: List<KeymapProfile> = listOf(DEFAULT, VSCODE, VIM)
}

@Serializable
private data class ProfileDto(
    val schemaVersion: Int = 1,
    val id: String,
    val name: String,
    val preset: String? = null,
    val parentProfileId: String? = null,
    val bindings: List<BindingDto> = emptyList(),
)
@Serializable
private data class BindingDto(val commandId: String, val shortcuts: List<ShortcutDto>)
@Serializable
private data class ShortcutDto(val strokes: List<StrokeDto>, val scope: ScopeDto, val priority: Int = 0)
@Serializable
private data class StrokeDto(val key: String, val modifiers: List<String> = emptyList(), val location: String = "STANDARD")
@Serializable
private data class ScopeDto(val level: String, val id: String, val parent: ScopeDto? = null)

object KeymapProfileJsonCodec {
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = false; explicitNulls = false }

    fun export(profile: KeymapProfile): String = json.encodeToString(profile.toDto())

    fun import(source: String): KeymapProfile {
        require(source.length <= 1_048_576) { "Keymap JSON exceeds the 1 MiB import limit" }
        val dto = json.decodeFromString<ProfileDto>(source)
        require(dto.schemaVersion == 1) { "Unsupported keymap schema version: ${dto.schemaVersion}" }
        return dto.toProfile()
    }

    private fun KeymapProfile.toDto() = ProfileDto(
        id = id, name = name, preset = preset?.name, parentProfileId = parentProfileId,
        bindings = bindings.map { binding ->
            BindingDto(binding.commandId.value, binding.shortcuts.map { it.toDto() })
        },
    )
    private fun Shortcut.toDto() = ShortcutDto(
        strokes.map { StrokeDto(it.key.name, it.modifiers.map { modifier -> modifier.name }, it.location.name) },
        scope.toDto(), priority,
    )
    private fun ShortcutScope.toDto(): ScopeDto = ScopeDto(level.name, id, parent?.toDto())
    private fun ProfileDto.toProfile(): KeymapProfile = KeymapProfile(
        id, name, preset?.let(KeymapPreset::valueOf), parentProfileId,
        bindings.map { dto -> KeymapBinding(ShortcutCommandId(dto.commandId), dto.shortcuts.map { it.toShortcut() }) },
    )
    private fun ShortcutDto.toShortcut() = Shortcut(
        strokes.map { dto ->
            ShortcutStroke(
                ShortcutKey.valueOf(dto.key),
                dto.modifiers.map(ShortcutModifier::valueOf).toSet(),
                ShortcutKeyLocation.valueOf(dto.location),
            )
        },
        scope.toScope(), priority,
    )
    private fun ScopeDto.toScope(): ShortcutScope {
        val resolvedParent = parent?.toScope()
        return when (ShortcutScope.Level.valueOf(level)) {
            ShortcutScope.Level.GLOBAL -> ShortcutScope.GLOBAL
            ShortcutScope.Level.APPLICATION -> ShortcutScope.application(id)
            ShortcutScope.Level.PROJECT -> ShortcutScope.project(requireNotNull(resolvedParent), id)
            ShortcutScope.Level.EDITOR -> ShortcutScope.editor(requireNotNull(resolvedParent), id)
            ShortcutScope.Level.DIALOG -> ShortcutScope.dialog(requireNotNull(resolvedParent), id)
            ShortcutScope.Level.COMPONENT -> ShortcutScope.component(requireNotNull(resolvedParent), id)
        }
    }
}
