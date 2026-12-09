package com.zerostudio.idea.git.dto

import com.zerostudio.idea.git.screen.shared.FuckSafFile
import com.zerostudio.idea.git.utils.FsUtils

data class FileDetail(
    val file: FuckSafFile,
    val shortContent:String = "",
) {
    private var cached_appRelatedPath:String? = null
    fun cachedAppRelatedPath() = FsUtils.getPathWithInternalOrExternalPrefixAndRemoveFileNameAndEndSlash(file.path.ioPath, file.name).let { cached_appRelatedPath = it; it }
}
