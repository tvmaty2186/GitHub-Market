package ar.maty.juegossinpublicidad

import android.content.Context
import android.net.Uri
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ParserException
import com.google.android.exoplayer2.source.ExtractorMediaSource
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.dash.DashMediaSource
import com.google.android.exoplayer2.source.dash.DefaultDashChunkSource
import com.google.android.exoplayer2.source.dash.manifest.DashManifestParser2
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource
import com.google.android.exoplayer2.source.sabr.SabrMediaSource
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifestParser
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory
import com.google.android.exoplayer2.upstream.DefaultHttpDataSourceFactory
import com.google.android.exoplayer2.upstream.DefaultLoadErrorHandlingPolicy
import com.google.android.exoplayer2.upstream.HttpDataSource
import com.google.android.exoplayer2.upstream.Loader
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Arma lo que el reproductor tiene que bajar para un video, igual que SmartTube:
 * DASH (lo normal), SABR (el formato nuevo de YouTube), HLS (en vivo) o un archivo directo.
 */
object Fuente {
    private const val SABR_READ_TIMEOUT_MS = 4_000
    private const val TIMEOUT_MS = 20_000

    private fun http(readTimeoutMs: Int): DataSource.Factory {
        val h = DefaultHttpDataSourceFactory(DefaultHeaders.APP_USER_AGENT, null, TIMEOUT_MS, readTimeoutMs, true)
        return h
    }

    private fun ds(c: Context, readTimeoutMs: Int = TIMEOUT_MS): DataSource.Factory =
        DefaultDataSourceFactory(c.applicationContext, null, http(readTimeoutMs))

    /** Reintenta cortes de red, pero no lo que no tiene arreglo (ese error lo maneja el reproductor). */
    private class Reintentos : DefaultLoadErrorHandlingPolicy() {
        override fun getBlacklistDurationMsFor(dataType: Int, loadDurationMs: Long, exception: IOException, errorCount: Int): Long {
            if (exception is HttpDataSource.InvalidResponseCodeException) {
                val code = exception.responseCode
                return if (code == 404 || code == 410) DefaultLoadErrorHandlingPolicy.DEFAULT_TRACK_BLACKLIST_MS else C.TIME_UNSET
            }
            return C.TIME_UNSET
        }

        override fun getRetryDelayMsFor(dataType: Int, loadDurationMs: Long, exception: IOException, errorCount: Int): Long {
            if (exception.message?.contains("Wait 5 sec") == true) return 5_000
            // Pedidos que YouTube rechaza (token vencido, "recargá"): no insistir, el reproductor recarga el video.
            val causa = exception.cause?.javaClass?.simpleName ?: ""
            if (causa.startsWith("Sabr")) return C.TIME_UNSET
            if (errorCount > 4) return C.TIME_UNSET
            return if (exception is ParserException || exception is FileNotFoundException || exception is Loader.UnexpectedLoaderException)
                C.TIME_UNSET else minOf((errorCount - 1) * 1000L, 5000L)
        }
    }

    /** Qué tipo de fuente se usó (para el reporte). */
    var ultimoTipo = ""
        private set

    fun crear(c: Context, f: MediaItemFormatInfo): MediaSource? {
        return when {
            f.isUnplayable -> null
            f.containsDashFormats() && !(f.isLive && f.containsSabrFormats()) -> {
                ultimoTipo = "dash"
                DashMediaSource.Factory(DefaultDashChunkSource.Factory(ds(c), 1), null)
                    .setLoadErrorHandlingPolicy(Reintentos())
                    .createMediaSource(DashManifestParser2().parse(f))
            }
            f.containsSabrFormats() -> {
                ultimoTipo = "sabr"
                SabrMediaSource.Factory(DefaultSabrChunkSource.Factory(ds(c, SABR_READ_TIMEOUT_MS), 1), null)
                    .setLoadErrorHandlingPolicy(Reintentos())
                    .createMediaSource(SabrManifestParser().parse(f))
            }
            f.containsDashUrl() && f.isLive -> {
                ultimoTipo = "dash-vivo"
                DashMediaSource.Factory(DefaultDashChunkSource.Factory(ds(c), 1), ds(c))
                    .createMediaSource(Uri.parse(f.dashManifestUrl))
            }
            f.containsHlsUrl() -> {
                ultimoTipo = "hls"
                HlsMediaSource.Factory(ds(c)).createMediaSource(Uri.parse(f.hlsManifestUrl))
            }
            f.containsUrlFormats() -> {
                ultimoTipo = "url"
                val url = f.createUrlList().firstOrNull() ?: return null
                ExtractorMediaSource.Factory(ds(c)).createMediaSource(Uri.parse(url))
            }
            else -> null
        }
    }
}
