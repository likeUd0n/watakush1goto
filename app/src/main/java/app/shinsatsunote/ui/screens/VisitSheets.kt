package app.shinsatsunote.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shinsatsunote.data.AppData
import app.shinsatsunote.data.AppSettings
import app.shinsatsunote.data.Appointment
import app.shinsatsunote.data.ConsultMemo
import app.shinsatsunote.data.Kind
import app.shinsatsunote.data.Priority
import app.shinsatsunote.data.Visit
import app.shinsatsunote.domain.daysLeft
import app.shinsatsunote.domain.hm
import app.shinsatsunote.domain.key
import app.shinsatsunote.domain.leftText
import app.shinsatsunote.domain.md
import app.shinsatsunote.domain.mdw
import app.shinsatsunote.domain.parseDate
import app.shinsatsunote.domain.weekdayJ
import app.shinsatsunote.ui.AppViewModel
import app.shinsatsunote.ui.components.AppSheet
import app.shinsatsunote.ui.components.Chevron
import app.shinsatsunote.ui.components.KindBadge
import app.shinsatsunote.ui.components.MiniButton
import app.shinsatsunote.ui.components.NoteField
import app.shinsatsunote.ui.components.PrimaryButton
import app.shinsatsunote.ui.components.Segmented
import app.shinsatsunote.ui.components.SheetActions
import app.shinsatsunote.ui.components.SubButton
import app.shinsatsunote.ui.components.TimeSlot
import app.shinsatsunote.ui.components.TimeWheelSheet
import app.shinsatsunote.ui.components.Tone
import app.shinsatsunote.ui.icons.AppIcons
import app.shinsatsunote.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 相手の色(診察は青、カウンセリングは橙) */
@Composable
fun kindColor(kind: String): Color = if (kind == Kind.COUN) AppTheme.colors.warm else AppTheme.colors.accent

fun ConsultMemo.createdDate(): LocalDate = Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDate()

// ---- 日付・時刻の入力欄 ----

/** 日付の欄。押すとカレンダーを出す。null は未定 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    label: String,
    value: LocalDate?,
    onChange: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
    defaultNextMonth: Boolean = false,
    baseDate: LocalDate = LocalDate.now(),
) {
    var open by remember { mutableStateOf(false) }
    FieldCell(label, value?.let { "${it.year}/${it.mdw()}" } ?: "未定", modifier) { open = true }
    if (open) {
        val initial = value ?: if (defaultNextMonth) baseDate.plusMonths(1) else baseDate
        val initialMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            initialDisplayedMonthMillis = initialMillis,
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ open = false }) { Text("やめる") } },
            colors = DatePickerDefaults.colors(containerColor = AppTheme.colors.surface),
        ) { DatePicker(state, showModeToggle = false, colors = DatePickerDefaults.colors(containerColor = AppTheme.colors.surface)) }
    }
}

/** 時刻の欄。押すと5分きざみのホイールを出す。null は未定 */
@Composable
fun TimeField(
    label: String,
    value: Int?,
    onChange: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    openExternal: Boolean = false,
    onDismissExternal: () -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    FieldCell(label, value?.let(::hm) ?: "--:--", modifier) { open = true }
    if (open || openExternal) {
        TimeWheelSheet(
            title = label,
            slots = listOf(TimeSlot(label, value ?: 10 * 60)),
            dismissLabel = if (openExternal) "時刻なし" else null,
            onDismiss = { open = false; onDismissExternal() },
            onConfirm = { onChange(it[0]); open = false; onDismissExternal() },
        )
    }
}

@Composable
private fun FieldCell(label: String, text: String, modifier: Modifier, onClick: () -> Unit) {
    val c = AppTheme.colors
    Column(
        modifier.clickable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = "$label $text" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, fontSize = 13.sp, color = c.muted, modifier = Modifier.padding(top = 6.dp))
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.heightIn(min = 36.dp).padding(top = 4.dp))
        HorizontalDivider(color = c.line)
    }
}

/** 日付・時刻の2つ並び(.times)。autoOpenTime=true なら日付決定後に時刻ホイールを自動で開く */
@Composable
fun DateTimeRow(
    date: LocalDate?,
    time: Int?,
    onDate: (LocalDate?) -> Unit,
    onTime: (Int?) -> Unit,
    autoOpenTime: Boolean = false,
    defaultNextMonth: Boolean = false,
    baseDate: LocalDate = LocalDate.now(),
) {
    var autoTimeOpen by remember { mutableStateOf(false) }
    fun pickDate(d: LocalDate?) {
        onDate(d)
        if (autoOpenTime && d != null && time == null) autoTimeOpen = true
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DateField(
            label = "日付",
            value = date,
            onChange = ::pickDate,
            modifier = Modifier.weight(1f),
            defaultNextMonth = defaultNextMonth,
            baseDate = baseDate,
        )
        TimeField(
            label = "時刻",
            value = time,
            onChange = onTime,
            modifier = Modifier.weight(1f),
            openExternal = autoTimeOpen,
            onDismissExternal = { autoTimeOpen = false },
        )
    }
}

