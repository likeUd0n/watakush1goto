package app.shinsatsunote.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.shinsatsunote.data.AiApp
import app.shinsatsunote.data.Visit
import app.shinsatsunote.domain.AiPrompt
import app.shinsatsunote.domain.buildAdviceSummaryPrompt
import app.shinsatsunote.domain.parseAdviceSummary
import app.shinsatsunote.ui.AppViewModel
import app.shinsatsunote.ui.components.AppSheet
import app.shinsatsunote.ui.components.CrisisBox
import app.shinsatsunote.ui.components.NoteField
import app.shinsatsunote.ui.components.PrimaryButton
import app.shinsatsunote.ui.components.SheetActions
import app.shinsatsunote.ui.components.SubButton
import app.shinsatsunote.ui.icons.AppIcons
import app.shinsatsunote.ui.theme.AppTheme
import kotlinx.coroutines.delay

/** 初回のみ（および設定画面から）表示する「使うAIアプリ」選択シート */
@Composable
fun AiAppPickerSheet(
    initial: AiApp,
    confirmLabel: String = "続ける",
    onConfirm: (AiApp) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = AppTheme.colors
    var selected by remember(initial) { mutableStateOf(initial) }

    AppSheet("使うAIアプリ", onDismiss) {
        Text(
            "選んだアプリをワンタップで開きます。\nあとで設定から変更できます。",
            style = MaterialTheme.typography.bodySmall,
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AiApp.entries.chunked(2).forEach { rowApps ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowApps.forEach { app ->
                        val isSelected = app == selected
                        Surface(
                            onClick = { selected = app },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .semantics { contentDescription = "${app.label}${if (isSelected) "（選択中）" else ""}" },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) c.accentSoft else c.surface,
                            border = BorderStroke(1.5.dp, if (isSelected) c.accent else c.line),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AiAppIcon(app = app, size = 24.dp)
                                Text(
                                    text = app.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) c.accent else c.ink,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
        PrimaryButton(
            text = confirmLabel,
            onClick = { onConfirm(selected) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 「AIで整理」シート（ステップ1: コピー＆AIアプリ起動 → ステップ2: 返答を貼り付けて保存）
 */
@Composable
fun AiShareSheet(
    vm: AppViewModel,
    prompt: AiPrompt,
    kinds: List<String>,
    aiApp: AiApp,
    onSent: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    AiStepFlowSheet(
        title = "AIで整理",
        prompt = prompt,
        excludedUnit = "件",
        pasteLabel = "返答を貼り付け",
        footerNote = "AIアプリに渡した内容は、そのAIの会社に送られます。",
        aiApp = aiApp,
        vm = vm,
        onSent = onSent,
        onSave = { raw ->
            vm.saveAiAnswer(raw.trim(), kinds)
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

/**
 * 長いアドバイスを外部AIで要約し、そのまま結果を貼って上書きするシート（元に戻す対応）
 */
@Composable
fun AdviceSummarySheet(
    vm: AppViewModel,
    visit: Visit,
    aiApp: AiApp,
    onDismiss: () -> Unit,
) {
    val prompt = remember(visit.id, visit.date, visit.feedback) {
        buildAdviceSummaryPrompt(visit.kind, visit.date, visit.feedback)
    }
    AiStepFlowSheet(
        title = "アドバイスを要約",
        prompt = prompt,
        excludedUnit = "行",
        pasteLabel = "要約を貼り付け",
        footerNote = "※保存しても下の「元に戻す」から元の文に戻せます。",
        aiApp = aiApp,
        vm = vm,
        transformPaste = ::parseAdviceSummary,
        onSave = { raw ->
            val cleaned = parseAdviceSummary(raw)
            if (cleaned.isNotBlank()) {
                vm.updateVisit(visit, visit.date, cleaned, toastMessage = "要約を反映しました")
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    )
}

/**
 * ステップ進行（1/2 → 2/2）に合わせて次にすることを案内し、
 * 済んだステップ1をたたんで貼り付けに集中させる共通シート
 */
@Composable
private fun AiStepFlowSheet(
    title: String,
    prompt: AiPrompt,
    excludedUnit: String,
    pasteLabel: String,
    footerNote: String,
    aiApp: AiApp,
    vm: AppViewModel,
    transformPaste: (String) -> String = { it },
    onSent: () -> Unit = {},
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val c = AppTheme.colors
    var step by rememberSaveable { mutableStateOf(1) }
    var pasted by rememberSaveable { mutableStateOf("") }
    var previewOpen by remember { mutableStateOf(false) }

    AppSheet(title, onDismiss) {
        // 上部：次にすること＋2ステップのプログレスバー
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.accentSoft)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "次にすること（$step / 2）",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = c.accent.copy(alpha = 0.85f),
            )
            Text(
                text = if (step == 1) "コピーしてAIアプリへ貼る" else "返答を貼り付けて保存",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = c.accent,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (step == 1) c.accent else c.body),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (step == 2) c.accent else c.accent.copy(alpha = 0.2f)),
                )
            }
        }

        if (prompt.excluded > 0) {
            Text("${prompt.excluded}${excludedUnit}の文は外しました。", style = MaterialTheme.typography.bodySmall)
            CrisisBox()
        }

        // ステップ1エリア（完了後は薄い1行にたたむ）
        if (step == 1) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = ActiveBoxBg,
                border = BorderStroke(1.5.dp, c.accent),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = {
                            launchAiApp(context, aiApp, prompt.text, vm::toast)
                            onSent()
                            step = 2
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = "${aiApp.label}を開く（文章をコピー）" },
                        shape = RoundedCornerShape(999.dp),
                        color = c.accent,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AiAppIcon(app = aiApp, size = 24.dp)
                            Text(
                                text = "開く",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.surface,
                                maxLines = 1,
                            )
                        }
                    }
                    CircleActionIcon(
                        icon = AppIcons.Copy,
                        label = "コピーだけする",
                        onClick = {
                            copyText(context, prompt.text)
                            vm.toast("コピーしました")
                            onSent()
                            step = 2
                        },
                    )
                    CircleActionIcon(
                        icon = AppIcons.Eye,
                        label = "送る内容を確認",
                        onClick = { previewOpen = true },
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.paper)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.alpha(0.75f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AiAppIcon(app = aiApp, size = 20.dp)
                    Text(
                        text = "✓ コピー済み",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.muted,
                    )
                }
                Surface(
                    onClick = { step = 1 },
                    modifier = Modifier.heightIn(min = 36.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "もう一度",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.muted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // ステップ2エリア（ステップ1の間は薄くし、戻ってきたら主役にする）
        val step2Active = step == 2
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (step2Active) 1f else 0.55f),
            shape = RoundedCornerShape(14.dp),
            color = if (step2Active) ActiveBoxBg else c.paper,
            border = if (step2Active) BorderStroke(1.5.dp, c.accent) else null,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = pasteLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (step2Active) c.accent else c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = {
                            val clip = clipboardText(context)?.takeIf { it.isNotBlank() && it != prompt.text }
                            if (clip != null) {
                                pasted = transformPaste(clip)
                                step = 2
                            } else {
                                vm.toast("貼り付けできる文がありません")
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .semantics { contentDescription = "クリップボードから貼り付け" },
                        shape = RoundedCornerShape(999.dp),
                        color = if (step2Active) c.accentSoft else c.paper,
                        border = BorderStroke(1.dp, if (step2Active) c.accent else c.line),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Paste,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (step2Active) c.accent else DimmedIconTint,
                            )
                            Text(
                                text = "貼る",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (step2Active) c.accent else DimmedIconTint,
                                maxLines = 1,
                            )
                        }
                    }
                }
                NoteField(
                    value = pasted,
                    onValueChange = {
                        pasted = it
                        if (it.isNotBlank()) step = 2
                    },
                    label = pasteLabel,
                    placeholder = "AIの返答をここに貼り付け",
                    minLines = 4,
                )
            }
        }

        Text(footerNote, style = MaterialTheme.typography.bodySmall)

        SheetActions {
            SubButton("やめる", onDismiss)
            PrimaryButton(
                text = "保存",
                onClick = { onSave(pasted) },
                enabled = pasted.isNotBlank(),
            )
        }
    }

    if (previewOpen) {
        PromptPreviewDialog(text = prompt.text, onDismiss = { previewOpen = false })
    }
}

/** 送る内容をシート上にオーバーレイ表示するダイアログ */
@Composable
private fun PromptPreviewDialog(text: String, onDismiss: () -> Unit) {
    val c = AppTheme.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = c.surface,
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "送る内容",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.ink,
                        )
                        Surface(
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 34.dp),
                            shape = RoundedCornerShape(999.dp),
                            color = c.surface,
                            border = BorderStroke(1.dp, c.line),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("閉じる", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.muted)
                            }
                        }
                    }
                    Text(
                        text = text,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = c.ink,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.paper)
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                            .semantics { contentDescription = "AIに渡す文" },
                    )
                }
            }
        }
    }
}

