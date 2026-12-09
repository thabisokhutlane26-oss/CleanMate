package com.cleanmate.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;

public class StorageGaugeView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF arcBounds = new RectF();

    private final long used;
    private final long total;

    private final int accent;
    private final int track;
    private final int text;
    private final int muted;

    public StorageGaugeView(
            Context context,
            long used,
            long total,
            int accent,
            int track,
            int text,
            int muted) {

        super(context);

        this.used = Math.max(0L, used);
        this.total = Math.max(0L, total);
        this.accent = accent;
        this.track = track;
        this.text = text;
        this.muted = muted;

        float stroke = dp(12f);

        trackPaint.setColor(track);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeWidth(stroke);

        progressPaint.setColor(accent);
        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setStrokeWidth(stroke);

        percentPaint.setColor(text);
        percentPaint.setTextSize(dp(26f));
        percentPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        percentPaint.setTextAlign(Paint.Align.CENTER);

        captionPaint.setColor(muted);
        captionPaint.setTextSize(dp(11f));
        captionPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        captionPaint.setTextAlign(Paint.Align.CENTER);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;

        float halfStroke = progressPaint.getStrokeWidth() / 2f;
        float maxRadius = Math.min(getWidth(), getHeight()) / 2f - halfStroke - dp(2f);
        float radius = Math.max(0f, Math.min(Math.min(getWidth(), getHeight()) * 0.36f, maxRadius));

        arcBounds.set(
                cx - radius,
                cy - radius,
                cx + radius,
                cy + radius
        );

        float percentage = total > 0L
                ? Math.max(0f, Math.min(100f, used * 100f / total))
                : 0f;

        canvas.drawArc(arcBounds, -90f, 360f, false, trackPaint);

        if (percentage > 0f) {
            canvas.drawArc(arcBounds, -90f, percentage * 3.6f, false, progressPaint);
        }

        String percentText = String.format(Locale.US, "%.0f%%", percentage);
        Paint.FontMetrics metrics = percentPaint.getFontMetrics();
        float baseline = cy - (metrics.ascent + metrics.descent) / 2f - dp(4f);

        canvas.drawText(percentText, cx, baseline, percentPaint);
        canvas.drawText("Used", cx, cy + dp(18f), captionPaint);
    }
}
