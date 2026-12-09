package app.shinsatsunote.domain

import app.shinsatsunote.data.AppData
import app.shinsatsunote.data.Kind
import app.shinsatsunote.data.Priority
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 外部のAIアプリに渡す文を作り、返ってきた答えを相手ごとに分ける。
// アプリの中でAIは呼ばない(INTERNET 権限なし)。文を作る処理は、ここに独立させておく

/** 渡す文と、危機を示す語があって外した件数 */
data class AiPrompt(val text: String, val excluded: Int)

private const val FOOTER_LINE_TEXT =
    "※この返答をコピーして、アプリの「答えを貼る」に貼り付けてください。"

private fun buildPromptAsk(
    kinds: List<String>,
    hasPinned: Boolean,
    hasPriority: Boolean,
): String {
    val both = kinds.size >= 2
    val intro = when {
        both -> "次の精神科・心療内科の診察（5〜10分）とカウンセリングに向けて、下のメモと記録を整理してください。"
        kinds[0] == Kind.DOC -> "次の精神科・心療内科の診察（5〜10分）で、医師に伝えたいことを大事な順に3つまで整理してください。"
        else -> "次のカウンセリングで話したいことを、大事な順に3つまで整理してください。"
    }
    val rules = buildList {
        when {
            both -> add("メモを【診察】（睡眠・調子・薬）と【カウンセリング】（出来事・気持ち）に振り分け、それぞれ大事な順に3つまで要約する")
            kinds[0] == Kind.DOC -> add("睡眠・調子の変化・薬のことを優先する")
            else -> add("出来事とそのときの気持ちを中心にする")
        }
        if (hasPinned) add("【必ず診察】【必ずカウンセリング】のメモは指定の相手から動かさない")
        if (hasPriority) add("【優先】は必ず含め、【時間があれば】は余裕があれば含める")
        add("各項目は「1行目: **短い見出し（15〜20字）**」「2行目: 補足1文」の2行にする")
        if (both) {
            add("細かい日付の羅列・未入力の注釈・本文中の #番号・診断や断定は書かず、全体の傾向を簡潔にまとめる")
        } else {
            add("細かい日付の羅列・未入力の注釈・診断や断定は書かず、全体の傾向を簡潔にまとめる")
        }
        add("要約はコードブロック（```）の中に出力し、前置きや挨拶は書かない。最後にコードブロックの外で1行あけて下の案内行だけを添える")
    }
    val format = if (both) {
        "```\n【診察】\nメモ: #番号, #番号\n1. **短い見出し**\n補足1文\n\n【カウンセリング】\nメモ: #番号\n1. **短い見出し**\n補足1文\n```\n\n$FOOTER_LINE_TEXT"
    } else {
        "```\n1. **短い見出し**\n補足1文\n```\n\n$FOOTER_LINE_TEXT"
    }
    return buildString {
        append(intro)
        append("\n\nルール：\n")
        rules.forEach { append("- ").append(it).append('\n') }
        append("\n出力形式：\n")
        append(format)
    }
}

/**
 * 渡す文を作る。指示文＋前回のアドバイス＋未相談のメモ＋前回からの記録。
 * 両方使うときは、前回から長いほうの期間をまとめて渡し、メモに #番号 を付けて振り分けてもらう
 */
