package com.zerostudio.idea.git.git

/**
 * UI-independent Git commit metadata.
 *
 * Localized labels, display formatting, graph layout, row rendering, and editor
 * navigation belong to the host application.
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
    /** True when the raw commit header contains a gpgsig signature header. */
    var isSigned: Boolean = false,
) {
    /** A merge commit has more than one parent. */
    fun isMerged(): Boolean = parentOidStrList.size > 1

    fun authorAndCommitterAreSame(): Boolean =
        author == committerUsername && email == committerEmail

    /** First commit-message line without a trailing carriage return. */
    val firstLineMessage: String
        get() = msg.lineSequence().firstOrNull()?.removeSuffix("\r").orEmpty()
}
