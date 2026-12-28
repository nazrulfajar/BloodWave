package com.nazrulfajar.bloodwave;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Vektor sederhana untuk ikon BloodWave yang mengikuti path FigCraft. */
final class GlyphView extends View {
    static final int SEARCH = 1, HOME = 2, HOME_OUTLINE = 3, LIBRARY = 4, QUEUE = 5;
    static final int SUNSET = 6, HEADPHONES = 7, MOON = 8, MIC = 9;
    static final int PREV = 10, NEXT = 11, PLAY = 12, PAUSE = 13, STOP = 14;
    static final int REWIND = 15, FORWARD = 16, LYRICS = 17;
    static final int CHEV_UP = 18, CHEV_DOWN = 19, CHEV_LEFT = 20, CHEV_RIGHT = 21;
    static final int CLOSE = 22, DOTS = 23, HEART = 24, DEVICE = 25, PLAYLIST = 26;
    static final int RECENT = 27, SETTINGS = 28, WAVE = 29, LOGO = 30;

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
        stroke.setStrokeWidth(2.05f);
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

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, stroke);
    }

    private void poly(Canvas c, float[][] pts, boolean close) {
        path.reset();
        path.moveTo(pts[0][0], pts[0][1]);
        for (int i = 1; i < pts.length; i++) path.lineTo(pts[i][0], pts[i][1]);
        if (close) path.close();
        c.drawPath(path, stroke);
    }

    private void drawIcon(Canvas c, int k) {
        switch (k) {
            case SEARCH: {
                c.drawCircle(9.6f, 9.6f, 7.4f, stroke);
                line(c, 15.2f, 15.2f, 21f, 21f);
                break;
            }
            case HOME: {
                path.reset();
                path.moveTo(12f, 1.8f); path.lineTo(22f, 10.4f); path.lineTo(2f, 10.4f); path.close();
                c.drawPath(path, fill);
                c.drawRect(2.2f, 10.4f, 8.5f, 22f, fill);
                c.drawRect(15.5f, 10.4f, 21.8f, 22f, fill);
                c.drawRect(8.5f, 10.4f, 15.5f, 15f, fill);
                break;
            }
            case HOME_OUTLINE: {
                poly(c, new float[][]{{2.5f, 11f}, {12f, 2.5f}, {21.5f, 11f}}, false);
                poly(c, new float[][]{{3f, 11f}, {3f, 21.5f}, {9f, 21.5f}, {9f, 15f}, {15f, 15f}, {15f, 21.5f}, {21f, 21.5f}, {21f, 11f}}, false);
                break;
            }
            case LIBRARY: {
                line(c, 3f, 4f, 15f, 4f);
                line(c, 6f, 2f, 12f, 2f);
                rect.set(2f, 8f, 22f, 22f);
                c.drawRoundRect(rect, 2.5f, 2.5f, stroke);
                path.reset();
                path.moveTo(14.5f, 11.5f);
                path.lineTo(14.5f, 17.4f);
                path.moveTo(17.2f, 11.2f);
                path.lineTo(17.2f, 16.8f);
                c.drawPath(path, stroke);
                c.drawCircle(12f, 17.4f, 2.5f, stroke);
                break;
            }
            case QUEUE: {
                line(c, 1.6f, 3f, 22.4f, 3f);
                line(c, 1.6f, 10f, 12.5f, 10f);
                line(c, 1.6f, 17f, 12.5f, 17f);
                poly(c, new float[][]{{17.3f, 8.3f}, {22.2f, 12.7f}, {17.3f, 17f}}, true);
                break;
            }
            case SUNSET: {
                rect.set(4.5f, 7.5f, 19.5f, 22.5f);
                c.drawArc(rect, 180f, 180f, false, stroke);
                line(c, 1.5f, 15f, 22.5f, 15f);
                line(c, 4.5f, 19f, 19.5f, 19f);
                line(c, 12f, 1.5f, 12f, 4.5f);
                line(c, 2.5f, 5.5f, 4.5f, 7.5f);
                line(c, 21.5f, 5.5f, 19.5f, 7.5f);
                break;
            }
            case HEADPHONES: {
                rect.set(2.5f, 2.5f, 21.5f, 21.5f);
                c.drawArc(rect, 180f, 180f, false, stroke);
                line(c, 2.5f, 12f, 2.5f, 16f);
                line(c, 21.5f, 12f, 21.5f, 16f);
                rect.set(2f, 13.5f, 7.2f, 22f);
                c.drawRoundRect(rect, 1.5f, 1.5f, stroke);
                rect.set(16.8f, 13.5f, 22f, 22f);
                c.drawRoundRect(rect, 1.5f, 1.5f, stroke);
                break;
            }
            case MOON: {
                path.reset();
                path.moveTo(20.2f, 16.5f);
                path.cubicTo(17.5f, 19.2f, 13.4f, 20.3f, 9.8f, 19.2f);
                path.cubicTo(5.7f, 18f, 2.7f, 14.2f, 3.1f, 10f);
                path.cubicTo(3.5f, 5.8f, 6.6f, 2.4f, 10.8f, 1.9f);
                path.cubicTo(8.1f, 6.6f, 9.9f, 12.6f, 14.8f, 15f);
                path.cubicTo(16.5f, 15.8f, 18.4f, 16.4f, 20.2f, 16.5f);
                c.drawPath(path, stroke);
                line(c, 17.5f, 2f, 17.5f, 8f);
                line(c, 14.5f, 5f, 20.5f, 5f);
                break;
            }
            case MIC: {
                rect.set(8f, 1.5f, 16f, 14.5f);
                c.drawRoundRect(rect, 4f, 4f, stroke);
                rect.set(4f, 4.5f, 20f, 20.5f);
                c.drawArc(rect, 0f, 180f, false, stroke);
                line(c, 12f, 16.5f, 12f, 21.5f);
                line(c, 8f, 21.5f, 16f, 21.5f);
                break;
            }
            case PREV: {
                c.drawRoundRect(new RectF(2.2f, 4.5f, 4.6f, 19.5f), 0.6f, 0.6f, fill);
                path.reset(); path.moveTo(20.5f, 4.5f); path.lineTo(7f, 12f); path.lineTo(20.5f, 19.5f); path.close();
                c.drawPath(path, fill);
                break;
            }
            case NEXT: {
                c.drawRoundRect(new RectF(19.4f, 4.5f, 21.8f, 19.5f), 0.6f, 0.6f, fill);
                path.reset(); path.moveTo(3.5f, 4.5f); path.lineTo(17f, 12f); path.lineTo(3.5f, 19.5f); path.close();
                c.drawPath(path, fill);
                break;
            }
            case PLAY: {
                path.reset(); path.moveTo(7f, 3.5f); path.lineTo(20f, 12f); path.lineTo(7f, 20.5f); path.close();
                c.drawPath(path, fill);
                break;
            }
            case PAUSE: {
                c.drawRoundRect(new RectF(5f, 4f, 10.2f, 20f), 1.2f, 1.2f, fill);
                c.drawRoundRect(new RectF(13.8f, 4f, 19f, 20f), 1.2f, 1.2f, fill);
                break;
            }
            case STOP: {
                c.drawRoundRect(new RectF(5f, 5f, 19f, 19f), 1.5f, 1.5f, fill);
                break;
            }
            case REWIND: {
                rect.set(3.5f, 5.5f, 20.5f, 22.5f);
                c.drawArc(rect, 200f, 250f, false, stroke);
                poly(c, new float[][]{{2.8f, 2f}, {2.8f, 8f}, {8.8f, 8f}}, false);
                break;
            }
            case FORWARD: {
                rect.set(3.5f, 5.5f, 20.5f, 22.5f);
                c.drawArc(rect, 90f, 250f, false, stroke);
                poly(c, new float[][]{{21.2f, 2f}, {21.2f, 8f}, {15.2f, 8f}}, false);
                break;
            }
            case LYRICS: {
                path.reset();
                path.moveTo(5f, 2.5f); path.lineTo(19f, 2.5f);
                path.quadTo(21.8f, 2.5f, 21.8f, 5.3f);
                path.lineTo(21.8f, 15.2f); path.quadTo(21.8f, 18f, 19f, 18f);
                path.lineTo(10.2f, 18f); path.lineTo(4.3f, 22f); path.lineTo(4.3f, 18f);
                path.quadTo(2f, 18f, 2f, 15.2f); path.lineTo(2f, 5.3f); path.quadTo(2f, 2.5f, 5f, 2.5f);
                c.drawPath(path, stroke);
                line(c, 6.5f, 7.5f, 17.3f, 7.5f);
                line(c, 6.5f, 12.2f, 13f, 12.2f);
                break;
            }
            case CHEV_UP: poly(c, new float[][]{{4f, 16f}, {12f, 8f}, {20f, 16f}}, false); break;
            case CHEV_DOWN: poly(c, new float[][]{{4f, 8f}, {12f, 16f}, {20f, 8f}}, false); break;
            case CHEV_LEFT: poly(c, new float[][]{{16f, 4f}, {8f, 12f}, {16f, 20f}}, false); break;
            case CHEV_RIGHT: poly(c, new float[][]{{8f, 4f}, {16f, 12f}, {8f, 20f}}, false); break;
            case CLOSE: {
                line(c, 4.5f, 4.5f, 19.5f, 19.5f);
                line(c, 19.5f, 4.5f, 4.5f, 19.5f);
                break;
            }
            case DOTS: {
                c.drawCircle(12f, 5f, 2.1f, fill);
                c.drawCircle(12f, 12f, 2.1f, fill);
                c.drawCircle(12f, 19f, 2.1f, fill);
                break;
            }
            case HEART: {
                c.drawCircle(7.6f, 8.2f, 5.6f, fill);
                c.drawCircle(16.4f, 8.2f, 5.6f, fill);
                path.reset(); path.moveTo(2.5f, 10.5f); path.lineTo(21.5f, 10.5f); path.lineTo(12f, 22f); path.close();
                c.drawPath(path, fill);
                break;
            }
            case DEVICE: {
                rect.set(4.5f, 2f, 19.5f, 22f);
                c.drawRoundRect(rect, 2.5f, 2.5f, stroke);
                line(c, 9.5f, 5.5f, 14.5f, 5.5f);
                line(c, 9.5f, 18.5f, 14.5f, 18.5f);
                break;
            }
            case PLAYLIST: {
                line(c, 2f, 3f, 14f, 3f);
                line(c, 2f, 8f, 11f, 8f);
                line(c, 2f, 13f, 8f, 13f);
                path.reset();
                path.moveTo(17f, 4f); path.lineTo(17f, 17f);
                path.moveTo(17f, 4f); path.lineTo(22f, 2.5f); path.lineTo(22f, 6f); path.lineTo(17f, 7.5f);
                c.drawPath(path, stroke);
                c.drawCircle(13.5f, 17.4f, 3.6f, stroke);
                break;
            }
            case RECENT: {
                rect.set(3f, 4f, 21f, 22f);
                c.drawArc(rect, 210f, 250f, false, stroke);
                poly(c, new float[][]{{2.5f, 2f}, {2.5f, 8f}, {8.5f, 8f}}, false);
                line(c, 12f, 8f, 12f, 13.5f);
                line(c, 12f, 13.5f, 16f, 15.8f);
                break;
            }
            case SETTINGS: {
                c.drawCircle(12f, 12f, 4.5f, stroke);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    line(c, 12 + (float) Math.cos(a) * 7f, 12 + (float) Math.sin(a) * 7f,
                            12 + (float) Math.cos(a) * 10.3f, 12 + (float) Math.sin(a) * 10.3f);
                }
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
            default: break;
        }
    }
}