fun buildAiPrompt(
    data: AppData,
    kinds: List<String>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): AiPrompt {
    require(kinds.isNotEmpty())
    val both = kinds.size >= 2
    val days = kinds.map { daysSince(data.lastVisit(it)?.date, today) }.maxBy { it.size }
    var excluded = 0

    // 「AIに渡さない」メモは外す。優先度の高い順に並べる
    val activeMemos = data.memos.filter { !it.aiExcluded }.sortedByDescending { it.priority }.filter {
        if (looksLikeCrisis(it.text)) {
            excluded++
            false
        } else {
            true
        }
    }
    val hasPinned = both && activeMemos.any { it.pinned && it.kind != null }
    val hasPriority = activeMemos.any { it.priority != Priority.NORMAL }
    val memoLines = activeMemos.joinToString("\n") { m ->
        val d = Instant.ofEpochMilli(m.createdAt).atZone(zone).toLocalDate().md()
        val route = if (both && m.pinned && m.kind != null) "【必ず${Kind.label(m.kind)}】 " else ""
        val pin = route + when (m.priority) {
            Priority.HIGH -> "【優先】 "
            Priority.LOW -> "【時間があれば】 "
            else -> ""
        }
        if (both) "[#${m.id}] $pin$d ${m.text}" else "$pin$d ${m.text}"
    }.ifEmpty { "(なし)" }

    fun moodWord(avg: Double?) = avg?.level()?.let(::levelWord) ?: "-"
    val recordLines = days.reversed().mapNotNull { d ->
        val k = d.key()
        val sr = data.sleeps[k]
        val conds = data.conditionsOn(k)
        if (sr == null && conds.isEmpty()) return@mapNotNull null
        val sleep = sr?.totalMin?.takeIf { it > 0 }?.let(::durJ) ?: "-"
        val notes = conds.map { it.note }.filter { n ->
            when {
                n.isEmpty() -> false
                looksLikeCrisis(n) -> {
                    excluded++
                    false
                }
                else -> true
            }
        }.joinToString(" / ")
        "${d.md()} ココロ${moodWord(conds.avgMind())} カラダ${moodWord(conds.avgBody())} 睡眠 $sleep" +
            if (notes.isNotEmpty()) " $notes" else ""
    }.joinToString("\n")

    val prevs = kinds.mapNotNull { k ->
        data.lastVisit(k)?.let { v -> "― 前回の${Kind.label(k)}（${parseDate(v.date).mdw()}）でのアドバイス ―\n${v.feedback}" }
    }.joinToString("\n\n")

    val ask = buildPromptAsk(kinds, hasPinned = hasPinned, hasPriority = hasPriority)
    val text = buildString {
        append(ask)
        if (prevs.isNotEmpty()) append("\n\n").append(prevs)
        append("\n\n― メモ ―\n").append(memoLines)
        append("\n\n― 記録（${days.first().md()}〜${days.last().md()}） ―\n").append(recordLines)
    }
    return AiPrompt(text, excluded)
}

/** AIの答えを分けたもの。summaries は相手ごとの要約、tags は「メモ: #番号」で分かったメモの相手 */
data class ParsedAi(val summaries: Map<String, String>, val tags: Map<Long, String>)

// 【診察】 / [カウンセリング] / 診察向け: / **【診察】** / ## 診察 などの見出し（後ろに「メモ:」が同行で続く場合も含む）
private val SECTION = Regex("""(?m)^[ \t#*]*(?:【|\[)?(診察|カウンセリング)(?:向け)?(?:】|\])?[*]*[：:]?(?=[ \t]*(?:$|[*・-]*メモ[*]*[：:]))""")
private val MEMO_LINE = Regex("""^[ \t*・-]*メモ[*]*[：:]""")
private val MEMO_ID = Regex("""#(\d+)""")
private val FOOTER_LINE = Regex("""^[ \t*・※-]*この返答をコピーして.*""")
private val HR_LINE = Regex("""^[ \t]*[-*_―─]{3,}[ \t]*$""")

private fun stripFooter(text: String): String {
    val lines = text.lines().dropLastWhile { it.isBlank() }.toMutableList()
    while (lines.isNotEmpty() && (FOOTER_LINE.containsMatchIn(lines.last()) || HR_LINE.matches(lines.last()))) {
        lines.removeAt(lines.lastIndex)
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
    }
    return lines.joinToString("\n").trim()
}

private val MD_ESCAPE = Regex("""\\([.\-()\[\]*#:_!~+])""")
private val MD_LINE_BREAK = Regex("""[ \t]*\\(?=\n|$)""")
private val CODE_FENCE_LINE = Regex("""^[ \t]*```[^\n]*$""")
private fun unescapeMarkdown(s: String): String =
    MD_ESCAPE.replace(MD_LINE_BREAK.replace(s, ""), "$1")

