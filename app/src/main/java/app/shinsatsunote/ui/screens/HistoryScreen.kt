package app.shinsatsunote.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shinsatsunote.data.AppData
import app.shinsatsunote.data.AppSettings
import app.shinsatsunote.data.ConditionRecord
import app.shinsatsunote.data.Kind
import app.shinsatsunote.data.Visit
import app.shinsatsunote.domain.avgBody
import app.shinsatsunote.domain.avgMind
import app.shinsatsunote.domain.durJ
import app.shinsatsunote.domain.durShort
import app.shinsatsunote.domain.hm
import app.shinsatsunote.domain.isLongAdvice
import app.shinsatsunote.domain.key
import app.shinsatsunote.domain.level
import app.shinsatsunote.domain.md
import app.shinsatsunote.domain.mdw
import app.shinsatsunote.domain.monday
import app.shinsatsunote.domain.monthDays
import app.shinsatsunote.domain.napMin
import app.shinsatsunote.domain.nightMin
import app.shinsatsunote.domain.parseDate
import app.shinsatsunote.domain.totalMin
import app.shinsatsunote.domain.weekdayJ
import app.shinsatsunote.ui.AppViewModel
import app.shinsatsunote.ui.components.AppCard
import app.shinsatsunote.ui.components.AppIconButton
import app.shinsatsunote.ui.components.CardTitle
import app.shinsatsunote.ui.components.ChartHead
import app.shinsatsunote.ui.components.Chevron
import app.shinsatsunote.ui.components.CountText
import app.shinsatsunote.ui.components.EmptyText
import app.shinsatsunote.ui.components.EntryIcon
import app.shinsatsunote.ui.components.KindBadge
import app.shinsatsunote.ui.components.MiniBattery
import app.shinsatsunote.ui.components.MiniButton
import app.shinsatsunote.ui.components.MiniMind
import app.shinsatsunote.ui.components.MoodChart
import app.shinsatsunote.ui.components.MoodFilter
import app.shinsatsunote.ui.components.MoodFilterChips
import app.shinsatsunote.ui.components.SleepChart
import app.shinsatsunote.ui.components.SummaryRow
import app.shinsatsunote.ui.components.Tone
import app.shinsatsunote.ui.components.periodAverage
import app.shinsatsunote.ui.icons.AppIcons
import app.shinsatsunote.ui.theme.AppTheme
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 振り返り（調子・睡眠 ｜ 診察の記録 の2タブ構成） */
@Composable
fun HistoryScreen(
    vm: AppViewModel,
    data: AppData,
    settings: AppSettings,
    onBack: () -> Unit,
    onOpenSleep: (String) -> Unit,
    onOpenCondition: (String, Long?) -> Unit,
) {
    val today = LocalDate.now()
    val kinds = settings.kinds
    var activeTab by rememberSaveable { mutableStateOf("records") }
    var ym by rememberSaveable { mutableStateOf(today.year * 12 + today.monthValue - 1) }
    var raw by rememberSaveable { mutableStateOf(false) }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var moodFilter by rememberSaveable { mutableStateOf(MoodFilter.ALL) }
    var visitForm by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingVisit by remember { mutableStateOf<Visit?>(null) }
    var summarizingVisit by remember { mutableStateOf<Visit?>(null) }
    var pendingAiAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val showVisitsTab = kinds.isNotEmpty()
    val tab = if (showVisitsTab) activeTab else "records"
    val year = ym / 12
    val month = ym % 12 + 1
    val isThisMonth = year == today.year && month == today.monthValue
    val days = monthDays(year, month)
    val selected = selectedKey?.let(::parseDate)?.takeIf { it in days }
    val c = AppTheme.colors

    fun requireAiAppThen(action: () -> Unit) {
        if (!settings.aiAppSelected) {
            pendingAiAction = action
        } else {
            action()
        }
    }

    ScreenColumn {
        // ヘッダー: 戻る・振り返り・（調子・睡眠タブ時のみ）一覧/グラフ切替
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(AppIcons.Left, "戻る", onBack)
            Text(
                "振り返り",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (tab == "records") {
                MiniButton(
                    if (raw) "グラフ" else "一覧",
                    { raw = !raw },
                    icon = if (raw) AppIcons.Chart else AppIcons.ListIcon,
                    modifier = Modifier.semantics { contentDescription = if (raw) "グラフ表示に戻す" else "生の記録の一覧に切り替え" },
                )
            }
        }

        // 上部2タブ（調子・睡眠 ｜ 診察の記録）
        if (showVisitsTab) {
            val visitsTabLabel = if (kinds.size == 1 && kinds[0] == Kind.COUN) "カウンセリングの記録" else "診察の記録"
            HistorySubTabs(
                tabs = listOf("records" to "調子・睡眠", "visits" to visitsTabLabel),
                selected = tab,
                onSelect = { activeTab = it },
            )
        }

        if (tab == "records") {
            // 月ナビ
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                AppIconButton(AppIcons.Left, "前の月", { ym--; selectedKey = null })
                Text("${year}年${month}月", style = MaterialTheme.typography.titleMedium, fontSize = 16.sp)
                AppIconButton(AppIcons.Right, "次の月", { ym++; selectedKey = null }, enabled = !isThisMonth)
            }

            if (!raw) {
                AppCard {
                    SummaryRow(periodAverage(days.filter { it <= today }, data))
                    ChartHead("ココロ・カラダ", listOf(c.accent to "ココロ", c.body to "カラダ"))
                    MoodFilterChips(moodFilter, { moodFilter = it })
                    MoodChart(days, data, selected, { selectedKey = it.key() }, shareAxis = true, filter = moodFilter)
                    ChartHead("睡眠", listOf(c.accent to "夜", c.nap to "二度寝"), dashed = "平均")
                    SleepChart(days, data, selected, { selectedKey = it.key() }, showAvg = true)
                    Text("点や棒を押すと、その日の記録を見られます", style = MaterialTheme.typography.bodySmall)
                }
                if (selected != null) {
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(selected.mdw(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            AppIconButton(AppIcons.Close, "この日の記録を閉じる", { selectedKey = null })
                        }
                        val has = data.sleeps[selected.key()] != null || data.conditionsOn(selected.key()).isNotEmpty()
                        if (has) DayItems(selected, data, onOpenSleep, onOpenCondition) else EmptyText("この日の記録はありません")
                    }
                }
            }

            // 週ごとの折りたたみ(新しい週から)。一覧モードでは全部開く
            val weeks = days.filter { it <= today }.reversed()
                .filter { data.sleeps[it.key()] != null || data.conditionsOn(it.key()).isNotEmpty() }
                .groupBy { it.monday() }
            if (weeks.isEmpty()) {
                EmptyText("この月の記録はありません", Modifier.fillMaxWidth().padding(vertical = 12.dp))
            }
            val thisMon = today.monday()
            weeks.forEach { (mon, wdays) ->
                val ago = ChronoUnit.WEEKS.between(mon, thisMon)
                WeekFold(
                    mon = mon,
                    days = wdays,
                    data = data,
                    title = if (isThisMonth) {
                        when (ago) {
                            0L -> "今週"
                            1L -> "先週"
                            else -> "${ago}週間前"
                        }
                    } else {
                        "${mon.md()}〜${mon.plusDays(6).md()}"
                    },
                    sub = if (isThisMonth) "${mon.md()}〜${mon.plusDays(6).md()}" else "${wdays.size}日分",
                    initiallyOpen = raw || (isThisMonth && ago == 0L),
                    openKey = raw,
                    today = today,
                    onOpenSleep = onOpenSleep,
                    onOpenCondition = onOpenCondition,
                )
            }
        } else {
            VisitsHistoryPane(
                vm = vm,
                data = data,
                kinds = kinds,
                onAddVisit = { visitForm = kinds[0] to today.key() },
                onEditVisit = { editingVisit = it },
                onSummarizeVisit = { v -> requireAiAppThen { summarizingVisit = v } },
            )
        }
    }

    visitForm?.let { (k, d) -> VisitFormSheet(vm, data, settings, k, d) { visitForm = null } }
    editingVisit?.let { v ->
        VisitEditSheet(
            vm = vm,
            visit = v,
            onAiSummarize = { current ->
                editingVisit = null
                requireAiAppThen { summarizingVisit = current }
            },
            onDismiss = { editingVisit = null },
        )
    }
    summarizingVisit?.let { v ->
        AdviceSummarySheet(vm = vm, visit = v, aiApp = settings.aiApp) { summarizingVisit = null }
    }
    pendingAiAction?.let { next ->
        AiAppPickerSheet(
            initial = settings.aiApp,
            confirmLabel = "続ける",
            onConfirm = { chosen ->
                vm.setAiApp(chosen)
                pendingAiAction = null
                next()
            },
            onDismiss = { pendingAiAction = null },
        )
    }
}

