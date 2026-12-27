package dev.aaa1115910.bv.util

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

object NetworkUtil {
    private lateinit var client: HttpClient
    private val locCheckUrls = listOf(
        "https://www.cloudflare.com/cdn-cgi/trace",
        "https://1.1.1.1/cdn-cgi/trace"
    )
    init {
        createClient()
    }

    private fun createClient() {
        client = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 8_000
            }
        }
    }

    /** A failed probe is inconclusive. Keep waiting for the other endpoint. */
    suspend fun isMainlandChina(): Boolean? = withContext(Dispatchers.IO) {
        val pending = locCheckUrls.map { url ->
            async {
                try {
                    val response = client.get(url)
                    check(response.status.value == 200)
                    val code = response.bodyAsText().lineSequence()
                        .firstOrNull { it.startsWith("loc=") }?.substringAfter('=')?.trim()
                    code?.takeIf { it.matches(Regex("[A-Z]{2}")) }?.let { it == "CN" }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }.toMutableList()
        while (pending.isNotEmpty()) {
            val (probe, result) = select<Pair<kotlinx.coroutines.Deferred<Boolean?>, Boolean?>> {
                pending.forEach { task -> task.onAwait { task to it } }
            }
            pending.remove(probe)
            if (result != null) {
                pending.forEach { it.cancel() }
                return@withContext result
            }
        }
        null
    }
}
