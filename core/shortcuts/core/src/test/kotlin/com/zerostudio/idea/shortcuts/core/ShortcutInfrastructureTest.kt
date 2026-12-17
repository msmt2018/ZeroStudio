package com.zerostudio.idea.shortcuts.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
        val chordRegistration = registry.register(
            ShortcutCommandId("file.saveAll"),
            Shortcut(listOf(first, second), project),
        ) as ShortcutRegistrationResult.Registered
        assertEquals(1, chordRegistration.warnings.size)
        assertEquals(ShortcutConflictKind.PREFIX_SHADOW, chordRegistration.warnings.single().kind)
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
    fun virtualTextMappingPreservesSourceAndModifiers() {
        val event = StandardVirtualKeyboardMapper.mapTextInput('S', setOf(ShortcutModifier.CTRL))
        assertEquals(ShortcutInputSource.VIRTUAL, event?.source)
        assertEquals(ShortcutKey.S, event?.stroke?.key)
        assertEquals(setOf(ShortcutModifier.CTRL), event?.stroke?.modifiers)
    }

    @Test
    fun customPhysicalAndVirtualKeyboardLayoutsRoundTripJson() {
        val profile = KeyboardLayoutProfile(
            id = "custom-de",
            name = "Custom Layout",
            physicalMappings = mapOf(PhysicalKeyCode(0x07, 0x04) to ShortcutKey.Q),
            virtualMappings = mapOf('ß' to ShortcutKey.S),
            modifierMappings = mapOf(PhysicalKeyCode(0x07, 0xE0) to ShortcutModifier.CTRL),
        )
        val restored = KeyboardLayoutProfileJsonCodec.import(KeyboardLayoutProfileJsonCodec.export(profile))
        assertEquals(ShortcutKey.Q, restored.physicalLayout().resolve(PhysicalKeyCode(0x07, 0x04)))
        assertEquals(ShortcutKey.S, restored.virtualMapper().mapTextShortcut('ß')?.key)
        assertEquals(ShortcutModifier.CTRL, restored.physicalLayout().resolveModifier(PhysicalKeyCode(0x07, 0xE0)))
    }

    @Test
    fun inMemoryKeyboardLayoutStorePersistsActiveSelection() = runBlocking {
        val first = KeyboardLayoutProfile("us-custom", "US Custom")
        val second = KeyboardLayoutProfile("de-custom", "DE Custom")
        val store = InMemoryKeyboardLayoutProfileStore(listOf(first))
        assertEquals("us-custom", store.activeLayoutId.first())
        store.upsert(second)
        store.setActive("de-custom")
        assertEquals("de-custom", store.activeLayoutId.first())
        store.delete("de-custom")
        assertEquals(null, store.activeLayoutId.first())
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
