package com.dinsplayer.app.core.network

import android.util.Log
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * DNS resolver cerdas yang memprioritaskan DNS bawaan sistem,
 * dan secara otomatis beralih ke DNS Cloudflare 1.1.1.1 (DNS-over-HTTPS / DoH)
 * jika DNS sistem gagal (UnknownHostException / timeout) atau mengembalikan IP sinkhole/blokir.
 */
object FallbackDns : Dns {
    private const val TAG = "FallbackDns"

    // Cache memori agar tidak perlu me-resolve berulang kali. Entri kedaluwarsa agar IP CDN yang
    // berganti tidak tertahan, dan ukurannya dibatasi agar tidak tumbuh selama sesi panjang.
    private class CacheEntry(val ips: List<InetAddress>, val expiresAt: Long)

    private const val CACHE_TTL_MS = 5 * 60_000L
    private const val CACHE_MAX_ENTRIES = 512
    private const val DOH_COOLDOWN_MS = 10 * 60_000L

    private val ipCache = ConcurrentHashMap<String, CacheEntry>()

    // Hostname yang dialihkan ke Cloudflare DoH, beserta waktu penandaan. Penandaan berakhir
    // setelah cooldown supaya DNS sistem dicoba lagi (jaringan/VPN bisa sudah berganti).
    private val cloudflareHosts = ConcurrentHashMap<String, Long>()

    private fun cachedIps(host: String): List<InetAddress>? {
        val entry = ipCache[host] ?: return null
        if (entry.expiresAt <= System.currentTimeMillis()) {
            ipCache.remove(host, entry)
            return null
        }
        return entry.ips
    }

    private fun putCache(host: String, ips: List<InetAddress>) {
        if (ipCache.size >= CACHE_MAX_ENTRIES) {
            val now = System.currentTimeMillis()
            ipCache.entries.removeIf { it.value.expiresAt <= now }
            if (ipCache.size >= CACHE_MAX_ENTRIES) ipCache.clear()
        }
        ipCache[host] = CacheEntry(ips, System.currentTimeMillis() + CACHE_TTL_MS)
    }

    // Daftar IP sinkhole / Internet Positif / Nawala yang biasa disuntikkan ISP lokal
    private val SINKHOLE_IPS = setOf(
        "103.80.80.235",
        "103.80.80.236",
        "118.98.96.67",
        "118.98.96.68",
        "36.86.63.181",
        "36.86.63.182",
        "127.0.0.1",
        "0.0.0.0",
        "::1"
    )

