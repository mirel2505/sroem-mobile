package com.opensro.mobile

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val API = "https://api.github.com/repos/mirel2505/sroem-mobile/releases/latest"
private const val APK = "https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk"

internal fun newerVersion(tag: String, installed: String): String? {
    fun parts(value: String): List<Int>? {
        if (!value.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+"))) return null
        return value.split('.').map { it.toIntOrNull() ?: return null }
    }
    val version = tag.removePrefix("v")
    val next = parts(version) ?: return null
    val current = parts(installed) ?: return null
    val first = next.indices.firstOrNull { next[it] != current[it] } ?: return null
    return version.takeIf { next[first] > current[first] }
}

private fun <T> getRelease(url: String, read: (InputStream) -> T): T {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 10000
        connection.readTimeout = 30000
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", "SroEM-Mobile")
        check(connection.responseCode == 200)
        return connection.inputStream.use(read)
    } finally {
        connection.disconnect()
    }
}

// One instance per game activity, retained through configuration changes.
internal class ReleaseUpdater(private val app: Application) : AndroidViewModel(app) {
    var busy by mutableStateOf(false)
        private set
    var offered by mutableStateOf<String?>(null)
        private set
    var ready by mutableStateOf<File?>(null)
        private set

    init { check() }

    fun check() {
        if (busy || offered != null || ready != null) return
        busy = true
        viewModelScope.launch {
            offered = withContext(Dispatchers.IO) {
                runCatching {
                    val installed = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
                    getRelease(API) { stream ->
                        val tag = JSONObject(stream.bufferedReader().readText()).getString("tag_name")
                        newerVersion(tag, installed)
                    }
                }.getOrNull()
            }
            busy = false
        }
    }

    fun dismiss() { offered = null }
    fun consumed() { ready = null }

    fun download() {
        val version = offered ?: return
        dismiss()
        busy = true
        viewModelScope.launch {
            ready = withContext(Dispatchers.IO) {
                runCatching { fetchApk(version) }.getOrNull()
            }
            busy = false
        }
    }

    @Suppress("DEPRECATION")
    private fun fetchApk(version: String): File {
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        val temp = File.createTempFile("update-", ".apk", dir)
        try {
            getRelease(APK) { input -> temp.outputStream().use { input.copyTo(it) } }
            val pm = app.packageManager
            val installed = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNATURES)
            val candidate = requireNotNull(pm.getPackageArchiveInfo(temp.path, PackageManager.GET_SIGNATURES))
            require(candidate.packageName == app.packageName && candidate.versionName == version)
            require(candidate.versionCode > installed.versionCode)
            val signer = requireNotNull(installed.signatures?.singleOrNull())
            require(candidate.signatures?.singleOrNull() == signer)
            return File(dir, "SroEM-Mobile.apk").also { require(temp.renameTo(it)) }
        } finally {
            temp.delete()
        }
    }
}

@Composable
internal fun UpdatePrompt(updater: ReleaseUpdater, inPip: Boolean) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) updater.download()
        else updater.dismiss()
    }
    if (inPip) return
    val file = updater.ready
    LaunchedEffect(file) {
        if (file != null) {
            updater.consumed()
            runCatching {
                val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
        }
    }
    val version = updater.offered ?: return
    AlertDialog(
        onDismissRequest = updater::dismiss,
        title = { Text("SroEM Mobile $version") },
        text = { Text("Este disponibilă o versiune nouă.") },
        confirmButton = {
            TextButton(onClick = {
                if (context.packageManager.canRequestPackageInstalls()) {
                    updater.download()
                } else {
                    runCatching {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + context.packageName)))
                    }.onFailure { updater.dismiss() }
                }
            }) { Text("Actualizează") }
        },
        dismissButton = { TextButton(onClick = updater::dismiss) { Text("Mai târziu") } },
    )
}
