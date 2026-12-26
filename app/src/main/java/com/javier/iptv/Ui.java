package com.javier.iptv;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Piezas de pantalla que se repiten. */
final class Ui {
    private Ui() {}

    /**
     * Si el aparato es una tele. Se mira en la configuración y no en UiModeManager: se pregunta también desde
     * attachBaseContext, cuando la pantalla aún no tiene contexto, y ahí UiModeManager revienta en Android 17.
     */
    static boolean tv(Context c) {
        int type = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return type == Configuration.UI_MODE_TYPE_TELEVISION || c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv");
    }

    static int dp(Context c, float n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }

    static void toast(Context c, String text) { android.widget.Toast.makeText(c, text, android.widget.Toast.LENGTH_LONG).show(); }

    static int color(Context c, int id) { return c.getResources().getColor(id); }

    /** Botón redondeado de una fila; el elegido se marca con setActivated. */
    static TextView chip(LinearLayout row, String text, View.OnClickListener click) {
        Context c = row.getContext();
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(14);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setTextColor(c.getResources().getColorStateList(R.color.chip_text));
        t.setBackgroundResource(R.drawable.chip);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 15), 0, dp(c, 15), 0);
        t.setFocusable(true);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 38));
        p.rightMargin = dp(c, 8);
        row.addView(t, p);
        return t;
    }

    /** Principio en negrita y el resto en gris: "La 1 · 17:45 a 19:25". */
    static CharSequence line(Context c, String strong, String rest) {
        SpannableStringBuilder b = new SpannableStringBuilder(strong);
        b.setSpan(new StyleSpan(Typeface.BOLD), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(color(c, R.color.fg)), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return rest.isEmpty() ? b : b.append(" · ").append(rest);
    }

    /** Escribe el texto o esconde el hueco si no hay. */
    static TextView text(View v, int id, CharSequence s) {
        TextView t = v.findViewById(id);
        t.setText(s);
        t.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
        return t;
    }

    static void logo(View v, int id, Bitmap logo) {
        ImageView i = v.findViewById(id);
        i.setImageBitmap(logo);
        i.setVisibility(logo == null ? View.GONE : View.VISIBLE);
    }

    static void icon(TextView t, int drawable, int color) {
        Drawable d = t.getContext().getDrawable(drawable).mutate();
        d.setTint(color(t.getContext(), color));
        int size = dp(t.getContext(), 16);
        d.setBounds(0, 0, size, size);
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(dp(t.getContext(), 6));
    }
}