    // Client terisolasi untuk memanggil DoH tanpa rekursi DNS dan bebas dari blokir DNS sistem
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return when (hostname) {
                        "1.1.1.1" -> listOf(InetAddress.getByAddress("1.1.1.1", byteArrayOf(1, 1, 1, 1)))
                        "1.0.0.1" -> listOf(InetAddress.getByAddress("1.0.0.1", byteArrayOf(1, 0, 0, 1)))
                        "8.8.8.8" -> listOf(InetAddress.getByAddress("8.8.8.8", byteArrayOf(8, 8, 8, 8.toByte())))
                        "8.8.4.4" -> listOf(InetAddress.getByAddress("8.8.4.4", byteArrayOf(8, 8, 4, 4)))
                        "cloudflare-dns.com" -> listOf(InetAddress.getByAddress("cloudflare-dns.com", byteArrayOf(1, 1, 1, 1)))
                        "dns.google" -> listOf(InetAddress.getByAddress("dns.google", byteArrayOf(8, 8, 8, 8.toByte())))
                        else -> Dns.SYSTEM.lookup(hostname)
                    }
                }
            })
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun isUsingCloudflare(host: String): Boolean {
        val markedAt = cloudflareHosts[host] ?: return false
        if (System.currentTimeMillis() - markedAt > DOH_COOLDOWN_MS) {
            cloudflareHosts.remove(host, markedAt)
            return false
        }
        return true
    }

    fun markHostFailed(host: String) {
        cloudflareHosts[host] = System.currentTimeMillis()
        ipCache.remove(host)
    }

    /**
     * Konfigurasi praktis untuk memasang FallbackDns dan Interceptor ke OkHttpClient.Builder
     */
    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        return builder
            .dns(this)
            .addInterceptor(DnsFallbackInterceptor())
    }

    private val IPV4_REGEX = Regex("""^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")

    override fun lookup(hostname: String): List<InetAddress> {
        // Jangan lakukan DoH untuk IP address literal atau localhost
        if (hostname.equals("localhost", ignoreCase = true) || IPV4_REGEX.matches(hostname) || hostname.contains(":")) {
            return Dns.SYSTEM.lookup(hostname)
        }

        // Cek cache
        cachedIps(hostname)?.let { return it }

        // 1. Jika host ini sudah ditandai gagal dengan DNS sistem, gunakan Cloudflare DoH langsung
        if (isUsingCloudflare(hostname)) {
            val dohResult = resolveWithDoh(hostname)
            if (dohResult.isNotEmpty()) {
                putCache(hostname, dohResult)
                return dohResult
            }
        }

        // 2. Coba DNS bawaan sistem terlebih dahulu
        try {
            val systemIps = Dns.SYSTEM.lookup(hostname)

            // Periksa apakah IP yang dikembalikan adalah IP sinkhole / pemblokiran ISP
            val isPoisoned = systemIps.any { ip ->
                val addr = ip.hostAddress
                addr != null && addr in SINKHOLE_IPS
            }
            if (isPoisoned) {
                Log.w(TAG, "DNS Sistem mengembalikan IP blokir/sinkhole untuk $hostname. Beralih ke Cloudflare 1.1.1.1 DoH...")
                cloudflareHosts[hostname] = System.currentTimeMillis()
                val dohResult = resolveWithDoh(hostname)
                if (dohResult.isNotEmpty()) {
                    putCache(hostname, dohResult)
                    return dohResult
                }
                // Jangan simpan IP sinkhole: kegagalan DoH sesaat tidak boleh mengunci host
                // ke alamat blokir. Request berikutnya akan mencoba lagi.
                throw UnknownHostException("DNS sistem mengembalikan IP blokir untuk $hostname dan DoH gagal")
            }

            putCache(hostname, systemIps)
            return systemIps
        } catch (e: UnknownHostException) {
            if (e.message?.startsWith("DNS sistem mengembalikan IP blokir") == true) throw e
            return resolveAfterSystemFailure(hostname, e)
        } catch (e: Exception) {
            return resolveAfterSystemFailure(hostname, e)
        }
    }

    private fun resolveAfterSystemFailure(hostname: String, cause: Exception): List<InetAddress> {
        Log.w(TAG, "DNS Sistem gagal untuk $hostname (${cause.message}). Beralih ke Cloudflare 1.1.1.1 DoH...")
        cloudflareHosts[hostname] = System.currentTimeMillis()
        val dohResult = resolveWithDoh(hostname)
        if (dohResult.isNotEmpty()) {
            putCache(hostname, dohResult)
            return dohResult
        }
        throw UnknownHostException("Gagal me-resolve $hostname: DNS sistem dan Cloudflare DoH keduanya gagal")
    }

    /**
     * Query DNS-over-HTTPS ke Cloudflare 1.1.1.1 (dengan fallback ke 1.0.0.1 dan Google 8.8.8.8),
     * mencoba record A terlebih dahulu lalu AAAA untuk domain IPv6-only.
     */
    private fun resolveWithDoh(hostname: String): List<InetAddress> {
        val ipv4 = queryDoh(hostname, "A")
        if (ipv4.isNotEmpty()) return ipv4
        return queryDoh(hostname, "AAAA")
    }

    private fun queryDoh(hostname: String, recordType: String): List<InetAddress> {
        val endpoints = listOf(
            "https://1.1.1.1/dns-query?name=$hostname&type=$recordType",
            "https://1.0.0.1/dns-query?name=$hostname&type=$recordType",
            "https://8.8.8.8/resolve?name=$hostname&type=$recordType"
        )

        for (endpoint in endpoints) {
            try {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/dns-json")
                    .build()

                dohClient.newCall(req).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: return@use
                        val json = JSONObject(body)
                        val answers = json.optJSONArray("Answer") ?: return@use
                        val ips = mutableListOf<InetAddress>()
                        for (i in 0 until answers.length()) {
                            val item = answers.getJSONObject(i)
                            val type = item.optInt("type")
                            val data = item.optString("data").trimEnd('.')
                            // Type 1 = A (IPv4), Type 28 = AAAA (IPv6)
                            if (type == 1 || type == 28) {
                                try {
                                    val parsed = InetAddress.getByName(data)
                                    val addr = parsed.hostAddress
                                    if (addr != null && addr !in SINKHOLE_IPS) {
                                        ips.add(InetAddress.getByAddress(hostname, parsed.address))
                                    }
                                } catch (_: Exception) {}
                            }
                        }
                        if (ips.isNotEmpty()) {
                            Log.i(TAG, "Sukses resolve $hostname via DoH ($endpoint) -> ${ips.map { it.hostAddress }}")
                            return ips
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "DoH gagal pada $endpoint untuk $hostname: ${e.message}")
            }
        }
        return emptyList()
    }
}

/**
 * Interceptor untuk menangkap kegagalan koneksi/SSL akibat pembelokan DNS,
 * lalu otomatis me-retry request dengan Cloudflare 1.1.1.1 DoH.
 */
class DnsFallbackInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host

        return try {
            chain.proceed(request)
        } catch (e: IOException) {
            // A cancelled call or a stalled body is not a DNS problem. Retrying them doubled
            // the wait and pinned the host to DoH for no reason.
            val dnsRelated = !chain.call().isCanceled() && isDnsOrConnectFailure(e)
            if (dnsRelated && !FallbackDns.isUsingCloudflare(host)) {
                Log.w("DnsFallbackInterceptor", "Koneksi ke $host gagal (${e.javaClass.simpleName}: ${e.message}). Me-retry dengan Cloudflare 1.1.1.1...")
                FallbackDns.markHostFailed(host)
                // Retry request dengan rute baru (yang kini akan menggunakan Cloudflare DoH)
                chain.proceed(request)
            } else {
                throw e
            }
        }
    }

    private fun isDnsOrConnectFailure(e: IOException): Boolean = when (e) {
        is java.net.UnknownHostException,
        is java.net.ConnectException,
        is java.net.NoRouteToHostException,
        is javax.net.ssl.SSLException -> true
        is java.net.SocketTimeoutException -> e.message?.contains("connect", ignoreCase = true) == true
        else -> false
    }
}