private fun stripCodeFences(s: String): String =
    s.lines().filterNot { CODE_FENCE_LINE.matches(it) }.joinToString("\n").trim()

/**
 * 答えから【診察】【カウンセリング】の要約と、「メモ: #番号」の振り分けを取り出す。
 * 末尾に付けた貼り付け案内行やコードブロックのフェンス行は自動で取り除く。
 * 見出しがなければ全体を1つの要約として、両方使うときは診察へ、片方ならその相手へ入れる
 */
fun parseAiAnswer(raw: String, kinds: List<String>): ParsedAi {
    val text = stripCodeFences(stripFooter(unescapeMarkdown(raw.replace("\r\n", "\n")).trim()))
    val hits = SECTION.findAll(text).toList()
    if (hits.isEmpty()) {
        val target = if (kinds.size >= 2) Kind.DOC else kinds.first()
        return ParsedAi(mapOf(target to text), emptyMap())
    }
    val summaries = linkedMapOf<String, String>()
    val tags = linkedMapOf<Long, String>()
    hits.forEachIndexed { i, h ->
        val kind = if (h.groupValues[1] == "診察") Kind.DOC else Kind.COUN
        val end = if (i + 1 < hits.size) hits[i + 1].range.first else text.length
        val body = text.substring(h.range.last + 1, end)
        val kept = body.lines().filter { line ->
            if (MEMO_LINE.containsMatchIn(line)) {
                MEMO_ID.findAll(line).forEach { tags[it.groupValues[1].toLong()] = kind }
                false
            } else {
                true
            }
        }.joinToString("\n").trim()
        if (kept.isNotEmpty()) summaries[kind] = kept
    }
    return ParsedAi(summaries, tags)
}

/** 画面表示用に構造化したAI整理の1項目 */
data class AiSummaryItem(val number: String?, val heading: String, val body: String)

private val ITEM_HEAD = Regex(
    """^[ \t]*(?:#+[ \t]+)?(\*\*)?(?:([0-9０-９]+)(?:[.．)）](?:\*\*)?[ \t　]+|[．）](?:\*\*)?[ \t　]*|[.)](?:\*\*)?(?=\*\*))|([・•])[ \t　]*|([\-*])[ \t　]+)(.*)$"""
)
private val INLINE_MEMO_REF = Regex("""[ \t]*[（(\[]\s*(?:メモ\s*[:：]\s*)?#\d+(?:\s*[,、・\s]+#\d+)*\s*[）)\]]""")
private val BOLD_LEAD = Regex("""^\*\*(.+?)\*\*(?:[：:\s　]+(.*))?$""")
private val COLON_LEAD = Regex("""^([^。、\n]{2,28})[：:][ \t　]*(.+)$""")
private val SPACE_LEAD = Regex("""^([^。、！？!?\s　]{3,26})[ \t　]+(.{8,})$""")

private fun toAsciiDigits(s: String): String =
    s.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")

private fun cleanSummaryText(s: String): String =
    INLINE_MEMO_REF.replace(unescapeMarkdown(s), "")
        .replace("**", "")
        .replace(Regex("""[ \t]{2,}"""), " ")
        .replace(" 。", "。")
        .trim()

private data class RawSummaryItem(val number: String?, val isListItem: Boolean, val lines: MutableList<String>)

/**
 * 保存済みのAI整理テキストを、見やすい項目リスト（番号・見出し・補足）に分解する。
 * 本文中の (#1, #5) などのメモ番号参照や Markdown 記号・エスケープ（`1\.` 等）は表示用に取り除く。
 */
