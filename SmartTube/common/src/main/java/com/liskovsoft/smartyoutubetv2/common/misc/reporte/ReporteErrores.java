package com.liskovsoft.smartyoutubetv2.common.misc.reporte;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/**
 * Junta todo lo necesario para analizar un error: datos del aparato, los últimos cierres
 * inesperados (quedan guardados aunque la app se cierre) y el log del sistema de esta app.
 */
public final class ReporteErrores {
    private static final String TAG = "ReporteErrores";
    private static final String DIR = "reporte_errores";
    private static final int MAX_CIERRES = 5;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private ReporteErrores() {}

    /** Guarda en un archivo cada cierre inesperado. Llamar lo antes posible al abrir la app. */
    public static void install(Context context) {
        final Context app = context.getApplicationContext();
        RegistroApp.init(app);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                guardarCierre(app, t, e);
            } catch (Throwable ignored) {
            }
            if (prev != null) {
                prev.uncaughtException(t, e);
            }
        });
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static void guardarCierre(Context c, Thread t, Throwable e) throws Exception {
        String fecha = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
        StringBuilder sb = new StringBuilder();
        sb.append("Cierre inesperado: ").append(new Date()).append('\n');
        sb.append("Hilo: ").append(t.getName()).append('\n');
        sb.append("Versión: ").append(version(c)).append("\n\n");
        sb.append(stack(e));
        FileOutputStream out = new FileOutputStream(new File(dir(c), "cierre_" + fecha + ".txt"));
        out.write(sb.toString().getBytes(UTF8));
        out.close();

        // Quedarse solo con los últimos cierres.
        File[] files = dir(c).listFiles();
        if (files != null && files.length > MAX_CIERRES) {
            Arrays.sort(files);
            for (int i = 0; i < files.length - MAX_CIERRES; i++) files[i].delete();
        }
    }

    /** Borra los cierres guardados (después de haberlos mandado). */
    public static void borrarCierres(Context c) {
        File[] files = dir(c).listFiles();
        if (files != null) for (File f : files) f.delete();
    }

    public static int cantidadCierres(Context c) {
        File[] files = dir(c).listFiles();
        return files == null ? 0 : files.length;
    }

    private static String stack(Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    private static String version(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    private static String leer(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int r = in.read(b, n, b.length - n);
                if (r < 0) break;
                n += r;
            }
            in.close();
            return new String(b, 0, n, UTF8);
        } catch (Exception e) {
            return "(no se pudo leer " + f.getName() + ")";
        }
    }

    private static String logcat() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "4000", "-v", "time"});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), UTF8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
            return sb.toString();
        } catch (Exception e) {
            return "(no se pudo leer el log del sistema: " + e.getMessage() + ")\n";
        }
    }

    /** Arma el reporte completo en texto. Tarda un poco (lee el log): llamar fuera del hilo principal. */
    public static String build(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== REPORTE Free Play (SmartTube) ===\n");
        sb.append("Fecha: ").append(new Date()).append('\n');
        sb.append("Versión app: ").append(version(c)).append('\n');
        sb.append("Paquete: ").append(c.getPackageName()).append('\n');
        sb.append("Aparato: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Arquitecturas: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            sb.append("Memoria: ").append(mi.availMem / 1048576).append(" MB libres de ")
                    .append(mi.totalMem / 1048576).append(" MB · por app: ").append(am.getMemoryClass()).append(" MB\n");
        } catch (Exception ignored) {
        }
        Runtime rt = Runtime.getRuntime();
        sb.append("Memoria usada por la app: ").append((rt.totalMemory() - rt.freeMemory()) / 1048576)
                .append(" MB de ").append(rt.maxMemory() / 1048576).append(" MB\n\n");

        File[] cierres = dir(c).listFiles();
        if (cierres == null || cierres.length == 0) {
            sb.append("=== CIERRES INESPERADOS ===\n(ninguno guardado)\n\n");
        } else {
            Arrays.sort(cierres);
            sb.append("=== CIERRES INESPERADOS (").append(cierres.length).append(", del más viejo al más nuevo) ===\n");
            for (File f : cierres) {
                sb.append("--- ").append(f.getName()).append(" ---\n").append(leer(f)).append('\n');
            }
            sb.append('\n');
        }

        sb.append("=== AJUSTES DE LA APP ===\n");
        try {
            File prefs = new File(c.getApplicationInfo().dataDir, "shared_prefs");
            File[] list = prefs.listFiles();
            if (list != null) {
                Arrays.sort(list);
                for (File f : list) {
                    String n = f.getName();
                    // Nunca mandar cuentas ni claves.
                    if (n.contains("yt_service") || n.contains("auth") || n.contains("account") || n.contains("cookie") || n.contains("token")) continue;
                    Map<String, ?> all = c.getSharedPreferences(n.replace(".xml", ""), Context.MODE_PRIVATE).getAll();
                    sb.append("[").append(n).append("] ");
                    for (Map.Entry<String, ?> en : all.entrySet()) {
                        String k = en.getKey().toLowerCase(Locale.US);
                        if (k.contains("auth") || k.contains("token") || k.contains("account") || k.contains("cookie")
                                || k.contains("password") || k.contains("secret") || k.contains("refresh")) continue;
                        String v = String.valueOf(en.getValue());
                        if (v.length() > 300) v = v.substring(0, 300) + "…";
                        sb.append(en.getKey()).append('=').append(v).append("; ");
                    }
                    sb.append('\n');
                }
            }
        } catch (Exception e) {
            sb.append("(no se pudieron leer: ").append(e.getMessage()).append(")\n");
        }

        sb.append("\n=== REGISTRO DE LA APP ===\n").append(RegistroApp.texto());
        sb.append("\n=== LOG DEL SISTEMA (solo de esta app) ===\n").append(logcat());
        Log.i(TAG, "Reporte armado: " + sb.length() + " caracteres");
        return sb.toString();
    }
}
