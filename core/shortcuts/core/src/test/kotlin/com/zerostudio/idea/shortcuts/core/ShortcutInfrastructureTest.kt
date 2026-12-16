package com.zerostudio.idea.shortcuts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutInfrastructureTest {
    private val app = ShortcutScope.application("test")
    private val project = ShortcutScope.project(app, "project-a")
    private val editor = ShortcutScope.editor(project, "editor-a")
    private fun stroke(key: ShortcutKey, vararg modifiers: ShortcutModifier) =
        ShortcutStroke(key, modifiers.toSet())

    @Test
    fun detectsExactConflictsAndPrefixShadowingButNotSiblingScopes() {
        val ctrlK = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val ctrlS = stroke(ShortcutKey.S, ShortcutModifier.CTRL)
        val sibling = ShortcutScope.project(app, "project-b")
        val bindings = listOf(
            ShortcutCommandId("quick.open") to Shortcut(listOf(ctrlK), editor),
            ShortcutCommandId("save.all") to Shortcut(listOf(ctrlK, ctrlS), editor),
            ShortcutCommandId("other.project") to Shortcut(listOf(ctrlK), sibling),
        )
        val reports = ShortcutConflictDetector().detect(bindings)
        assertEquals(1, reports.size)
        assertEquals(ShortcutConflictKind.PREFIX_SHADOW, reports.single().kind)
        assertTrue(reports.single().shorterBindingIsDeferred)
    }

    @Test
    fun registryRejectsExactOverlappingBindingsWithoutReplacingExisting() {
        val registry = ShortcutRegistry()
        val shortcut = Shortcut(listOf(stroke(ShortcutKey.S, ShortcutModifier.CTRL)), editor)
        assertTrue(registry.register(ShortcutCommandId("file.save"), shortcut) is ShortcutRegistrationResult.Registered)
        assertTrue(registry.register(ShortcutCommandId("other.save"), shortcut) is ShortcutRegistrationResult.Conflicted)
        assertEquals(1, registry.snapshot().bindings.size)
    }

    @Test
    fun sequenceResolverDefersSingleStrokeWhenChordContinues() {
        val registry = ShortcutRegistry()
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val second = stroke(ShortcutKey.S, ShortcutModifier.CTRL)
        registry.register(ShortcutCommandId("quick.open"), Shortcut(listOf(first), project))
        registry.register(ShortcutCommandId("file.saveAll"), Shortcut(listOf(first, second), project))
        val match = ShortcutSequenceResolver().resolve(registry.snapshot(), listOf(first), editor)
        assertTrue(match is ShortcutSequenceMatch.Deferred)
        assertEquals("quick.open", (match as ShortcutSequenceMatch.Deferred).fallback.commandId.value)
    }

    @Test
    fun keymapJsonRoundTripsCustomOverridesAndScopes() {
        val profile = KeymapProfile(
            id = "team-custom",
            name = "Team Custom",
            preset = KeymapPreset.VSCODE,
            parentProfileId = "vscode",
            bindings = listOf(
                KeymapBinding(
                    ShortcutCommandId("editor.save"),
                    listOf(Shortcut(listOf(stroke(ShortcutKey.S, ShortcutModifier.CTRL)), editor, priority = 12)),
                ),
            ),
        )
        val restored = KeymapProfileJsonCodec.import(KeymapProfileJsonCodec.export(profile))
        assertEquals(profile.id, restored.id)
        assertEquals(profile.name, restored.name)
        assertEquals(profile.parentProfileId, restored.parentProfileId)
        assertEquals(profile.bindings.single().commandId, restored.bindings.single().commandId)
        assertEquals(profile.bindings.single().shortcuts.single().strokes, restored.bindings.single().shortcuts.single().strokes)
        assertEquals(profile.bindings.single().shortcuts.single().scope, restored.bindings.single().shortcuts.single().scope)
    }

    @Test
    fun profileResolverAppliesParentBindingsBeforeCustomOverrides() {
        val resolved = KeymapProfileResolver.resolve("vscode", KeymapProfiles.builtIns)
        assertTrue(resolved.bindings.any { it.commandId.value == "file.save" })
        assertTrue(resolved.bindings.any { it.commandId.value == "editor.quick-open" })
    }

    @Test
    fun builtInProfilesExposeDefaultVscodeAndVimPresets() {
        assertEquals(listOf("default", "vscode", "vim"), KeymapProfiles.builtIns.map { it.id })
        assertTrue(KeymapProfiles.VSCODE.bindings.any { it.commandId.value == "editor.quick-open" })
        assertTrue(KeymapProfiles.VIM.bindings.any { it.commandId.value == "editor.command-line" })
    }
}
