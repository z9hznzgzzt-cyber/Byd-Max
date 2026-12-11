package com.bydmax.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

public final class SpeedGaugeView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ring = new RectF();
    private final Typeface figures = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final Typeface captions = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private int shownSpeed = -1;
    private final int border;
    private final int accent;
    private final int muted;
    private final int text;

    public SpeedGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        border = context.getColor(R.color.dash_border);
        accent = context.getColor(R.color.dash_accent);
        muted = context.getColor(R.color.dash_muted);
        text = context.getColor(R.color.dash_text);
        if (isInEditMode()) shownSpeed = 50;
    }

    void setSpeed(int speed) {
        shownSpeed = speed;
        invalidate();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float centerX = getWidth() / 2f;
        float centerY = getHeight() * 0.55f;
        float radius = Math.min(centerX - dp(13), getHeight() * 0.45f - dp(5));
        if (radius < dp(35)) return;
        ring.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(7));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(border);
        canvas.drawArc(ring, 145, 250, false, paint);
        if (shownSpeed > 0) {
            paint.setColor(accent);
            canvas.drawArc(ring, 145, Math.min(shownSpeed / 180f, 1f) * 250, false, paint);
        }
        paint.setStrokeWidth(dp(1));
        for (int index = 0; index <= 20; index++) {
            double angle = Math.toRadians(145 + index * 12.5);
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            float outer = radius - dp(11);
            float inner = outer - dp(index % 5 == 0 ? 8 : 4);
            paint.setColor(index % 5 == 0 ? muted : border);
            canvas.drawLine(centerX + inner * cos, centerY + inner * sin,
                    centerX + outer * cos, centerY + outer * sin, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(figures);
        paint.setTextSize(radius * 0.87f);
        paint.setColor(text);
        canvas.drawText(shownSpeed < 0 ? "—" : Integer.toString(shownSpeed),
                centerX, centerY + radius * 0.22f, paint);
        paint.setTypeface(captions);
        paint.setTextSize(dp(15));
        paint.setColor(muted);
        canvas.drawText("km/h", centerX, centerY + radius * 0.48f, paint);
    }
}
