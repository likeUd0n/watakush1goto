package app.shinsatsunote.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** 診察・カウンセリングの通院間隔。設定しておくと「記録する」の次の予定日に自動で入る */
enum class VisitInterval(val code: String, val label: String) {
    NONE("none", "設定しない"),
    WEEK_1("1w", "1週間"),
    WEEK_2("2w", "2週間"),
    WEEK_3("3w", "3週間"),
    WEEK_4("4w", "4週間"),
    MONTH_1("1m", "1か月"),
    MONTH_2("2m", "2か月"),
    ;

    fun nextDate(from: LocalDate): LocalDate? = when (this) {
        NONE -> null
        WEEK_1 -> from.plusWeeks(1)
        WEEK_2 -> from.plusWeeks(2)
        WEEK_3 -> from.plusWeeks(3)
        WEEK_4 -> from.plusWeeks(4)
        MONTH_1 -> from.plusMonths(1)
        MONTH_2 -> from.plusMonths(2)
    }

    companion object {
        fun fromCode(code: String?): VisitInterval = entries.firstOrNull { it.code == code } ?: NONE
    }
}

/** AI連携で開くアプリ。packageName が null のときは毎回共有シートで選ぶ */
enum class AiApp(
    val code: String,
    val label: String,
    val packageName: String?,
    val badgeText: String,
    val badgeColorHex: Long,
) {
    CHATGPT("chatgpt", "ChatGPT", "com.openai.chatgpt", "G", 0xFF10A37F),
    GEMINI("gemini", "Gemini", "com.google.android.apps.bard", "✦", 0xFF4E7BF2),
    CLAUDE("claude", "Claude", "com.anthropic.claude", "C", 0xFFC96A42),
    CHOOSE_EACH("choose", "毎回選ぶ", null, "⋯", 0xFF64748B),
    ;

    companion object {
        fun fromCode(code: String?): AiApp = entries.firstOrNull { it.code == code } ?: CHATGPT
    }
}

