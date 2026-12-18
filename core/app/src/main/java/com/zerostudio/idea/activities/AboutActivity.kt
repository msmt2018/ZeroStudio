/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.blankj.utilcode.util.ClipboardUtils
import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.ui.about.AboutScreen
import com.zerostudio.idea.ui.theme.ZeroStudioIDETheme
import com.zerostudio.idea.utils.BuildInfoUtils
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class AboutActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    setContent {
      ZeroStudioIDETheme {
        AboutScreen(
          onBack = ::finish,
          onOpenUrl = ::openExternalUrl,
          onOpenEmail = ::openEmail,
          onOpenContributors = {
            startActivity(Intent(this, ContributorsActivity::class.java))
          },
          onCopyBuildInfo = {
            ClipboardUtils.copyText(BuildInfoUtils.getBuildInfoHeader())
            Toast.makeText(this, "构建信息已复制", Toast.LENGTH_SHORT).show()
          }
        )
      }
    }
  }

  private fun openExternalUrl(url: String) {
    runCatching {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.onFailure {
      if (it is ActivityNotFoundException) {
        Toast.makeText(this, "没有可用于打开此链接的应用", Toast.LENGTH_SHORT).show()
      } else {
        Toast.makeText(this, it.message ?: "无法打开链接", Toast.LENGTH_SHORT).show()
      }
    }
  }

  private fun openEmail() {
    runCatching {
      startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BaseApplication.EMAIL}")))
    }.onFailure {
      Toast.makeText(this, "没有可用的邮件应用", Toast.LENGTH_SHORT).show()
    }
  }
}
