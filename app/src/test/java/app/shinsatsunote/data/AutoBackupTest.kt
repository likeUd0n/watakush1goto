package app.shinsatsunote.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AutoBackupTest {
    private val zone = ZoneId.of("Asia/Tokyo")

    @Test
    fun `デフォルト設定は自動バックアップがオフ`() {
        val s = AppSettings()
        assertFalse(s.autoBackupOn)
        assertEquals("", s.autoBackupTreeUri)
        assertEquals(0L, s.autoBackupLastAt)
    }

    @Test
    fun `ファイル名は月別で同じ月は同じ名前になる`() {
        assertEquals("watakush1goto-auto-2026-11.json", autoBackupFileName(LocalDate.of(2026, 11, 1)))
        assertEquals("watakush1goto-auto-2026-11.json", autoBackupFileName(LocalDate.of(2026, 11, 30)))
        assertEquals("watakush1goto-auto-2026-12.json", autoBackupFileName(LocalDate.of(2026, 12, 1)))
    }

    @Test
    fun `同じ内容ならハッシュが一致し1件でも変われば変わる`() {
        val a = BackupData(sleeps = listOf(SleepRecord("2026-11-27", 0, 480, null, null, 100L)))
        val b = BackupData(sleeps = listOf(SleepRecord("2026-11-27", 0, 480, null, null, 100L)))
        val c = BackupData(sleeps = listOf(SleepRecord("2026-11-27", 0, 490, null, null, 100L)))
        assertEquals(backupContentHash(a), backupContentHash(b))
        assertNotEquals(backupContentHash(a), backupContentHash(c))
    }

    @Test
    fun `オフまたはURI空または変更なしは書かないが強制実行なら書く`() {
        assertFalse(shouldWriteAutoBackup(enabled = false, treeUri = "content://x", currentHash = "a", lastHash = "b", force = true))
        assertFalse(shouldWriteAutoBackup(enabled = true, treeUri = "", currentHash = "a", lastHash = "b", force = true))
        assertFalse(shouldWriteAutoBackup(enabled = true, treeUri = "content://x", currentHash = "a", lastHash = "a", force = false))
        assertTrue(shouldWriteAutoBackup(enabled = true, treeUri = "content://x", currentHash = "a", lastHash = "b", force = false))
        assertTrue(shouldWriteAutoBackup(enabled = true, treeUri = "content://x", currentHash = "a", lastHash = "a", force = true))
    }

    @Test
    fun `24時間以上経過または未実行なら取りこぼし補完対象`() {
        val now = 1_700_000_000_000L
        assertTrue(isAutoBackupOverdue(0L, now))
        assertTrue(isAutoBackupOverdue(now - 24L * 60 * 60 * 1000L, now))
        assertFalse(isAutoBackupOverdue(now - 23L * 60 * 60 * 1000L, now))
    }

    @Test
    fun `SAFのDocumentIdを読みやすいフォルダ名に整形できる`() {
        assertEquals("Documents/watakush1goto", formatTreeDocumentIdLabel("primary:Documents/watakush1goto"))
        assertEquals("内部ストレージ", formatTreeDocumentIdLabel("primary:"))
        assertEquals("1234-5678/Backup", formatTreeDocumentIdLabel("1234-5678:Backup"))
    }

    @Test
    fun `最終保存日時の表記が今日・昨日・今年・別年で切り替わる`() {
        val now = ZonedDateTime.of(2026, 11, 27, 21, 0, 0, 0, zone)
        assertEquals("まだ保存していません", formatAutoBackupTime(0L, now))
        assertEquals("今日 3:05", formatAutoBackupTime(ZonedDateTime.of(2026, 11, 27, 3, 5, 0, 0, zone).toInstant().toEpochMilli(), now))
        assertEquals("昨日 22:30", formatAutoBackupTime(ZonedDateTime.of(2026, 11, 26, 22, 30, 0, 0, zone).toInstant().toEpochMilli(), now))
        assertEquals("11/10 3:00", formatAutoBackupTime(ZonedDateTime.of(2026, 11, 10, 3, 0, 0, 0, zone).toInstant().toEpochMilli(), now))
        assertEquals("2025/12/31 3:00", formatAutoBackupTime(ZonedDateTime.of(2025, 12, 31, 3, 0, 0, 0, zone).toInstant().toEpochMilli(), now))
    }
}
