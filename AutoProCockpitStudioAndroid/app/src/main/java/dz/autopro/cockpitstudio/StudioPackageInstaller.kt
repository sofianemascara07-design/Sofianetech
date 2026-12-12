package dz.autopro.cockpitstudio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

sealed class StudioInstallEvent {
    object Success : StudioInstallEvent()
    data class PendingUserAction(val confirmIntent: Intent) : StudioInstallEvent()
    data class Failure(
        val status: Int,
        val rawCode: String,
        val frenchMessage: String,
        val isSignatureConflict: Boolean
    ) : StudioInstallEvent()
}

object PackageInstallerStatusMapper {

    private val INSTALL_CODE_REGEX = Regex("""INSTALL_[A-Z0-9_]+|INVALID_APK""")

    fun extractErrorCode(status: Int, statusMessage: String?): String {
        val upper = statusMessage?.trim()?.uppercase().orEmpty()
        val match = INSTALL_CODE_REGEX.find(upper)
        if (match != null) return match.value
        if (upper.isNotEmpty()) return statusMessage!!.trim()
        return when (status) {
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "STATUS_FAILURE_BLOCKED"
            PackageInstaller.STATUS_FAILURE_ABORTED -> "STATUS_FAILURE_ABORTED"
            PackageInstaller.STATUS_FAILURE_INVALID -> "INVALID_APK"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "INSTALL_FAILED_UPDATE_INCOMPATIBLE"
            PackageInstaller.STATUS_FAILURE_STORAGE -> "INSTALL_FAILED_INSUFFICIENT_STORAGE"
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "STATUS_FAILURE_INCOMPATIBLE"
            else -> "STATUS_$status"
        }
    }

    fun isSignatureConflict(status: Int, statusMessage: String?): Boolean {
        val code = extractErrorCode(status, statusMessage).uppercase()
        return code.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") ||
            code.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES") ||
            status == PackageInstaller.STATUS_FAILURE_CONFLICT
    }

    fun mapStatusToFrenchMessage(status: Int, statusMessage: String?): String {
        val upper = statusMessage?.trim()?.uppercase().orEmpty()
        return when {
            upper.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") ||
                upper.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES") ->
                "Une version signée différemment est déjà installée. Désinstallez-la d’abord."

            upper.contains("INSTALL_PARSE_FAILED_NO_CERTIFICATES") ||
                upper.contains("INSTALL_FAILED_INVALID_APK") ||
                upper.contains("INSTALL_PARSE_FAILED_BAD_MANIFEST") ||
                upper.contains("INVALID_APK") ->
                "La signature est invalide ou le fichier a été modifié après la signature."

            upper.contains("INSTALL_FAILED_VERSION_DOWNGRADE") ->
                "Une version plus récente est déjà installée."

            upper.contains("INSTALL_FAILED_OLDER_SDK") ->
                "Cette application demande une version d’Android plus récente."

            upper.contains("INSTALL_FAILED_NO_MATCHING_ABIS") ||
                upper.contains("INSTALL_FAILED_CPU_ABI_INCOMPATIBLE") ->
                "Cette application n’est pas compatible avec le processeur de l’appareil."

            status == PackageInstaller.STATUS_FAILURE_CONFLICT ->
                "Une version signée différemment est déjà installée. Désinstallez-la d’abord."

            status == PackageInstaller.STATUS_FAILURE_INVALID ->
                "La signature est invalide ou le fichier a été modifié après la signature."

            else -> {
                val code = extractErrorCode(status, statusMessage)
                "Installation refusée : $code"
            }
        }
    }
}

class StudioPackageInstaller(private val context: Context) {

    private val appContext = context.applicationContext
    private val requestSeq = AtomicInteger(4100)
    private var activeReceiver: BroadcastReceiver? = null

    fun installApk(apkFile: File, onEvent: (StudioInstallEvent) -> Unit) {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            onEvent(
                StudioInstallEvent.Failure(
                    status = PackageInstaller.STATUS_FAILURE_INVALID,
                    rawCode = "INVALID_APK",
                    frenchMessage = PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                        PackageInstaller.STATUS_FAILURE_INVALID,
                        "INVALID_APK"
                    ),
                    isSignatureConflict = false
                )
            )
            return
        }

        unregisterReceiver()

        val action = "${appContext.packageName}.STUDIO_INSTALL_STATUS_${requestSeq.incrementAndGet()}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null) return
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        } else {
                            intent.getParcelableExtra(Intent.EXTRA_INTENT)
                        }
                        if (confirmIntent != null) {
                            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            onEvent(StudioInstallEvent.PendingUserAction(confirmIntent))
                        }
                    }

                    PackageInstaller.STATUS_SUCCESS -> {
                        unregisterReceiver()
                        onEvent(StudioInstallEvent.Success)
                    }

                    else -> {
                        unregisterReceiver()
                        val rawCode = PackageInstallerStatusMapper.extractErrorCode(status, rawMessage)
                        val msg = PackageInstallerStatusMapper.mapStatusToFrenchMessage(status, rawMessage)
                        val conflict = PackageInstallerStatusMapper.isSignatureConflict(status, rawMessage)
                        onEvent(StudioInstallEvent.Failure(status, rawCode, msg, conflict))
                    }
                }
            }
        }

        activeReceiver = receiver
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        var session: PackageInstaller.Session? = null
        try {
            val pi = appContext.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(apkFile.length())
            }
            val sessionId = pi.createSession(params)
            session = pi.openSession(sessionId)

            session.openWrite("base.apk", 0L, apkFile.length()).use { out ->
                apkFile.inputStream().use { ins ->
                    ins.copyTo(out)
                }
                session.fsync(out)
            }

            val callbackIntent = Intent(action).setPackage(appContext.packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                requestSeq.get(),
                callbackIntent,
                flags
            )
            session.commit(pendingIntent.intentSender)
        } catch (exc: Exception) {
            unregisterReceiver()
            runCatching { session?.abandon() }
            val raw = exc.message ?: "INVALID_APK"
            onEvent(
                StudioInstallEvent.Failure(
                    status = PackageInstaller.STATUS_FAILURE,
                    rawCode = raw,
                    frenchMessage = PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                        PackageInstaller.STATUS_FAILURE,
                        raw
                    ),
                    isSignatureConflict = false
                )
            )
        }
    }

    fun unregisterReceiver() {
        val current = activeReceiver ?: return
        activeReceiver = null
        runCatching { appContext.unregisterReceiver(current) }
    }
}
