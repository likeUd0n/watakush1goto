package app.shinsatsunote.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.shinsatsunote.data.AppSettings
import app.shinsatsunote.data.Kind
import app.shinsatsunote.data.ReminderKind
import app.shinsatsunote.data.VisitInterval
import app.shinsatsunote.data.formatAutoBackupTime
import app.shinsatsunote.data.hasNotificationPermission
import app.shinsatsunote.data.hasUsageAccess
import app.shinsatsunote.domain.hm
import app.shinsatsunote.ui.AppViewModel
import app.shinsatsunote.ui.components.AppCard
import app.shinsatsunote.ui.components.AppSheet
import app.shinsatsunote.ui.components.CardTitle
import app.shinsatsunote.ui.components.Chevron
import app.shinsatsunote.ui.components.EmptyText
import app.shinsatsunote.ui.components.SubTopRow
import app.shinsatsunote.ui.components.TimeSlot
import app.shinsatsunote.ui.components.TimeWheelSheet
import app.shinsatsunote.ui.components.rememberNotificationPermissionRequester
import app.shinsatsunote.ui.theme.AppTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun SettingsScreen(vm: AppViewModel, settings: AppSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    val c = AppTheme.colors
    // 使用状況へのアクセスと通知の許可は設定アプリで変わるので、戻ってきたら読み直す
    var usage by remember { mutableStateOf(hasUsageAccess(context)) }
    var notifAllowed by remember { mutableStateOf(hasNotificationPermission(context)) }
    var timePicker by remember { mutableStateOf<ReminderKind?>(null) }
    var intervalPicker by remember { mutableStateOf<String?>(null) }
    var aiAppPickerOpen by remember { mutableStateOf(false) }
    val requestNotifPermission = rememberNotificationPermissionRequester()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                usage = hasUsageAccess(context)
                notifAllowed = hasNotificationPermission(context)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(vm::exportBackup)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importBackup)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::setAutoBackupFolder)
    }

    fun toggleReminder(kind: ReminderKind, on: Boolean) {
        if (!on) {
            vm.setRemindOn(kind, false)
            return
        }
        requestNotifPermission(
            {
                notifAllowed = true
                vm.setRemindOn(kind, true)
            },
            {
                notifAllowed = false
                vm.toast("通知が許可されていないため、お知らせはオフのままです。端末の設定から許可できます")
            },
        )
    }

    ScreenColumn {
        SubTopRow(title = "設定", backLabel = "記録へ戻る", onBack = onBack)

        AppCard {
            CardTitle("使うもの")
            SwitchRow("診察", "予定・記録・医師に見せる推移", settings.useDoc) { vm.setUse(Kind.DOC, it) }
            if (settings.useDoc) {
                HorizontalDivider(color = c.line)
                SetRow("診察の間隔", settings.docInterval.label) { intervalPicker = Kind.DOC }
            }
            HorizontalDivider(color = c.line)
            SwitchRow("カウンセリング", "予定・記録・最近の出来事と気持ち", settings.useCoun) { vm.setUse(Kind.COUN, it) }
            if (settings.useCoun) {
                HorizontalDivider(color = c.line)
                SetRow("カウンセリングの間隔", settings.counInterval.label) { intervalPicker = Kind.COUN }
            }
            if (settings.kinds.isEmpty()) {
                EmptyText("両方オフのあいだは、睡眠と調子の記録だけを使います。話すことやこれまでの記録は消えません。")
            } else {
                EmptyText("間隔を設定しておくと、記録するときに次の予定日が自動で入ります。")
            }
        }

        AppCard {
            CardTitle("AI連携")
            SetRow(
                title = "使うAIアプリ",
                value = if (settings.aiAppSelected) settings.aiApp.label else "未設定",
            ) { aiAppPickerOpen = true }
            EmptyText("「AIで整理」や「アドバイスを要約」で開くアプリを選べます。")
        }

        AppCard {
            CardTitle("記録のお知らせ")
            ReminderRow(
                title = "睡眠",
                timeMin = settings.remindSleepMin,
                checked = settings.remindSleepOn,
                onTimeClick = { timePicker = ReminderKind.SLEEP },
                onChange = { toggleReminder(ReminderKind.SLEEP, it) },
            )
            HorizontalDivider(color = c.line)
            ReminderRow(
                title = "調子",
                timeMin = settings.remindCondMin,
                checked = settings.remindCondOn,
                onTimeClick = { timePicker = ReminderKind.CONDITION },
                onChange = { toggleReminder(ReminderKind.CONDITION, it) },
            )
            if ((settings.remindSleepOn || settings.remindCondOn) && !notifAllowed) {
                Text(
                    "端末の設定で通知が許可されていません",
                    fontSize = 13.sp,
                    color = c.warm,
                )
            }
            EmptyText("オンにすると、その時刻までに記録していない日だけ知らせます。数分ずれることがあります。")
        }

        AppCard {
            CardTitle("睡眠時刻の自動入力")
            SetRow("使用状況へのアクセス", if (usage) "許可済み" else "未許可") {
                try {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    vm.toast("この端末では設定を開けませんでした")
                }
            }
            EmptyText("許可すると、画面がオフだった時間から寝た時刻と起きた時刻を推定して入れておきます。画面のオン・オフの時刻だけを使い、スマホの外には出しません。")
        }

        AppCard {
            CardTitle("バックアップ")
            SwitchRow(
                title = "自動バックアップ",
                sub = "選んだフォルダへ毎日自動で書き出し",
                checked = settings.autoBackupOn,
            ) { on ->
                if (!on) {
                    vm.setAutoBackupOn(false)
                } else if (vm.hasValidAutoBackupFolder(settings)) {
                    vm.setAutoBackupOn(true)
                } else {
                    try {
                        folderPicker.launch(null)
                    } catch (_: ActivityNotFoundException) {
                        vm.toast("この端末ではフォルダ選択を開けませんでした")
                    }
                }
            }
            if (settings.autoBackupOn) {
                val hasError = settings.autoBackupLastError.isNotEmpty()
                HorizontalDivider(color = c.line)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable {
                            try {
                                folderPicker.launch(null)
                            } catch (_: ActivityNotFoundException) {
                                vm.toast("この端末ではフォルダ選択を開けませんでした")
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("保存先フォルダ", fontSize = 15.sp)
                        Text(
                            text = settings.autoBackupFolderLabel.ifBlank { "未設定" },
                            fontSize = 13.sp,
                            color = c.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = if (hasError) "選び直す" else "変更",
                        fontSize = 14.sp,
                        color = if (hasError) c.warm else c.muted,
                        fontWeight = FontWeight.Bold,
                    )
                    Chevron()
                }
                if (hasError) {
                    Text(
                        text = "前回の自動保存に失敗しました（${settings.autoBackupLastError}）。フォルダを選び直してください。",
                        fontSize = 13.sp,
                        color = c.warm,
                    )
                } else {
                    HorizontalDivider(color = c.line)
                    val lastSummary = if (settings.autoBackupLastAt > 0L) {
                        "${formatAutoBackupTime(settings.autoBackupLastAt)}（${settings.autoBackupLastCount}件）"
                    } else {
                        "まだ保存していません"
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("前回の自動保存", fontSize = 15.sp)
                            Text(lastSummary, fontSize = 13.sp, color = c.muted)
                        }
                        Text(
                            text = "今すぐ",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.accentSoft)
                                .clickable { vm.runAutoBackupNow() }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
                EmptyText("1日1回、記録が変わった日に月別ファイル（watakush1goto-auto-YYYY-MM.json）へ保存します。Google ドライブ等に同期したい場合は、同期アプリでこのフォルダを指定してください。")
            }
            HorizontalDivider(color = c.line)
            SetRow("書き出す", null) {
                exporter.launch("watakush1goto-backup-${LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}.json")
            }
            HorizontalDivider(color = c.line)
            SetRow("読み込む", null) { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            EmptyText("記録はこのスマホの中だけにあります。アプリを消すと記録も消えるので、書き出したファイルから戻してください。読み込むと今の記録に足します(同じ記録は増えません)。")
        }
    }

    intervalPicker?.let { kind ->
        val current = settings.interval(kind)
        AppSheet("${Kind.label(kind)}の間隔", { intervalPicker = null }) {
            VisitInterval.entries.forEachIndexed { idx, opt ->
                if (idx > 0) HorizontalDivider(color = c.line)
                val selected = opt == current
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            vm.setVisitInterval(kind, opt)
                            intervalPicker = null
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        opt.label,
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) c.accent else c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Text("選択中", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.accent)
                    }
                }
            }
        }
    }

    timePicker?.let { kind ->
        TimeWheelSheet(
            title = "${kind.label}のお知らせ時刻",
            slots = listOf(TimeSlot("お知らせの時刻", settings.remindMin(kind))),
            onDismiss = { timePicker = null },
            onConfirm = {
                vm.setRemindMin(kind, it[0])
                timePicker = null
            },
        )
    }

    if (aiAppPickerOpen) {
        AiAppPickerSheet(
            initial = settings.aiApp,
            confirmLabel = "保存",
            onConfirm = { chosen ->
                vm.setAiApp(chosen)
                aiAppPickerOpen = false
                vm.toast("使うAIアプリを「${chosen.label}」にしました")
            },
            onDismiss = { aiAppPickerOpen = false },
        )
    }
}

@Composable
private fun ReminderRow(
    title: String,
    timeMin: Int,
    checked: Boolean,
    onTimeClick: () -> Unit,
    onChange: (Boolean) -> Unit,
) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.weight(1f).clickable(role = Role.Switch) { onChange(!checked) },
        ) {
            Text(title, fontSize = 15.sp)
            Text("まだ記録していない日だけ", fontSize = 13.sp, color = c.muted)
        }
        Text(
            text = hm(timeMin),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = c.ink,
            modifier = Modifier
                .alpha(if (checked) 1f else 0.45f)
                .clip(RoundedCornerShape(8.dp))
                .background(c.seg)
                .clickable(onClick = onTimeClick)
                .semantics { contentDescription = "${title}のお知らせ時刻 ${hm(timeMin)} を変える" }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.surface),
        )
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Switch) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(sub, fontSize = 13.sp, color = c.muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.surface),
        )
    }
}

@Composable
private fun SetRow(title: String, value: String?, onClick: () -> Unit) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (value != null) Text(value, fontSize = 14.sp, color = c.muted, fontWeight = FontWeight.Bold)
        Chevron()
    }
}
