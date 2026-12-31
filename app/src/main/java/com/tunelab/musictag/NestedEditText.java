package com.tunelab.musictag;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.widget.EditText;

/**
 * 放在外层 ScrollView 里的多行输入框。
 *
 * 普通 EditText 的麻烦：手指落在框里，纵向手势会被外层 ScrollView 抢走，
 * 框里的长文本就翻不动。这里在“框里确实还能滚”的时候把外层拦住，
 * 滚到顶 / 到底了再交回去，让整页继续滚。
 */
public class NestedEditText extends EditText {

    private float downY;

    public NestedEditText(Context c) {
        super(c);
    }

    public NestedEditText(Context c, AttributeSet a) {
        super(c, a);
    }

    public NestedEditText(Context c, AttributeSet a, int s) {
        super(c, a, s);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = e.getY();
                hold(innerScrollable());
                break;
            case MotionEvent.ACTION_MOVE:
                if (innerScrollable()) {
                    float dy = e.getY() - downY;
                    boolean canDown = canScrollVertically(1);   // 文本还能往下翻
                    boolean canUp = canScrollVertically(-1);    // 还能往上翻
                    if ((dy < 0 && !canDown) || (dy > 0 && !canUp)) hold(false);
                    else hold(true);
                } else {
                    hold(false);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                hold(false);
                break;
            default:
                break;
        }
        return super.onTouchEvent(e);
    }

    private boolean innerScrollable() {
        return canScrollVertically(1) || canScrollVertically(-1);
    }

    private void hold(boolean v) {
        ViewParent p = getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(v);
    }
}