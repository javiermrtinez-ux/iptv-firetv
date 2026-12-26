package com.javier.iptv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** Respuesta de Android a la instalación de una versión nueva. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) Update.confirm(c, confirm);
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Update.close(); // Android cierra la app para cambiarla: al abrirse dice que ha terminado
            return;
        }
        new Store(c).setUpdatingTo(0);
        String installed = " Sigues con la versión " + Update.installedName(c) + ".";
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            // Si la canceló en la ventana de Android también se dice: que no quede la duda de si se instaló
            if (Update.cancelled()) Update.close();
            else Update.result(c, "No se ha actualizado", "Motivo: se canceló en la ventana de Android." + installed
                    + "\n\nSi te salió el aviso «Aplicación dañina bloqueada» de Google Play Protect, pulsa Reintentar y en ese aviso "
                    + "toca «Instalar de todas formas», no «Entendido».");
            return;
        }
        // El motivo, dicho claro: sin él no hay forma de saber qué arreglar
        String why;
        if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
            why = "Esta versión no se puede instalar encima. Desinstala Lemonade y descárgala de nuevo";
        } else if (status == PackageInstaller.STATUS_FAILURE_STORAGE) {
            why = "No hay espacio libre para instalar la versión nueva. Libera espacio en el dispositivo e inténtalo otra vez";
        } else if (status == PackageInstaller.STATUS_FAILURE_BLOCKED) {
            why = "El dispositivo ha bloqueado la instalación. Mira en sus ajustes si permite instalar aplicaciones a Lemonade, y Play Protect";
        } else if (status == PackageInstaller.STATUS_FAILURE_INVALID) {
            why = "El archivo descargado no es válido. Inténtalo otra vez en unos minutos";
        } else {
            why = "No se pudo instalar la versión nueva";
        }
        String detail = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Update.result(c, "No se ha actualizado", (detail == null || detail.isEmpty() ? why : why + " (" + detail + ")") + "." + installed);
    }
}