@Composable
private fun HistorySubTabs(
    tabs: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val c = AppTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            tabs.forEach { (id, label) ->
                val on = id == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .selectable(selected = on, role = Role.Tab) { onSelect(id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            color = if (on) c.accent else c.muted,
                            maxLines = 1,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (on) c.accent else Color.Transparent),
                    )
                }
            }
        }
        HorizontalDivider(color = c.line)
    }
}

/** 振り返り「診察の記録」タブ: 前回のアドバイス＋過去の記録（＋話したこと） */
@Composable
private fun VisitsHistoryPane(
    vm: AppViewModel,
    data: AppData,
    kinds: List<String>,
    onAddVisit: () -> Unit,
    onEditVisit: (Visit) -> Unit,
    onSummarizeVisit: (Visit) -> Unit,
) {
    val c = AppTheme.colors
    val last = kinds.mapNotNull { data.lastVisit(it) }
    val visits = data.visits.filter { it.kind in kinds }
    val pastTitle = if (kinds.size == 1) "過去の${Kind.label(kinds[0])}" else "過去の記録"
    val addLabel = if (kinds.size == 1) "${Kind.label(kinds[0])}を記録" else "診察を記録"

    // 前回のアドバイス
    AppCard {
        CardTitle("前回のアドバイス", icon = AppIcons.Heart)
        if (last.isEmpty()) {
            EmptyText("まだ記録がありません")
        } else {
            last.forEach { v ->
                var renderedLines by remember(v.id, v.feedback) { mutableStateOf(0) }
                val showSummarize = isLongAdvice(v.feedback) || renderedLines >= 3
                KindStrip(v.kind) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KindBadge(v.kind)
                        Text(parseDate(v.date).mdw(), fontSize = 13.sp, color = c.muted, modifier = Modifier.weight(1f))
                        MiniButton("編集", { onEditVisit(v) })
                    }
                    Text(
                        v.feedback,
                        fontSize = 15.sp,
                        onTextLayout = { renderedLines = it.lineCount },
                    )
                    if (showSummarize) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            MiniButton("AIで要約", { onSummarizeVisit(v) }, icon = AppIcons.Ai, tone = Tone.Accent)
                        }
                    }
                }
            }
        }
    }

    // 過去の記録
    AppCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CardTitle(pastTitle, Modifier.weight(1f), icon = AppIcons.Doc)
            CountText("${visits.size}回・話したこと ${data.talked.size}件")
        }
        HorizontalDivider(color = c.line)
        if (visits.isEmpty()) {
            EmptyText("まだ記録がありません")
        } else {
            visits.forEachIndexed { idx, v ->
                if (idx > 0) HorizontalDivider(color = c.paper)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onEditVisit(v) }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "${parseDate(v.date).mdw()} ${Kind.label(v.kind)} ${v.feedback}（押すと直せます）"
                        }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        parseDate(v.date).md(),
                        fontSize = 13.sp,
                        color = c.muted,
                        modifier = Modifier.align(Alignment.Top).padding(top = 2.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        KindBadge(v.kind)
                        val hasTalked = v.talkedSummary != "-" && v.talkedSummary.isNotBlank()
                        val hasAdvice = v.feedback != "-" && v.feedback.isNotBlank()
                        if (hasTalked) {
                            Text(v.talkedSummary, fontSize = 13.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (hasAdvice) {
                            Text(v.feedback, fontSize = 14.sp, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } else if (!hasTalked) {
                            Text("記録のみ", fontSize = 13.sp, color = c.muted)
                        }
                    }
                    Chevron()
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            MiniButton(addLabel, onAddVisit, icon = AppIcons.Plus, tone = Tone.Accent)
        }
    }

    // 話したこと（過去の診察でチェックしたメモを戻せる）
    if (data.talked.isNotEmpty()) {
        AppCard {
            CardTitle("話したこと", icon = AppIcons.Talk)
            HorizontalDivider(color = c.line)
            data.talked.forEach { m ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(m.createdDate().md(), fontSize = 13.sp, color = c.muted)
                    Text(m.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    MiniButton(
                        "戻す",
                        { vm.returnTalked(m) },
                        modifier = Modifier.semantics { contentDescription = "「${m.text.take(16)}」を話すことへ戻す" },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekFold(
    mon: LocalDate,
    days: List<LocalDate>,
    data: AppData,
    title: String,
    sub: String,
    initiallyOpen: Boolean,
    openKey: Boolean,
    today: LocalDate,
    onOpenSleep: (String) -> Unit,
    onOpenCondition: (String, Long?) -> Unit,
) {
    val c = AppTheme.colors
    var open by rememberSaveable(mon.key(), openKey) { mutableStateOf(initiallyOpen) }
    val minds = days.mapNotNull { data.conditionsOn(it.key()).avgMind()?.level() }
    val sleeps = days.mapNotNull { data.sleeps[it.key()]?.totalMin?.takeIf { m -> m > 0 } }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = c.surface,
        border = BorderStroke(1.dp, c.line.copy(alpha = 0.65f)),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp)
                    Text(sub, fontSize = 13.sp, color = c.muted)
                }
                if (minds.isNotEmpty()) {
                    MiniMind(minds.min().toDouble(), size = 16.dp)
                    val lo = minds.min()
                    val hi = minds.max()
                    Text(if (lo == hi) "$lo" else "$lo〜$hi", fontSize = 13.sp, color = c.muted)
                }
                Icon(AppIcons.Moon, null, Modifier.size(15.dp), tint = c.muted)
                Text(sleeps.takeIf { it.isNotEmpty() }?.let { durShort(it.average().toInt()) } ?: "-", fontSize = 13.sp, color = c.muted)
                Box(Modifier.rotate(if (open) 90f else 0f)) { Chevron() }
            }
            AnimatedVisibility(open) {
                Column {
                    HorizontalDivider(color = c.line)
                    days.forEach { d ->
                        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                            Column(
                                Modifier.width(44.dp).padding(top = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    "${d.dayOfMonth}",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontSize = 20.sp,
                                    color = if (d == today) c.accent else c.ink,
                                )
                                Text(
                                    if (d == today) "今日" else d.weekdayJ().toString(),
                                    fontSize = 12.sp,
                                    color = if (d.dayOfWeek.value == 7) c.warm else c.muted,
                                )
                            }
                            Box(Modifier.weight(1f)) { DayItems(d, data, onOpenSleep, onOpenCondition) }
                        }
                    }
                }
            }
        }
    }
}

