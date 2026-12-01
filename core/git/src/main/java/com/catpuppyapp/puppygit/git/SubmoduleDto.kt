package com.catpuppyapp.puppygit.git

import com.catpuppyapp.puppygit.utils.Libgit2Helper
import com.github.git24j.core.Repository
import com.github.git24j.core.Submodule

/**
 * Repository submodule metadata. Presentation labels and status colors are host UI concerns.
 */
data class SubmoduleDto(
    val name: String,
    val remoteUrl: String,
    val relativePathUnderParent: String,
    val fullPath: String,
    val cloned: Boolean,
    val targetHash: String,
    val location: Set<Submodule.StatusT>,
    var tempStatus: String = "",
) {
    private var cachedShortTargetHash: String? = null

    fun getShortTargetHashCached(): String =
        cachedShortTargetHash
            ?: Libgit2Helper.getShortOidStrByFull(targetHash).also { cachedShortTargetHash = it }

    fun isRepoClonedAndShallow(): Boolean =
        runCatching { Repository.open(fullPath).use(Libgit2Helper::isRepoShallow) }.getOrDefault(false)

    fun hasOther(): Boolean = isRepoClonedAndShallow()
}
