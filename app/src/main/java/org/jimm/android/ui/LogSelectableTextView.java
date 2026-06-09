package org.jimm.android.ui;

import android.content.Context;
import android.text.Spannable;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatTextView;

import org.jimm.android.R;

/**
 * TextView that visually inverts selected text color while preserving existing log level spans.
 */
public class LogSelectableTextView extends AppCompatTextView {
    private int selectedTextColor;
    private int selectedBgColor;
    private ForegroundColorSpan activeFgSpan;
    private BackgroundColorSpan activeBgSpan;

    public LogSelectableTextView(Context context) {
        super(context);
        initColors();
    }

    public LogSelectableTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initColors();
    }

    public LogSelectableTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initColors();
    }

    private void initColors() {
        selectedTextColor = getResources().getColor(R.color.log_selection_text);
        selectedBgColor = getResources().getColor(R.color.log_selection_bg);
    }

    @Override
    protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        applySelectionSpans(selStart, selEnd);
    }

    private void applySelectionSpans(int selStart, int selEnd) {
        CharSequence text = getText();
        if (!(text instanceof Spannable)) {
            return;
        }
        Spannable spannable = (Spannable) text;

        if (activeFgSpan != null) {
            spannable.removeSpan(activeFgSpan);
            activeFgSpan = null;
        }
        if (activeBgSpan != null) {
            spannable.removeSpan(activeBgSpan);
            activeBgSpan = null;
        }

        if (selStart < 0 || selEnd < 0 || selStart == selEnd) {
            return;
        }
        if (selStart > selEnd) {
            int t = selStart;
            selStart = selEnd;
            selEnd = t;
        }

        if (selStart >= 0 && selEnd <= spannable.length()) {
            activeFgSpan = new ForegroundColorSpan(selectedTextColor);
            activeBgSpan = new BackgroundColorSpan(selectedBgColor);
            spannable.setSpan(activeFgSpan, selStart, selEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            spannable.setSpan(activeBgSpan, selStart, selEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
}