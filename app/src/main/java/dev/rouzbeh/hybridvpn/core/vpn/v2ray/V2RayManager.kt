package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import android.content.Context
import android.util.Log
import dev.rouzbeh.hybridvpn.data.repository.SettingsValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import org.json.JSONObject
import java.util.concurrent.Executors

object V2RayManager {
    private const val TAG = "V2RayManager"

    private val coreExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "xray-core-thread").apply { isDaemon = false }
    }

    private val sessions = XraySessionQueue(coreExecutor)

    fun isRunning(): Boolean = sessions.ownsSession()

    fun ownsSession(): Boolean = sessions.ownsSession()

    private fun validate(configJson: String) {
        val root = org.json.JSONObject(configJson)
        val inbounds = root.optJSONArray("inbounds") ?: error("config has no inbounds array")
        require(inbounds.length() > 0) { "config has zero inbounds" }

        for (i in 0 until inbounds.length()) {
            val ib = inbounds.getJSONObject(i)
            val proto = ib.optString("protocol")
            require(proto in setOf(
                "tun", "socks", "http", "dokodemo-door", "vmess", "vless",
                "trojan", "shadowsocks", "wireguard"
            )) { "unsupported inbound protocol '$proto'" }
            
            // tun inbound does not need a port
            if (proto != "tun") {
                require(ib.has("port")) { "inbound '$proto' is missing a port" }
            }
        }
        
        require((0 until inbounds.length()).any {
            inbounds.getJSONObject(it).optString("protocol") == "tun"
        }) { "no tun inbound: raw packets from tunFd would be dropped" }

        val outbounds = root.optJSONArray("outbounds") ?: error("config has no outbounds array")
        require((0 until outbounds.length()).any {
            outbounds.getJSONObject(it).optString("tag") == "proxy"
        }) { "no outbound tagged 'proxy'" }
    }

    fun ensureCoreEnvReady(context: Context, onDiagnostic: ((String) -> Unit)? = null) {
        XrayRuntimeInitializer.ensureReady(context, onDiagnostic)
    }

    fun beginStart(
        context: Context,
        sessionId: Long,
        configJson: String,
        tunFd: Int,
        onStatus: ((Long, String?) -> Unit)? = null
    ): Deferred<Boolean>? {
        require(tunFd >= 0) { "invalid tun fd ($tunFd)" }
        validate(configJson)
        val appContext = context.applicationContext
        var controller: CoreController? = null
        return sessions.start(
            id = sessionId,
            startNative = { onAcknowledged ->
                XrayRuntimeInitializer.ensureReady(appContext)
                val instance = Libv2ray.newCoreController(object : CoreCallbackHandler {
                    override fun startup(): Long {
                        onAcknowledged()
                        return 0L
                    }

                    override fun shutdown(): Long = 0L

                    override fun onEmitStatus(code: Long, status: String?): Long {
                        onStatus?.invoke(code, status)
                        return 0L
                    }
                })
                controller = instance
                instance.startLoop(configJson, tunFd)
            },
            stopNative = { controller?.stopLoop() }
        )
    }

    suspend fun stopCore(throughSessionId: Long = Long.MAX_VALUE, release: (() -> Unit)? = null): Boolean {
        val stopped = sessions.stopThrough(throughSessionId, release)
        return withTimeoutOrNull(2_000L) { stopped.await() } == true
    }

    fun measureRealPing(testUrl: String = "https://cp.cloudflare.com/generate_204"): Long {
        val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 10809))
        val resolvedUrl = testUrl.trim().takeIf { SettingsValidator.isValidHttpUrl(it) }
            ?: "https://cp.cloudflare.com/generate_204"
        val url = java.net.URL(resolvedUrl)

        fun probeOnce(timeoutMs: Int): Long {
            var connection: java.net.HttpURLConnection? = null
            return try {
                val start = System.currentTimeMillis()
                connection = (url.openConnection(proxy) as java.net.HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    requestMethod = "GET"
                }
                connection.connect()
                val code = connection.responseCode
                if (code == 204 || code == 200) {
                    (System.currentTimeMillis() - start).coerceAtLeast(1L)
                } else {
                    -1L
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Real Ping failed: ${e.message}")
                -1L
            } finally {
                try {
                    connection?.disconnect()
                } catch (_: Throwable) {}
            }
        }

        // 1. Warm-up call: also serves as fallback if link is slow/congested
        val firstRtt = probeOnce(5000)
        if (firstRtt < 0L) return -1L
        if (firstRtt > 1500L) return firstRtt

        // 2. Warm call: measure steady-state latency when link is responsive
        val secondRtt = probeOnce(4000)
        return if (secondRtt >= 0L) secondRtt else firstRtt
    }

    /**
     * True v2rayNG-style ping: creates an ephemeral Xray instance from the
     * full JSON config (no TUN) and dials through core.Dial. This tests the
     * *actual* proxy stack (TLS, REALITY, XHTTP/splithttp, etc.), not just
     * whether the TCP port is open. Returns -1 on any failure, matching
     * v2rayNG's "-1ms" convention.
     */
    fun measureOutboundDelay(
        context: Context,
        configJson: String,
        testUrl: String = "https://www.google.com/generate_204"
    ): Long {
        return XrayRuntimeInitializer.runAfterReady(context) {
            try {
                Libv2ray.measureOutboundDelay(configJson, testUrl)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.d(TAG, "measureOutboundDelay failed: ${e.javaClass.simpleName}")
                -1L
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Log.d(TAG, "measureOutboundDelay throwable: ${t.javaClass.simpleName}")
                -1L
            }
        }
    }
}
