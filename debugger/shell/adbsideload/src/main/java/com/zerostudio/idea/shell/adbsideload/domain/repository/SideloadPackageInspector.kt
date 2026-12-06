package com.zerostudio.idea.shell.adbsideload.domain.repository

import android.net.Uri
import com.zerostudio.idea.shell.adbsideload.domain.model.SideloadPackageInfo

/** Reads the name and size of a package the user picked, without opening it for transfer. */
interface SideloadPackageInspector {
    suspend fun inspect(uri: Uri): SideloadPackageInfo?
}
