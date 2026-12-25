package com.javier.iptv;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Deja leer a la aplicación con la que se comparte un solo archivo: los nombres de los canales, sin direcciones.
 * No está a la vista de otras aplicaciones; el permiso se da cada vez, al compartir.
 */
public final class NamesProvider extends ContentProvider {
    static final String NAME = "canales.txt";
    static final Uri URI = Uri.parse("content://com.javier.iptv.nombres/" + NAME);

    static File file(Context c) {
        return new File(c.getCacheDir(), NAME);
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!URI.equals(uri) || !"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = NAME;
            else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file(getContext()).length();
        }
        MatrixCursor c = new MatrixCursor(columns, 1);
        c.addRow(row);
        return c;
    }

    @Override public String getType(Uri uri) {
        return "text/plain";
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override public int delete(Uri uri, String where, String[] args) {
        return 0;
    }

    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        return 0;
    }
}
