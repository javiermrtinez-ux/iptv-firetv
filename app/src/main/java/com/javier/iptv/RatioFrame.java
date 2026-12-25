package com.javier.iptv;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** Un marco de 16:9: su alto sale de su ancho. */
public final class RatioFrame extends FrameLayout {
    public RatioFrame(Context context, AttributeSet attrs) { super(context, attrs); }

    @Override
    protected void onMeasure(int width, int height) {
        int w = MeasureSpec.getSize(width);
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(w * 9 / 16, MeasureSpec.EXACTLY));
    }
}
