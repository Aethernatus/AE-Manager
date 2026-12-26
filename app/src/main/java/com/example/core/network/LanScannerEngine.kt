package com.example.core.network

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class DiscoveredHost(
    val ip: String,
    val openPorts: List<Int>
) {
    fun serviceLabels(): List<String> = openPorts.mapNotNull { port ->
        when (port) {
            21 -> "FTP"
            22 -> "SSH/SFTP"
            445 -> "SMB"
            8080 -> "HTTP"
            5005, 5006 -> "WebDAV"
            else -> null
        }
    }.distinct()
}

/**
 * Fast local LAN subnet scanner that detects PC/NAS hosts offering SMB (445),
 * FTP (21), SSH/SFTP (22), or HTTP/WebDAV (8080/5005/5006) without requiring root.
 */
object LanScannerEngine {

    private val DEFAULT_PORTS = listOf(21, 22, 445, 8080)

    fun getLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    fun scanSubnet(
        localIp: String? = getLocalIpv4Address(),
        ports: List<Int> = DEFAULT_PORTS,
        timeoutMs: Int = 220,
        isCancelled: () -> Boolean = { false },
        onProgress: (scanned: Int, total: Int) -> Unit = { _, _ -> },
        onFound: (DiscoveredHost) -> Unit = {}
    ): List<DiscoveredHost> {
        val baseIp = localIp ?: return emptyList()
        val parts = baseIp.split('.')
        if (parts.size != 4) return emptyList()
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        val totalHosts = 254

        val pool = Executors.newFixedThreadPool(24)
        val completed = AtomicInteger(0)
        val results = java.util.Collections.synchronizedList(ArrayList<DiscoveredHost>())

        try {
            val futures = (1..totalHosts).map { lastOctet ->
                pool.submit {
                    if (isCancelled()) return@submit
                    val host = "$prefix.$lastOctet"
                    val open = ArrayList<Int>()
                    for (port in ports) {
                        if (isCancelled()) break
                        if (isPortOpen(host, port, timeoutMs)) {
                            open.add(port)
                        }
                    }
                    if (open.isNotEmpty()) {
                        val discovered = DiscoveredHost(host, open)
                        results.add(discovered)
                        onFound(discovered)
                    }
                    val done = completed.incrementAndGet()
                    if (done % 8 == 0 || done == totalHosts) {
                        onProgress(done, totalHosts)
                    }
                }
            }
            futures.forEach { runCatching { it.get() } }
        } finally {
            pool.shutdownNow()
        }

        return results.sortedBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 999 }
    }

    private fun isPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
