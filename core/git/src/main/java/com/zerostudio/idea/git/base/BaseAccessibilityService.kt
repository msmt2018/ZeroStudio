package com.zerostudio.idea.git.base


import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.zerostudio.idea.git.utils.ContextUtil

abstract class BaseAccessibilityService : AccessibilityService() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ContextUtil.getLocalizedContext(newBase))
    }
}
