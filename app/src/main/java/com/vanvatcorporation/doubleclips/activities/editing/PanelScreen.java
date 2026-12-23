package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.R;

/** An empty docked panel (title, close button, scrolling content) for the panels that build their content in code. */
public class PanelScreen extends BaseEditSpecificAreaScreen {

    public LinearLayout content;
    public TextView title;

    public PanelScreen(Context context) { super(context); }

    public PanelScreen(Context context, AttributeSet attrs) { super(context, attrs); }

    public PanelScreen(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs, defStyleAttr); }

    @Override
    public void init() {
        super.init();
        content = findViewById(R.id.panelContent);
        title = findViewById(R.id.panelTitle);
    }

    public boolean isOpen() { return getVisibility() == VISIBLE; }
}
