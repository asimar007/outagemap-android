package com.outagemap.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Port of fetchServiceStatus / fetchStatusesDirect in web/lib/status-fetcher.ts. */
object StatusChecker {
    class Response(val code: Int, val body: String)

    fun interface Fetcher {
        @Throws(IOException::class)
        fun get(url: String, accept: String): Response
    }

    /**
     * Two attempts, like the web app: a non-2xx answer, a network error, invalid
     * JSON or a parser TypeError gets one retry. A body in an unknown shape
     * does not, it just reports no data.
     */
    fun fetchStatus(fetcher: Fetcher, url: String, type: String): String? {
        for (attempt in 0 until 2) {
            if (Thread.currentThread().isInterrupted) return null
            try {
                val res = fetcher.get(url, StatusParsers.acceptHeader(type))
                if (res.code < 200 || res.code > 299) continue
                val body: Any? = if (StatusParsers.isTextType(type)) res.body else StatusParsers.parseJson(res.body)
                return StatusParsers.parse(body, type)
            } catch (e: Exception) {
                // fall through to the retry, then to "no data"
            }
        }
        return null
    }

    /**
     * Checks every service, polling each distinct endpoint once.
     * Returns a status for every service; fetch_failed when its page didn't answer.
     */
    fun checkAll(services: List<ServiceInfo>, fetcher: Fetcher, threads: Int, deadlineMs: Long): Map<String, String> {
        val typeByUrl = LinkedHashMap<String, String>()
        for (s in services) if (!typeByUrl.containsKey(s.apiUrl)) typeByUrl[s.apiUrl] = s.apiType

        val counter = AtomicInteger()
        val pool = Executors.newFixedThreadPool(maxOf(1, minOf(threads, typeByUrl.size))) { r ->
            Thread(r, "status-check-" + counter.incrementAndGet()).also { it.isDaemon = true }
        }

        val urls = ArrayList(typeByUrl.keys)
        val futures = ArrayList<Future<String?>>(urls.size)
        for (url in urls) {
            val type = typeByUrl.getValue(url)
            futures.add(pool.submit(Callable<String?> { fetchStatus(fetcher, url, type) }))
        }

        val statusByUrl = HashMap<String, String?>()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(deadlineMs)
        for (i in urls.indices) {
            val f = futures[i]
            var status: String? = null
            try {
                val left = deadline - System.nanoTime()
                status = f.get(maxOf(0L, left), TimeUnit.NANOSECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            } catch (e: Exception) {
                f.cancel(true) // timed out or crashed: no data for this endpoint
            }
            statusByUrl[urls[i]] = status
        }
        pool.shutdownNow()

        val out = LinkedHashMap<String, String>()
        for (s in services) out[s.name] = statusByUrl[s.apiUrl] ?: Status.FETCH_FAILED
        return out
    }

    /* ---------- Real network ---------- */

    const val USER_AGENT = "Mozilla/5.0 (Linux; Android) OutageMap/" + BuildInfo.VERSION_NAME +
            " (+https://outagemap.vercel.app)"
    private const val MAX_BODY_BYTES = 24 * 1024 * 1024

    /** HttpURLConnection with an installed HttpResponseCache, so unchanged pages come back as cheap 304s. */
    class HttpFetcher : Fetcher {
        override fun get(url: String, accept: String): Response {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.instanceFollowRedirects = true
                c.setRequestProperty("Accept", accept)
                c.setRequestProperty("User-Agent", USER_AGENT)
                // Always revalidate: a cached copy is reused only after the server confirms it with a 304.
                c.setRequestProperty("Cache-Control", "no-cache")
                val code = c.responseCode
                if (code < 200 || code > 299) return Response(code, "")
                // Response.text() and .json() always decode UTF-8, whatever the header says.
                return c.inputStream.use { Response(code, String(readAll(it), Charsets.UTF_8)) }
            } finally {
                c.disconnect()
            }
        }

        private fun readAll(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream(16 * 1024)
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                total += n
                if (total > MAX_BODY_BYTES) throw IOException("Response too large")
                if (Thread.currentThread().isInterrupted) throw IOException("Interrupted")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }
}
