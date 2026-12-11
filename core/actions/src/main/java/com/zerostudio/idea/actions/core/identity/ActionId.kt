/*
 * This file is part of ZeroStudio.
 *
 * ZeroStudio is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * ZeroStudio is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with ZeroStudio. If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.actions.core.identity

/**
 * Stable, globally unique identity of an executable action.
 *
 * IDs are namespaced, case-sensitive identifiers. Use reverse-domain-like segments
 * (for example, [of]("editor.selection.selectAll")) rather than presentation labels.
 * An ID is immutable and must remain stable across app launches and persisted settings.
 */
@JvmInline
value class ActionId private constructor(val value: String) {
    override fun toString(): String = value

    companion object {
        /**
         * Creates an action identity after validating its canonical representation.
         *
         * @throws IllegalArgumentException when [value] is not a valid canonical ID.
         */
        @JvmStatic
        fun of(value: String): ActionId {
            ActionIdentifierRules.validate("ActionId", value)
            return ActionId(value)
        }
    }
}

/**
 * Shared validation for all action-system identifiers.
 *
 * The grammar deliberately excludes whitespace, path separators, empty segments,
 * uppercase characters and punctuation that is unsafe in configuration keys.
 */
internal object ActionIdentifierRules {
    private const val MAX_LENGTH = 192
    private val canonicalPattern =
        Regex("[a-z][a-z0-9_-]*(\\.[a-z][a-z0-9_-]*)*")

    fun validate(kind: String, value: String) {
        require(value.length in 1..MAX_LENGTH && canonicalPattern.matches(value)) {
            "$kind must be a canonical, lowercase, dot-separated identifier " +
                "(1..$MAX_LENGTH characters; each segment must start with a letter): '$value'"
        }
    }
}
