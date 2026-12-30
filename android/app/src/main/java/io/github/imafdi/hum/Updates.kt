package io.github.imafdi.hum

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Keeps Hum up to date from its releases on GitHub. Android refuses an update that isn't signed with the key of the installed app.
 * All of it runs on the main thread, except loading and writing files.
 */
class Updates(private val context: Context, private val client: OkHttpClient, private val store: Store, private val scope: CoroutineScope, private val isPlaying: () -> Boolean) {
    @Serializable
    data class Release(@SerialName("tag_name") val tag: String, @SerialName("html_url") val page: String, val assets: List<Asset> = emptyList()) {
        val version get() = tag.removePrefix("v")
        val apk get() = assets.firstOrNull { it.name == "Hum.apk" }
    }

    @Serializable
    data class Asset(val name: String, @SerialName("browser_download_url") val url: String, val digest: String? = null)

    val current: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    private val folder = File(context.cacheDir, "update")
    private var found by mutableStateOf(store.getString("updateFound")?.let { runCatching { json.decodeFromString<Release>(it) }.getOrNull() })
    private var dismissed by mutableStateOf(store.getString("updateDismissed"))
    private var working: Job? = null

    var isWorking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** Hum is on the screen. Then it's never replaced without a tap. */
    var isOpen = false
        private set
    /** "Update now" was tapped and the listener is in Android's settings to allow it. */
    private var isAsking = false

    private var onState by mutableStateOf(store.getString("updatesOff") == null)
    var isOn: Boolean
        get() = onState
        set(value) { onState = value; store.putString("updatesOff", if (value) null else "yes"); schedule(); if (value) check() }

    private val newer get() = found?.takeIf { isNewer(it.version, current) && it.apk != null }
    /** The release to tell about, if any. */
    val available get() = newer?.takeIf { isOn && it.version != dismissed }
    /** Android lets an app replace itself without a tap from version 12, once the listener has allowed it to install apps. */
    val isAutomatic get() = Build.VERSION.SDK_INT >= 31 && isAllowed
    private val isAllowed get() = context.packageManager.canRequestPackageInstalls()

    fun dismiss() { dismissed = found?.version; store.putString("updateDismissed", dismissed) }

    /** Once a day, also while Hum isn't open. After a restart of the phone it's set again when Hum opens. */
    fun schedule() {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!isOn) return jobs.cancel(JOB)
        if (jobs.getPendingJob(JOB) == null) jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, UpdateJob::class.java))
            .setPeriodic(DAY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresBatteryNotLow(true).build())
    }

    fun opened() {
        isOpen = true
        schedule()
        if (isAsking && isAllowed) update()
        isAsking = false
        check()
    }
    fun closed() { isOpen = false }

    private fun check() { scope.launch { try { look() } catch (_: IOException) {} } }

    /** The daily job: looks, downloads, and installs if nobody is using Hum. */
    suspend fun daily() {
        try {
            look()
            val release = newer?.takeIf { isOn } ?: return
            val file = download(release)
            if (isAutomatic && !isOpen && !isPlaying()) io { install(file) }
        } catch (_: IOException) {} // Tomorrow is another day.
    }

    private suspend fun look() {
        if (!isOn || store.getLong("updateChecked") > System.currentTimeMillis() - 20 * 3_600_000) return
        val text = io { client.newCall(Request.Builder().url(LATEST).build()).execute().use { if (it.isSuccessful) it.body.string() else throw IOException("GitHub answered ${it.code}.") } }
        val release = try { json.decodeFromString<Release>(text) } catch (e: IllegalArgumentException) { throw IOException(e) }
        store.putLong("updateChecked", System.currentTimeMillis())
        store.putString("updateFound", json.encodeToString(release))
        found = release
        if (newer == null) io { folder.deleteRecursively() }
    }

    /** The "Update" button. Android asks for permission the first time, and before Android 12 every time. */
    fun update() {
        val release = newer ?: return
        if (!isAllowed) { isAsking = true; return context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        if (working?.isActive == true) return
        error = null
        working = scope.launch {
            isWorking = true
            try { val file = download(release); io { install(file) } } catch (e: IOException) { failed(e.friendly()) }
        }
    }

    fun failed(reason: String?) { isWorking = false; error = reason }

    private suspend fun download(release: Release): File = io {
        val apk = release.apk ?: throw IOException("This release has no app for Android.")
        val file = File(folder, "Hum-${release.version}.apk")
        if (!file.exists()) {
            folder.deleteRecursively()
            folder.mkdirs()
            val part = File(folder, "part")
            val hash = MessageDigest.getInstance("SHA-256")
            client.newCall(Request.Builder().url(apk.url).build()).execute().use { answer ->
                if (!answer.isSuccessful) throw IOException("The update couldn't be downloaded (${answer.code}).")
                java.security.DigestInputStream(answer.body.byteStream(), hash).use { from -> part.outputStream().use { from.copyTo(it) } }
            }
            val sum = "sha256:" + hash.digest().joinToString("") { "%02x".format(it) }
            if (apk.digest != null && apk.digest != sum) throw IOException("The download was damaged. Try again.")
            if (!part.renameTo(file)) throw IOException("The update couldn't be saved.")
        }
        file
    }

    private fun install(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("hum", 0, file.length()).use { to -> file.inputStream().use { it.copyTo(to) }; session.fsync(to) }
            // Android fills in the result, so the intent has to be changeable.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags).intentSender)
        }
    }

    companion object {
        private const val JOB = 1
        private const val LATEST = "https://api.github.com/repos/IMAFDI/hum/releases/latest"

        /** "1.10.0" is newer than "1.9.2". */
        fun isNewer(a: String, b: String): Boolean {
            fun parts(s: String) = s.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val (x, y) = parts(a) to parts(b)
            for (i in 0 until maxOf(x.size, y.size)) (x.getOrElse(i) { 0 } compareTo y.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
            return false
        }
    }
}

class UpdateJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val hum = (application as HumApp).hum
        job = hum.scope.launch { hum.updates.daily(); jobFinished(params, false) }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return false }
}

/** What Android says about the installation. After a success Hum is already the new version. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updates = (context.applicationContext as HumApp).hum.updates
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                updates.failed(null)
                val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                // Without Hum on the screen nothing pops up. The card on Home stays.
                if (updates.isOpen && question != null) context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> updates.failed(null)
            else -> updates.failed("The update couldn't be installed. Get it from the release page instead.")
        }
    }
}
