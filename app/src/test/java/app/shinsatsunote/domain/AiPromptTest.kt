package app.shinsatsunote.domain

import app.shinsatsunote.data.AppData
import app.shinsatsunote.data.ConditionRecord
import app.shinsatsunote.data.ConsultMemo
import app.shinsatsunote.data.Kind
import app.shinsatsunote.data.Priority
import app.shinsatsunote.data.SleepRecord
import app.shinsatsunote.data.Visit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class AiPromptTest {
    private val today = LocalDate.of(2026, 11, 13)
    private val utc = ZoneOffset.UTC
    private fun millis(d: LocalDate) = d.atStartOfDay(utc).toInstant().toEpochMilli()

    private val data = AppData(
        sleeps = mapOf("2026-11-12" to SleepRecord("2026-11-12", 30, 420)),
        conditions = mapOf(
            "2026-11-12" to listOf(
                ConditionRecord(1, "2026-11-12", 9 * 60, 2, 3, "朝がだるい"),
                ConditionRecord(2, "2026-11-12", 19 * 60, 4, 3, "消えたい"),
            ),
        ),
        memos = listOf(
            ConsultMemo(3, "夜中に目が覚める", createdAt = millis(LocalDate.of(2026, 11, 10))),
            ConsultMemo(4, "しにたいと思った", createdAt = millis(LocalDate.of(2026, 11, 11))),
        ),
        visits = listOf(Visit(1, "2026-11-01", Kind.DOC, "-", "睡眠リズム優先")),
    )

    @Test
    fun bothKindsTagsMemosAndExcludesCrisis() {
        val p = buildAiPrompt(data, listOf(Kind.DOC, Kind.COUN), today, utc)
        assertEquals(2, p.excluded)
        assertTrue(p.text.startsWith("次の精神科・心療内科の診察（5〜10分）とカウンセリング"))
        assertTrue(p.text.contains("[#3] 11/10 夜中に目が覚める"))
        assertFalse(p.text.contains("しにたい"))
        assertFalse(p.text.contains("消えたい"))
        assertTrue(p.text.contains("― 前回の診察（11/1(日)）でのアドバイス ―\n睡眠リズム優先"))
        // カウンセリングは前回が無いので30日。長いほうの期間を渡す
        assertTrue(p.text.contains("― 記録（10/15〜11/13） ―"))
        assertTrue(p.text.contains("11/12 ココロふつう カラダふつう 睡眠 6時間30分 朝がだるい"))
        assertFalse(p.text.contains("ココロ3.0"))
        assertTrue(p.text.contains("ルール："))
        assertTrue(p.text.contains("コードブロック（```）"))
        assertTrue(p.text.contains("全体の傾向を簡潔にまとめる"))
        // 固定・優先度タグ付きメモがないときは対応ルールを省く
        assertFalse(p.text.contains("【必ず診察】"))
        assertFalse(p.text.contains("【優先】"))
    }

    @Test
    fun singleKindHasNoIds() {
        val p = buildAiPrompt(data, listOf(Kind.DOC), today, utc)
        assertTrue(p.text.contains("\n11/10 夜中に目が覚める"))
        assertTrue(p.text.contains("― 記録（11/2〜11/13） ―"))
        assertTrue(p.text.startsWith("次の精神科・心療内科の診察（5〜10分）で、医師に"))
    }

    @Test
    fun parseSections() {
        val raw = "はい、整理しました。\r\n\r\n**【診察】**\r\nメモ: #3, #5\r\n1. 夜中に目が覚める\r\n\r\n【カウンセリング】\nメモ：#4\n1. 涙が出た"
        val r = parseAiAnswer(raw, listOf(Kind.DOC, Kind.COUN))
        assertEquals("1. 夜中に目が覚める", r.summaries[Kind.DOC])
        assertEquals("1. 涙が出た", r.summaries[Kind.COUN])
        assertEquals(mapOf(3L to Kind.DOC, 5L to Kind.DOC, 4L to Kind.COUN), r.tags)
    }

    @Test
    fun parseFreeTextGoesToOneKind() {
        assertEquals(mapOf(Kind.DOC to "1. a"), parseAiAnswer("1. a", listOf(Kind.DOC, Kind.COUN)).summaries)
        assertEquals(mapOf(Kind.COUN to "1. a"), parseAiAnswer(" 1. a ", listOf(Kind.COUN)).summaries)
    }

    @Test
    fun headingInsideSentenceIsNotSection() {
        val r = parseAiAnswer("次の診察では\n眠りのことを話す", listOf(Kind.DOC, Kind.COUN))
        assertEquals(1, r.summaries.size)
        assertTrue(r.tags.isEmpty())
    }

    @Test
    fun parseSectionsWithInlineMemoLine() {
        val raw = "【診察】 メモ: #1, #2, #5, #6\n1. 睡眠リズムの乱れ\n\n**【カウンセリング】** **メモ：** #3, #4\n1. 仕事での不安"
        val r = parseAiAnswer(raw, listOf(Kind.DOC, Kind.COUN))
        assertEquals("1. 睡眠リズムの乱れ", r.summaries[Kind.DOC])
        assertEquals("1. 仕事での不安", r.summaries[Kind.COUN])
        assertEquals(
            mapOf(1L to Kind.DOC, 2L to Kind.DOC, 5L to Kind.DOC, 6L to Kind.DOC, 3L to Kind.COUN, 4L to Kind.COUN),
            r.tags,
        )
    }

    @Test
    fun stripsFooterGuideOnPaste() {
        val raw = "【診察】\nメモ: #3\n1. 夜中に目が覚める\n\n---\n※この返答をコピーして、アプリの「答えを貼る」に貼り付けてください。"
        val r = parseAiAnswer(raw, listOf(Kind.DOC, Kind.COUN))
        assertEquals("1. 夜中に目が覚める", r.summaries[Kind.DOC])
        assertEquals(mapOf(3L to Kind.DOC), r.tags)
    }

    @Test
    fun pinnedMemoIncludesRoutingTag() {
        val d = AppData(
            memos = listOf(
                ConsultMemo(10, "薬の副作用がつらい", kind = Kind.DOC, createdAt = millis(LocalDate.of(2026, 11, 10)), pinned = true),
                ConsultMemo(11, "家族との会話", kind = Kind.COUN, createdAt = millis(LocalDate.of(2026, 11, 11)), pinned = true),
                ConsultMemo(12, "普通のメモ", kind = null, createdAt = millis(LocalDate.of(2026, 11, 12)), pinned = false),
            ),
        )
        val both = buildAiPrompt(d, listOf(Kind.DOC, Kind.COUN), today, utc)
        assertTrue(both.text.contains("【必ず診察】【必ずカウンセリング】のメモは指定の相手から動かさない"))
        assertTrue(both.text.contains("[#10] 【必ず診察】 11/10 薬の副作用がつらい"))
        assertTrue(both.text.contains("[#11] 【必ずカウンセリング】 11/11 家族との会話"))
        assertTrue(both.text.contains("[#12] 11/12 普通のメモ"))

        // 片方だけのときは相手の指定は付けない
        val single = buildAiPrompt(d, listOf(Kind.DOC), today, utc)
        assertTrue(single.text.contains("\n11/10 薬の副作用がつらい"))
    }

    @Test
    fun priorityTagsAndOrder() {
        val d = AppData(
            memos = listOf(
                ConsultMemo(1, "低いメモ", createdAt = millis(LocalDate.of(2026, 11, 12)), priority = Priority.LOW),
                ConsultMemo(2, "普通のメモ", createdAt = millis(LocalDate.of(2026, 11, 11))),
                ConsultMemo(3, "高いメモ", createdAt = millis(LocalDate.of(2026, 11, 10)), priority = Priority.HIGH),
            ),
        )
        val p = buildAiPrompt(d, listOf(Kind.DOC), today, utc).text
        assertTrue(p.contains("【優先】は必ず含め、【時間があれば】は余裕があれば含める"))
        assertTrue(p.contains("【優先】 11/10 高いメモ"))
        assertTrue(p.contains("【時間があれば】 11/12 低いメモ"))
        assertTrue(p.indexOf("高いメモ") < p.indexOf("普通のメモ"))
        assertTrue(p.indexOf("普通のメモ") < p.indexOf("低いメモ"))

        val both = buildAiPrompt(
            AppData(memos = listOf(ConsultMemo(5, "薬", kind = Kind.DOC, pinned = true, priority = Priority.HIGH, createdAt = millis(LocalDate.of(2026, 11, 10))))),
            listOf(Kind.DOC, Kind.COUN), today, utc,
        ).text
        assertTrue(both.contains("[#5] 【必ず診察】 【優先】 11/10 薬"))
    }

    @Test
    fun aiExcludedMemoIsNotSent() {
        val d = AppData(
            memos = listOf(
                ConsultMemo(1, "渡さないメモ", createdAt = millis(LocalDate.of(2026, 11, 12)), aiExcluded = true),
                ConsultMemo(2, "渡すメモ", createdAt = millis(LocalDate.of(2026, 11, 11))),
            ),
        )
        val p = buildAiPrompt(d, listOf(Kind.DOC), today, utc)
        assertFalse(p.text.contains("渡さないメモ"))
        assertTrue(p.text.contains("渡すメモ"))
        assertEquals(0, p.excluded)
    }

    @Test
    fun parseSummaryItemsStripsMemoRefsAndSplitsStructuredLines() {
        val plain = """
            1. 夜1時すぎまで眠れない日が週2〜3回あり（#1, #5）。
            2. 朝にだるさが残る日がある(#2)。
            3. やりすぎて翌日ガクッと落ちる（#6）。
        """.trimIndent()
        val items = parseAiSummaryItems(plain)
        assertEquals(3, items.size)
        assertEquals("1", items[0].number)
        assertEquals("", items[0].heading)
        assertEquals("夜1時すぎまで眠れない日が週2〜3回あり。", items[0].body)
        assertFalse(items[1].body.contains("#2"))
        assertFalse(items[2].body.contains("#6"))

        val structured = """
            1. **夜1時すぎまで眠れない**
            週2〜3回あり、薬の時間を相談したい（#1）。
            2. **朝のだるさ**：8時間寝ても残る日がある
        """.trimIndent()
        val sItems = parseAiSummaryItems(structured)
        assertEquals(2, sItems.size)
        assertEquals("夜1時すぎまで眠れない", sItems[0].heading)
        assertEquals("週2〜3回あり、薬の時間を相談したい。", sItems[0].body)
        assertEquals("朝のだるさ", sItems[1].heading)
        assertEquals("8時間寝ても残る日がある", sItems[1].body)
    }

    @Test
    fun parseSummaryItemsHandlesMarkdownEscapesAndBoldNumbers() {
        val escaped = """
            1\. **寝つきの悪さと服薬時間の相談** 夜1時過ぎまで眠れない日が週2〜3回あり、寝る前の薬を飲む時間を調整すべきか相談したい。
            2\. **睡眠時間と朝のだるさ** 睡眠時間は比較的確保できているが、朝にだるさが残る日や、寝不足でぼんやりする日がある。
            3\. **調子の波と活動量の関係** 調子が良い日に活動しすぎると、翌日に大きく調子を崩す傾向があるかもしれない。
        """.trimIndent()
        val items = parseAiSummaryItems(escaped)
        assertEquals(3, items.size)
        assertEquals("1", items[0].number)
        assertEquals("寝つきの悪さと服薬時間の相談", items[0].heading)
        assertEquals("夜1時過ぎまで眠れない日が週2〜3回あり、寝る前の薬を飲む時間を調整すべきか相談したい。", items[0].body)
        assertEquals("2", items[1].number)
        assertEquals("睡眠時間と朝のだるさ", items[1].heading)
        assertEquals("睡眠時間は比較的確保できているが、朝にだるさが残る日や、寝不足でぼんやりする日がある。", items[1].body)
        assertEquals("3", items[2].number)
        assertEquals("調子の波と活動量の関係", items[2].heading)

        val variants = """
            **1. 薬のタイミング：** 寝る前の時間を相談したい
            **2.** **朝のだるさ**
            8時間寝てもだるい日がある
            ### ３．気分の波
            良い日の翌日に落ちやすい
        """.trimIndent()
        val vItems = parseAiSummaryItems(variants)
        assertEquals(3, vItems.size)
        assertEquals("1", vItems[0].number)
        assertEquals("薬のタイミング", vItems[0].heading)
        assertEquals("寝る前の時間を相談したい", vItems[0].body)
        assertEquals("2", vItems[1].number)
        assertEquals("朝のだるさ", vItems[1].heading)
        assertEquals("8時間寝てもだるい日がある", vItems[1].body)
        assertEquals("3", vItems[2].number)
        assertEquals("気分の波", vItems[2].heading)
        assertEquals("良い日の翌日に落ちやすい", vItems[2].body)

        // 番号・箇条書きがない複数行自由文は1行目だけを太字見出しにしない
        val freeText = parseAiSummaryItems("1行目の本文です。\n2行目の本文です。")
        assertEquals(1, freeText.size)
        assertEquals(null, freeText[0].number)
        assertEquals("", freeText[0].heading)
        assertEquals("1行目の本文です。\n2行目の本文です。", freeText[0].body)

        // parseAiAnswer でもエスケープや行末のハード改行バックスラッシュを解除して分割できる
        val escapedAnswer = "【診察】\\\nメモ: \\#3, \\#5\n\n1\\. 入眠の遅れと睡眠時間のばらつき\\\n夜1時以降まで眠れない日がある。\n\n【カウンセリング】\\\nメモ: なし\n\n1\\. 苦しさと没頭への向き合い方\\\n40％程度の心地よさでよいと考える。"
        val parsed = parseAiAnswer(escapedAnswer, listOf(Kind.DOC, Kind.COUN))
        assertEquals(mapOf(3L to Kind.DOC, 5L to Kind.DOC), parsed.tags)
        assertEquals("1. 入眠の遅れと睡眠時間のばらつき\n夜1時以降まで眠れない日がある。", parsed.summaries[Kind.DOC])
        assertEquals("1. 苦しさと没頭への向き合い方\n40％程度の心地よさでよいと考える。", parsed.summaries[Kind.COUN])

        // クリップボード経由で改行がスペースに潰れた1行形式でも見出しと補足を分離できる
        val collapsed = """
            1. 入眠の遅れと睡眠時間のばらつき 夜1時以降まで眠れない日があり、睡眠時間が5〜9時間半とばらつく。
            2. 睡眠時間と朝のだるさ 8時間前後眠れても朝にだるさが残る日がある。
        """.trimIndent()
        val cItems = parseAiSummaryItems(collapsed)
        assertEquals(2, cItems.size)
        assertEquals("入眠の遅れと睡眠時間のばらつき", cItems[0].heading)
        assertEquals("夜1時以降まで眠れない日があり、睡眠時間が5〜9時間半とばらつく。", cItems[0].body)
        assertEquals("睡眠時間と朝のだるさ", cItems[1].heading)
        assertEquals("8時間前後眠れても朝にだるさが残る日がある。", cItems[1].body)

        // コードブロック（```）で囲まれた返答からフェンス行を除いて正しくパースできる
        val fenced = """
            ```text
            【診察】
            メモ: #1, #2
            1. **入眠の遅れ**
            夜1時以降まで眠れない日がある。

            【カウンセリング】
            メモ: #3
            1. **気持ちの整理**
            無理に没頭しようとしすぎない。
            ```

            ※この返答をコピーして、アプリの「答えを貼る」に貼り付けてください。
        """.trimIndent()
        val fParsed = parseAiAnswer(fenced, listOf(Kind.DOC, Kind.COUN))
        assertEquals(mapOf(1L to Kind.DOC, 2L to Kind.DOC, 3L to Kind.COUN), fParsed.tags)
        assertEquals("1. **入眠の遅れ**\n夜1時以降まで眠れない日がある。", fParsed.summaries[Kind.DOC])
        assertEquals("1. **気持ちの整理**\n無理に没頭しようとしすぎない。", fParsed.summaries[Kind.COUN])
    }

    @Test
    fun adviceSummaryHelpersDetectLongTextAndStripFooter() {
        assertFalse(isLongAdvice(""))
        assertFalse(isLongAdvice("-"))
        assertFalse(isLongAdvice("睡眠リズムを優先しましょう"))
        assertTrue(isLongAdvice("1行目\n2行目\n3行目"))
        assertTrue(isLongAdvice("あ".repeat(60)))

        val prompt = buildAdviceSummaryPrompt(
            kind = Kind.DOC,
            date = "2026-12-08",
            feedback = "朝は光を浴びる\nしにたいときは病院へ\n夕方以降はカフェインを控える",
        )
        assertEquals(1, prompt.excluded)
        assertTrue(prompt.text.contains("朝は光を浴びる"))
        assertFalse(prompt.text.contains("しにたい"))
        assertTrue(prompt.text.contains("3行以内"))

        val cleaned = parseAdviceSummary(
            "・朝は光を浴びる\n・夕方以降はカフェインを控える\n\n---\n※この返答をコピーして、アプリの「要約を貼る」に貼り付けてください。",
        )
        assertEquals("・朝は光を浴びる\n・夕方以降はカフェインを控える", cleaned)
    }
}
