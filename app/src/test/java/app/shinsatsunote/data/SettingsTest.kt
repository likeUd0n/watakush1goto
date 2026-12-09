package app.shinsatsunote.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsTest {
    @Test
    fun aiAppFromCodeResolvesAllEntriesAndDefaultsToChatGpt() {
        assertEquals(AiApp.CHATGPT, AiApp.fromCode("chatgpt"))
        assertEquals(AiApp.GEMINI, AiApp.fromCode("gemini"))
        assertEquals(AiApp.CLAUDE, AiApp.fromCode("claude"))
        assertEquals(AiApp.CHOOSE_EACH, AiApp.fromCode("choose"))
        assertEquals(AiApp.CHATGPT, AiApp.fromCode(null))
        assertEquals(AiApp.CHATGPT, AiApp.fromCode("unknown"))
    }

    @Test
    fun aiAppPackageNamesMatchExpectedTargets() {
        assertEquals("com.openai.chatgpt", AiApp.CHATGPT.packageName)
        assertEquals("com.google.android.apps.bard", AiApp.GEMINI.packageName)
        assertEquals("com.anthropic.claude", AiApp.CLAUDE.packageName)
        assertNull(AiApp.CHOOSE_EACH.packageName)
    }
}
