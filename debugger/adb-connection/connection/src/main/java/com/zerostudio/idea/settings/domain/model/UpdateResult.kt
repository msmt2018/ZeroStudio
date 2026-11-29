package com.zerostudio.idea.settings.domain.model

import com.zerostudio.idea.core.domain.model.GithubRelease

sealed class UpdateResult {
    data class Success(val release: GithubRelease, val isUpdateAvailable: Boolean) : UpdateResult()
    object NetworkError : UpdateResult()
    object Timeout : UpdateResult()
    object UnknownError : UpdateResult()
}
