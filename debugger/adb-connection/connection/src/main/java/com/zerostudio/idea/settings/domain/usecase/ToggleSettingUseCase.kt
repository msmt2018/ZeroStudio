package com.zerostudio.idea.settings.domain.usecase

import com.zerostudio.idea.settings.data.SettingsKeys
import com.zerostudio.idea.settings.domain.repository.SettingsRepository

class ToggleSettingUseCase(private val repo: SettingsRepository) {
    suspend operator fun invoke(key: SettingsKeys<Boolean>) = repo.toggleSetting(key)
}