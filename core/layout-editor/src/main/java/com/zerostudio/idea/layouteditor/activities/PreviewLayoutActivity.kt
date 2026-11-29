package com.zerostudio.idea.layouteditor.activities

import android.os.Bundle
import com.zerostudio.idea.layouteditor.BaseActivity
import com.zerostudio.idea.layouteditor.LayoutFile
import com.zerostudio.idea.layouteditor.databinding.ActivityPreviewLayoutBinding
import com.zerostudio.idea.layouteditor.tools.XmlLayoutParser
import com.zerostudio.idea.layouteditor.utils.Constants

class PreviewLayoutActivity : BaseActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val binding = ActivityPreviewLayoutBinding.inflate(layoutInflater)
    setContentView(binding.getRoot())
    @Suppress("DEPRECATION")
    val layoutFile = intent.extras!!.getParcelable<LayoutFile>(Constants.EXTRA_KEY_LAYOUT)
    val parser = XmlLayoutParser(this)
    parser.parseFromXml(layoutFile!!.read(), this)
    binding.getRoot().addView(parser.root)
  }
}
