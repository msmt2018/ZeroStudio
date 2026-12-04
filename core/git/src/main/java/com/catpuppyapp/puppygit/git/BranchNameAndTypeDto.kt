package com.catpuppyapp.puppygit.git

import com.github.git24j.core.Branch.BranchType

/**
 * Git branch metadata returned by the repository layer.
 *
 * This type deliberately contains no Android Context, resources, localized strings,
 * or UI presentation helpers. The host application formats labels and descriptions.
 */
class BranchNameAndTypeDto {
    var isSymbolic: Boolean = false
    var symbolicTargetFullName: String = ""
    var symbolicTargetShortName: String = ""
    var ahead: Int = 0
    var behind: Int = 0
    var shortName: String = ""
    var fullName: String = ""
    var oidStr: String = ""
    var shortOidStr: String = ""
    var type: BranchType = BranchType.INVALID
    var upstream: Upstream? = null
    var isCurrent: Boolean = false

    /**
     * Remote prefix parsed from a short remote branch name.
     *
     * Empty means the remote name is ambiguous and destructive operations must ask
     * the caller to supply an unambiguous branch reference.
     */
    var remotePrefixFromShortName: String = ""

    fun isRemoteNameAmbiguous(): Boolean = remotePrefixFromShortName.isBlank()

    fun alreadyUpToDate(): Boolean = ahead == 0 && behind == 0

    /**
     * Returns the branch portion after the remote prefix, or an empty string when
     * the remote name could not be parsed unambiguously.
     */
    fun getBranchNameNoRemotePrefixOrEmptyStrIfAmbiguous(): String {
        if (isRemoteNameAmbiguous()) return ""
        val prefix = "$remotePrefixFromShortName/"
        return shortName.removePrefix(prefix).takeIf { it != shortName }.orEmpty()
    }

    /** True only when an upstream is configured and its remote branch is published. */
    fun isUpstreamValid(): Boolean = isUpstreamAlreadySet() && isPublished()

    /** True when an upstream remote and branch refspec have both been configured. */
    fun isUpstreamAlreadySet(): Boolean =
        !upstream?.remote.isNullOrBlank() &&
            !upstream?.branchRefsHeadsFullRefSpec.isNullOrBlank()

    fun isPublished(): Boolean = upstream?.isPublished == true

    /** Raw upstream short ref; null when this branch has no upstream short ref. */
    val upstreamShortNameOrNull: String?
        get() = upstream?.remoteBranchShortRefSpec?.takeIf(String::isNotBlank)

    /** Raw upstream full ref; null when this branch has no upstream full ref. */
    val upstreamFullNameOrNull: String?
        get() = upstream?.remoteBranchRefsRemotesFullRefSpec?.takeIf(String::isNotBlank)
}
