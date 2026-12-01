package com.catpuppyapp.puppygit.git

import com.catpuppyapp.puppygit.utils.Libgit2Helper

/**
 * UI-independent Git commit metadata.
 *
 * Localized labels, graph layout, row rendering, and editor navigation are host-app concerns.
 */
data class CommitDto(
    var oidStr: String = "",
    var shortOidStr: String = "",
    var branchShortNameList: MutableList<String> = mutableListOf(),
    var parentOidStrList: MutableList<String> = mutableListOf(),
    var parentShortOidStrList: MutableList<String> = mutableListOf(),
    var dateTime: String = "",
    var originTimeOffsetInMinutes: Int = 0,
    var author: String = "",
    var email: String = "",
    var committerUsername: String = "",
    var committerEmail: String = "",
    var shortMsg: String = "",
    var msg: String = "",
    var repoId: String = "",
    var treeOidStr: String = "",
    var isGrafted: Boolean = false,
    var tagShortNameList: MutableList<String> = mutableListOf(),
    var originTimeInSecs: Long = 0L,
) {
    fun isMerged(): Boolean = parentOidStrList.size > 1

    fun authorAndCommitterAreSame(): Boolean =
        author == committerUsername && email == committerEmail

    private var cachedOneLineMsg: String? = null
    private var cachedBranchNames: String? = null
    private var cachedTagNames: String? = null
    private var cachedParentShortIds: String? = null

    fun getCachedOneLineMsg(): String =
        cachedOneLineMsg ?: Libgit2Helper.zipOneLineMsg(msg).also { cachedOneLineMsg = it }

    fun cachedBranchShortNameList(): String =
        cachedBranchNames ?: branchShortNameList.joinToString().also { cachedBranchNames = it }

    fun cachedTagShortNameList(): String =
        cachedTagNames ?: tagShortNameList.joinToString().also { cachedTagNames = it }

    fun cachedParentShortOidStrList(): String =
        cachedParentShortIds ?: parentShortOidStrList.joinToString().also { cachedParentShortIds = it }

    fun getFormattedAuthorInfo(): String =
        Libgit2Helper.getFormattedUsernameAndEmail(author, email)

    fun getFormattedCommitterInfo(): String =
        Libgit2Helper.getFormattedUsernameAndEmail(committerUsername, committerEmail)
}
