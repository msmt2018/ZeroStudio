package com.zerostudio.idea.core.domain.provider

import com.zerostudio.idea.core.data.local.provider.AppSeedColors
import com.zerostudio.idea.core.data.local.provider.SeedColor

object SeedColorProvider {
    val seed = AppSeedColors.Color05.colors

    var primary: Int = seed.primary

    fun setSeedColor(seed: SeedColor) {
        primary = seed.primary
    }
}