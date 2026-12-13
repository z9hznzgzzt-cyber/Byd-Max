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

    private final UnitManager units;
    private int shownSpeed = -1;
    private int border;
    private int accent;
    private int muted;
    private int text;

    public SpeedGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        units=new UnitManager(context);
        border = context.getColor(R.color.dash_border);
        accent = context.getColor(R.color.dash_accent);
        muted = context.getColor(R.color.dash_muted);
        text = context.getColor(R.color.dash_text);
        if (isInEditMode()) shownSpeed = 50;
    }

    private ThemeManager.Gauge style = ThemeManager.Gauge.DIGITAL;

    void apply(ThemeManager.Palette p, ThemeManager.Gauge gauge) {
        style = gauge;
        border = p.border;
        muted = p.muted;
        text = p.text;
        accent = p.accent;
        invalidate();
    }

    private void analog(Canvas canvas, float x, float y, float r) {
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(captions);
        paint.setTextSize(r * .14f);
        for (int i = 0; i <= 36; i++) {
            double angle = Math.toRadians(145 + 250 * i / 36.0);
            float dx = (float)Math.cos(angle), dy = (float)Math.sin(angle);
            float inner = i % 6 == 0 ? .82f : .89f;
            paint.setStrokeWidth(i % 6 == 0 ? dp(2) : dp(1));
            paint.setColor(i % 6 == 0 ? text : muted);
            canvas.drawLine(x+r*inner*dx, y+r*inner*dy, x+r*.96f*dx, y+r*.96f*dy, paint);
            if (i % 6 == 0) canvas.drawText(Integer.toString(i*(units.miles()?20:30)/6), x+r*.69f*dx,
                    y+r*.69f*dy - (paint.ascent()+paint.descent())/2, paint);
        }
        paint.setColor(accent);
        if (shownSpeed >= 0) {
            canvas.save();
            canvas.rotate(145 + 250 * Math.min((float)units.distance(shownSpeed) / (units.miles()?120f:180f), 1f), x, y);
            paint.setStrokeWidth(r * .035f);
            canvas.drawLine(x, y, x+r*.8f, y, paint);
            canvas.restore();
        }
        canvas.drawCircle(x, y, r*.058f, paint);
        paint.setTextSize(r*.24f);
        canvas.drawText(shownSpeed < 0 ? "—" : Long.toString(Math.round(units.distance(shownSpeed))), x, y+r*.65f, paint);
        paint.setTextSize(r*.13f);
        paint.setColor(muted);
        canvas.drawText(units.speedUnit(), x, y+r*.85f, paint);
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
        paint.setStyle(Paint.Style.FILL);
        if (style == ThemeManager.Gauge.ANALOG) {
            analog(canvas, centerX, centerY, radius);
            return;
        }
        if (style == ThemeManager.Gauge.MINIMAL) {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(figures);
            paint.setTextSize(radius * 1.04f);
            paint.setColor(text);
            canvas.drawText(shownSpeed < 0 ? "—" : Long.toString(Math.round(units.distance(shownSpeed))), centerX, centerY + radius*.17f, paint);
            paint.setColor(accent);
            paint.setTypeface(captions);
            paint.setTextSize(radius*.18f);
            canvas.drawText(units.speedUnit(), centerX, centerY + radius*.52f, paint);
            return;
        }
        ring.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(7));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(border);
        canvas.drawArc(ring, 145, 250, false, paint);
        if (shownSpeed > 0) {
            paint.setColor(accent);
            canvas.drawArc(ring, 145, Math.min((float)units.distance(shownSpeed) / (units.miles()?120f:180f), 1f) * 250, false, paint);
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
        canvas.drawText(shownSpeed < 0 ? "—" : Long.toString(Math.round(units.distance(shownSpeed))),
                centerX, centerY + radius * 0.22f, paint);
        paint.setTypeface(captions);
        paint.setTextSize(dp(15));
        paint.setColor(muted);
        canvas.drawText(units.speedUnit(), centerX, centerY + radius * 0.48f, paint);
    }
}
