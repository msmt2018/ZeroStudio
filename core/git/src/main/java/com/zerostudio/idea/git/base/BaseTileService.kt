package com.zerostudio.idea.git.base

import android.content.Context
import android.service.quicksettings.TileService
import com.zerostudio.idea.git.utils.ContextUtil

open class BaseTileService : TileService() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ContextUtil.getLocalizedContext(newBase))
    }
}
