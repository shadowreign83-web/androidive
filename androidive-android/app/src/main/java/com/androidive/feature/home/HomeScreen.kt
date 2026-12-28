package com.androidive.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.androidive.R
import com.androidive.core.database.TaskRecordDao
import com.androidive.core.database.TaskRecordEntity
import com.androidive.core.security.DirectKeyCredentialStore
import com.androidive.realtime.session.LiveSessionManager
import com.androidive.screen.capture.ScreenCaptureService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    val sessionManager: LiveSessionManager,
    credentialStore: DirectKeyCredentialStore,
    taskRecordDao: TaskRecordDao
) : ViewModel() {
    val sessionSnapshot = sessionManager.snapshot
    val captureState = ScreenCaptureService.state
    val defaultProvider: StateFlow<String> = credentialStore.defaultProviderFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "gemini-live")
    val recentTasks: StateFlow<List<TaskRecordEntity>> = taskRecordDao.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun interruptSession() {
        viewModelScope.launch { sessionManager.interrupt() }
    }

    fun stopSession() {
        viewModelScope.launch { sessionManager.stopSession() }
    }
}

@Composable
fun HomeScreen(
    onStartLive: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val snapshot by viewModel.sessionSnapshot.collectAsState()
    val capture by viewModel.captureState.collectAsState()
    val providerId by viewModel.defaultProvider.collectAsState()
    val tasks by viewModel.recentTasks.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "${snapshot.state.name} · $providerId",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onOpenSettings) {
                    Text(stringResource(R.string.settings))
                }
            }
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (capture.isActive) {
                            stringResource(R.string.screen_sharing_active)
                        } else {
                            stringResource(R.string.screen_sharing_inactive)
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onStartLive, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.start_live_session))
                        }
                        OutlinedButton(onClick = onStartLive) {
                            Text(stringResource(R.string.voice_interaction))
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.recent_tasks),
                style = MaterialTheme.typography.titleMedium
            )
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
        }

        if (tasks.isEmpty()) {
            item {
                Text(
                    text = "No saved sessions yet. Start a live session to record task history locally in Room.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(text = task.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "${task.providerId} · ${task.finalState}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
            }
        }
    }
}
