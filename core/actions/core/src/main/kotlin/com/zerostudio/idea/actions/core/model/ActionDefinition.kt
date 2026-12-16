package com.zerostudio.idea.actions.core.model

import com.zerostudio.idea.actions.core.presentation.ActionPresentationOverride
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import java.util.Collections

sealed interface ActionIcon {
  data class Resource(val key: String) : ActionIcon { init { require(key.isNotBlank()) } }
  data class Vector(val key: String) : ActionIcon { init { require(key.isNotBlank()) } }
  data class IconFont(val key: String) : ActionIcon { init { require(key.isNotBlank()) } }
  data class Provider(val providerKey: String) : ActionIcon { init { require(providerKey.isNotBlank()) } }
}
enum class ActionSurface {
  TOOLBAR, OVERFLOW_MENU, DROPDOWN_MENU, CONTEXT_MENU, COMMAND_PALETTE,
  QUICK_ACTIONS, NAVIGATION, EDITOR_GUTTER, SELECTION_TOOLBAR, FILE_TREE, TAB,
}
enum class ActionPresentationKind {
  AUTOMATIC, BUTTON, ICON_BUTTON, MENU_ITEM, CHECKBOX_MENU_ITEM,
  RADIO_MENU_ITEM, SWITCH_MENU_ITEM, SEGMENTED_ITEM, CHIP, LIST_ITEM, NAVIGATION_ITEM, COMMAND,
}
/** Immutable action metadata. Runtime state and UI framework objects are intentionally absent. */
class ActionDefinition(
  val id: ActionId,
  val providerId: ActionProviderId,
  val groupId: ActionGroupId? = null,
  val title: String,
  val subtitle: String? = null,
  val description: String? = null,
  val accessibilityLabel: String? = null,
  val icon: ActionIcon? = null,
  val order: Int = 0,
  val priority: Int = 0,
  keywords: Collection<String> = emptyList(),
  surfaces: Set<ActionSurface> = ActionSurface.entries.toSet(),
  val presentationKind: ActionPresentationKind = ActionPresentationKind.AUTOMATIC,
  val capabilities: ActionCapabilities = ActionCapabilities(),
  val parameterSchema: ActionParameterSchema? = null,
  val destructive: Boolean = false,
  val requiresConfirmation: Boolean = false,
  val supportsShortcut: Boolean = true,
  val supportsCommandPalette: Boolean = true,
  val presentationOverride: ActionPresentationOverride? = null,
  shortcuts: Collection<Shortcut> = emptyList(),
  aliases: Collection<String> = emptyList(),
  pinyinInitials: Collection<String> = emptyList(),
) {
  val keywords: List<String> =
    Collections.unmodifiableList(keywords.map(String::trim).filter(String::isNotEmpty).distinct())
  val aliases: List<String> =
    Collections.unmodifiableList(aliases.map(String::trim).filter(String::isNotEmpty).distinct())
  val pinyinInitials: List<String> =
    Collections.unmodifiableList(pinyinInitials.map(String::trim).filter(String::isNotEmpty).distinct())
  val surfaces: Set<ActionSurface> = Collections.unmodifiableSet(surfaces.toSet())
  val shortcuts: List<Shortcut> = Collections.unmodifiableList(
    shortcuts.sortedWith(compareByDescending<Shortcut> { it.priority }.thenBy { it.toString() }),
  )
  init {
    require(title.isNotBlank())
    require(subtitle == null || subtitle.isNotBlank())
    require(description == null || description.isNotBlank())
    require(accessibilityLabel == null || accessibilityLabel.isNotBlank())
    require(this.shortcuts.distinct().size == this.shortcuts.size) { "Action '$id' contains duplicate shortcuts" }
    this.shortcuts.forEachIndexed { index, shortcut ->
      require(this.shortcuts.drop(index + 1).none(shortcut::conflictsWith)) {
        "Action '$id' declares overlapping shortcut alternatives"
      }
    }
    require(supportsShortcut || this.shortcuts.isEmpty()) {
      "Action '$id' declares shortcuts while supportsShortcut is false"
    }
  }
}