/** ヘッダー横などに置くコンパクトな日付選択ピル */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactDatePill(value: LocalDate, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = AppTheme.colors
    Surface(
        onClick = { open = true },
        shape = RoundedCornerShape(999.dp),
        color = c.paper,
        border = BorderStroke(1.dp, c.line),
        modifier = Modifier.heightIn(min = 36.dp).semantics { contentDescription = "日付 ${value.year}/${value.mdw()}" },
    ) {
        Text(
            "${value.year}/${value.mdw()}",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = c.ink,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
    if (open) {
        val initialMillis = value.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            initialDisplayedMonthMillis = initialMillis,
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ open = false }) { Text("やめる") } },
            colors = DatePickerDefaults.colors(containerColor = AppTheme.colors.surface),
        ) { DatePicker(state, showModeToggle = false, colors = DatePickerDefaults.colors(containerColor = AppTheme.colors.surface)) }
    }
}

/** 左に色帯のある囲み(.advice-item / .appt-view-item) */
@Composable
fun KindStrip(kind: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val col = kindColor(kind)
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp))
            .background(col.copy(alpha = if (kind == Kind.COUN) 0.07f else 0.06f)),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(col))
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

// ---- 次の予定 ----

/** 次の予定。開いた直後は見る用、「予定を編集」で入力に切り替える */
@Composable
fun AppointmentsSheet(vm: AppViewModel, data: AppData, settings: AppSettings, onDismiss: () -> Unit) {
    val kinds = settings.kinds
    val today = LocalDate.now()
    var editing by remember { mutableStateOf(false) }
    val dates = remember { mutableStateMapOf<String, LocalDate?>().apply { kinds.forEach { put(it, data.appointments[it]?.date?.let(::parseDate)) } } }
    val times = remember { mutableStateMapOf<String, Int?>().apply { kinds.forEach { put(it, data.appointments[it]?.timeMin) } } }
    val c = AppTheme.colors

    AppSheet(if (editing) "次の予定を編集" else "次の予定", onDismiss) {
        if (!editing) {
            kinds.forEach { k ->
                val a = data.appointments[k]
                KindStrip(k) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        KindBadge(k)
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                            if (a != null) {
                                Text(a.leftText(today), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (a.daysLeft(today) <= 0) c.warm else c.muted)
                            }
                        }
                    }
                    if (a == null) {
                        Text("まだ決まっていません", fontSize = 15.sp, color = c.muted)
                    } else {
                        val d = parseDate(a.date)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(d.md(), style = MaterialTheme.typography.titleLarge, fontSize = 22.sp)
                                Text("(${d.weekdayJ()})", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.muted)
                            }
                            a.timeMin?.let { Text(hm(it), style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, color = kindColor(k)) }
                        }
                    }
                }
            }
            SheetActions {
                SubButton("閉じる", onDismiss)
                PrimaryButton(if (kinds.any { data.appointments[it] != null }) "予定を編集" else "予定を設定", { editing = true })
            }
        } else {
            kinds.forEachIndexed { i, k ->
                if (i > 0) HorizontalDivider(color = c.line)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Kind.label(k), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    val a = dates[k]?.let { Appointment(k, it.key(), times[k]) }
                    Text(
                        a?.leftText(today) ?: "未定",
                        fontSize = 13.sp,
                        color = if (a != null && a.daysLeft(today) <= 0) c.warm else c.muted,
                        modifier = Modifier.padding(start = 6.dp).weight(1f),
                    )
                    if (dates[k] != null) MiniButton("消す", { dates[k] = null; times[k] = null }, tone = Tone.Warm)
                }
                DateTimeRow(
                    date = dates[k],
                    time = times[k],
                    onDate = { dates[k] = it },
                    onTime = { times[k] = it },
                    autoOpenTime = true,
                    defaultNextMonth = true,
                )
            }
            SheetActions {
                SubButton("戻る", { editing = false })
                PrimaryButton("保存", {
                    vm.setAppointments(kinds.associateWith { k -> dates[k]?.let { Appointment(k, it.key(), times[k]) } })
                    onDismiss()
                })
            }
        }
    }
}

