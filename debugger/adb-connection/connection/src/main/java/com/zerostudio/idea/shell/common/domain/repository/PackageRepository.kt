package com.zerostudio.idea.shell.common.domain.repository

import com.zerostudio.idea.shell.common.domain.model.PackageInfo

interface PackageRepository {
    suspend fun getInstalledPackages(): List<PackageInfo>
    suspend fun refreshPackages()
}
