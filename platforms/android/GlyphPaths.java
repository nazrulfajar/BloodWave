package com.nazrulfajar.bloodwave;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Vektor ikon FigCraft; dibangkitkan dari docs/design/icons/*.svg. */
final class GlyphPaths {
    private GlyphPaths() {}

    static void draw(Canvas c, int kind, Paint stroke, Paint fill, Path path) {
        switch (kind) {
            case GlyphView.SEARCH:
                drawSearch(c, stroke, fill, path);
                break;
            case GlyphView.HOME:
                drawHome(c, stroke, fill, path);
                break;
            case GlyphView.HOME_OUTLINE:
                drawHomeOff(c, stroke, fill, path);
                break;
            case GlyphView.LIBRARY:
                drawLibrary(c, stroke, fill, path);
                break;
            case GlyphView.QUEUE:
                drawQueue(c, stroke, fill, path);
                break;
            case GlyphView.SUNSET:
                drawSunset(c, stroke, fill, path);
                break;
            case GlyphView.HEADPHONES:
                drawHeadphones(c, stroke, fill, path);
                break;
            case GlyphView.MOON:
                drawMoon(c, stroke, fill, path);
                break;
            case GlyphView.MIC:
                drawMic(c, stroke, fill, path);
                break;
            case GlyphView.PREV:
                drawPrev(c, stroke, fill, path);
                break;
            case GlyphView.NEXT:
                drawNext(c, stroke, fill, path);
                break;
            case GlyphView.PLAY:
                drawPlay(c, stroke, fill, path);
                break;
            case GlyphView.PAUSE:
                drawPause(c, stroke, fill, path);
                break;
            case GlyphView.REWIND:
                drawRewind(c, stroke, fill, path);
                break;
            case GlyphView.FORWARD:
                drawForward(c, stroke, fill, path);
                break;
            case GlyphView.LYRICS:
                drawLyrics(c, stroke, fill, path);
                break;
            case GlyphView.CHEV_UP:
                drawChevronUp(c, stroke, fill, path);
                break;
            case GlyphView.CHEV_DOWN:
                drawChevronDown(c, stroke, fill, path);
                break;
            case GlyphView.CHEV_LEFT:
                drawChevronLeft(c, stroke, fill, path);
                break;
            case GlyphView.CHEV_RIGHT:
                drawChevronSmall(c, stroke, fill, path);
                break;
            case GlyphView.CLOSE:
                drawClose(c, stroke, fill, path);
                break;
            case GlyphView.HEART:
                drawHeart(c, stroke, fill, path);
                break;
            case GlyphView.DEVICE:
                drawDevice(c, stroke, fill, path);
                break;
            case GlyphView.PLAYLIST:
                drawPlaylist(c, stroke, fill, path);
                break;
            case GlyphView.RECENT:
                drawRecent(c, stroke, fill, path);
                break;
            case GlyphView.SETTINGS:
                drawSettings(c, stroke, fill, path);
                break;
            case GlyphView.ARTIST:
                drawArtist(c, stroke, fill, path);
                break;
            case GlyphView.ALBUM:
                drawAlbum(c, stroke, fill, path);
                break;
            case GlyphView.CHART:
                drawChart(c, stroke, fill, path);
                break;
            case GlyphView.FILE:
                drawFile(c, stroke, fill, path);
                break;
            case GlyphView.SHUFFLE:
                drawShuffle(c, stroke, fill, path);
                break;
            case GlyphView.REPEAT:
                drawRepeat(c, stroke, fill, path);
                break;
            case GlyphView.NOTE:
                drawNote(c, stroke, fill, path);
                break;
            case GlyphView.FADE:
                drawFade(c, stroke, fill, path);
                break;
            case GlyphView.THEME:
                drawTheme(c, stroke, fill, path);
                break;
            case GlyphView.TEXT:
                drawText(c, stroke, fill, path);
                break;
            case GlyphView.WIFI:
                drawWifi(c, stroke, fill, path);
                break;
            default:
                break;
        }
    }

