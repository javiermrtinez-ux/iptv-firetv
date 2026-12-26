package com.javier.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

/** Inicio del administrador: ver la tele o gestionar los dispositivos. */
public class HomeActivity extends Activity {
    /** Ya eligió ver la tele; se olvida al volver atrás o cerrar la app. */
    static boolean watching;

    @Override
    protected void attachBaseContext(Context base) { super.attachBaseContext(Look.wrap(base)); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.home);
        findViewById(R.id.watch).setOnClickListener(v -> {
            watching = true;
            finish();
        });
        findViewById(R.id.manage).setOnClickListener(v -> startActivity(new Intent(this, AdminActivity.class)));
        arrange(getResources().getConfiguration());
        findViewById(R.id.watch).requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (new Store(this).adminToken().isEmpty()) finish(); // cerró la sesión
        else Update.finished(this); // cómo acabó la actualización se dice en la primera pantalla que se ve
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange(c);
    }

    private void arrange(Configuration c) {
        View card = findViewById(R.id.card);
        card.getLayoutParams().width = c.orientation == Configuration.ORIENTATION_PORTRAIT
                ? ViewGroup.LayoutParams.MATCH_PARENT : (int) (420 * getResources().getDisplayMetrics().density);
        card.requestLayout();
    }

    @Override
    public void onBackPressed() { finishAffinity(); }
}