/** アプリ設定。「使うもの」をオフにしても記録は消さず、見せないだけにする */
data class AppSettings(
    val useDoc: Boolean = true,
    val useCoun: Boolean = true,
    val onboardingDone: Boolean = false,
    val aiGuideDone: Boolean = false,
    val aiAppSelected: Boolean = false,
    val aiApp: AiApp = AiApp.CHATGPT,
    val remindSleepOn: Boolean = false,
    val remindSleepMin: Int = DEFAULT_REMIND_SLEEP_MIN,
    val remindCondOn: Boolean = false,
    val remindCondMin: Int = DEFAULT_REMIND_COND_MIN,
    val autoBackupOn: Boolean = false,
    val autoBackupTreeUri: String = "",
    val autoBackupFolderLabel: String = "",
    val autoBackupLastAt: Long = 0L,
    val autoBackupLastCount: Int = 0,
    val autoBackupLastHash: String = "",
    val autoBackupLastError: String = "",
    val docInterval: VisitInterval = VisitInterval.NONE,
    val counInterval: VisitInterval = VisitInterval.NONE,
) {
    /** いま使っている相手(診察 → カウンセリングの順) */
    val kinds: List<String>
        get() = buildList {
            if (useDoc) add(Kind.DOC)
            if (useCoun) add(Kind.COUN)
        }

    fun interval(kind: String): VisitInterval = if (kind == Kind.DOC) docInterval else counInterval

    fun remindOn(kind: ReminderKind): Boolean = when (kind) {
        ReminderKind.SLEEP -> remindSleepOn
        ReminderKind.CONDITION -> remindCondOn
    }

    fun remindMin(kind: ReminderKind): Int = when (kind) {
        ReminderKind.SLEEP -> remindSleepMin
        ReminderKind.CONDITION -> remindCondMin
    }

    companion object {
        const val DEFAULT_REMIND_SLEEP_MIN = 8 * 60
        const val DEFAULT_REMIND_COND_MIN = 21 * 60
    }
}

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.settingsStore)

    private object Keys {
        val USE_DOC = booleanPreferencesKey("useDoc")
        val USE_COUN = booleanPreferencesKey("useCoun")
        val ONBOARDING_DONE = booleanPreferencesKey("onboardingDone")
        val AI_GUIDE_DONE = booleanPreferencesKey("aiGuideDone")
        val AI_APP_SELECTED = booleanPreferencesKey("aiAppSelected")
        val AI_APP = stringPreferencesKey("aiApp")
        val REMIND_SLEEP_ON = booleanPreferencesKey("remindSleepOn")
        val REMIND_SLEEP_MIN = intPreferencesKey("remindSleepMin")
        val REMIND_COND_ON = booleanPreferencesKey("remindCondOn")
        val REMIND_COND_MIN = intPreferencesKey("remindCondMin")
        val AUTO_BACKUP_ON = booleanPreferencesKey("autoBackupOn")
        val AUTO_BACKUP_TREE_URI = stringPreferencesKey("autoBackupTreeUri")
        val AUTO_BACKUP_FOLDER_LABEL = stringPreferencesKey("autoBackupFolderLabel")
        val AUTO_BACKUP_LAST_AT = longPreferencesKey("autoBackupLastAt")
        val AUTO_BACKUP_LAST_COUNT = intPreferencesKey("autoBackupLastCount")
        val AUTO_BACKUP_LAST_HASH = stringPreferencesKey("autoBackupLastHash")
        val AUTO_BACKUP_LAST_ERROR = stringPreferencesKey("autoBackupLastError")
        val DOC_INTERVAL = stringPreferencesKey("docInterval")
        val COUN_INTERVAL = stringPreferencesKey("counInterval")
    }

    val settings: Flow<AppSettings> = store.data.map { p ->
        AppSettings(
            useDoc = p[Keys.USE_DOC] ?: true,
            useCoun = p[Keys.USE_COUN] ?: true,
            onboardingDone = p[Keys.ONBOARDING_DONE] ?: false,
            aiGuideDone = p[Keys.AI_GUIDE_DONE] ?: false,
            aiAppSelected = p[Keys.AI_APP_SELECTED] ?: false,
            aiApp = AiApp.fromCode(p[Keys.AI_APP]),
            remindSleepOn = p[Keys.REMIND_SLEEP_ON] ?: false,
            remindSleepMin = p[Keys.REMIND_SLEEP_MIN] ?: AppSettings.DEFAULT_REMIND_SLEEP_MIN,
            remindCondOn = p[Keys.REMIND_COND_ON] ?: false,
            remindCondMin = p[Keys.REMIND_COND_MIN] ?: AppSettings.DEFAULT_REMIND_COND_MIN,
            autoBackupOn = p[Keys.AUTO_BACKUP_ON] ?: false,
            autoBackupTreeUri = p[Keys.AUTO_BACKUP_TREE_URI] ?: "",
            autoBackupFolderLabel = p[Keys.AUTO_BACKUP_FOLDER_LABEL] ?: "",
            autoBackupLastAt = p[Keys.AUTO_BACKUP_LAST_AT] ?: 0L,
            autoBackupLastCount = p[Keys.AUTO_BACKUP_LAST_COUNT] ?: 0,
            autoBackupLastHash = p[Keys.AUTO_BACKUP_LAST_HASH] ?: "",
            autoBackupLastError = p[Keys.AUTO_BACKUP_LAST_ERROR] ?: "",
            docInterval = VisitInterval.fromCode(p[Keys.DOC_INTERVAL]),
            counInterval = VisitInterval.fromCode(p[Keys.COUN_INTERVAL]),
        )
    }

    suspend fun setUse(kind: String, on: Boolean) {
        store.edit { it[if (kind == Kind.DOC) Keys.USE_DOC else Keys.USE_COUN] = on }
    }

    suspend fun setVisitInterval(kind: String, interval: VisitInterval) {
        store.edit { it[if (kind == Kind.DOC) Keys.DOC_INTERVAL else Keys.COUN_INTERVAL] = interval.code }
    }

    suspend fun setOnboardingDone() {
        store.edit { it[Keys.ONBOARDING_DONE] = true }
    }

    suspend fun setAiGuideDone() {
        store.edit { it[Keys.AI_GUIDE_DONE] = true }
    }

    suspend fun setAiApp(app: AiApp) {
        store.edit {
            it[Keys.AI_APP] = app.code
            it[Keys.AI_APP_SELECTED] = true
        }
    }

    suspend fun setRemindOn(kind: ReminderKind, on: Boolean) {
        store.edit {
            it[if (kind == ReminderKind.SLEEP) Keys.REMIND_SLEEP_ON else Keys.REMIND_COND_ON] = on
        }
    }

    suspend fun setRemindMin(kind: ReminderKind, minutes: Int) {
        store.edit {
            it[if (kind == ReminderKind.SLEEP) Keys.REMIND_SLEEP_MIN else Keys.REMIND_COND_MIN] = minutes
        }
    }

    suspend fun setAutoBackupOn(on: Boolean) {
        store.edit { it[Keys.AUTO_BACKUP_ON] = on }
    }

    suspend fun setAutoBackupFolder(treeUri: String, label: String) {
        store.edit {
            it[Keys.AUTO_BACKUP_TREE_URI] = treeUri
            it[Keys.AUTO_BACKUP_FOLDER_LABEL] = label
            it[Keys.AUTO_BACKUP_LAST_ERROR] = ""
        }
    }

    suspend fun recordAutoBackupSuccess(at: Long, count: Int, hash: String) {
        store.edit {
            it[Keys.AUTO_BACKUP_LAST_AT] = at
            it[Keys.AUTO_BACKUP_LAST_COUNT] = count
            it[Keys.AUTO_BACKUP_LAST_HASH] = hash
            it[Keys.AUTO_BACKUP_LAST_ERROR] = ""
        }
    }

    suspend fun recordAutoBackupError(message: String) {
        store.edit { it[Keys.AUTO_BACKUP_LAST_ERROR] = message }
    }
}
