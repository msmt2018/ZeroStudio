package com.zerostudio.idea.layouteditor.editor.palette.text;

import android.content.Context;
import android.graphics.Canvas;
import androidx.appcompat.widget.AppCompatAutoCompleteTextView;

import com.zerostudio.idea.layouteditor.utils.Constants;
import com.zerostudio.idea.layouteditor.utils.Utils;

public class AutoCompleteTextViewDesign extends AppCompatAutoCompleteTextView {

    private boolean drawStrokeEnabled;
    private boolean isBlueprint;

    public AutoCompleteTextViewDesign(Context context) {
        super(context);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);

        if (drawStrokeEnabled)
            Utils.drawDashPathStroke(
                this, canvas, isBlueprint ? Constants.BLUEPRINT_DASH_COLOR : Constants.DESIGN_DASH_COLOR);
    }

    public void setStrokeEnabled(boolean enabled) {
        drawStrokeEnabled = enabled;
        invalidate();
    }

    @Override
    public void draw(Canvas canvas) {
        if (isBlueprint) Utils.drawDashPathStroke(this, canvas, Constants.BLUEPRINT_DASH_COLOR);
        else super.draw(canvas);
    }

    public void setBlueprint(boolean isBlueprint) {
        this.isBlueprint = isBlueprint;
        invalidate();
    }
}
