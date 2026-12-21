package com.v2ray.ang.service

import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.dto.IPAPIInfo
import com.v2ray.ang.dto.ServerExitInfo
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import libv2ray.CoreCallbackHandler
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit

/** Delay result for one node plus the real exit observed through that node (null when unconfirmed). */
internal data class RealPingOutcome(val delayMillis: Long, val exit: ServerExitInfo?)

/**
 * End-to-end real-delay probe for one node.
 *
 * A private Xray instance is started from the node's own outbound with a loopback HTTP inbound.
 * Every sample is a complete HTTP request to the delay-test URL through that inbound, so it
 * includes the tunnel's connection setup, the node's protocol handshake, and the round trip.
 * The exit IP and location come from an IP-echo request sent through the same instance.
 */
internal object RealPingProbe {
    private const val PROBE_INBOUND_TAG = "real-ping-in"
    private const val LOOPBACK = "127.0.0.1"
    private const val REQUEST_TIMEOUT_MS = 5000L
    private const val READY_TIMEOUT_MS = 3000L
    private const val READY_POLL_MS = 100L
    private const val EXIT_ATTEMPTS = 3
    private const val EXIT_RETRY_DELAY_MS = 300L

    private sealed class Sample {
        data class Ok(val millis: Long) : Sample()
        data object Timeout : Sample()
        data object Failed : Sample()
    }

    suspend fun measure(configJson: String, testUrl: String, ipApiUrl: String): RealPingOutcome {
        val port = Utils.findRandomFreePort()
        val probeConfig = buildProbeConfig(configJson, port)
        if (probeConfig == null) {
            LogUtil.w(AppConfig.TAG, "RealPing: cannot build probe config (no outbound or invalid JSON)")
            return RealPingOutcome(RealPingRules.STATUS_FAILED, null)
        }

        val controller = try {
            CoreNativeManager.newCoreController(ProbeCallback)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "RealPing: failed to create core controller", e)
            return RealPingOutcome(RealPingRules.STATUS_FAILED, null)
        }

