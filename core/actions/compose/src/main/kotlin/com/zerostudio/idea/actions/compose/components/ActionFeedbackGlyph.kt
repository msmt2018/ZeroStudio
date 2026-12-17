package com.zerostudio.idea.actions.compose.components
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shape treatment for compact operation-feedback glyphs. */
enum class ActionFeedbackGlyphStyle { SYMBOL, FILLED, OUTLINED }

/** Canvas-rendered, accessible status glyph. It never owns or infers task lifecycle. */
@Composable
fun ActionFeedbackGlyph(
    status: ActionFeedbackStatus,
    modifier: Modifier = Modifier,
    style: ActionFeedbackGlyphStyle = ActionFeedbackGlyphStyle.SYMBOL,
    label: String = status.feedbackGlyphLabel(),
    colors: ActionFeedbackColors? = null,
    size: Dp = 20.dp,
    color: Color? = null,
) {
    require(label.isNotBlank()) { "Feedback glyph label cannot be blank" }
    require(size >= 12.dp) { "Feedback glyph size must be at least 12.dp" }
    val palette = colors ?: actionFeedbackColors()
    val resolvedColor = color ?: palette.colorFor(status)
    Canvas(modifier.size(size).semantics {
        contentDescription = label
        stateDescription = status.feedbackGlyphLabel()
    }) {
        val strokeWidth = this.size.minDimension * 0.105f
        val inset = strokeWidth * 1.15f
        val center = androidx.compose.ui.geometry.Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = this.size.minDimension / 2f - inset
        val stroke = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (style == ActionFeedbackGlyphStyle.FILLED) drawCircle(resolvedColor, radius, center)
        if (style == ActionFeedbackGlyphStyle.OUTLINED) drawCircle(color = resolvedColor, radius = radius, center = center, style = stroke)
        val foreground = if (style == ActionFeedbackGlyphStyle.FILLED) Color.White else resolvedColor
        val path = Path()
        when (status) {
            ActionFeedbackStatus.SUCCESS -> {
                path.moveTo(this.size.width * .24f, this.size.height * .52f)
                path.lineTo(this.size.width * .43f, this.size.height * .70f)
                path.lineTo(this.size.width * .77f, this.size.height * .32f)
                drawPath(path, foreground, style = stroke)
            }
            ActionFeedbackStatus.ERROR -> {
                drawLine(foreground, androidx.compose.ui.geometry.Offset(this.size.width*.32f,this.size.height*.32f),
                    androidx.compose.ui.geometry.Offset(this.size.width*.68f,this.size.height*.68f),strokeWidth,cap=StrokeCap.Round)
                drawLine(foreground, androidx.compose.ui.geometry.Offset(this.size.width*.68f,this.size.height*.32f),
                    androidx.compose.ui.geometry.Offset(this.size.width*.32f,this.size.height*.68f),strokeWidth,cap=StrokeCap.Round)
            }
            ActionFeedbackStatus.WARNING, ActionFeedbackStatus.PARTIAL_SUCCESS -> {
                drawLine(foreground, androidx.compose.ui.geometry.Offset(center.x,this.size.height*.28f),
                    androidx.compose.ui.geometry.Offset(center.x,this.size.height*.55f),strokeWidth,cap=StrokeCap.Round)
                drawCircle(foreground,strokeWidth*.65f,androidx.compose.ui.geometry.Offset(center.x,this.size.height*.72f))
            }
            ActionFeedbackStatus.RUNNING -> drawArc(
                color = foreground,
                startAngle = -90f,
                sweepAngle = 250f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(
                    this.size.width - inset * 2f,
                    this.size.height - inset * 2f,
                ),
                style = stroke,
            )
            ActionFeedbackStatus.QUEUED -> {
                drawCircle(color = foreground, radius = radius * .72f, center = center, style = stroke)
                drawLine(foreground,center,androidx.compose.ui.geometry.Offset(center.x,center.y-radius*.42f),strokeWidth,cap=StrokeCap.Round)
                drawLine(foreground,center,androidx.compose.ui.geometry.Offset(center.x+radius*.35f,center.y),strokeWidth,cap=StrokeCap.Round)
            }
            ActionFeedbackStatus.INFO -> {
                drawCircle(color = foreground, radius = radius, center = center, style = stroke)
                drawCircle(foreground,strokeWidth*.65f,androidx.compose.ui.geometry.Offset(center.x,this.size.height*.34f))
                drawLine(foreground,androidx.compose.ui.geometry.Offset(center.x,this.size.height*.46f),
                    androidx.compose.ui.geometry.Offset(center.x,this.size.height*.72f),strokeWidth,cap=StrokeCap.Round)
            }
            ActionFeedbackStatus.IDLE, ActionFeedbackStatus.CANCELLED -> drawCircle(color = foreground, radius = radius * .68f, center = center, style = stroke)
        }
    }
}
private fun ActionFeedbackStatus.feedbackGlyphLabel(): String = when(this) {
    ActionFeedbackStatus.IDLE -> "Idle"
    ActionFeedbackStatus.QUEUED -> "Queued"
    ActionFeedbackStatus.RUNNING -> "Running"
    ActionFeedbackStatus.INFO -> "Information"
    ActionFeedbackStatus.SUCCESS -> "Completed successfully"
    ActionFeedbackStatus.PARTIAL_SUCCESS -> "Partially completed"
    ActionFeedbackStatus.WARNING -> "Warning"
    ActionFeedbackStatus.ERROR -> "Failed"
    ActionFeedbackStatus.CANCELLED -> "Cancelled"
}
