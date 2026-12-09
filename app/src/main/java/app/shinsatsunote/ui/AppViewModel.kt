package app.shinsatsunote.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.shinsatsunote.data.AiApp
import app.shinsatsunote.data.AppData
import app.shinsatsunote.data.Appointment
import app.shinsatsunote.data.AppDatabase
import app.shinsatsunote.data.AppSettings
import app.shinsatsunote.data.AutoBackupOutcome
import app.shinsatsunote.data.AutoBackupScheduler
import app.shinsatsunote.data.BackupFormatException
import app.shinsatsunote.data.formatTreeUriLabel
import app.shinsatsunote.data.hasPersistableTreePermission
import app.shinsatsunote.data.isAutoBackupOverdue
import app.shinsatsunote.data.parseBackup
import app.shinsatsunote.data.runAutoBackup
import app.shinsatsunote.data.toJson
import app.shinsatsunote.data.ConditionRecord
import app.shinsatsunote.data.ConsultMemo
import app.shinsatsunote.data.ReminderKind
import app.shinsatsunote.data.ReminderScheduler
import app.shinsatsunote.data.Repository
import app.shinsatsunote.data.SettingsRepository
import app.shinsatsunote.data.SleepRecord
import app.shinsatsunote.data.Visit
import app.shinsatsunote.data.VisitInterval
import app.shinsatsunote.domain.hm
import app.shinsatsunote.domain.looksLikeCrisis
import app.shinsatsunote.domain.parseAiAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** 下に出すお知らせ。undo があれば「元に戻す」を付ける */
data class Toast(val message: String, val undo: (suspend () -> Unit)? = null)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(AppDatabase.get(app))
    private val settingsRepo = SettingsRepository(app)

    /** null のあいだは読み込み中 */
    val data: StateFlow<AppData?> = repo.data.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val settings: StateFlow<AppSettings?> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val toastChannel = Channel<Toast>(Channel.BUFFERED)
    val toasts = toastChannel.receiveAsFlow()

    /** 相談窓口のシートを出すか */
    private val _crisis = MutableStateFlow(false)
    val crisis: StateFlow<Boolean> = _crisis.asStateFlow()

    /** 記録タブで選んでいる日(サブ画面から戻っても保つ) */
    val selectedDate = MutableStateFlow(LocalDate.now())

    /** 診察タブのモード("prep" = 準備 / "show" = 見せる) */
    val visitMode = MutableStateFlow("prep")

    /** AIで整理の文をコピー・送信済みで、返答の貼り付けを待っているか */
    val aiWaiting = MutableStateFlow(false)

    init {
        // 省電力等で深夜のアラームが飛んでいた場合、起動時に1日1回分を補完する
        viewModelScope.launch {
            val s = settingsRepo.settings.first()
            if (s.autoBackupOn && s.autoBackupTreeUri.isNotBlank()) {
                AutoBackupScheduler.schedule(getApplication())
                if (isAutoBackupOverdue(s.autoBackupLastAt, System.currentTimeMillis())) {
                    runAutoBackup(getApplication(), force = false)
                }
            }
        }
    }

    fun toast(message: String, undo: (suspend () -> Unit)? = null) {
        toastChannel.trySend(Toast(message, undo))
    }

    fun dismissCrisis() {
        _crisis.value = false
    }

    /** 危機を示す語があれば相談窓口を出す。出したら true */
    private fun checkCrisis(text: String): Boolean {
        if (!looksLikeCrisis(text)) return false
        _crisis.value = true
        return true
    }

    fun launchUndo(undo: suspend () -> Unit) {
        viewModelScope.launch { undo() }
    }

    // ---- 睡眠 ----
    suspend fun latestSleep(): SleepRecord? = repo.latestSleep()

    fun saveSleep(record: SleepRecord) = viewModelScope.launch {
        repo.saveSleep(record)
        toast("保存しました")
    }

    fun deleteSleep(date: String) = viewModelScope.launch {
        val old = repo.deleteSleep(date) ?: return@launch
        toast("削除しました") { repo.restoreSleep(old) }
    }

    // ---- 調子 ----
    /** すべて空なら何も増やさない */
    fun saveCondition(editing: ConditionRecord?, date: String, timeMin: Int, mind: Int?, body: Int?, note: String) =
        viewModelScope.launch {
            val text = note.trim()
            if (editing == null && mind == null && body == null && text.isEmpty()) return@launch
            if (editing != null) {
                repo.updateCondition(editing.copy(mind = mind, body = body, note = text))
            } else {
                repo.addCondition(ConditionRecord(date = date, timeMin = timeMin, mind = mind, body = body, note = text))
            }
            checkCrisis(text)
            toast("保存しました")
        }

    fun deleteCondition(record: ConditionRecord) = viewModelScope.launch {
        repo.deleteCondition(record)
        toast("削除しました") { repo.restoreCondition(record) }
    }

    // ---- 話すこと ----
    /** draft は文と指定だけを入れたもの。id・日時はここで決める */
    fun addMemo(draft: ConsultMemo) = viewModelScope.launch {
        val t = draft.text.trim()
        if (t.isEmpty()) return@launch
        repo.addMemo(draft.copy(id = 0, text = t, createdAt = System.currentTimeMillis()))
        if (!checkCrisis(t)) toast("話すことに追加しました")
    }

    /** edited は memo に直した文と指定を入れたもの */
    fun updateMemo(memo: ConsultMemo, edited: ConsultMemo) = viewModelScope.launch {
        val next = edited.copy(text = edited.text.trim())
        if (next.text.isEmpty() || next == memo) return@launch
        repo.updateMemo(next)
        if (!checkCrisis(next.text)) toast("直しました")
    }

    fun deleteMemo(memo: ConsultMemo) = viewModelScope.launch {
        repo.deleteMemo(memo)
        toast("消しました") { repo.restoreMemo(memo) }
    }

    fun returnTalked(memo: ConsultMemo) = viewModelScope.launch {
        repo.returnTalked(memo)
        toast("話すことへ戻しました")
    }

    // ---- 診察・カウンセリング ----
    // 記録するシートのアドバイス下書き（閉じても消えないよう保持し、保存時にクリアする）
    private val visitDrafts = mutableMapOf<String, String>()

    fun getVisitDraft(kind: String): String = visitDrafts[kind].orEmpty()

    fun setVisitDraft(kind: String, text: String) {
        if (text.isBlank()) visitDrafts.remove(kind) else visitDrafts[kind] = text
    }

    fun recordVisit(kind: String, date: String, talkedIds: Set<Long>, feedback: String, next: Appointment?) =
        viewModelScope.launch {
            repo.recordVisit(kind, date, talkedIds, feedback.trim(), next)
            visitDrafts.remove(kind)
            toast("記録しました")
        }

    fun updateVisit(visit: Visit, date: String, feedback: String, toastMessage: String = "直しました") =
        viewModelScope.launch {
            val next = visit.copy(date = date, feedback = feedback.trim().ifBlank { "-" })
            if (next == visit) return@launch
            repo.updateVisit(next)
            toast(toastMessage) { repo.restoreVisit(visit) }
        }

    fun deleteVisit(visit: Visit) = viewModelScope.launch {
        repo.deleteVisit(visit)
        toast("消しました") { repo.restoreVisit(visit) }
    }

    fun setAppointments(values: Map<String, Appointment?>) = viewModelScope.launch {
        repo.setAppointments(values)
        toast("予定を保存しました")
    }

    // ---- AIの整理 ----
    /** 貼られた答えを相手ごとに分けて保存し、「メモ: #番号」の相手を付け替える */
    fun saveAiAnswer(raw: String, kinds: List<String>) = viewModelScope.launch {
        if (raw.isBlank() || kinds.isEmpty()) return@launch
        val parsed = parseAiAnswer(raw, kinds)
        repo.saveAiSummaries(parsed.summaries)
        aiWaiting.value = false
        val n = if (kinds.size >= 2) repo.tagMemos(parsed.tags) else 0
        toast(if (n > 0) "保存し、${n}件を自動で分けました" else "保存しました")
    }

    // ---- 設定 ----
    fun setUse(kind: String, on: Boolean) = viewModelScope.launch { settingsRepo.setUse(kind, on) }

    fun setVisitInterval(kind: String, interval: VisitInterval) = viewModelScope.launch {
        settingsRepo.setVisitInterval(kind, interval)
    }

    fun setOnboardingDone() = viewModelScope.launch { settingsRepo.setOnboardingDone() }

    fun setAiGuideDone() = viewModelScope.launch { settingsRepo.setAiGuideDone() }

    fun setAiApp(app: AiApp) = viewModelScope.launch { settingsRepo.setAiApp(app) }

    fun setRemindOn(kind: ReminderKind, on: Boolean, showToast: Boolean = false) = viewModelScope.launch {
        settingsRepo.setRemindOn(kind, on)
        val app = getApplication<Application>()
        val timeMin = settings.value?.remindMin(kind)
            ?: if (kind == ReminderKind.SLEEP) AppSettings.DEFAULT_REMIND_SLEEP_MIN else AppSettings.DEFAULT_REMIND_COND_MIN
        if (on) {
            ReminderScheduler.ensureChannel(app)
            ReminderScheduler.schedule(app, kind, timeMin)
            if (showToast) toast("${kind.label}のお知らせをオンにしました（毎日 ${hm(timeMin)}。時刻は設定で変えられます）")
        } else {
            ReminderScheduler.cancel(app, kind)
            if (showToast) toast("${kind.label}のお知らせをオフにしました")
        }
    }

    fun setRemindMin(kind: ReminderKind, minutes: Int) = viewModelScope.launch {
        settingsRepo.setRemindMin(kind, minutes)
        if (settings.value?.remindOn(kind) == true) {
            ReminderScheduler.schedule(getApplication(), kind, minutes)
        }
    }

    /** 選んだ場所(SAF)に JSON を書き出す */
    fun exportBackup(uri: Uri) = viewModelScope.launch {
        val ok = runCatching {
            val json = repo.snapshot().toJson()
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
            }
        }.isSuccess
        toast(if (ok) "書き出しました" else "書き出せませんでした")
    }

    /** 自動バックアップのオン／オフ（既存フォルダの権限が有効ならそのまま再開） */
    fun setAutoBackupOn(on: Boolean) = viewModelScope.launch {
        val app = getApplication<Application>()
        settingsRepo.setAutoBackupOn(on)
        if (on) {
            AutoBackupScheduler.schedule(app)
            val outcome = runAutoBackup(app, force = true)
            if (outcome is AutoBackupOutcome.Saved) {
                toast("自動バックアップをオンにしました（${outcome.fileName}）")
            } else if (outcome is AutoBackupOutcome.Failed) {
                toast("自動保存できませんでした（${outcome.reason}）")
            }
        } else {
            AutoBackupScheduler.cancel(app)
            toast("自動バックアップをオフにしました")
        }
    }

    /** SAF で選んだフォルダを自動バックアップ先に設定してオンにする */
    fun setAutoBackupFolder(treeUri: Uri) = viewModelScope.launch {
        val app = getApplication<Application>()
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = runCatching {
            app.contentResolver.takePersistableUriPermission(treeUri, flags)
        }.isSuccess
        if (!persisted && !hasPersistableTreePermission(app, treeUri)) {
            toast("このフォルダは自動保存先に選べませんでした")
            return@launch
        }
        val label = formatTreeUriLabel(treeUri)
        settingsRepo.setAutoBackupFolder(treeUri.toString(), label)
        settingsRepo.setAutoBackupOn(true)
        AutoBackupScheduler.schedule(app)
        when (val outcome = runAutoBackup(app, force = true)) {
            is AutoBackupOutcome.Saved -> toast("自動バックアップを設定しました（${outcome.fileName}）")
            is AutoBackupOutcome.Failed -> toast("保存できませんでした（${outcome.reason}）")
            AutoBackupOutcome.Skipped -> toast("自動バックアップを設定しました")
        }
    }

    /** 自動バックアップを今すぐ実行する */
    fun runAutoBackupNow() = viewModelScope.launch {
        when (val outcome = runAutoBackup(getApplication(), force = true)) {
            is AutoBackupOutcome.Saved -> toast("保存しました（${outcome.fileName}）")
            is AutoBackupOutcome.Failed -> toast("保存できませんでした（${outcome.reason}）")
            AutoBackupOutcome.Skipped -> toast("自動バックアップがオフです")
        }
    }

    fun hasValidAutoBackupFolder(settings: AppSettings): Boolean {
        if (settings.autoBackupTreeUri.isBlank()) return false
        return hasPersistableTreePermission(getApplication(), Uri.parse(settings.autoBackupTreeUri))
    }

    /** JSON を読み込んで今のデータに足す */
    fun importBackup(uri: Uri) = viewModelScope.launch {
        val result = runCatching {
            val json = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            repo.merge(parseBackup(json))
        }
        toast(
            result.fold(
                onSuccess = { if (it > 0) "${it}件を読み込みました" else "新しい記録はありませんでした" },
                onFailure = { "読み込めませんでした" + ((it as? BackupFormatException)?.message?.let { m -> "（$m）" } ?: "") },
            ),
        )
    }

    fun clearAiSummaries() = viewModelScope.launch {
        aiWaiting.value = false
        val old = repo.clearAiSummaries()
        if (old.isNotEmpty()) toast("消しました") { repo.restoreAiSummaries(old) }
    }
}
