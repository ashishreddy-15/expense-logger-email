package dev.expenselogger.email

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.expenselogger.email.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: EmailViewModel = viewModel()
            val state by vm.state.collectAsStateWithLifecycle()
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { vm.refresh() }
            var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
            val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importEmail) }
            val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            val openEmail = { tab = Tab.MORE }
            AppTheme {
                AppShell(state, vm, tab, { tab = it }, PermissionActions(
                    connectEmail = openEmail,
                    importEmail = { importer.launch(arrayOf("message/rfc822", "application/mbox", "application/octet-stream", "text/plain")) },
                    requestNudgePermissions = { notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                    requestPostNotifications = { notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                ))
            }
        }
    }
}