/** その日の記録の行(睡眠・調子)。押すと編集画面へ */
@Composable
fun DayItems(
    date: LocalDate,
    data: AppData,
    onOpenSleep: (String) -> Unit,
    onOpenCondition: (String, Long?) -> Unit,
) {
    val k = date.key()
    val c = AppTheme.colors
    val sr = data.sleeps[k]
    val conds = data.conditionsOn(k)
    Column {
        if (sr != null) {
            ItemRow(
                onClick = { onOpenSleep(k) },
                desc = "睡眠 ${durJ(sr.nightMin)}" + if (sr.napMin > 0) "、二度寝 ${durJ(sr.napMin)}" else "",
            ) {
                EntryIcon(AppIcons.Moon, box = 30.dp)
                Column(Modifier.weight(1f)) {
                    Text(durJ(sr.nightMin), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    if (sr.napMin > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(AppIcons.Nap, contentDescription = null, modifier = Modifier.size(14.dp), tint = c.nap)
                            Text(durJ(sr.napMin), fontSize = 13.sp, color = c.muted)
                        }
                    }
                }
                Chevron()
            }
        }
        if (conds.size == 1) {
            val r = conds[0]
            ItemRow(onClick = { onOpenCondition(k, r.id) }, desc = condDesc(r)) {
                Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) { MiniMind(r.mind?.toDouble(), size = 24.dp) }
                Column(Modifier.weight(1f)) {
                    MiniBattery(r.body?.toDouble())
                    if (r.note.isNotEmpty()) Text(r.note, fontSize = 14.sp)
                }
                Text("1件", fontSize = 13.sp, color = c.muted)
                Chevron()
            }
        } else if (conds.size > 1) {
            var open by remember(k) { mutableStateOf(false) }
            val notes = conds.map { it.note }.filter { it.isNotEmpty() }.joinToString(" / ")
            ItemRow(onClick = { open = !open }, desc = "調子 ${conds.size}件(押すと開く)") {
                Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) { MiniMind(conds.avgMind(), size = 24.dp) }
                Column(Modifier.weight(1f)) {
                    MiniBattery(conds.avgBody())
                    if (!open && notes.isNotEmpty()) Text(notes, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${conds.size}件", fontSize = 13.sp, color = c.muted)
                Box(Modifier.rotate(if (open) 90f else 0f)) { Chevron() }
            }
            if (open) {
                conds.forEach { r ->
                    ItemRow(onClick = { onOpenCondition(k, r.id) }, desc = condDesc(r), indent = true) {
                        Text(hm(r.timeMin), fontSize = 13.sp, color = c.muted)
                        MiniMind(r.mind?.toDouble())
                        MiniBattery(r.body?.toDouble())
                        Text(r.note, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Chevron()
                    }
                }
            }
        }
    }
}

private fun condDesc(r: ConditionRecord) = "調子 ${hm(r.timeMin)} ココロ${r.mind ?: "-"} カラダ${r.body ?: "-"} ${r.note}"

@Composable
private fun ItemRow(onClick: () -> Unit, desc: String, indent: Boolean = false, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = desc }
            .padding(start = if (indent) 40.dp else 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
