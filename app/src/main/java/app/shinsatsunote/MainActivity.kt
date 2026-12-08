package app.shinsatsunote

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.shinsatsunote.data.ReminderScheduler
import app.shinsatsunote.ui.nav.AppNav
import app.shinsatsunote.ui.theme.ShinsatsuNoteTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val pendingRemindTarget = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleReminderIntent(intent)
        enableEdgeToEdge()
        setContent {
            ShinsatsuNoteTheme {
                AppNav(
                    pendingRemindTarget = pendingRemindTarget,
                    onConsumeRemindTarget = { pendingRemindTarget.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderIntent(intent)
    }

    private fun handleReminderIntent(intent: Intent?) {
        val target = intent?.getStringExtra(ReminderScheduler.EXTRA_REMIND_TARGET) ?: return
        pendingRemindTarget.value = target
        intent.removeExtra(ReminderScheduler.EXTRA_REMIND_TARGET)
    }
}