// ---- 診察・カウンセリングを記録する ----

/**
 * 記録するシート。チェックした話すことは「話したこと」へ移る(その相手向け＋未分類を最初からチェック)。
 * 予定日のバナーから開くと、相手と日付は予定のものが入る
 */
@Composable
fun VisitFormSheet(
    vm: AppViewModel,
    data: AppData,
    settings: AppSettings,
    kind0: String,
    date0: String,
    onDismiss: () -> Unit,
) {
    val kinds = settings.kinds
    val both = kinds.size >= 2
    var kind by remember { mutableStateOf(kind0) }
    var date by remember { mutableStateOf(parseDate(date0)) }
    fun defaultChecks(k: String) = data.memos.filter { !both || it.kind == null || it.kind == k }.map { it.id }.toSet()
    var checked by remember { mutableStateOf(defaultChecks(kind0)) }
    var feedback by remember { mutableStateOf(vm.getVisitDraft(kind0)) }
    var nextDateEdited by remember { mutableStateOf(false) }
    var nextDate by remember { mutableStateOf(settings.interval(kind0).nextDate(date)) }
    var nextTime by remember { mutableStateOf<Int?>(null) }
    val c = AppTheme.colors

    AppSheet(
        title = "記録する",
        onDismiss = onDismiss,
        headerEnd = {
            CompactDatePill(date) { picked ->
                date = picked
                if (!nextDateEdited) nextDate = settings.interval(kind).nextDate(picked)
            }
        },
    ) {
        if (both) {
            Segmented(
                options = kinds.map { it to Kind.label(it) },
                selected = kind,
                onSelect = { nextKind ->
                    vm.setVisitDraft(kind, feedback)
                    kind = nextKind
                    checked = defaultChecks(nextKind)
                    feedback = vm.getVisitDraft(nextKind)
                    if (!nextDateEdited) nextDate = settings.interval(nextKind).nextDate(date)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text("アドバイス", style = MaterialTheme.typography.titleSmall)
        NoteField(
            value = feedback,
            onValueChange = {
                feedback = it
                vm.setVisitDraft(kind, it)
            },
            label = "アドバイス",
            placeholder = "言われたこと・気になったことをメモ",
            minLines = 3,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("次の予定（決まっていれば）", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (nextDate != null) {
                MiniButton("消す", { nextDate = null; nextTime = null; nextDateEdited = true }, tone = Tone.Warm)
            }
        }
        DateTimeRow(
            date = nextDate,
            time = nextTime,
            onDate = { nextDate = it; nextDateEdited = true },
            onTime = { nextTime = it },
            autoOpenTime = true,
            defaultNextMonth = true,
            baseDate = date,
        )
        if (data.memos.isNotEmpty()) {
            Text("話したこと（外したものは次回へ残ります）", style = MaterialTheme.typography.titleSmall)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.paper).padding(horizontal = 4.dp)) {
                data.memos.forEach { m ->
                    val on = m.id in checked
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            .clickable(role = Role.Checkbox) { checked = if (on) checked - m.id else checked + m.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, null, Modifier.padding(horizontal = 8.dp), colors = CheckboxDefaults.colors(checkedColor = c.accent))
                        if (both && m.kind != null) {
                            KindBadge(m.kind)
                            Text(" ")
                        }
                        Text(m.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    }
                }
            }
        }
        SheetActions {
            SubButton("やめる", onDismiss)
            PrimaryButton("保存", {
                vm.recordVisit(
                    kind = kind,
                    date = date.key(),
                    talkedIds = checked,
                    feedback = feedback,
                    next = nextDate?.let { Appointment(kind, it.key(), nextTime) },
                )
                onDismiss()
            })
        }
    }
}

// ---- 過去の記録の編集 ----
@Composable
fun VisitEditSheet(
    vm: AppViewModel,
    visit: Visit,
    onAiSummarize: ((Visit) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var date by remember(visit.id) { mutableStateOf(parseDate(visit.date)) }
    var feedback by remember(visit.id) { mutableStateOf(if (visit.feedback == "-") "" else visit.feedback) }
    val c = AppTheme.colors

    AppSheet(
        title = "アドバイスを直す",
        onDismiss = onDismiss,
        headerEnd = { CompactDatePill(date) { date = it } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KindBadge(visit.kind)
            if (visit.talkedSummary != "-" && visit.talkedSummary.isNotBlank()) {
                Text(
                    visit.talkedSummary,
                    fontSize = 13.sp,
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text("アドバイス", style = MaterialTheme.typography.titleSmall)
        NoteField(
            value = feedback,
            onValueChange = { feedback = it },
            label = "アドバイス",
            placeholder = "言われたこと・気になったことをメモ",
            minLines = 4,
        )
        if (onAiSummarize != null && app.shinsatsunote.domain.isLongAdvice(feedback)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MiniButton(
                    "AIで要約",
                    {
                        val current = visit.copy(date = date.key(), feedback = feedback.trim().ifBlank { "-" })
                        onAiSummarize(current)
                    },
                    icon = AppIcons.Ai,
                    tone = Tone.Accent,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniButton(
                "消す",
                {
                    vm.deleteVisit(visit)
                    onDismiss()
                },
                icon = AppIcons.Trash,
                tone = Tone.Warm,
            )
            Box(Modifier.weight(1f))
            SubButton("やめる", onDismiss)
            PrimaryButton("保存", {
                vm.updateVisit(visit, date.key(), feedback)
                onDismiss()
            })
        }
    }
}

// ---- 過去の記録と話したこと ----
@Composable
fun VisitsSheet(
    vm: AppViewModel,
    data: AppData,
    settings: AppSettings,
    onAddVisit: () -> Unit,
    onEditVisit: (Visit) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = AppTheme.colors
    val title = if (settings.kinds.size == 1) "過去の${Kind.label(settings.kinds[0])}" else "過去の記録"
    AppSheet(title, onDismiss) {
        Text("記録（タップで編集）", style = MaterialTheme.typography.titleSmall)
        val visits = data.visits.filter { it.kind in settings.kinds }
        if (visits.isEmpty()) Text("なし", style = MaterialTheme.typography.bodySmall)
        visits.forEachIndexed { idx, v ->
            if (idx > 0) HorizontalDivider(color = c.line)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onEditVisit(v) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "${parseDate(v.date).mdw()} ${Kind.label(v.kind)} ${v.feedback}（押すと直せます）"
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(parseDate(v.date).mdw(), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        KindBadge(v.kind)
                    }
                    Text(v.talkedSummary, fontSize = 13.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(v.feedback, fontSize = 14.sp, color = c.accent, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Chevron()
            }
        }
        MiniButton("＋ 予定になかった日を記録", onAddVisit)
        Text("話したこと", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        if (data.talked.isEmpty()) Text("なし", style = MaterialTheme.typography.bodySmall)
        data.talked.forEach { m ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(m.createdDate().md(), fontSize = 13.sp, color = c.muted)
                Text(m.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                MiniButton("戻す", { vm.returnTalked(m) }, modifier = Modifier.semantics { contentDescription = "「${m.text.take(16)}」を話すことへ戻す" })
            }
        }
        SheetActions { SubButton("閉じる", onDismiss) }
    }
}

/** 相談メモの小さな印(.pill) */
@Composable
fun MemoPill(label: String, col: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = col.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, col.copy(alpha = 0.55f)),
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = col,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/**
 * 相談メモの印を並べる。相手の固定指定・優先度(高/低)・AIに渡さない。
 * forShow は相手に見せる画面用で、優先度「高」だけを出す
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoBadges(m: ConsultMemo, both: Boolean, forShow: Boolean = false) {
    val c = AppTheme.colors
    val pills = buildList {
        if (!forShow && both && m.kind != null) {
            if (m.pinned) {
                add((if (m.kind == Kind.COUN) "カウンセリング" else "診察") to (if (m.kind == Kind.COUN) c.warm else c.accent))
            }
        }
        when (m.priority) {
            Priority.HIGH -> add("優先度 高" to c.warm)
            Priority.LOW -> if (!forShow) add("優先度 低" to c.muted)
        }
        if (!forShow && m.aiExcluded) add("AIに渡さない" to c.muted)
    }
    if (pills.isEmpty()) {
        if (!forShow && both && m.kind != null) KindBadge(m.kind)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!forShow && both && m.kind != null && !m.pinned) KindBadge(m.kind)
        pills.forEach { (label, col) -> MemoPill(label, col) }
    }
}

/** 見出しつきの選択チップ(.chips)。1つだけ選べる */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceChips(title: String, options: List<Pair<String, Color>>, selected: Int, onSelect: (Int) -> Unit) {
    val c = AppTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEachIndexed { i, (label, activeCol) ->
                val on = i == selected
                Surface(
                    onClick = { onSelect(i) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (on) activeCol.copy(alpha = 0.14f) else c.surface,
                    border = BorderStroke(1.dp, if (on) activeCol.copy(alpha = 0.55f) else c.line),
                ) {
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = if (on) activeCol else c.muted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}
