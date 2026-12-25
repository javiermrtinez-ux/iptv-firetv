package com.javier.iptv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Parrilla de canales y horas. Se mueve programa a programa con las flechas del mando. */
public final class TimelineView extends View {
    static final class Line {
        final String channel, name;
        final List<Programme> programmes = new ArrayList<>();
        boolean fits;

        Line(String channel, String name) {
            this.channel = channel;
            this.name = name;
        }
    }

    interface Listener {
        /** Cambia el programa elegido, o si las flechas mueven la parrilla. */
        void focused(Programme p, boolean active);

        void pressed(Programme p);
    }

    /** Lo que cabe a lo ancho. */
    private static final long WINDOW = 150 * Times.MINUTE, HALF = 30 * Times.MINUTE;

    Listener listener;
    Set<String> bells = new HashSet<>();
    private List<Line> lines = new ArrayList<>();
    private long from, to, left;
    private int top, row, column;
    private String type = "";
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Typeface normal, bold;
    private final Drawable bell;
    private final int names, head, step, gap;

    public TimelineView(Context c, AttributeSet attrs) {
        super(c, attrs);
        Typeface n = Typeface.DEFAULT, b = Typeface.DEFAULT_BOLD;
        if (Build.VERSION.SDK_INT >= 26) {
            n = c.getResources().getFont(R.font.geist_regular);
            b = c.getResources().getFont(R.font.geist_semibold);
        }
        normal = n;
        bold = b;
        bell = c.getDrawable(R.drawable.ic_bell_on).mutate();
        text.setTextSize(Ui.dp(c, 13));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.dp(c, 1));
        names = Ui.dp(c, 135);
        head = Ui.dp(c, 28);
        step = Ui.dp(c, 41);
        gap = Ui.dp(c, 4);
    }

    /** Con keep se conserva el programa elegido, si sigue estando. */
    void show(List<Line> lines, long from, long to, long moment, String type, boolean keep) {
        Programme old = keep ? selected() : null;
        long view = left;
        this.lines = lines;
        this.from = from;
        this.to = to;
        this.type = type;
        left = from;
        row = column = 0;
        if (old == null) top = 0;
        for (int r = 0; old != null && r < lines.size(); r++) {
            if (!lines.get(r).channel.equals(old.channel)) continue;
            row = r;
            for (int i = 0; i < lines.get(r).programmes.size(); i++) if (lines.get(r).programmes.get(i).start == old.start) column = i;
            left = Math.max(from, view);
        }
        if (old == null && !lines.isEmpty()) column = near(lines.get(0), moment);
        reveal();
    }

    Programme selected() { return row < lines.size() ? lines.get(row).programmes.get(column) : null; }

    /** El que se emite a esa hora o el primero que viene. */
    private static int near(Line line, long time) {
        for (int i = 0; i < line.programmes.size(); i++) if (line.programmes.get(i).stop > time) return i;
        return line.programmes.size() - 1;
    }

    private int visible() { return Math.max(1, (getHeight() - head) / step); }

    /** Desplaza lo justo para que se vea lo elegido. */
    private void reveal() {
        Programme p = selected();
        if (p != null) {
            if (p.start < left) left = Math.max(from, p.start - p.start % HALF);
            else if (p.start >= left + WINDOW - 20 * Times.MINUTE) left = Math.min(p.start - p.start % HALF - HALF, Math.max(from, to - WINDOW));
            if (row < top) top = row;
            if (getHeight() > 0 && row >= top + visible()) top = row - visible() + 1;
            setContentDescription(p.where + ", " + Times.hour(p.start) + ", " + p.title);
        }
        if (listener != null) listener.focused(p, isFocused());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) { reveal(); }

    @Override
    protected void onFocusChanged(boolean on, int direction, Rect previous) {
        super.onFocusChanged(on, direction, previous);
        reveal();
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent e) {
        Programme p = selected();
        if (p == null) return super.onKeyDown(key, e);
        int size = lines.get(row).programmes.size();
        if (key == KeyEvent.KEYCODE_DPAD_LEFT && column > 0) column--;
        else if (key == KeyEvent.KEYCODE_DPAD_RIGHT && column < size - 1) column++;
        else if (key == KeyEvent.KEYCODE_DPAD_UP && row > 0 || key == KeyEvent.KEYCODE_DPAD_DOWN && row < lines.size() - 1) {
            long time = Math.max(p.start, Math.max(left, left == from ? System.currentTimeMillis() : 0));
            row += key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            column = near(lines.get(row), time);
        } else if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (e.getRepeatCount() == 0) listener.pressed(p);
            return true;
        } else if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            return true; // en los bordes no se sale de la parrilla
        } else {
            return super.onKeyDown(key, e);
        }
        reveal();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        int r = top + (int) ((e.getY() - head) / step);
        if (e.getY() < head || r >= lines.size()) return true;
        long time = left + (long) (Math.max(0, e.getX() - names) / (getWidth() - names) * WINDOW);
        int c = near(lines.get(r), time);
        boolean same = r == row && c == column;
        row = r;
        column = c;
        requestFocus();
        reveal();
        if (same) listener.pressed(selected());
        return true;
    }

    private float x(long time) { return names + (getWidth() - names) * (float) (time - left) / WINDOW; }

    @Override
    protected void onDraw(Canvas canvas) {
        if (lines.isEmpty()) return;
        long now = System.currentTimeMillis();
        int fg = color(R.color.fg), muted = color(R.color.muted), green = color(R.color.bar);
        float radius = Ui.dp(getContext(), 7), pad = Ui.dp(getContext(), 10);
        float middle = -(text.ascent() + text.descent()) / 2;
        boolean current = now >= left && now < left + WINDOW;
        text.setTypeface(normal);
        text.setColor(muted);
        for (long t = left; t < left + WINDOW; t += HALF) {
            if (!current || Math.abs(x(t) - x(now)) > Ui.dp(getContext(), 42)) canvas.drawText(Times.hour(t), x(t), head / 2f + middle - gap / 2f, text);
        }
        if (current) {
            fill.setColor(green);
            canvas.drawRect(x(now) - gap / 4f, head / 2f, x(now) + gap / 4f, head + Math.min(visible(), lines.size() - top) * step - gap, fill);
        }
        for (int r = top; r < lines.size() && r <= top + visible() - 1; r++) {
            Line line = lines.get(r);
            float y = head + (r - top) * step, h = step - gap;
            text.setTypeface(bold);
            text.setColor(fg);
            canvas.drawText(cut(line.name, names - pad), 0, y + h / 2 + middle, text);
            for (int i = 0; i < line.programmes.size(); i++) {
                Programme p = line.programmes.get(i);
                if (p.stop <= left || p.start >= left + WINDOW) continue;
                box.set(x(Math.max(left, p.start)), y, x(Math.min(left + WINDOW, p.stop)) - gap, y + h);
                if (box.width() < gap) continue;
                boolean chosen = r == row && i == column, live = p.start <= now && p.stop > now;
                boolean dim = !type.isEmpty() && !p.type.equals(type);
                fill.setColor(chosen ? isFocused() ? fg : color(R.color.off) : color(live ? R.color.hover : R.color.card));
                canvas.drawRoundRect(box, radius, radius, fill);
                if (!chosen) {
                    stroke.setColor(color(R.color.line));
                    canvas.drawRoundRect(box, radius, radius, stroke);
                }
                int ink = chosen && isFocused() ? color(R.color.on_fg) : dim ? muted : fg;
                float start = box.left + pad;
                if (bells.contains(p.key())) {
                    int size = Ui.dp(getContext(), 14), at = (int) (y + (h - size) / 2);
                    bell.setTint(ink);
                    bell.setBounds((int) start, at, (int) start + size, at + size);
                    if (box.width() > size + 2 * pad) bell.draw(canvas);
                    start += size + gap;
                }
                text.setTypeface(live || chosen ? bold : normal);
                text.setColor(ink);
                String title = cut(p.title, box.right - pad / 2 - start);
                if (title.length() > 3) canvas.drawText(title, start, y + h / 2 + middle, text);
            }
        }
        if (current) {
            String hour = Times.hour(now);
            text.setTypeface(bold);
            float w = text.measureText(hour), middleX = Math.max(names + w / 2 + gap, x(now));
            box.set(middleX - w / 2 - gap, 0, middleX + w / 2 + gap, head - gap * 1.5f);
            fill.setColor(green);
            canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, fill);
            text.setColor(color(R.color.on_fg));
            canvas.drawText(hour, middleX - w / 2, box.centerY() + middle, text);
        }
    }

    private String cut(String s, float width) { return TextUtils.ellipsize(s, text, Math.max(0, width), TextUtils.TruncateAt.END).toString(); }

    private int color(int id) { return Ui.color(getContext(), id); }
}