        try {
            controller.startLoop(probeConfig, 0)
            if (!controller.isRunning) {
                LogUtil.w(AppConfig.TAG, "RealPing: probe core did not start")
                return RealPingOutcome(RealPingRules.STATUS_FAILED, null)
            }
            if (!awaitListening(port)) {
                LogUtil.w(AppConfig.TAG, "RealPing: probe inbound did not listen on port $port")
                return RealPingOutcome(RealPingRules.STATUS_FAILED, null)
            }

            val client = buildClient(port)
            val samples = ArrayList<Long>(RealPingRules.SAMPLE_COUNT)
            repeat(RealPingRules.SAMPLE_COUNT) {
                when (val sample = sampleOnce(client, testUrl)) {
                    is Sample.Ok -> samples.add(sample.millis)
                    Sample.Timeout -> return RealPingOutcome(RealPingRules.STATUS_TIMEOUT, null)
                    Sample.Failed -> return RealPingOutcome(RealPingRules.STATUS_FAILED, null)
                }
            }
            return RealPingOutcome(RealPingRules.median(samples), lookupExit(client, ipApiUrl))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "RealPing: probe failed", e)
            return RealPingOutcome(RealPingRules.STATUS_FAILED, null)
        } finally {
            try {
                controller.stopLoop()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "RealPing: failed to stop probe core", e)
            }
        }
    }

    /**
     * Keeps only the first outbound (the node itself) and routes the probe inbound to it.
     * Fake-DNS and DNS blocks are removed so that destinations are never replaced by fake IPs.
     */
    private fun buildProbeConfig(configJson: String, port: Int): String? {
        val config = JsonUtil.fromJsonSafe(configJson, V2rayConfig::class.java) ?: return null
        val outboundTag = config.outbounds.firstOrNull()?.tag?.takeIf { it.isNotEmpty() } ?: return null

        config.inbounds.clear()
        config.inbounds.add(
            V2rayConfig.InboundBean(
                tag = PROBE_INBOUND_TAG,
                port = port,
                protocol = "http",
                listen = LOOPBACK,
            )
        )
        config.routing.rules.clear()
        config.routing.rules.add(
            V2rayConfig.RoutingBean.RulesBean(
                type = "field",
                inboundTag = listOf(PROBE_INBOUND_TAG),
                outboundTag = outboundTag,
            )
        )
        config.dns = null
        config.fakedns = null
        return JsonUtil.toJson(config)
    }

    private suspend fun awaitListening(port: Int): Boolean {
        val deadline = System.nanoTime() + READY_TIMEOUT_MS * 1_000_000L
        while (System.nanoTime() < deadline) {
            val open = try {
                Socket().use { it.connect(InetSocketAddress(LOOPBACK, port), 200) }
                true
            } catch (_: IOException) {
                false
            }
            if (open) return true
            delay(READY_POLL_MS)
        }
        return false
    }

    /**
     * A new connection per request (no idle pooling, no retries), so that every sample measures
     * a complete tunnel setup and round trip, and a failure is never masked by a retry.
     */
    private fun buildClient(port: Int): OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(LOOPBACK, port)))
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
        .retryOnConnectionFailure(false)
        .callTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .connectTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private fun sampleOnce(client: OkHttpClient, url: String): Sample {
        return try {
            val request = Request.Builder().url(url).header("Connection", "close").get().build()
            val start = System.nanoTime()
            client.newCall(request).execute().use { response: Response ->
                response.body.bytes()
                val millis = (System.nanoTime() - start) / 1_000_000L
                if (response.isSuccessful) Sample.Ok(millis) else Sample.Failed
            }
        } catch (e: InterruptedIOException) {
            // Covers SocketTimeoutException and the call-timeout InterruptedIOException.
            LogUtil.w(AppConfig.TAG, "RealPing: sample timed out: ${e.message}")
            Sample.Timeout
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "RealPing: sample failed: ${e.javaClass.simpleName}")
            Sample.Failed
        }
    }

    /** Retries until a public exit IP with a valid country is echoed back, or gives up as unknown. */
    private suspend fun lookupExit(client: OkHttpClient, ipApiUrl: String): ServerExitInfo? {
        repeat(EXIT_ATTEMPTS) { attempt ->
            val info = fetchIpInfo(client, ipApiUrl)
            if (info != null) {
                val ip = listOf(info.ip, info.clientIp, info.ip_addr, info.query)
                    .firstOrNull { !it.isNullOrBlank() }?.trim()
                val countryCode = RealPingRules.normalizeCountryCode(
                    listOf(info.country_code, info.countryCode, info.location?.country_code)
                        .firstOrNull { !it.isNullOrBlank() }
                )
                if (ip != null && RealPingRules.isPublicExitIp(ip) && countryCode != null) {
                    return ServerExitInfo(ip, countryCode, info.city?.trim()?.takeIf { it.isNotEmpty() })
                }
            }
            LogUtil.w(AppConfig.TAG, "RealPing: exit lookup attempt ${attempt + 1} did not confirm an exit")
            if (attempt < EXIT_ATTEMPTS - 1) delay(EXIT_RETRY_DELAY_MS)
        }
        return null
    }

    private fun fetchIpInfo(client: OkHttpClient, url: String): IPAPIInfo? {
        return try {
            val request = Request.Builder().url(url).header("Connection", "close").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                JsonUtil.fromJsonSafe(response.body.string(), IPAPIInfo::class.java)
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "RealPing: exit lookup request failed: ${e.javaClass.simpleName}")
            null
        }
    }

    private object ProbeCallback : CoreCallbackHandler {
        override fun startup(): Long = 0

        override fun shutdown(): Long = 0

        override fun onEmitStatus(l: Long, s: String?): Long = 0
    }
}