@Composable
private fun CircleActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val c = AppTheme.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = label },
        shape = CircleShape,
        color = c.surface,
        border = BorderStroke(1.dp, c.line),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = c.muted)
        }
    }
}

/** AIアプリの識別バッジアイコン */
@Composable
fun AiAppIcon(app: AiApp, size: Dp = 24.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(if (size >= 24.dp) 7.dp else 6.dp))
            .background(Color(app.badgeColorHex)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = app.badgeText,
            fontSize = if (size >= 24.dp) 13.sp else 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
        )
    }
}

/** AIの答えを貼るシート（診察「準備」の「答えを貼る」からの再突入用） */
@Composable
fun AiPasteSheet(vm: AppViewModel, kinds: List<String>, lastPrompt: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    // Android 10 以降は、画面(シート)に入力のフォーカスが来てからでないとクリップボードを読めないので、少し待って読む
    LaunchedEffect(Unit) {
        delay(300)
        if (text.isEmpty()) clipboardText(context)?.takeIf { it.isNotBlank() && it != lastPrompt }?.let { text = it }
    }
    AppSheet("AIの答えを貼る", onDismiss) {
        NoteField(text, { text = it }, label = "AIの答え", minLines = 6, autoFocus = true)
        SheetActions {
            SubButton("やめる", onDismiss)
            PrimaryButton("保存", { vm.saveAiAnswer(text.trim(), kinds); onDismiss() }, enabled = text.isNotBlank())
        }
    }
}

