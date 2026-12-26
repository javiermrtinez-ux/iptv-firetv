package com.javier.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Lo que se ve si la app se ha cerrado por un fallo: el motivo, para hacerle una foto. No usa nada del resto de la app. */
public class CrashActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String sent = getIntent().getStringExtra("fallo");
        String report = sent != null ? sent : Crash.read(this);
        if (report.isEmpty()) {
            finish();
            return;
        }
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.addView(text("Lemonade se ha cerrado por un fallo", 20, true));
        box.addView(text("Haz una foto o una captura de esta pantalla y envíala a quien lleva la app. No lleva claves ni direcciones.", 15, false));
        Button again = new Button(this);
        again.setText("Abrir Lemonade de nuevo");
        again.setAllCaps(false);
        again.setOnClickListener(v -> {
            Crash.forget(this);
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            finish();
        });
        box.addView(again, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView trace = text(report, 11, false);
        trace.setTypeface(Typeface.MONOSPACE);
        trace.setTextIsSelectable(true);
        box.addView(trace);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
        again.requestFocus();
    }

    private TextView text(String s, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 0, 0, Math.round(12 * getResources().getDisplayMetrics().density));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
}
