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

import com.android.builder.model.v2.ide.ApiVersion
import java.io.Serializable

/** @author Akash Yadav */
class DefaultApiVersion : ApiVersion, Serializable {
    companion object {
        private const val serialVersionUID = 1L
        
        /**
         * Create a DefaultApiVersion instance from an ApiVersion model.
         *
         * @param apiVersion The ApiVersion model from AGP
         * @return A DefaultApiVersion instance
         */
        @JvmStatic
        fun fromApiVersion(apiVersion: ApiVersion): DefaultApiVersion {
            return DefaultApiVersion().apply {
                this.apiLevel = apiVersion.apiLevel
                this.codename = apiVersion.codename
            }
        }
    }
    
    override var apiLevel: Int = -1
    override var codename: String? = null
}
