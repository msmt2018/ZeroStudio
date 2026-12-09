package com.zerostudio.idea.git.settings

import com.zerostudio.idea.git.constants.StorageDirCons
import kotlinx.serialization.Serializable

@Serializable
data class StorageDir (
    var defaultStorageDirId:String = StorageDirCons.DefaultStorageDir.puppyGitRepos.id
)
