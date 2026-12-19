package app.readshelf.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.readshelf.BuildConfig
import app.readshelf.data.remote.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File

data class UpdateInfo(val versionCode: Int, val versionName: String, val assetApiUrl: String, val notes: String?)

/**
 * Self-update from the app's own GitHub Releases. CI publishes a signed APK on every push to main;
 * the app downloads it and hands it to the system installer (Android always asks the user to confirm).
 */
object AppUpdater {
    const val TAG_PREFIX = "readshelf-v"
    private val codeRegex = Regex("""(\d+)$""")

    suspend fun check(repo: String, token: String): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!repo.contains('/')) return@withContext null
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            if (token.isNotBlank()) put("Authorization", "Bearer $token")
        }
        // Releases are tagged "readshelf-v0.1.<build>" so they can live in a repo shared with other apps.
        val body = Http.getString("https://api.github.com/repos/$repo/releases?per_page=30", headers) ?: return@withContext null
        val o = runCatching { Http.json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?.map { it.jsonObject }
            ?.firstOrNull { it["tag_name"]?.jsonPrimitive?.contentOrNull?.startsWith(TAG_PREFIX) == true }
            ?: return@withContext null
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val code = codeRegex.find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return@withContext null
        val asset = (o["assets"] as? JsonArray)?.map { it.jsonObject }
            ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true }
            ?: return@withContext null
        val apiUrl = asset["url"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        if (code <= BuildConfig.VERSION_CODE) null
        else UpdateInfo(code, tag.removePrefix(TAG_PREFIX).replace("-b", " build "), apiUrl, o["body"]?.jsonPrimitive?.contentOrNull)
    }

    suspend fun downloadAndInstall(context: Context, info: UpdateInfo, token: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apk = File(dir, "readshelf-${info.versionCode}.apk")
            val req = Request.Builder().url(info.assetApiUrl)
                .header("Accept", "application/octet-stream")
                .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                .build()
            Http.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) error("Download failed (HTTP ${r.code})")
                apk.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
            }
            withContext(Dispatchers.Main) { install(context, apk) }
        }
    }

    private fun install(context: Context, apk: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            error("Allow ReadShelf to install updates, then tap Update again")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
