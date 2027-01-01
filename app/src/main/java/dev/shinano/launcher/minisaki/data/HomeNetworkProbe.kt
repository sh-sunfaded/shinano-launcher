package dev.shinano.launcher.minisaki.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dev.shinano.launcher.minisaki.domain.HomeEndpointParser
import dev.shinano.launcher.minisaki.domain.HomeEndpointSpec
import dev.shinano.launcher.minisaki.domain.LocationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * 自宅/外出の二値判定(ENG-12 7 / ENG-14)。
 * Wi-Fi SSID を使わず(位置情報権限不要)、Wi-Fi 接続時にユーザーが指定した自宅ネットワーク上の
 * エンドポイント疎通可否だけで HOME / AWAY を判定する。
 */
class HomeNetworkProbe(
    context: Context,
    private val endpointProvider: () -> String,
    private val onResult: (LocationMode) -> Unit,
) {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            probeAsync(network)
        }

        override fun onLost(network: Network) {
            if (!hasActiveWifi()) onResult(LocationMode.AWAY)
        }
    }

    private var triggerProbe: ((Network?) -> Unit)? = null

    fun start(dispatcher: ((Network?) -> Unit)) {
        if (registered) return
        triggerProbe = dispatcher
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            cm.registerNetworkCallback(req, callback)
            registered = true
            dispatcher(activeWifiNetwork())
        }
    }

    fun stop() {
        if (!registered) return
        runCatching { cm.unregisterNetworkCallback(callback) }
        registered = false
        triggerProbe = null
    }

    private fun probeAsync(network: Network) {
        triggerProbe?.invoke(network)
    }

    private fun activeWifiNetwork(): Network? {
        val active = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(active) ?: return null
        return if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) active else null
    }

    private fun hasActiveWifi(): Boolean = activeWifiNetwork() != null

    /** IO スレッドで単発の疎通確認を行う。未設定なら UNKNOWN を返す。 */
    suspend fun evaluate(network: Network? = activeWifiNetwork()): LocationMode = withContext(Dispatchers.IO) {
        val spec = HomeEndpointParser.parse(endpointProvider()) ?: return@withContext LocationMode.UNKNOWN
        val wifi = network ?: return@withContext LocationMode.AWAY
        val reachable = when (spec) {
            is HomeEndpointSpec.Tcp -> probeTcp(wifi, spec.host, spec.port)
            is HomeEndpointSpec.Http -> probeHttp(wifi, spec.url)
        }
        if (reachable) LocationMode.HOME else LocationMode.AWAY
    }

    private fun probeTcp(network: Network, host: String, port: Int): Boolean = runCatching {
        network.socketFactory.createSocket().use { socket ->
            socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            true
        }
    }.getOrElse {
        // 一部端末では network.socketFactory が制限されるため通常 Socket でも確認
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
                true
            }
        }.getOrDefault(false)
    }

    private fun probeHttp(network: Network, url: String): Boolean = runCatching {
        val conn = (network.openConnection(URL(url)) as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = false
            useCaches = false
        }
        try {
            conn.responseCode in 100..599
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    private companion object {
        const val TIMEOUT_MS = 1_500
    }
}
