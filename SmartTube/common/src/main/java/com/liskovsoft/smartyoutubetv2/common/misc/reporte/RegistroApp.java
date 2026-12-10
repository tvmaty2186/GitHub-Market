package com.liskovsoft.smartyoutubetv2.common.misc.reporte;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Registro propio de la app (como el del celular): pocas líneas, solo lo importante
 * (qué manda el celular, qué pista de audio se eligió, a qué volumen quedó el reproductor).
 * El log del sistema descarta líneas ("chatty expire"), este no.
 * Se guarda en un archivo para que sobreviva si la app se cierra.
 */
public final class RegistroApp {
    private static final String TAG = "RegistroApp";
    private static final String ARCHIVO = "registro_app.txt";
    private static final int MAX_LINEAS = 400;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final ArrayDeque<String> sLineas = new ArrayDeque<>();
    private static final ExecutorService sDisco = Executors.newSingleThreadExecutor();
    private static File sArchivo;
    private static int sSinGuardar;

    private RegistroApp() {}

    public static void init(Context context) {
        synchronized (sLineas) {
            if (sArchivo != null) return;
            sArchivo = new File(context.getApplicationContext().getFilesDir(), ARCHIVO);
        }
        sDisco.execute(RegistroApp::cargar);
    }

    /** Anota una línea con fecha y hora. Se puede llamar desde cualquier hilo. */
    public static void i(String texto) {
        String linea = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date()) + "  " + texto;
        Log.i(TAG, texto);
        synchronized (sLineas) {
            sLineas.addLast(linea);
            while (sLineas.size() > MAX_LINEAS) sLineas.removeFirst();
            sSinGuardar++;
        }
        sDisco.execute(RegistroApp::guardar);
    }

    /** Todo el registro, del más viejo al más nuevo. */
    public static String texto() {
        StringBuilder sb = new StringBuilder();
        synchronized (sLineas) {
            for (String l : sLineas) sb.append(l).append('\n');
        }
        return sb.length() == 0 ? "(vacío)\n" : sb.toString();
    }

    private static void cargar() {
        File f = sArchivo;
        if (f == null || !f.exists()) return;
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 512 * 1024)];
            int n = 0;
            while (n < b.length) {
                int r = in.read(b, n, b.length - n);
                if (r < 0) break;
                n += r;
            }
            in.close();
            String[] viejas = new String(b, 0, n, UTF8).split("\n");
            synchronized (sLineas) {
                // Las líneas viejas van antes que las que ya se anotaron en esta sesión.
                ArrayDeque<String> nuevas = new ArrayDeque<>(sLineas);
                sLineas.clear();
                for (String l : viejas) if (!l.isEmpty()) sLineas.addLast(l);
                sLineas.addLast("----- app abierta de nuevo -----");
                sLineas.addAll(nuevas);
                while (sLineas.size() > MAX_LINEAS) sLineas.removeFirst();
            }
        } catch (Exception e) {
            Log.w(TAG, "No se pudo leer el registro: " + e);
        }
    }

    private static void guardar() {
        File f = sArchivo;
        String todo;
        synchronized (sLineas) {
            if (f == null || sSinGuardar == 0) return;
            sSinGuardar = 0;
            StringBuilder sb = new StringBuilder();
            for (String l : sLineas) sb.append(l).append('\n');
            todo = sb.toString();
        }
        try {
            FileOutputStream out = new FileOutputStream(f);
            out.write(todo.getBytes(UTF8));
            out.close();
        } catch (Exception e) {
            Log.w(TAG, "No se pudo guardar el registro: " + e);
        }
    }
}
