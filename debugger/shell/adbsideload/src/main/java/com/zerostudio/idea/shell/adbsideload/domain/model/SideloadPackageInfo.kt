package com.zerostudio.idea.shell.adbsideload.domain.model

import android.net.Uri

data class SideloadPackageInfo(
    val uri: Uri,
    val name: String,
    val size: Long,
)
