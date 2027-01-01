package com.zerostudio.idea.editor.api

import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import io.github.rosemoe.sora.R as SoraR
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import kotlin.math.min

/**
 * Extends Sora's built-in selection toolbar while preserving its event subscriptions and built-in
 * copy/cut/paste/select-all behavior.
 */
class ZeroEditorTextActionWindow(editor: CodeEditor) : EditorTextActionWindow(editor) {

    private var initialized = false
    private val actions = mutableListOf<ZeroEditorTextActionItem>()

    init {
        initialized = true
    }

    private val rootRow: ViewGroup by lazy {
        val content = getView()
        val horizontalScroll = content.getChildAt(0) as? ViewGroup
            ?: error("Unexpected Sora text-action layout: missing horizontal scroll container")
        horizontalScroll.getChildAt(0) as? ViewGroup
            ?: error("Unexpected Sora text-action layout: missing action row")
    }

    private val selectAllButton: ImageButton by lazy {
        rootRow.findViewById(SoraR.id.panel_btn_select_all)
    }
    private val copyButton: ImageButton by lazy {
        rootRow.findViewById(SoraR.id.panel_btn_copy)
    }
    private val pasteButton: ImageButton by lazy {
        rootRow.findViewById(SoraR.id.panel_btn_paste)
    }
    private val longSelectButton: ImageButton by lazy {
        rootRow.findViewById(SoraR.id.panel_btn_long_select)
    }
    private val cutButton: ImageButton by lazy {
        rootRow.findViewById(SoraR.id.panel_btn_cut)
    }

    fun registerAction(item: ZeroEditorTextActionItem) {
        if (actions.any { it === item }) return
        val editor = getEditor()
        val buttonSize = (editor.dpUnit * 45f).toInt().coerceAtLeast(1)
        val button = ImageButton(editor.context).apply {
            setImageDrawable(item.icon)
            contentDescription = item.title
            layoutParams = LinearLayout.LayoutParams(buttonSize, buttonSize)
            val value = TypedValue()
            context.theme.resolveAttribute(
                android.R.attr.selectableItemBackground,
                value,
                true,
            )
            if (value.resourceId != 0) setBackgroundResource(value.resourceId)
            setOnClickListener {
                try {
                    item.onClick(editor)
                } finally {
                    dismiss()
                }
            }
        }
        item.actionButton = button
        rootRow.addView(button)
        actions += item
        applyActionIconColor(button)
    }

    fun unregisterAction(item: ZeroEditorTextActionItem) {
        if (!actions.remove(item)) return
        item.actionButton?.let(rootRow::removeView)
        item.actionButton = null
    }

    fun clearActions() {
        actions.toList().forEach(::unregisterAction)
    }

    override fun applyColorScheme() {
        super.applyColorScheme()
        if (!initialized || actions.isEmpty()) return
        actions.forEach { item -> item.actionButton?.let(::applyActionIconColor) }
    }

    override fun displayWindow() {
        updateActionVisibility()
        val editor = getEditor()
        val width = computeContentWidth()
        val height = getHeight()
        setSize(width, height)

        val cursor = editor.cursor
        val top = if (cursor.isSelected) {
            min(
                selectTop(editor.leftHandleDescriptor.position, height),
                selectTop(editor.rightHandleDescriptor.position, height),
            )
        } else {
            selectTop(editor.insertHandleDescriptor.position, height)
        }.coerceIn(0, (editor.height - height - 5).coerceAtLeast(0))

        val leftX = editor.getOffset(cursor.leftLine, cursor.leftColumn)
        val rightX = editor.getOffset(cursor.rightLine, cursor.rightColumn)
        val panelX = ((leftX + rightX) / 2f - width / 2f)
            .toInt()
            .coerceIn(0, (editor.width - width).coerceAtLeast(0))

        setLocationAbsolutely(panelX, top)
        show()
    }

    private fun updateActionVisibility() {
        val editor = getEditor()
        val selected = editor.cursor.isSelected
        val editable = editor.isEditable

        pasteButton.isEnabled = editor.hasClip()
        copyButton.visibility = if (selected) View.VISIBLE else View.GONE
        pasteButton.visibility = if (editable) View.VISIBLE else View.GONE
        cutButton.visibility = if (selected && editable) View.VISIBLE else View.GONE
        longSelectButton.visibility = if (!selected && editable) View.VISIBLE else View.GONE

        actions.forEach { item ->
            item.actionButton?.visibility =
                if (runCatching { item.shouldShow(editor) }.getOrDefault(false)) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
        }
    }

    private fun computeContentWidth(): Int {
        val content = getView()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(1_000_000, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(100_000, View.MeasureSpec.AT_MOST),
        )
        val availableWidth = (getEditor().width * 0.92f).toInt().coerceAtLeast(1)
        return min(content.measuredWidth, availableWidth)
    }

    private fun selectTop(rect: RectF, popupHeight: Int): Int {
        val editor = getEditor()
        val rowHeight = editor.rowHeight
        return if (rect.top - rowHeight * 1.5f > popupHeight) {
            (rect.top - rowHeight * 1.5f - popupHeight).toInt()
        } else {
            (rect.bottom + rowHeight / 2f).toInt()
        }
    }

    private fun applyActionIconColor(button: ImageButton) {
        val drawable = button.drawable ?: return
        val color = getEditor().colorScheme.getColor(
            EditorColorScheme.TEXT_ACTION_WINDOW_ICON_COLOR,
        )
        drawable.mutate().colorFilter =
            PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP)
    }
}