    private static void drawSearch(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.95f, 3.05f);
        path.reset();
        path.moveTo(13.1f, 12.9f);
        path.lineTo(18.1f, 17.9f);
        path.moveTo(14.8f, 7.4f);
        path.cubicTo(14.8f, 11.487f, 11.487f, 14.8f, 7.4f, 14.8f);
        path.cubicTo(3.313f, 14.8f, 0.0f, 11.487f, 0.0f, 7.4f);
        path.cubicTo(0.0f, 3.313f, 3.313f, 0.0f, 7.4f, 0.0f);
        path.cubicTo(11.487f, 0.0f, 14.8f, 3.313f, 14.8f, 7.4f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawHome(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 2.75f);
        path.reset();
        path.moveTo(0.0f, 7.5f);
        path.lineTo(9.0f, 0.0f);
        path.lineTo(18.0f, 7.5f);
        path.lineTo(18.0f, 17.5f);
        path.cubicTo(18.0f, 18.167f, 17.667f, 18.5f, 17.0f, 18.5f);
        path.lineTo(12.0f, 18.5f);
        path.lineTo(12.0f, 11.5f);
        path.lineTo(6.0f, 11.5f);
        path.lineTo(6.0f, 18.5f);
        path.lineTo(1.0f, 18.5f);
        path.cubicTo(0.333f, 18.5f, 0.0f, 18.167f, 0.0f, 17.5f);
        path.lineTo(0.0f, 7.5f);
        path.close();
        c.drawPath(path, fill);
        c.restore();
    }

