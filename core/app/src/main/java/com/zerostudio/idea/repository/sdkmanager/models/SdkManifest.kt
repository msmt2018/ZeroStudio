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
package com.zerostudio.idea.repository.sdkmanager.models

import com.google.gson.annotations.SerializedName

/**
 * 对应最新 JSON 结构的 SDK 清单模型。
 *
 * @author android_zero
 */
data class SdkManifest(
    @SerializedName("android_sdk") val androidSdk: String?,
    @SerializedName("cmdline_tools") val cmdlineTools: String?,
    @SerializedName("build_tools") val buildTools: Map<String, Map<String, String>>?,
    @SerializedName("platform_tools") val platformTools: Map<String, Map<String, String>>?,
    @SerializedName("android_ndk") val androidNdk: Map<String, Map<String, String>>?,
    @SerializedName("android_cmake") val androidCmake: Map<String, Map<String, String>>?,
    @SerializedName("jdk_11") val jdk11: Map<String, String>?,
    @SerializedName("jdk_17") val jdk17: Map<String, String>?,
    @SerializedName("jdk_21") val jdk21: Map<String, String>?,
    @SerializedName("jdk_22") val jdk22: Map<String, String>?,
    @SerializedName("jdk_23") val jdk23: Map<String, String>?,
    @SerializedName("jdk_24") val jdk24: Map<String, String>?,
    @SerializedName("jdk_25") val jdk25: Map<String, String>?,
    @SerializedName("jdk_26") val jdk26: Map<String, String>?,
)
