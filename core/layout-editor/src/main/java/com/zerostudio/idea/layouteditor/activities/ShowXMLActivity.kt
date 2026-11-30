package com.zerostudio.idea.layouteditor.activities

import android.graphics.Typeface
import android.os.Bundle
import com.zerostudio.idea.layouteditor.BaseActivity
import com.zerostudio.idea.layouteditor.R
import com.zerostudio.idea.layouteditor.databinding.ActivityShowXMLBinding
import com.zerostudio.idea.layouteditor.utils.SBUtils.Companion.make
import androidx.core.content.res.ResourcesCompat
import com.blankj.utilcode.util.ClipboardUtils

class ShowXMLActivity : BaseActivity() {
  private var binding: ActivityShowXMLBinding? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityShowXMLBinding.inflate(layoutInflater)

    setContentView(binding!!.getRoot())
    setSupportActionBar(binding!!.topAppBar)
    supportActionBar!!.setTitle(R.string.xml_preview)

    binding!!.topAppBar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

    binding!!.editor.apply {
      setText(intent.getStringExtra(EXTRA_KEY_XML))
      typefaceText = jetBrainsMono()
      typefaceLineNumber = jetBrainsMono()
      isEditable = false
    }
    // XML preview is read-only plain text.

    binding!!.fab.setOnClickListener {
      ClipboardUtils.copyText(binding!!.editor.text.toString())
      make(binding!!.getRoot(), getString(R.string.copied))
          .setAnchorView(binding!!.fab)
          .setSlideAnimation()
          .show()
    }

    binding!!.editor.setOnScrollChangeListener { _, _, y, _, oldY ->
      if (y > oldY + 20 && binding!!.fab.isExtended) {
        binding!!.fab.shrink()
      }
      if (y < oldY - 20 && !binding!!.fab.isExtended) {
        binding!!.fab.extend()
      }
      if (y == 0) {
        binding!!.fab.extend()
      }
    }
  }

  override fun onDestroy() {
    binding = null
    super.onDestroy()
  }

  private fun jetBrainsMono(): Typeface? {
    return ResourcesCompat.getFont(this, R.font.jetbrains_mono_regular)
  }

  companion object {
    const val EXTRA_KEY_XML: String = "xml"
  }
}