    private static void drawHomeOff(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 2.75f);
        path.reset();
        path.moveTo(0.0f, 7.5f);
        path.lineTo(9.0f, 0.0f);
        path.lineTo(18.0f, 7.5f);
        path.lineTo(18.0f, 17.5f);
        path.cubicTo(18.0f, 18.167f, 17.667f, 18.5f, 17.0f, 18.5f);
        path.lineTo(12.0f, 18.5f);
        path.lineTo(12.0f, 11.5f);
        path.lineTo(6.0f, 11.5f);
        path.lineTo(6.0f, 18.5f);
        path.lineTo(1.0f, 18.5f);
        path.cubicTo(0.333f, 18.5f, 0.0f, 18.167f, 0.0f, 17.5f);
        path.lineTo(0.0f, 7.5f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawLibrary(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(4.0f, 2.5f);
        path.reset();
        path.moveTo(2.0f, 3.0f);
        path.lineTo(14.0f, 3.0f);
        path.moveTo(4.0f, 0.0f);
        path.lineTo(12.0f, 0.0f);
        path.moveTo(9.5f, 9.0f);
        path.lineTo(9.5f, 14.5f);
        path.cubicTo(9.5f, 15.833f, 8.833f, 16.5f, 7.5f, 16.5f);
        path.cubicTo(5.833f, 16.5f, 5.4f, 15.867f, 6.2f, 14.6f);
        path.cubicTo(6.733f, 13.933f, 7.833f, 13.6f, 9.5f, 13.6f);
        path.moveTo(9.5f, 9.0f);
        path.lineTo(12.0f, 8.5f);
        path.moveTo(0.0f, 8.0f);
        path.cubicTo(0.0f, 6.667f, 0.667f, 6.0f, 2.0f, 6.0f);
        path.lineTo(14.0f, 6.0f);
        path.cubicTo(15.333f, 6.0f, 16.0f, 6.667f, 16.0f, 8.0f);
        path.lineTo(16.0f, 17.0f);
        path.cubicTo(16.0f, 18.333f, 15.333f, 19.0f, 14.0f, 19.0f);
        path.lineTo(2.0f, 19.0f);
        path.cubicTo(0.667f, 19.0f, 0.0f, 18.333f, 0.0f, 17.0f);
        path.lineTo(0.0f, 8.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawQueue(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.25f, 5.0f);
        path.reset();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(18.5f, 0.0f);
        path.moveTo(0.0f, 7.0f);
        path.lineTo(9.5f, 7.0f);
        path.moveTo(0.0f, 14.0f);
        path.lineTo(9.5f, 14.0f);
        path.moveTo(14.5f, 5.0f);
        path.lineTo(19.5f, 9.5f);
        path.lineTo(14.5f, 14.0f);
        path.lineTo(14.5f, 5.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawSunset(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.0f, 3.5f);
        path.reset();
        path.moveTo(0.0f, 13.0f);
        path.lineTo(20.0f, 13.0f);
        path.moveTo(3.0f, 17.0f);
        path.lineTo(17.0f, 17.0f);
        path.moveTo(4.0f, 13.0f);
        path.cubicTo(4.0f, 9.686f, 6.686f, 7.0f, 10.0f, 7.0f);
        path.cubicTo(13.314f, 7.0f, 16.0f, 9.686f, 16.0f, 13.0f);
        path.moveTo(10.0f, 0.0f);
        path.lineTo(10.0f, 3.0f);
        path.moveTo(1.0f, 4.0f);
        path.lineTo(3.0f, 6.0f);
        path.moveTo(19.0f, 4.0f);
        path.lineTo(17.0f, 6.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawHeadphones(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 3.0f);
        path.reset();
        path.moveTo(0.0f, 13.0f);
        path.lineTo(0.0f, 9.0f);
        path.cubicTo(0.0f, 4.029f, 4.029f, 0.0f, 9.0f, 0.0f);
        path.cubicTo(13.971f, 0.0f, 18.0f, 4.029f, 18.0f, 9.0f);
        path.lineTo(18.0f, 13.0f);
        path.moveTo(0.0f, 11.0f);
        path.cubicTo(0.0f, 10.333f, 0.333f, 10.0f, 1.0f, 10.0f);
        path.lineTo(4.0f, 10.0f);
        path.lineTo(4.0f, 18.0f);
        path.lineTo(2.0f, 18.0f);
        path.cubicTo(0.667f, 18.0f, 0.0f, 17.333f, 0.0f, 16.0f);
        path.lineTo(0.0f, 11.0f);
        path.close();
        path.moveTo(18.0f, 11.0f);
        path.cubicTo(18.0f, 10.333f, 17.667f, 10.0f, 17.0f, 10.0f);
        path.lineTo(14.0f, 10.0f);
        path.lineTo(14.0f, 18.0f);
        path.lineTo(16.0f, 18.0f);
        path.cubicTo(17.333f, 18.0f, 18.0f, 17.333f, 18.0f, 16.0f);
        path.lineTo(18.0f, 11.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawMoon(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.531f, 3.119f);
        path.reset();
        path.moveTo(13.939f, 0.0f);
        path.lineTo(13.939f, 6.0f);
        path.moveTo(10.939f, 3.0f);
        path.lineTo(16.939f, 3.0f);
        path.moveTo(16.939f, 13.0f);
        path.cubicTo(14.987f, 16.656f, 10.79f, 18.506f, 6.774f, 17.481f);
        path.cubicTo(2.758f, 16.456f, -0.039f, 12.82f, 0.0f, 8.676f);
        path.cubicTo(0.04f, 4.531f, 2.904f, 0.949f, 6.939f, 0.0f);
        path.cubicTo(5.274f, 3.119f, 5.589f, 6.924f, 7.745f, 9.727f);
        path.cubicTo(9.9f, 12.529f, 13.497f, 13.81f, 16.939f, 13.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawMic(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(5.0f, 2.5f);
        path.reset();
        path.moveTo(0.0f, 8.0f);
        path.cubicTo(0.0f, 11.866f, 3.134f, 15.0f, 7.0f, 15.0f);
        path.cubicTo(10.866f, 15.0f, 14.0f, 11.866f, 14.0f, 8.0f);
        path.moveTo(7.0f, 15.0f);
        path.lineTo(7.0f, 19.0f);
        path.moveTo(4.0f, 19.0f);
        path.lineTo(10.0f, 19.0f);
        path.moveTo(4.0f, 3.0f);
        path.cubicTo(4.0f, 1.343f, 5.343f, 0.0f, 7.0f, 0.0f);
        path.cubicTo(8.657f, 0.0f, 10.0f, 1.343f, 10.0f, 3.0f);
        path.lineTo(10.0f, 9.0f);
        path.cubicTo(10.0f, 10.657f, 8.657f, 12.0f, 7.0f, 12.0f);
        path.cubicTo(5.343f, 12.0f, 4.0f, 10.657f, 4.0f, 9.0f);
        path.lineTo(4.0f, 3.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawPrev(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(4.0f, 4.0f);
        path.reset();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(2.8f, 0.0f);
        path.lineTo(2.8f, 16.0f);
        path.lineTo(0.0f, 16.0f);
        path.lineTo(0.0f, 0.0f);
        path.close();
        path.moveTo(16.0f, 0.0f);
        path.lineTo(4.0f, 8.0f);
        path.lineTo(16.0f, 16.0f);
        path.lineTo(16.0f, 0.0f);
        path.close();
        c.drawPath(path, fill);
        c.restore();
    }

    private static void drawNext(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(4.0f, 4.0f);
        path.reset();
        path.moveTo(13.2f, 0.0f);
        path.lineTo(16.0f, 0.0f);
        path.lineTo(16.0f, 16.0f);
        path.lineTo(13.2f, 16.0f);
        path.lineTo(13.2f, 0.0f);
        path.close();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(12.0f, 8.0f);
        path.lineTo(0.0f, 16.0f);
        path.lineTo(0.0f, 0.0f);
        path.close();
        c.drawPath(path, fill);
        c.restore();
    }

    private static void drawPlay(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(4.5f, 2.5f);
        path.reset();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(15.0f, 9.5f);
        path.lineTo(0.0f, 19.0f);
        path.lineTo(0.0f, 0.0f);
        path.close();
        c.drawPath(path, fill);
        c.restore();
    }

    private static void drawPause(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(5.0f, 3.0f);
        path.reset();
        path.moveTo(1.0f, 0.0f);
        path.lineTo(4.0f, 0.0f);
        path.cubicTo(4.667f, 0.0f, 5.0f, 0.333f, 5.0f, 1.0f);
        path.lineTo(5.0f, 17.0f);
        path.cubicTo(5.0f, 17.667f, 4.667f, 18.0f, 4.0f, 18.0f);
        path.lineTo(1.0f, 18.0f);
        path.cubicTo(0.333f, 18.0f, 0.0f, 17.667f, 0.0f, 17.0f);
        path.lineTo(0.0f, 1.0f);
        path.cubicTo(0.0f, 0.333f, 0.333f, 0.0f, 1.0f, 0.0f);
        path.close();
        path.moveTo(10.0f, 0.0f);
        path.lineTo(13.0f, 0.0f);
        path.cubicTo(13.667f, 0.0f, 14.0f, 0.333f, 14.0f, 1.0f);
        path.lineTo(14.0f, 17.0f);
        path.cubicTo(14.0f, 17.667f, 13.667f, 18.0f, 13.0f, 18.0f);
        path.lineTo(10.0f, 18.0f);
        path.cubicTo(9.333f, 18.0f, 9.0f, 17.667f, 9.0f, 17.0f);
        path.lineTo(9.0f, 1.0f);
        path.cubicTo(9.0f, 0.333f, 9.333f, 0.0f, 10.0f, 0.0f);
        path.close();
        c.drawPath(path, fill);
        c.restore();
    }

    private static void drawRewind(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.771f, 2.455f);
        path.reset();
        path.moveTo(0.8f, 5.2f);
        path.cubicTo(2.949f, 1.247f, 7.598f, -0.629f, 11.889f, 0.726f);
        path.cubicTo(16.18f, 2.081f, 18.909f, 6.286f, 18.398f, 10.757f);
        path.cubicTo(17.887f, 15.227f, 14.279f, 18.709f, 9.794f, 19.061f);
        path.cubicTo(5.308f, 19.413f, 1.202f, 16.536f, 0.0f, 12.2f);
        path.moveTo(0.8f, 0.0f);
        path.lineTo(0.8f, 5.4f);
        path.lineTo(6.2f, 5.4f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawForward(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.771f, 2.455f);
        path.reset();
        path.moveTo(17.659f, 5.2f);
        path.cubicTo(15.51f, 1.247f, 10.861f, -0.629f, 6.57f, 0.726f);
        path.cubicTo(2.279f, 2.081f, -0.45f, 6.286f, 0.061f, 10.757f);
        path.cubicTo(0.572f, 15.227f, 4.18f, 18.709f, 8.665f, 19.061f);
        path.cubicTo(13.151f, 19.413f, 17.257f, 16.536f, 18.459f, 12.2f);
        path.moveTo(17.659f, 0.0f);
        path.lineTo(17.659f, 5.4f);
        path.lineTo(12.259f, 5.4f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawLyrics(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.0f, 2.5f);
        path.reset();
        path.moveTo(5.0f, 5.0f);
        path.lineTo(15.0f, 5.0f);
        path.moveTo(5.0f, 10.0f);
        path.lineTo(11.0f, 10.0f);
        path.moveTo(3.0f, 0.0f);
        path.lineTo(17.0f, 0.0f);
        path.cubicTo(19.0f, 0.0f, 20.0f, 1.0f, 20.0f, 3.0f);
        path.lineTo(20.0f, 12.0f);
        path.cubicTo(20.0f, 14.0f, 19.0f, 15.0f, 17.0f, 15.0f);
        path.lineTo(9.0f, 15.0f);
        path.lineTo(3.0f, 19.0f);
        path.lineTo(3.0f, 15.0f);
        path.cubicTo(1.0f, 15.0f, 0.0f, 14.0f, 0.0f, 12.0f);
        path.lineTo(0.0f, 3.0f);
        path.cubicTo(0.0f, 1.0f, 1.0f, 0.0f, 3.0f, 0.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawChevronUp(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(5.0f, 8.5f);
        path.reset();
        path.moveTo(0.0f, 7.0f);
        path.lineTo(7.0f, 0.0f);
        path.lineTo(14.0f, 7.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawChevronDown(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(5.0f, 8.5f);
        path.reset();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(7.0f, 7.0f);
        path.lineTo(14.0f, 0.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawChevronLeft(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(8.5f, 5.0f);
        path.reset();
        path.moveTo(7.0f, 0.0f);
        path.lineTo(0.0f, 7.0f);
        path.lineTo(7.0f, 14.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawChevronSmall(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(9.5f, 7.0f);
        path.reset();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(5.0f, 5.0f);
        path.lineTo(0.0f, 10.0f);
        stroke.setStrokeWidth(2.3f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawClose(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(5.0f, 5.0f);
        path.reset();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(14.0f, 14.0f);
        path.moveTo(14.0f, 0.0f);
        path.lineTo(0.0f, 14.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawHeart(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.0f, 3.125f);
        path.reset();
        path.moveTo(10.0f, 17.747f);
        path.cubicTo(7.0f, 15.347f, 0.0f, 10.747f, 0.0f, 5.047f);
        path.cubicTo(0.0f, -0.253f, 6.0f, -1.953f, 10.0f, 2.747f);
        path.cubicTo(14.0f, -1.953f, 20.0f, -0.253f, 20.0f, 5.047f);
        path.cubicTo(20.0f, 10.747f, 13.0f, 15.347f, 10.0f, 17.747f);
        path.close();
        stroke.setStrokeWidth(1.0f);
        c.drawPath(path, fill);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawDevice(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(5.0f, 2.0f);
        path.reset();
        path.moveTo(5.0f, 16.8f);
        path.lineTo(9.0f, 16.8f);
        path.moveTo(5.0f, 3.0f);
        path.lineTo(9.0f, 3.0f);
        path.moveTo(2.0f, 0.0f);
        path.lineTo(12.0f, 0.0f);
        path.cubicTo(13.333f, 0.0f, 14.0f, 0.667f, 14.0f, 2.0f);
        path.lineTo(14.0f, 18.0f);
        path.cubicTo(14.0f, 19.333f, 13.333f, 20.0f, 12.0f, 20.0f);
        path.lineTo(2.0f, 20.0f);
        path.cubicTo(0.667f, 20.0f, 0.0f, 19.333f, 0.0f, 18.0f);
        path.lineTo(0.0f, 2.0f);
        path.cubicTo(0.0f, 0.667f, 0.667f, 0.0f, 2.0f, 0.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawPlaylist(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 3.5f);
        path.reset();
        path.moveTo(0.0f, 1.0f);
        path.lineTo(10.0f, 1.0f);
        path.moveTo(0.0f, 6.0f);
        path.lineTo(8.0f, 6.0f);
        path.moveTo(0.0f, 11.0f);
        path.lineTo(6.0f, 11.0f);
        path.moveTo(13.0f, 13.0f);
        path.lineTo(13.0f, 1.0f);
        path.lineTo(18.0f, 0.0f);
        path.lineTo(18.0f, 3.0f);
        path.lineTo(13.0f, 4.0f);
        path.moveTo(13.0f, 13.0f);
        path.cubicTo(13.0f, 15.667f, 11.667f, 17.0f, 9.0f, 17.0f);
        path.cubicTo(3.0f, 17.0f, 5.0f, 11.0f, 13.0f, 12.0f);
        path.lineTo(13.0f, 13.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawRecent(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.002f, 2.999f);
        path.reset();
        path.moveTo(0.0f, 9.288f);
        path.cubicTo(0.135f, 13.505f, 3.181f, 17.062f, 7.327f, 17.844f);
        path.cubicTo(11.473f, 18.626f, 15.606f, 16.423f, 17.268f, 12.545f);
        path.cubicTo(18.93f, 8.667f, 17.675f, 4.155f, 14.249f, 1.693f);
        path.cubicTo(10.823f, -0.77f, 6.147f, -0.523f, 3.0f, 2.288f);
        path.lineTo(0.0f, 5.288f);
        path.moveTo(0.0f, 0.288f);
        path.lineTo(0.0f, 5.288f);
        path.lineTo(5.0f, 5.288f);
        path.moveTo(9.0f, 4.288f);
        path.lineTo(9.0f, 9.288f);
        path.lineTo(13.0f, 11.288f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawSettings(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.6f, 1.8f);
        path.reset();
        path.moveTo(7.0f, 2.2f);
        path.lineTo(7.4f, 0.0f);
        path.lineTo(11.4f, 0.0f);
        path.lineTo(11.9f, 2.2f);
        path.lineTo(14.4f, 3.7f);
        path.lineTo(16.7f, 3.0f);
        path.lineTo(18.8f, 6.5f);
        path.lineTo(17.0f, 8.2f);
        path.lineTo(17.0f, 12.2f);
        path.lineTo(18.8f, 13.9f);
        path.lineTo(16.7f, 17.4f);
        path.lineTo(14.4f, 16.7f);
        path.lineTo(11.9f, 18.2f);
        path.lineTo(11.4f, 20.4f);
        path.lineTo(7.4f, 20.4f);
        path.lineTo(6.9f, 18.2f);
        path.lineTo(4.4f, 16.7f);
        path.lineTo(2.1f, 17.4f);
        path.lineTo(0.0f, 13.9f);
        path.lineTo(1.8f, 12.2f);
        path.lineTo(1.8f, 8.2f);
        path.lineTo(0.0f, 6.5f);
        path.lineTo(2.1f, 3.0f);
        path.lineTo(4.4f, 3.7f);
        path.lineTo(7.0f, 2.2f);
        path.close();
        path.moveTo(13.0f, 10.2f);
        path.cubicTo(13.0f, 12.188f, 11.388f, 13.8f, 9.4f, 13.8f);
        path.cubicTo(7.412f, 13.8f, 5.8f, 12.188f, 5.8f, 10.2f);
        path.cubicTo(5.8f, 8.212f, 7.412f, 6.6f, 9.4f, 6.6f);
        path.cubicTo(11.388f, 6.6f, 13.0f, 8.212f, 13.0f, 10.2f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawArtist(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(4.0f, 3.0f);
        path.reset();
        path.moveTo(12.0f, 4.0f);
        path.cubicTo(12.0f, 6.209f, 10.209f, 8.0f, 8.0f, 8.0f);
        path.cubicTo(5.791f, 8.0f, 4.0f, 6.209f, 4.0f, 4.0f);
        path.cubicTo(4.0f, 1.791f, 5.791f, 0.0f, 8.0f, 0.0f);
        path.cubicTo(10.209f, 0.0f, 12.0f, 1.791f, 12.0f, 4.0f);
        path.close();
        path.moveTo(0.0f, 18.0f);
        path.lineTo(0.0f, 16.0f);
        path.cubicTo(0.0f, 12.667f, 2.667f, 11.0f, 8.0f, 11.0f);
        path.cubicTo(13.333f, 11.0f, 16.0f, 12.667f, 16.0f, 16.0f);
        path.lineTo(16.0f, 18.0f);
        path.lineTo(0.0f, 18.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawAlbum(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.0f, 2.0f);
        path.reset();
        path.moveTo(4.0f, 10.0f);
        path.cubicTo(4.0f, 7.333f, 5.333f, 5.333f, 8.0f, 4.0f);
        path.moveTo(20.0f, 10.0f);
        path.cubicTo(20.0f, 15.523f, 15.523f, 20.0f, 10.0f, 20.0f);
        path.cubicTo(4.477f, 20.0f, 0.0f, 15.523f, 0.0f, 10.0f);
        path.cubicTo(0.0f, 4.477f, 4.477f, 0.0f, 10.0f, 0.0f);
        path.cubicTo(15.523f, 0.0f, 20.0f, 4.477f, 20.0f, 10.0f);
        path.close();
        path.moveTo(13.0f, 10.0f);
        path.cubicTo(13.0f, 11.657f, 11.657f, 13.0f, 10.0f, 13.0f);
        path.cubicTo(8.343f, 13.0f, 7.0f, 11.657f, 7.0f, 10.0f);
        path.cubicTo(7.0f, 8.343f, 8.343f, 7.0f, 10.0f, 7.0f);
        path.cubicTo(11.657f, 7.0f, 13.0f, 8.343f, 13.0f, 10.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawChart(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 4.0f);
        path.reset();
        path.moveTo(0.0f, 16.0f);
        path.lineTo(18.0f, 16.0f);
        path.moveTo(2.0f, 11.0f);
        path.lineTo(2.0f, 6.0f);
        path.moveTo(9.0f, 11.0f);
        path.lineTo(9.0f, 0.0f);
        path.moveTo(16.0f, 11.0f);
        path.lineTo(16.0f, 3.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawFile(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(2.0f, 4.0f);
        path.reset();
        path.moveTo(0.0f, 6.0f);
        path.lineTo(20.0f, 6.0f);
        path.moveTo(0.0f, 2.0f);
        path.cubicTo(0.0f, 0.667f, 0.667f, 0.0f, 2.0f, 0.0f);
        path.lineTo(7.0f, 0.0f);
        path.lineTo(10.0f, 3.0f);
        path.lineTo(18.0f, 3.0f);
        path.cubicTo(19.333f, 3.0f, 20.0f, 3.667f, 20.0f, 5.0f);
        path.lineTo(20.0f, 14.0f);
        path.cubicTo(20.0f, 15.333f, 19.333f, 16.0f, 18.0f, 16.0f);
        path.lineTo(2.0f, 16.0f);
        path.cubicTo(0.667f, 16.0f, 0.0f, 15.333f, 0.0f, 14.0f);
        path.lineTo(0.0f, 2.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawShuffle(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 3.0f);
        path.reset();
        path.moveTo(0.0f, 3.0f);
        path.lineTo(2.0f, 3.0f);
        path.cubicTo(4.0f, 3.0f, 5.667f, 4.0f, 7.0f, 6.0f);
        path.moveTo(11.0f, 12.0f);
        path.cubicTo(12.333f, 14.0f, 13.667f, 15.0f, 15.0f, 15.0f);
        path.lineTo(18.0f, 15.0f);
        path.moveTo(15.0f, 12.0f);
        path.lineTo(18.0f, 15.0f);
        path.lineTo(15.0f, 18.0f);
        path.moveTo(0.0f, 15.0f);
        path.lineTo(2.0f, 15.0f);
        path.cubicTo(7.0f, 15.0f, 11.0f, 3.0f, 15.0f, 3.0f);
        path.lineTo(18.0f, 3.0f);
        path.moveTo(15.0f, 0.0f);
        path.lineTo(18.0f, 3.0f);
        path.lineTo(15.0f, 6.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawRepeat(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 3.0f);
        path.reset();
        path.moveTo(0.0f, 8.0f);
        path.lineTo(0.0f, 6.0f);
        path.cubicTo(0.0f, 4.34f, 1.34f, 3.0f, 3.0f, 3.0f);
        path.lineTo(17.0f, 3.0f);
        path.moveTo(14.0f, 0.0f);
        path.lineTo(17.0f, 3.0f);
        path.lineTo(14.0f, 6.0f);
        path.moveTo(18.0f, 10.0f);
        path.lineTo(18.0f, 12.0f);
        path.cubicTo(18.0f, 13.66f, 16.66f, 15.0f, 15.0f, 15.0f);
        path.lineTo(1.0f, 15.0f);
        path.moveTo(4.0f, 12.0f);
        path.lineTo(1.0f, 15.0f);
        path.lineTo(4.0f, 18.0f);
        stroke.setStrokeWidth(2.1f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawNote(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 2.0f);
        path.reset();
        path.moveTo(0.0f, 9.0f);
        path.lineTo(0.0f, 11.0f);
        path.moveTo(4.0f, 4.0f);
        path.lineTo(4.0f, 16.0f);
        path.moveTo(9.0f, 0.0f);
        path.lineTo(9.0f, 20.0f);
        path.moveTo(14.0f, 6.0f);
        path.lineTo(14.0f, 14.0f);
        path.moveTo(18.0f, 3.0f);
        path.lineTo(18.0f, 17.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawFade(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.0f, 7.0f);
        path.reset();
        path.moveTo(0.0f, 10.0f);
        path.cubicTo(9.0f, 10.0f, 9.0f, 0.0f, 18.0f, 0.0f);
        path.moveTo(0.0f, 0.0f);
        path.cubicTo(9.0f, 0.0f, 9.0f, 10.0f, 18.0f, 10.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawTheme(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.116f, 3.015f);
        path.reset();
        path.moveTo(17.768f, 11.0f);
        path.cubicTo(16.728f, 15.494f, 12.459f, 18.473f, 7.882f, 17.901f);
        path.cubicTo(3.306f, 17.328f, -0.097f, 13.388f, 0.002f, 8.776f);
        path.cubicTo(0.102f, 4.165f, 3.671f, 0.375f, 8.268f, 0.0f);
        path.cubicTo(7.353f, 2.826f, 7.98f, 5.926f, 9.922f, 8.174f);
        path.cubicTo(11.864f, 10.423f, 14.839f, 11.494f, 17.768f, 11.0f);
        path.close();
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawText(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(3.5f, 5.5f);
        path.reset();
        path.moveTo(0.0f, 13.0f);
        path.lineTo(5.0f, 0.0f);
        path.lineTo(10.0f, 13.0f);
        path.moveTo(2.0f, 9.0f);
        path.lineTo(8.0f, 9.0f);
        path.moveTo(11.0f, 5.0f);
        path.lineTo(17.0f, 5.0f);
        path.moveTo(11.0f, 10.0f);
        path.lineTo(17.0f, 10.0f);
        stroke.setStrokeWidth(1.9f);
        c.drawPath(path, stroke);
        c.restore();
    }

    private static void drawWifi(Canvas c, Paint stroke, Paint fill, Path path) {
        c.save();
        c.translate(4.0f, 7.5f);
        path.reset();
        path.moveTo(0.0f, 3.0f);
        path.cubicTo(5.333f, -1.0f, 10.667f, -1.0f, 16.0f, 3.0f);
        path.moveTo(3.0f, 6.0f);
        path.cubicTo(6.333f, 3.333f, 9.667f, 3.333f, 13.0f, 6.0f);
        path.moveTo(6.0f, 9.0f);
        path.cubicTo(7.333f, 7.867f, 8.667f, 7.867f, 10.0f, 9.0f);
        stroke.setStrokeWidth(2.2f);
        c.drawPath(path, stroke);
        c.restore();
    }

}
