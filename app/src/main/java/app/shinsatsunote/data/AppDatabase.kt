package app.shinsatsunote.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SleepRecord::class,
        ConditionRecord::class,
        ConsultMemo::class,
        Visit::class,
        Appointment::class,
        AiSummary::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sleepDao(): SleepDao
    abstract fun conditionDao(): ConditionDao
    abstract fun memoDao(): MemoDao
    abstract fun visitDao(): VisitDao
    abstract fun appointmentDao(): AppointmentDao
    abstract fun aiSummaryDao(): AiSummaryDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE consult_memos ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
            }
        }

        // 優先度と「AIに渡さない」を足す。以前の「優先」(pinned)は優先度「高」として引き継ぐ
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE consult_memos ADD COLUMN priority INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE consult_memos ADD COLUMN aiExcluded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE consult_memos SET priority = 1 WHERE pinned = 1")
            }
        }

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "shinsatsu.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
                .also { instance = it }
        }
    }
}
