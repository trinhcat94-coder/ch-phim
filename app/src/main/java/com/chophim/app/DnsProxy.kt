package com.chophim.app

import java.io.InputStream
import java.io.OutputStream
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

/**
 * Proxy nội bộ (chỉ nghe ở 127.0.0.1) để WebView phân giải tên miền bằng DoH của Cloudflare/Google
 * thay vì DNS của máy. HTTPS chỉ được chuyển tiếp nguyên vẹn, proxy không giải mã.
 */
object DnsProxy {
    private val pool = Executors.newCachedThreadPool()
    private val cache = ConcurrentHashMap<String, Pair<Long, List<String>>>()
    private var server: ServerSocket? = null

    @Synchronized
    fun start(): Int {
        server?.let { return it.localPort }
        val s = ServerSocket(0, 100, InetAddress.getByName("127.0.0.1"))
        server = s
        thread(isDaemon = true) {
            while (!s.isClosed) {
                try {
                    val client = s.accept()
                    pool.execute { handle(client) }
                } catch (_: Exception) { }
            }
        }
        return s.localPort
    }

    // Hỏi thẳng IP của Cloudflare (1.1.1.1), không được thì tới Google, nên không cần DNS của máy
    private fun doh(host: String): List<String> {
        for (ip in listOf("1.1.1.1", "1.0.0.1", "8.8.8.8")) {
            try {
                val path = if (ip.startsWith("8.")) "resolve" else "dns-query"
                val url = URL("https://$ip/$path?name=${URLEncoder.encode(host, "UTF-8")}&type=A")
                val c = url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
                c.setRequestProperty("Accept", "application/dns-json")
                c.connectTimeout = 3000
                c.readTimeout = 3000
                val json = c.inputStream.bufferedReader().use { it.readText() }
                val ips = Regex("\"data\"\\s*:\\s*\"(\\d{1,3}(?:\\.\\d{1,3}){3})\"")
                    .findAll(json).map { it.groupValues[1] }.toList()
                if (ips.isNotEmpty()) return ips
            } catch (_: Exception) { }
        }
        return emptyList()
    }

    private fun resolve(host: String): List<InetAddress> {
        val isIp = host.contains(':') || host.matches(Regex("[0-9.]+"))
        if (!isIp) {
            val now = System.currentTimeMillis()
            val ips = cache[host]?.takeIf { it.first > now }?.second
                ?: doh(host).also { if (it.isNotEmpty()) cache[host] = (now + 300_000) to it }
            if (ips.isNotEmpty()) return ips.map { InetAddress.getByName(it) }
        }
        // IP sẵn, hoặc dns.google không trả lời: dùng cách mặc định
        return InetAddress.getAllByName(host).toList()
    }

    private fun connect(host: String, port: Int): Socket {
        var last: Exception = UnknownHostException(host)
        for (addr in resolve(host)) {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(addr, port), 10_000)
                return s
            } catch (e: Exception) {
                last = e
                s.close()
            }
        }
        throw last
    }

    private fun readHeader(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 65536) {
            val b = input.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (b == '\n'.code && sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) { }
    }

    private fun handle(client: Socket) {
        var remote: Socket? = null
        try {
            val header = readHeader(client.getInputStream()) ?: return
            val lines = header.trimEnd().split("\r\n")
            val (method, target, version) = lines[0].split(" ", limit = 3)

            val r: Socket
            if (method == "CONNECT") {
                val host = target.substringBeforeLast(':').removePrefix("[").removeSuffix("]")
                r = connect(host, target.substringAfterLast(':').toInt())
                remote = r
                client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
            } else {
                // HTTP thường: đổi URL đầy đủ thành đường dẫn rồi chuyển tiếp
                val u = URL(target)
                r = connect(u.host, if (u.port > 0) u.port else 80)
                remote = r
                val path = u.file.ifEmpty { "/" }
                val headers = lines.drop(1).filterNot {
                    it.startsWith("Connection:", true) || it.startsWith("Proxy-Connection:", true)
                }
                val req = (listOf("$method $path $version") + headers + "Connection: close")
                    .joinToString("\r\n", postfix = "\r\n\r\n")
                r.getOutputStream().write(req.toByteArray(Charsets.ISO_8859_1))
            }

            pool.execute {
                pipe(client.getInputStream(), r.getOutputStream())
                try { r.shutdownOutput() } catch (_: Exception) { }
            }
            pipe(r.getInputStream(), client.getOutputStream())
        } catch (_: Exception) {
            try {
                client.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
            } catch (_: Exception) { }
        } finally {
            try { remote?.close() } catch (_: Exception) { }
            try { client.close() } catch (_: Exception) { }
        }
    }
}
