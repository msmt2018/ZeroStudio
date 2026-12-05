package com.zerostudio.idea.settings.presentation.provider

import com.zerostudio.idea.adb.connection.R
import com.zerostudio.idea.qstiles.domain.model.TileExecutionMode
import com.zerostudio.idea.settings.presentation.model.ButtonGroupOptions

/**
 * Provides [ButtonGroupOptions] lists for non-settings button groups
 * (e.g. the QS Tile creation screen).
 *
 * Settings-DSL screens should use [in.hridayan.settingsdsl.model.ButtonGroupOption] instead.
 */
class ButtonGroupOptionsProvider {
    companion object {
        val tileServiceAdbExecutionMethod = listOf(
            ButtonGroupOptions(
                value = TileExecutionMode.SHIZUKU,
                labelResId = R.string.shizuku
            ),
            ButtonGroupOptions(
                value = TileExecutionMode.ROOT,
                labelResId = R.string.root
            ),
        )
    }
}
