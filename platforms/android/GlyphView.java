package com.nazrulfajar.bloodwave;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Vektor ikon BloodWave dari ekspor SVG FigCraft. */
final class GlyphView extends View {
    static final int SEARCH = 1, HOME = 2, HOME_OUTLINE = 3, LIBRARY = 4, QUEUE = 5;
    static final int SUNSET = 6, HEADPHONES = 7, MOON = 8, MIC = 9;
    static final int PREV = 10, NEXT = 11, PLAY = 12, PAUSE = 13, STOP = 14;
    static final int REWIND = 15, FORWARD = 16, LYRICS = 17;
    static final int CHEV_UP = 18, CHEV_DOWN = 19, CHEV_LEFT = 20, CHEV_RIGHT = 21;
    static final int CLOSE = 22, DOTS = 23, HEART = 24, DEVICE = 25, PLAYLIST = 26;
    static final int RECENT = 27, SETTINGS = 28, WAVE = 29, LOGO = 30;
    static final int FILE = 31, SHUFFLE = 32, NOTE = 33, FADE = 34, THEME = 35;
    static final int TEXT = 36, WIFI = 37, ARTIST = 38, ALBUM = 39, CHART = 40, REPEAT = 41;

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private int kind;
    private int color;
    private String label;

    GlyphView(Context context, int kind, int color) {
        super(context);
        this.kind = kind;
        this.color = color;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setKind(int kind) { this.kind = kind; invalidate(); }
    void setGlyphColor(int color) { this.color = color; invalidate(); }
    void setLabel(String label) { this.label = label; invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (kind == LOGO) {
            drawLogo(canvas, w, h);
            return;
        }
        float s = Math.min(w, h) / 24f;
        float ox = (w - 24f * s) * 0.5f, oy = (h - 24f * s) * 0.5f;
        stroke.setColor(color);
        fill.setColor(color);
        canvas.save();
        canvas.translate(ox, oy);
        canvas.scale(s, s);
        drawIcon(canvas, kind);
        canvas.restore();
        if (label != null && !label.isEmpty()) {
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(color);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            tp.setTextSize(w * 0.24f);
            Paint.FontMetrics fm = tp.getFontMetrics();
            float baseline = h * 0.5f - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(label, w * 0.5f, baseline, tp);
        }
    }

    private void drawLogo(Canvas canvas, int w, int h) {
        float[] hs = {10f, 21f, 33f, 18f, 27f, 12f};
        float sx = w / 34f, sy = h / 36f;
        fill.setColor(color);
        for (int i = 0; i < hs.length; i++) {
            float x = (i * 6f) * sx;
            float bw = 3.5f * sx;
            float bh = hs[i] * sy;
            float top = (h - bh) * 0.5f;
            rect.set(x, top, x + bw, top + bh);
            canvas.drawRoundRect(rect, bw * 0.5f, bw * 0.5f, fill);
        }
    }

    private void drawIcon(Canvas c, int k) {
        switch (k) {
            case DOTS: {
                c.drawCircle(12f, 5f, 2.1f, fill);
                c.drawCircle(12f, 12f, 2.1f, fill);
                c.drawCircle(12f, 19f, 2.1f, fill);
                break;
            }
            case STOP: {
                rect.set(5f, 5f, 19f, 19f);
                c.drawRoundRect(rect, 1.5f, 1.5f, fill);
                break;
            }
            case WAVE: {
                float[] hs = {10f, 18f, 7f, 14f, 9f};
                for (int i = 0; i < hs.length; i++) {
                    float x = 1.5f + i * 4.8f;
                    float top = (24f - hs[i]) * 0.5f;
                    rect.set(x, top, x + 3f, top + hs[i]);
                    c.drawRoundRect(rect, 1.5f, 1.5f, fill);
                }
                break;
            }
            default:
                GlyphPaths.draw(c, k, stroke, fill, path);
                break;
        }
    }
}
