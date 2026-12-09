package dev.expenselogger.email

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.expenselogger.email.ui.*

class MainActivity : ComponentActivity() {
    private var selectedTab by mutableStateOf(Tab.TODAY)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedTab = Tab.entries.firstOrNull { it.name == savedInstanceState?.getString("selected_tab") } ?: Tab.TODAY
        openNotification(intent)
        enableEdgeToEdge()
        setContent {
            val vm: EmailViewModel = viewModel()
            val state by vm.state.collectAsStateWithLifecycle()
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { vm.refresh() }
            val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importEmail) }
            val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }
            val openEmail = { selectedTab = Tab.MORE }
            AppTheme {
                AppShell(state, vm, selectedTab, { selectedTab = it }, PermissionActions(
                    connectEmail = openEmail,
                    importEmail = { importer.launch(arrayOf("message/rfc822", "application/mbox", "application/octet-stream", "text/plain")) },
                    requestNudgePermissions = { notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                    requestPostNotifications = { notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                    openListenerSettings = {
                        startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                android.content.ComponentName(this, dev.expenselogger.email.data.notif.MoneyNotificationListener::class.java).flattenToString()))
                    },
                ))
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openNotification(intent)
    }

    private fun openNotification(intent: android.content.Intent) {
        Tab.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_OPEN) }?.let { selectedTab = it }
        intent.removeExtra(EXTRA_OPEN)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selected_tab", selectedTab.name)
        super.onSaveInstanceState(outState)
    }
}