fun parseAiSummaryItems(text: String): List<AiSummaryItem> {
    val lines = stripCodeFences(unescapeMarkdown(text.replace("\r\n", "\n"))).lines()
    val rawItems = mutableListOf<RawSummaryItem>()
    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        val m = ITEM_HEAD.matchEntire(line)
        if (m != null) {
            val leadBold = m.groupValues[1]
            val num = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::toAsciiDigits)
            val restOfLine = m.groupValues[5].trim()
            val normalizedFirst = if (leadBold.isNotEmpty() && !restOfLine.startsWith("**") && restOfLine.contains("**")) {
                "**$restOfLine"
            } else {
                restOfLine
            }
            rawItems += RawSummaryItem(num, isListItem = true, mutableListOf(normalizedFirst))
        } else if (rawItems.isNotEmpty()) {
            rawItems.last().lines += line
        } else {
            rawItems += RawSummaryItem(null, isListItem = false, mutableListOf(line))
        }
    }
    return rawItems.mapNotNull { item ->
        val first = item.lines.first()
        val rest = item.lines.drop(1).joinToString("\n") { cleanSummaryText(it) }.trim()
        val bold = BOLD_LEAD.matchEntire(first)
        val (heading, body) = when {
            bold != null -> {
                val h = cleanSummaryText(bold.groupValues[1]).trimEnd(':', '：')
                val tail = cleanSummaryText(bold.groupValues[2])
                val b = listOf(tail, rest).filter { it.isNotEmpty() }.joinToString("\n")
                h to b
            }
            item.isListItem && rest.isNotEmpty() -> {
                cleanSummaryText(first) to rest
            }
            !item.isListItem -> {
                "" to item.lines.joinToString("\n") { cleanSummaryText(it) }.trim()
            }
            else -> {
                val cleaned = cleanSummaryText(first)
                val colon = COLON_LEAD.matchEntire(cleaned)
                val space = if (colon == null) SPACE_LEAD.matchEntire(cleaned) else null
                when {
                    colon != null -> colon.groupValues[1].trim() to colon.groupValues[2].trim()
                    space != null && space.groupValues[1].any { it.code > 0x7F } ->
                        space.groupValues[1].trim() to space.groupValues[2].trim()
                    else -> "" to cleaned
                }
            }
        }
        if (heading.isEmpty() && body.isEmpty()) null else AiSummaryItem(item.number, heading, body)
    }
}

private const val ADVICE_FOOTER_GUIDE =
    "前置きや挨拶は書かず、要約だけを出力してください。" +
        "最後に1行あけて、次の1行だけをそのまま添えてください：\n" +
        "※この返答をコピーして、アプリの「要約を貼る」に貼り付けてください。"

/** アドバイスが3行以上相当の長文か判定する（空や「-」は false） */
fun isLongAdvice(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty() || t == "-") return false
    return t.lines().size >= 3 || t.length >= 60
}

/** 長いアドバイスを外部AIで3行以内に要約するためのプロンプトを作る */
fun buildAdviceSummaryPrompt(kind: String, date: String, feedback: String): AiPrompt {
    var excluded = 0
    val safeLines = feedback.replace("\r\n", "\n").lines().filter { line ->
        if (line.isNotBlank() && looksLikeCrisis(line)) {
            excluded++
            false
        } else {
            true
        }
    }.joinToString("\n").trim()
    val label = Kind.label(kind)
    val text = buildString {
        append("次の${label}（${parseDate(date).mdw()}）でもらったアドバイスが長いため、")
        append("あとで見返しやすいように大事なポイントだけを3行以内（箇条書き・各1文）で簡潔にまとめてください。")
        append("元の意図や具体的な指示（薬・生活の工夫など）は落とさないでください。\n")
        append(ADVICE_FOOTER_GUIDE)
        append("\n\n― アドバイス ―\n")
        append(safeLines.ifEmpty { "(なし)" })
    }
    return AiPrompt(text, excluded)
}

/** AIが返したアドバイス要約から貼り付け案内行や余計な区切り線を取り除く */
fun parseAdviceSummary(raw: String): String =
    stripFooter(raw.replace("\r\n", "\n").trim())
