package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import android.content.Context
import android.util.Log
import dev.rouzbeh.hybridvpn.data.repository.SettingsValidator
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object V2RayManager {
    private const val TAG = "V2RayManager"
    private val running = AtomicBoolean(false)
    @Volatile private var envInitialized = false

    private val coreExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "xray-core-thread").apply { isDaemon = false }
    }

    @Volatile private var coreController: CoreController? = null

    fun isRunning(): Boolean = running.get()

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

    @Synchronized
    fun startCore(
        context: Context,
        configJson: String,
        tunFd: Int,
        callbacks: CoreCallbackHandler
    ): Boolean {
        if (running.get()) return true
        if (tunFd < 0) {
            callbacks.onEmitStatus(-1L, "START FAILED: invalid tun fd ($tunFd)")
            return false
        }

        return try {
            validate(configJson)

            if (!envInitialized) {
                val assetDir = context.filesDir.absolutePath
                Libv2ray.initCoreEnv(assetDir, "") 
                envInitialized = true
                Log.i(TAG, "Xray version: ${runCatching { Libv2ray.checkVersionX() }.getOrNull()}")
            }

            File(context.cacheDir, "xray_config.json").writeText(configJson)

            val controller = Libv2ray.newCoreController(callbacks)
            coreController = controller
            running.set(true)
            Log.d(TAG, "XRAY: CoreController assigned: $controller")

            coreExecutor.execute {
                try {
                    Log.i(TAG, "startLoop(fd=$tunFd)")
                    controller.startLoop(configJson, tunFd)
                    Log.i(TAG, "startLoop returned")
                } catch (t: Throwable) {
                    Log.e(TAG, "Xray core error", t)
                    callbacks.onEmitStatus(-1L, "CORE ERROR: ${t.message}")
                }
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start core", t)
            callbacks.onEmitStatus(-1L, "START FAILED: ${t.message}")
            synchronized(V2RayManager) {
                running.set(false)
                coreController = null
            }
            false
        }
    }

    fun stopCore() {
        val stopStartMs = System.currentTimeMillis()
        Log.d(TAG, "XRAY: Stopping core...")
        val c = synchronized(this) {
            coreController ?: run {
                Log.w(TAG, "XRAY: stopCore() called but coreController is already null")
                return
            }
        }

        val thread = Thread({
            try {
                Log.d(TAG, "XRAY: Calling stopLoop()...")
                c.stopLoop()
                val elapsed = System.currentTimeMillis() - stopStartMs
                Log.d(TAG, "XRAY: stopLoop() returned in ${elapsed}ms")
            } catch (t: Throwable) {
                Log.e(TAG, "XRAY: stopLoop failed", t)
            } finally {
                synchronized(this@V2RayManager) {
                    if (coreController === c) {
                        Log.d(TAG, "XRAY: Explicitly clearing coreController and running flag AFTER stopLoop")
                        coreController = null
                        running.set(false)
                    }
                }
            }
        }, "xray-stop-thread")
        thread.start()
        try {
            thread.join(2000L)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.w(TAG, "XRAY: Wait for stopLoop interrupted", e)
        }
        if (thread.isAlive) {
            val elapsed = System.currentTimeMillis() - stopStartMs
            Log.w(TAG, "XRAY: stopLoop() still running after ${elapsed}ms; clearing controller state")
            synchronized(this) {
                if (coreController === c) {
                    coreController = null
                    running.set(false)
                }
            }
        } else {
            val elapsed = System.currentTimeMillis() - stopStartMs
            Log.d(TAG, "XRAY: Core stopped in ${elapsed}ms")
        }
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
    fun measureOutboundDelay(configJson: String, testUrl: String = "https://www.google.com/generate_204"): Long {
        return try {
            Libv2ray.measureOutboundDelay(configJson, testUrl)
        } catch (e: Exception) {
            Log.d(TAG, "measureOutboundDelay failed: ${e.message}")
            -1L
        } catch (t: Throwable) {
            Log.d(TAG, "measureOutboundDelay throwable: ${t.message}")
            -1L
        }
    }
}