/** クリップボードへ全文コピーした上で、選択中のAIアプリを起動（未導入または毎回選ぶ時は共有シート） */
private fun launchAiApp(context: Context, aiApp: AiApp, promptText: String, onToast: (String) -> Unit) {
    copyText(context, promptText)
    val pkg = aiApp.packageName
    if (pkg == null) {
        openShareChooser(context, promptText, onToast)
        return
    }
    val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
    if (launchIntent != null) {
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val started = runCatching { context.startActivity(launchIntent) }.isSuccess
        if (started) {
            onToast("コピーしました。${aiApp.label}に貼ってください")
            return
        }
    }
    onToast("${aiApp.label}が見つかりません。共有メニューを開きます（コピー済み）")
    openShareChooser(context, promptText, onToast, silentSuccess = true)
}

private fun openShareChooser(
    context: Context,
    promptText: String,
    onToast: (String) -> Unit,
    silentSuccess: Boolean = false,
) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, promptText)
    val opened = runCatching { context.startActivity(Intent.createChooser(send, "AIアプリを選ぶ")) }.isSuccess
    if (!opened) {
        onToast("コピーしました")
    } else if (!silentSuccess) {
        onToast("コピーしました")
    }
}

private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("AIに渡す文", text))
}

private fun clipboardText(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.coerceToText(context)?.toString()

private val ActiveBoxBg = Color(0xFFF7FAFD)
private val DimmedIconTint = Color(0xFF8A96A3)
