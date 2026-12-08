package app.shinsatsunote.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shinsatsunote.data.AppData
import app.shinsatsunote.data.AppSettings
import app.shinsatsunote.data.ConsultMemo
import app.shinsatsunote.data.Kind
import app.shinsatsunote.data.Priority
import app.shinsatsunote.ui.AppViewModel
import app.shinsatsunote.ui.components.AppCard
import app.shinsatsunote.ui.components.AppIconButton
import app.shinsatsunote.ui.components.NoteField
import app.shinsatsunote.ui.components.PrimaryButton
import app.shinsatsunote.ui.components.SubTopRow
import app.shinsatsunote.ui.icons.AppIcons
import app.shinsatsunote.ui.theme.AppTheme

private val PRIORITIES = listOf(Priority.HIGH, Priority.NORMAL, Priority.LOW)

/** 話すことの追加・直す画面。id が null なら新しく足す */
@Composable
fun MemoScreen(vm: AppViewModel, data: AppData, settings: AppSettings, id: Long?, onBack: () -> Unit) {
    val existing = remember(id) { id?.let { i -> data.memos.firstOrNull { it.id == i } } }
    // 消したあとなどで見つからないときは戻る
    if (id != null && existing == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val kinds = settings.kinds
    val both = kinds.size >= 2
    var text by rememberSaveable { mutableStateOf(existing?.text.orEmpty()) }
    // 両方使うときだけ相手を選ぶ。null はおまかせ(AIの振り分け)
    var route by rememberSaveable { mutableStateOf(existing?.takeIf { both && it.pinned }?.kind) }
    var priority by rememberSaveable { mutableStateOf(existing?.priority ?: Priority.NORMAL) }
    var aiOn by rememberSaveable { mutableStateOf(!(existing?.aiExcluded ?: false)) }
    // AIに渡さないと振り分けられないので、両方使うときは相手を選んでもらう
    val needRoute = both && !aiOn && route == null
    val c = AppTheme.colors

    fun draft(): ConsultMemo {
        val base = existing ?: ConsultMemo(text = "")
        val kind = when {
            both -> route ?: base.kind.takeIf { !base.pinned }
            else -> kinds.firstOrNull()
        }
        return base.copy(text = text, kind = kind, pinned = both && route != null, priority = priority, aiExcluded = !aiOn)
    }

    ScreenColumn {
        SubTopRow(
            title = if (existing == null) "話すことを追加" else "話すことを直す",
            backLabel = "戻る",
            onBack = onBack,
        ) {
            if (existing != null) {
                AppIconButton(AppIcons.Trash, "この話すことを消す", { vm.deleteMemo(existing); onBack() })
            }
        }
        AppCard {
            NoteField(text, { text = it }, label = "話すこと", autoFocus = existing == null)
        }
        AppCard {
            if (both) {
                val routes = listOf<String?>(null, Kind.DOC, Kind.COUN)
                ChoiceChips(
                    title = "話す相手",
                    options = listOf("おまかせ" to c.accent, "診察" to c.accent, "カウンセリング" to c.warm),
                    selected = routes.indexOf(route),
                    onSelect = { route = routes[it] },
                )
                if (needRoute) {
                    Text("AIに渡さないときは、診察かカウンセリングを選んでください", fontSize = 13.sp, color = c.warm)
                }
                HorizontalDivider(color = c.line)
            }
            ChoiceChips(
                title = "優先度",
                options = listOf("高" to c.warm, "普通" to c.accent, "低" to c.muted),
                selected = PRIORITIES.indexOf(priority),
                onSelect = { priority = PRIORITIES[it] },
            )
            HorizontalDivider(color = c.line)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Switch) { aiOn = !aiOn },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("AIに渡す", fontSize = 15.sp)
                    Text("オフにすると、「AIで整理する」の文に入れません", fontSize = 13.sp, color = c.muted)
                }
                Switch(
                    checked = aiOn,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.surface),
                )
            }
        }
        PrimaryButton(
            if (existing == null) "追加する" else "保存する",
            {
                if (existing == null) vm.addMemo(draft()) else vm.updateMemo(existing, draft())
                onBack()
            },
            Modifier.fillMaxWidth(),
            icon = AppIcons.Check,
            enabled = text.isNotBlank() && !needRoute,
        )
    }
}
