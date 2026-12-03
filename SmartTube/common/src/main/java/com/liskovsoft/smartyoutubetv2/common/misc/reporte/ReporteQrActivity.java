package com.liskovsoft.smartyoutubetv2.common.misc.reporte;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Reporte de errores para levantar con el celular: la tele muestra un QR con una dirección del WiFi
 * de la casa y sirve el reporte desde ahí mismo (no se sube nada a internet). Solo funciona mientras
 * esta pantalla está abierta, y la dirección lleva una clave al azar.
 */
public class ReporteQrActivity extends Activity {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private volatile ServerSocket mServer;
    private volatile String mReporte;
    private String mKey;
    private TextView mTexto;
    private ImageView mQr;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#1D2B64"));
        int pad = dp(32);
        root.setPadding(pad, pad, pad, pad);

        mQr = new ImageView(this);
        mQr.setBackgroundColor(Color.WHITE);
        root.addView(mQr, new LinearLayout.LayoutParams(dp(300), dp(300)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(32), 0, 0, 0);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        root.addView(col, colLp);

        TextView titulo = new TextView(this);
        titulo.setText("Reporte de errores");
        titulo.setTextColor(Color.WHITE);
        titulo.setTypeface(Typeface.DEFAULT_BOLD);
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        col.addView(titulo);

        mTexto = new TextView(this);
        mTexto.setTextColor(Color.WHITE);
        mTexto.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        mTexto.setPadding(0, dp(16), 0, dp(16));
        mTexto.setText("Armando el reporte…");
        col.addView(mTexto);

        LinearLayout botones = new LinearLayout(this);
        botones.setOrientation(LinearLayout.HORIZONTAL);
        col.addView(botones);

        Button cerrar = new Button(this);
        cerrar.setText("Cerrar");
        cerrar.setOnClickListener(v -> finish());
        botones.addView(cerrar);

        Button borrar = new Button(this);
        borrar.setText("Borrar errores guardados");
        borrar.setOnClickListener(v -> {
            ReporteErrores.borrarCierres(this);
            Toast.makeText(this, "Listo: errores guardados borrados", Toast.LENGTH_LONG).show();
        });
        botones.addView(borrar);

        setContentView(root);
        cerrar.requestFocus();

        byte[] k = new byte[8];
        new SecureRandom().nextBytes(k);
        StringBuilder sb = new StringBuilder();
        for (byte b : k) sb.append(String.format("%02x", b));
        mKey = sb.toString();

        new Thread(this::arrancar).start();
    }

    private void arrancar() {
        final String ip = ipLocal();
        if (ip == null) {
            runOnUiThread(() -> {
                mQr.setVisibility(View.GONE);
                mTexto.setText("La tele no está conectada a una red.\nConectala al WiFi o al cable y probá de nuevo.");
            });
            return;
        }
        mReporte = ReporteErrores.build(this);
        try {
            mServer = new ServerSocket(0);
        } catch (Exception e) {
            runOnUiThread(() -> mTexto.setText("No se pudo abrir el reporte: " + e.getMessage()));
            return;
        }
        final String url = "http://" + ip + ":" + mServer.getLocalPort() + "/" + mKey;
        final Bitmap qr = qr(url, dp(300));
        final int cierres = ReporteErrores.cantidadCierres(this);
        runOnUiThread(() -> {
            mQr.setImageBitmap(qr);
            mTexto.setText("1. Escaneá este código con la cámara del celular.\n" +
                    "    (El celular tiene que estar en el mismo WiFi que la tele.)\n" +
                    "2. Se abre el reporte: tocá \"Descargar reporte\".\n" +
                    "3. Mandale el archivo a Claude en el chat.\n\n" +
                    "Cierres inesperados guardados: " + cierres + "\n\n" +
                    "Si el código no abre, escribí en el navegador del celular:\n" + url);
        });
        servir(mServer);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            if (mServer != null) mServer.close();
        } catch (Exception ignored) {
        }
        mServer = null;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void servir(ServerSocket ss) {
        while (!ss.isClosed()) {
            final Socket s;
            try {
                s = ss.accept();
            } catch (Exception e) {
                return;
            }
            new Thread(() -> {
                try {
                    atender(s);
                } catch (Exception ignored) {
                } finally {
                    try {
                        s.close();
                    } catch (Exception ignored) {
                    }
                }
            }).start();
        }
    }

    private void atender(Socket s) throws Exception {
        s.setSoTimeout(10000);
        java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), UTF8));
        String line = in.readLine();
        if (line == null) return;
        String[] parts = line.split(" ");
        String path = parts.length > 1 ? parts[1] : "/";
        OutputStream out = s.getOutputStream();
        String reporte = mReporte != null ? mReporte : "";

        if (path.equals("/" + mKey)) {
            String esc = reporte.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            String html = "<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"utf-8\">" +
                    "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Reporte de la tele</title>" +
                    "<style>body{font-family:sans-serif;margin:16px;background:#111;color:#eee}" +
                    "a.b{display:block;text-align:center;background:#ff0033;color:#fff;font-size:20px;padding:16px;border-radius:14px;text-decoration:none;margin:12px 0}" +
                    "pre{white-space:pre-wrap;word-break:break-all;font-size:11px;background:#000;padding:10px;border-radius:8px}</style></head><body>" +
                    "<h2>Reporte de errores de la tele</h2>" +
                    "<a class=\"b\" href=\"/" + mKey + "/reporte_tv.txt\">Descargar reporte</a>" +
                    "<p>Después mandá el archivo descargado en el chat con Claude.</p>" +
                    "<pre>" + esc + "</pre></body></html>";
            enviar(out, "200 OK", "text/html; charset=utf-8", html.getBytes(UTF8), "");
        } else if (path.equals("/" + mKey + "/reporte_tv.txt")) {
            enviar(out, "200 OK", "text/plain; charset=utf-8", reporte.getBytes(UTF8),
                    "Content-Disposition: attachment; filename=\"reporte_tv.txt\"\r\n");
        } else {
            enviar(out, "404 Not Found", "text/plain; charset=utf-8", "No encontrado".getBytes(UTF8), "");
        }
    }

    private static void enviar(OutputStream out, String code, String type, byte[] body, String extra) throws Exception {
        String head = "HTTP/1.1 " + code + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\n" + extra +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(UTF8));
        out.write(body);
        out.flush();
    }

    /** IP de la tele en la red de la casa (WiFi o cable). */
    private static String ipLocal() {
        try {
            String otra = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    String n = ni.getName();
                    if (n.startsWith("wlan") || n.startsWith("eth")) return a.getHostAddress();
                    if (otra == null && a.isSiteLocalAddress()) otra = a.getHostAddress();
                }
            }
            return otra;
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap qr(String text, int size) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 2);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            int[] px = new int[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    px[y * size + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            b.setPixels(px, 0, size, 0, 0, size, size);
            return b;
        } catch (Exception e) {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
        }
    }
}
