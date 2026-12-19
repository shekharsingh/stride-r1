package app.readshelf.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    suspend fun getString(url: String, headers: Map<String, String> = emptyMap()): String? =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).apply {
                header("User-Agent", "ReadShelf-Android")
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            runCatching {
                client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            }.getOrNull()
        }
}
