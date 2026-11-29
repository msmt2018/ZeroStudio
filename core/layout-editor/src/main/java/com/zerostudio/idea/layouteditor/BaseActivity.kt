package com.zerostudio.idea.layouteditor

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import com.google.android.material.elevation.SurfaceColors
import java.lang.ref.WeakReference

open class BaseActivity : AppCompatActivity() {
    private lateinit var ctx: WeakReference<Context?>

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    instance = this
    ctx = WeakReference(this)
    LayoutEditorContext.init(applicationContext)
    window.statusBarColor = SurfaceColors.SURFACE_0.getColor(this)
  }

  fun openUrl(url: String) {
    try {
      Intent(Intent.ACTION_VIEW).apply {
        data = url.toUri()
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(this)
      }
    } catch (th: Throwable) {
      Toast.makeText(this, th.message, Toast.LENGTH_SHORT).show()
      th.printStackTrace()
    }
  }

  override fun onDestroy() {
    ctx.clear()
    super.onDestroy()
    if (instance == this) {
      instance = null
    }
  }

  companion object {
    var instance: BaseActivity? = null
      private set
  }
}
