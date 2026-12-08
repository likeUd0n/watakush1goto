package app.shinsatsunote.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale

private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

/** 月別の自動バックアップファイル名（同じ月は上書き、月が変わると新規作成） */
fun autoBackupFileName(date: LocalDate): String =
    String.format(Locale.US, "watakush1goto-auto-%04d-%02d.json", date.year, date.monthValue)

/** exportedAt を除いたバックアップ内容の SHA-256（変更があった日だけ書くための比較用） */
fun backupContentHash(data: BackupData): String {
    val bytes = MessageDigest.getInstance("SHA-256")
        .digest(data.toJson(exportedAt = 0L).toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}

/** 自動バックアップを書き出すべきかの純粋な判定 */
fun shouldWriteAutoBackup(
    enabled: Boolean,
    treeUri: String,
    currentHash: String,
    lastHash: String,
    force: Boolean,
): Boolean {
    if (!enabled || treeUri.isBlank()) return false
    return force || currentHash != lastHash
}

/** 前回成功から24時間以上経っているか（アプリ起動時の取りこぼし補完用） */
fun isAutoBackupOverdue(lastAt: Long, nowMillis: Long): Boolean =
    lastAt <= 0L || (nowMillis - lastAt) >= DAY_MILLIS

/** SAF の TreeDocumentId を人間に読みやすいパス表記へ整える */
fun formatTreeDocumentIdLabel(documentId: String): String {
    val idx = documentId.indexOf(':')
    if (idx < 0) return documentId.ifBlank { "選択済みフォルダ" }
    val root = documentId.substring(0, idx)
    val path = documentId.substring(idx + 1).trim('/')
    return when {
        root == "primary" && path.isEmpty() -> "内部ストレージ"
        root == "primary" -> path
        path.isEmpty() -> root
        else -> "$root/$path"
    }
}

fun formatTreeUriLabel(uri: Uri): String =
    runCatching { DocumentsContract.getTreeDocumentId(uri) }
        .getOrNull()
        ?.let(::formatTreeDocumentIdLabel)
        ?: (uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "選択済みフォルダ")

/** 前回バックアップ時刻の表示文字列 */
fun formatAutoBackupTime(epochMillis: Long, now: ZonedDateTime = ZonedDateTime.now()): String {
    if (epochMillis <= 0L) return "まだ保存していません"
    val target = Instant.ofEpochMilli(epochMillis).atZone(now.zone)
    val hm = String.format(Locale.US, "%d:%02d", target.hour, target.minute)
    val today = now.toLocalDate()
    return when (target.toLocalDate()) {
        today -> "今日 $hm"
        today.minusDays(1) -> "昨日 $hm"
        else -> if (target.year == now.year) {
            "${target.monthValue}/${target.dayOfMonth} $hm"
        } else {
            "${target.year}/${target.monthValue}/${target.dayOfMonth} $hm"
        }
    }
}

fun hasPersistableTreePermission(context: Context, treeUri: Uri): Boolean =
    context.contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }

sealed interface AutoBackupOutcome {
    data class Saved(val count: Int, val fileName: String) : AutoBackupOutcome
    data object Skipped : AutoBackupOutcome
    data class Failed(val reason: String) : AutoBackupOutcome
}

object AutoBackupScheduler {
    const val ACTION_AUTO_BACKUP = "app.shinsatsunote.ACTION_AUTO_BACKUP"
    private const val REQUEST_CODE = 201
    private const val SCHEDULE_MIN = 3 * 60 // 毎日 3:00

    fun schedule(context: Context, forceNextDay: Boolean = false) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = nextTriggerMillis(ZonedDateTime.now(), SCHEDULE_MIN, forceNextDay = forceNextDay)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent(context))
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(alarmIntent(context))
    }

    fun sync(context: Context, settings: AppSettings) {
        if (settings.autoBackupOn && settings.autoBackupTreeUri.isNotBlank()) {
            schedule(context)
        } else {
            cancel(context)
        }
    }

    private fun alarmIntent(context: Context): PendingIntent {
        val intent = Intent(context, AutoBackupReceiver::class.java).apply {
            action = ACTION_AUTO_BACKUP
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** SAF で選んだフォルダへ今月分の JSON バックアップを書き出す */
suspend fun runAutoBackup(context: Context, force: Boolean): AutoBackupOutcome = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val settingsRepo = SettingsRepository(appContext)
    val settings = settingsRepo.settings.first()
    if (!settings.autoBackupOn || settings.autoBackupTreeUri.isBlank()) {
        return@withContext AutoBackupOutcome.Skipped
    }
    val repo = Repository(AppDatabase.get(appContext))
    val snapshot = repo.snapshot()
    val hash = backupContentHash(snapshot)
    if (!shouldWriteAutoBackup(settings.autoBackupOn, settings.autoBackupTreeUri, hash, settings.autoBackupLastHash, force)) {
        return@withContext AutoBackupOutcome.Skipped
    }

    val treeUri = Uri.parse(settings.autoBackupTreeUri)
    val fileName = autoBackupFileName(LocalDate.now())
    val nowMillis = System.currentTimeMillis()
    val result = runCatching {
        if (!hasPersistableTreePermission(appContext, treeUri)) {
            throw SecurityException("保存先フォルダにアクセスできません")
        }
        writeJsonToTree(appContext, treeUri, fileName, snapshot.toJson(exportedAt = nowMillis))
    }
    result.fold(
        onSuccess = {
            settingsRepo.recordAutoBackupSuccess(at = nowMillis, count = snapshot.size, hash = hash)
            AutoBackupOutcome.Saved(count = snapshot.size, fileName = fileName)
        },
        onFailure = { e ->
            val reason = when (e) {
                is SecurityException -> "保存先フォルダにアクセスできません"
                else -> "フォルダへ書き込めませんでした"
            }
            settingsRepo.recordAutoBackupError(reason)
            AutoBackupOutcome.Failed(reason)
        },
    )
}

private fun writeJsonToTree(context: Context, treeUri: Uri, fileName: String, json: String) {
    val cr = context.contentResolver
    val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
    val existingDocId = cr.query(
        childrenUri,
        arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        ),
        null,
        null,
        null,
    )?.use { cursor ->
        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        var found: String? = null
        while (cursor.moveToNext()) {
            if (nameCol >= 0 && cursor.getString(nameCol) == fileName && idCol >= 0) {
                found = cursor.getString(idCol)
                break
            }
        }
        found
    }

    val targetUri = if (existingDocId != null) {
        DocumentsContract.buildDocumentUriUsingTree(treeUri, existingDocId)
    } else {
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        DocumentsContract.createDocument(cr, parentUri, "application/json", fileName)
            ?: throw IllegalStateException("ファイルを作成できませんでした")
    }
    cr.openOutputStream(targetUri, "wt")?.use { out ->
        out.write(json.toByteArray(Charsets.UTF_8))
    } ?: throw IllegalStateException("ファイルを開けませんでした")
}

class AutoBackupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val action = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext).settings.first()
                when (action) {
                    AutoBackupScheduler.ACTION_AUTO_BACKUP -> {
                        if (settings.autoBackupOn && settings.autoBackupTreeUri.isNotBlank()) {
                            runAutoBackup(appContext, force = false)
                            AutoBackupScheduler.schedule(appContext, forceNextDay = true)
                        }
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> {
                        AutoBackupScheduler.sync(appContext, settings)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
