package com.zerostudio.idea.layouteditor.activities

import android.os.Bundle
import android.widget.ImageView
import com.zerostudio.idea.layouteditor.BaseActivity
import com.zerostudio.idea.layouteditor.R
import com.zerostudio.idea.layouteditor.databinding.ActivityPreviewDrawableBinding
import com.zerostudio.idea.layouteditor.views.AlphaPatternDrawable
import androidx.appcompat.app.ActionBar

class PreviewDrawableActivity : BaseActivity() {
  private lateinit var binding: ActivityPreviewDrawableBinding

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityPreviewDrawableBinding.inflate(layoutInflater)
    setContentView(binding.getRoot())

    setSupportActionBar(binding.topAppBar)
    supportActionBar!!.setTitle(R.string.preview_drawable)

    binding.topAppBar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    binding.background.setImageDrawable(AlphaPatternDrawable(24))

    onLoad(binding.mainImage, supportActionBar)
  }

  companion object {
    @JvmStatic var onLoad: (ImageView, ActionBar?) -> Unit = { _, _ -> }
  }
}
