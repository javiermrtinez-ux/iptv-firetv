package com.javier.iptv;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Filas con recuadro, título, detalle y etiqueta de color. */
final class Rows<T> extends BaseAdapter {
    static final class Row {
        String tile = "", title = "", detail = "", badge = "";
        int badgeText = R.color.muted, badgeBack = R.color.hover;
        boolean active, child, header;
    }

    interface Maker<T> { void fill(T item, Row row); }

    private final Context context;
    private final Maker<T> maker;
    private List<T> items = new ArrayList<>();

    Rows(Context context, Maker<T> maker) {
        this.context = context;
        this.maker = maker;
    }

    void set(List<T> items) {
        this.items = items;
        notifyDataSetChanged();
    }

    /** Iniciales para el recuadro, sin contar signos. */
    static String initials(String name) {
        StringBuilder b = new StringBuilder();
        for (String w : name.split("[^\\p{L}\\p{N}]+")) {
            if (!w.isEmpty() && b.length() < 2) b.append(w.charAt(0));
        }
        return b.toString().toUpperCase();
    }

    @Override public int getCount() { return items.size(); }

    @Override public T getItem(int i) { return items.get(i); }

    @Override public long getItemId(int i) { return i; }

    @Override
    public View getView(int i, View old, ViewGroup parent) {
        View v = old != null ? old : LayoutInflater.from(context).inflate(R.layout.row, parent, false);
        Row r = new Row();
        maker.fill(items.get(i), r);
        text(v, R.id.tile, r.tile);
        text(v, R.id.title, r.title);
        text(v, R.id.detail, r.detail);
        TextView badge = text(v, R.id.badge, r.badge);
        badge.setTextColor(context.getResources().getColor(r.badgeText));
        badge.getBackground().mutate().setTint(context.getResources().getColor(r.badgeBack));
        v.setActivated(r.active);
        float dp = context.getResources().getDisplayMetrics().density;
        v.setPadding((int) ((r.child ? 34 : 12) * dp), v.getPaddingTop(), v.getPaddingRight(), v.getPaddingBottom());
        TextView title = v.findViewById(R.id.title);
        if (title.getTag() == null) title.setTag(title.getTypeface());
        title.setTypeface(r.header ? badge.getTypeface() : (android.graphics.Typeface) title.getTag());
        return v;
    }

    private static TextView text(View v, int id, String s) {
        TextView t = v.findViewById(id);
        t.setText(s);
        t.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        return t;
    }
}
