package com.javier.iptv;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Filas con recuadro, título, detalle y etiqueta de color. */
final class Rows<T> extends BaseAdapter {
    static final class Row {
        String tile = "", title = "", title2 = "", detail = "", badge = "";
        /** En las filas de canales, hasta cuándo dura lo que echan ("hasta 19:25") y cuánto lleva, de 0 a 1000. */
        String until = "";
        int progress = -1;
        Bitmap logo, logo2;
        /** En las filas de canales, la dirección de su logo, o vacío si no tiene: el recuadro es más ancho. */
        String image;
        int icon;
        /** El color del recuadro del icono, que entonces va en blanco; 0 para el recuadro gris de siempre. */
        int iconBack;
        int badgeText = R.color.muted, badgeBack = R.color.hover;
        boolean active, child, header;
        /** Un rótulo entre filas ("DEPORTES"): no se pulsa. */
        boolean label;
        /** Con esto la etiqueta es un botón: la estrella de favorito. */
        Runnable badgeClick;
    }

    interface Maker<T> { void fill(T item, Row row); }

    private final Context context;
    private final Maker<T> maker;
    private final int layout;
    private List<T> items = new ArrayList<>();

    Rows(Context context, Maker<T> maker) { this(context, R.layout.row, maker); }

    Rows(Context context, int layout, Maker<T> maker) {
        this.context = context;
        this.layout = layout;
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

    @Override public boolean areAllItemsEnabled() { return false; }

    @Override
    public boolean isEnabled(int i) {
        Row r = new Row();
        maker.fill(items.get(i), r);
        return !r.label;
    }

    @Override
    public View getView(int i, View old, ViewGroup parent) {
        View v = old != null ? old : LayoutInflater.from(context).inflate(layout, parent, false);
        Row r = new Row();
        maker.fill(items.get(i), r);
        text(v, R.id.tile, r.tile);
        text(v, R.id.title, r.title);
        text(v, R.id.title2, r.title2);
        TextView detail = text(v, R.id.detail, r.detail);
        // El programa que echan se lee más que el grupo del canal
        detail.setTextColor(context.getResources().getColor(r.progress >= 0 ? R.color.fg : R.color.muted));
        text(v, R.id.until, r.until);
        ProgressBar bar = v.findViewById(R.id.progress);
        bar.setVisibility(r.progress >= 0 ? View.VISIBLE : View.GONE);
        bar.setProgress(Math.max(0, r.progress));
        image(v, R.id.logo, r.logo, r.icon);
        if (r.image == null && r.logo == null) { // el icono de un rótulo va más pequeño
            ImageView logo = v.findViewById(R.id.logo);
            int size = Ui.dp(context, r.label ? 22 : 36), edge = Ui.dp(context, r.label ? 4 : r.iconBack != 0 ? 7 : 4);
            logo.getLayoutParams().width = logo.getLayoutParams().height = size;
            logo.setPadding(edge, edge, edge, edge);
            if (r.iconBack != 0) {
                logo.getBackground().mutate().setTint(r.iconBack);
                logo.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
            }
        }
        image(v, R.id.logo2, r.logo2, 0);
        TextView badge = text(v, R.id.badge, r.badge);
        badge.setTextColor(context.getResources().getColor(r.badgeText));
        badge.getBackground().mutate().setTint(context.getResources().getColor(r.badgeBack));
        v.setActivated(r.active);
        float dp = context.getResources().getDisplayMetrics().density;
        if (r.image != null) {
            ImageView logo = v.findViewById(R.id.logo);
            TextView tile = v.findViewById(R.id.tile);
            logo.getLayoutParams().width = (int) (58 * dp);
            tile.setMinWidth((int) (58 * dp));
            Icons.show(logo, tile, r.image);
        }
        // Sin foco propio, para que la fila se siga pudiendo pulsar entera y con el mando
        badge.setOnClickListener(r.badgeClick == null ? null : b -> r.badgeClick.run());
        badge.setClickable(r.badgeClick != null);
        badge.setFocusable(false);
        badge.setTextSize(r.badgeClick != null ? r.label ? 16 : 20 : 12);
        badge.setMinWidth(r.badgeClick != null ? (int) (44 * dp) : 0);
        badge.setMinHeight(r.badgeClick != null ? (int) ((r.label ? 32 : 40) * dp) : 0);
        badge.setGravity(android.view.Gravity.CENTER);
        v.setPadding((int) ((r.child ? 34 : 12) * dp), (int) ((r.label ? 14 : 9) * dp), v.getPaddingRight(), (int) ((r.label ? 5 : 9) * dp));
        v.setMinimumHeight((int) ((r.label ? 32 : 56) * dp));
        TextView title = v.findViewById(R.id.title);
        if (title.getTag() == null) title.setTag(title.getTypeface());
        title.setTypeface(r.header ? badge.getTypeface() : (android.graphics.Typeface) title.getTag());
        title.setTextSize(r.label ? 12 : 16);
        title.setTextColor(context.getResources().getColor(r.label ? R.color.muted : R.color.fg));
        return v;
    }

    private void image(View v, int id, Bitmap logo, int icon) {
        ImageView i = v.findViewById(id);
        if (i == null) return;
        i.setVisibility(logo == null && icon == 0 ? View.GONE : View.VISIBLE);
        i.setBackgroundResource(logo != null ? R.drawable.plate : R.drawable.tile);
        if (logo != null) {
            i.setImageTintList(null);
            i.setImageBitmap(logo);
        } else if (icon != 0) {
            i.setImageResource(icon);
            i.setImageTintList(android.content.res.ColorStateList.valueOf(context.getResources().getColor(R.color.fg)));
        }
    }

    private static TextView text(View v, int id, String s) {
        TextView t = v.findViewById(id);
        if (t == null) return null;
        t.setText(s);
        t.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        return t;
    }
}
