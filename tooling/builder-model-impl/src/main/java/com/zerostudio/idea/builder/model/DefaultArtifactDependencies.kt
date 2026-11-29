/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.builder.model

import com.android.builder.model.v2.ide.ArtifactDependencies
import java.io.Serializable

/** @author Akash Yadav */
class DefaultArtifactDependencies : ArtifactDependencies, Serializable {
    companion object {
        private const val serialVersionUID = 1L

        /**
         * Create a DefaultArtifactDependencies instance from an ArtifactDependencies model.
         *
         * @param dependencies The ArtifactDependencies model from AGP
         * @return A DefaultArtifactDependencies instance
         */
        @JvmStatic
        fun fromDependencies(dependencies: ArtifactDependencies): DefaultArtifactDependencies {
            return DefaultArtifactDependencies().apply {
                this.compileDependencies = dependencies.compileDependencies.map {
                    DefaultGraphItem.fromGraphItem(it)
                }
                this.runtimeDependencies = dependencies.runtimeDependencies?.map {
                    DefaultGraphItem.fromGraphItem(it)
                }
                this.unresolvedDependencies = dependencies.unresolvedDependencies.map {
                    DefaultUnresolvedDependency.fromUnresolvedDependency(it)
                }
            }
        }
    }

    override var compileDependencies: List<DefaultGraphItem> = emptyList()
    override var runtimeDependencies: List<DefaultGraphItem>? = emptyList()
    override var unresolvedDependencies: List<DefaultUnresolvedDependency> = emptyList()
}
