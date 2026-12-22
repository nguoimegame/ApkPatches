package app.jaecoo.extension.youtube;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * The embedded UI's icons, drawn with paths: emoji like ⏪ show as coloured boxes on the head
 * unit's font, and the extension has no drawables of its own. Each icon fills a 24x24 box scaled to
 * the drawable's bounds.
 */
final class Glyph extends Drawable {

    enum Kind { EXPAND, COLLAPSE, SPLIT, CLOSE, BACK, REFRESH, PLAY, PAUSE, REWIND, FORWARD, PREVIOUS, NEXT, LIST, SEARCH, HISTORY }

    private Kind kind;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    Glyph(Kind kind, int color) {
        this.kind = kind;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
    }

    void setKind(Kind kind) {
        this.kind = kind;
        invalidateSelf();
    }

    void setColor(int color) {
        stroke.setColor(color);
        fill.setColor(color);
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float size = Math.min(b.width(), b.height());
        if (size <= 0) {
            return;
        }
        canvas.save();
        canvas.translate(b.left + (b.width() - size) / 2f, b.top + (b.height() - size) / 2f);
        canvas.scale(size / 24f, size / 24f);
        stroke.setStrokeWidth(2.2f);
        path.reset();
        switch (kind) {
            case EXPAND:
                corner(4, 9, 4, 4, 9, 4);
                corner(15, 4, 20, 4, 20, 9);
                corner(20, 15, 20, 20, 15, 20);
                corner(9, 20, 4, 20, 4, 15);
                canvas.drawPath(path, stroke);
                break;
            case COLLAPSE:
                canvas.drawRoundRect(new RectF(3, 5, 21, 19), 2, 2, stroke);
                canvas.drawRoundRect(new RectF(12, 12, 18.5f, 16.5f), 1, 1, fill);
                break;
            case SPLIT:
                canvas.drawRoundRect(new RectF(4, 3.5f, 20, 10.5f), 2, 2, stroke);
                canvas.drawRoundRect(new RectF(4, 13.5f, 20, 20.5f), 2, 2, stroke);
                break;
            case CLOSE:
                path.moveTo(6, 6);
                path.lineTo(18, 18);
                path.moveTo(18, 6);
                path.lineTo(6, 18);
                canvas.drawPath(path, stroke);
                break;
            case BACK:
                path.moveTo(19, 12);
                path.lineTo(5, 12);
                path.moveTo(11, 6);
                path.lineTo(5, 12);
                path.lineTo(11, 18);
                canvas.drawPath(path, stroke);
                break;
            case REFRESH:
                canvas.drawArc(new RectF(5, 5, 19, 19), -60, 300, false, stroke);
                path.moveTo(15.5f, 2.5f);
                path.lineTo(16.5f, 6.9f);
                path.lineTo(12.2f, 8.2f);
                canvas.drawPath(path, stroke);
                break;
            case PLAY:
                path.moveTo(7, 4.5f);
                path.lineTo(19.5f, 12);
                path.lineTo(7, 19.5f);
                path.close();
                canvas.drawPath(path, fill);
                break;
            case PAUSE:
                canvas.drawRoundRect(new RectF(6, 5, 10, 19), 1, 1, fill);
                canvas.drawRoundRect(new RectF(14, 5, 18, 19), 1, 1, fill);
                break;
            case REWIND:
                triangle(12, 6, 3, 12, 12, 18);
                triangle(21, 6, 12, 12, 21, 18);
                canvas.drawPath(path, fill);
                break;
            case FORWARD:
                triangle(3, 6, 12, 12, 3, 18);
                triangle(12, 6, 21, 12, 12, 18);
                canvas.drawPath(path, fill);
                break;
            case PREVIOUS:
                canvas.drawRoundRect(new RectF(5, 5, 8, 19), 1, 1, fill);
                triangle(19, 5, 8.5f, 12, 19, 19);
                canvas.drawPath(path, fill);
                break;
            case NEXT:
                canvas.drawRoundRect(new RectF(16, 5, 19, 19), 1, 1, fill);
                triangle(5, 5, 15.5f, 12, 5, 19);
                canvas.drawPath(path, fill);
                break;
            case LIST:
                for (float y = 6; y <= 18; y += 6) {
                    canvas.drawCircle(4.5f, y, 1.4f, fill);
                    path.moveTo(9, y);
                    path.lineTo(20, y);
                }
                canvas.drawPath(path, stroke);
                break;
            case SEARCH:
                canvas.drawCircle(10.5f, 10.5f, 6, stroke);
                path.moveTo(15, 15);
                path.lineTo(20, 20);
                canvas.drawPath(path, stroke);
                break;
            case HISTORY:
                canvas.drawCircle(12, 12, 8.5f, stroke);
                path.moveTo(12, 7);
                path.lineTo(12, 12);
                path.lineTo(15.5f, 14);
                canvas.drawPath(path, stroke);
                break;
            default:
                break;
        }
        canvas.restore();
    }

    private void corner(float x1, float y1, float x2, float y2, float x3, float y3) {
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
    }

    private void triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
    }

    @Override
    public void setAlpha(int alpha) {
        stroke.setAlpha(alpha);
        fill.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        stroke.setColorFilter(filter);
        fill.setColorFilter(filter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
