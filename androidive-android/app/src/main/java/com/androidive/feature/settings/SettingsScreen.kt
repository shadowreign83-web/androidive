package com.androidive.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.androidive.R
import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ProviderCapabilityRegistry
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.core.common.AppLanguage
import com.androidive.core.common.AppLocaleManager
import com.androidive.core.common.AppResult
import com.androidive.core.security.DirectKeyCredentialStore
import com.androidive.diagnostics.StructuredLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val registry: ProviderCapabilityRegistry,
    private val credentialStore: DirectKeyCredentialStore,
    private val localeManager: AppLocaleManager,
    private val providers: Map<String, @JvmSuppressWildcards AIProvider>,
    private val logger: StructuredLogger
) : ViewModel() {

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val defaultProvider = credentialStore.defaultProviderFlow()

    fun saveKey(providerId: String, rawKey: String) {
        if (rawKey.isBlank()) return
        viewModelScope.launch {
            logger.registerSecretForRedaction(rawKey)
            credentialStore.saveApiKey(providerId, rawKey)
            _statusMessage.value = "Saved encrypted API key for $providerId via Android Keystore."
        }
    }

    fun deleteKey(providerId: String) {
        viewModelScope.launch {
            credentialStore.deleteApiKey(providerId)
            _statusMessage.value = "Deleted local API key for $providerId."
        }
    }

    fun setDefaultProvider(providerId: String) {
        viewModelScope.launch {
            credentialStore.setDefaultProvider(providerId)
            _statusMessage.value = "Default provider set to $providerId."
        }
    }

    fun saveCustomEndpoint(providerId: String, endpoint: String) {
        viewModelScope.launch {
            credentialStore.saveCustomEndpoint(providerId, endpoint)
            _statusMessage.value = "Updated custom endpoint."
        }
    }

    fun testProvider(providerId: String, modelId: String, endpoint: String) {
        viewModelScope.launch {
            val provider = providers[providerId]
            if (provider == null) {
                _statusMessage.value = "Provider $providerId not bound."
                return@launch
            }
            val key = credentialStore.getApiKey(providerId)
            val result = provider.testConnectivity(
                ProviderConfig(
                    providerId = providerId,
                    modelId = modelId,
                    apiKey = key,
                    customEndpoint = endpoint.takeIf { it.isNotBlank() }
                )
            )
            _statusMessage.value = when (result) {
                is AppResult.Success -> result.value
                is AppResult.Error -> "Error: ${result.message}"
            }
        }
    }

    fun setLanguage(language: AppLanguage) {
        localeManager.applyLanguage(language)
    }
}

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val defaultProvider by viewModel.defaultProvider.collectAsState(initial = "gemini-live")
    val status by viewModel.statusMessage.collectAsState()
    var apiKeyInput by remember { mutableStateOf("") }
    var endpointInput by remember { mutableStateOf("") }

    val selectedDescriptor = viewModel.registry.descriptorFor(defaultProvider)
        ?: viewModel.registry.descriptors.first()
    val selectedModel = selectedDescriptor.models.first()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall)

        Text("Default provider", style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            viewModel.registry.descriptors.forEach { descriptor ->
                val isSelected = descriptor.providerId == defaultProvider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(descriptor.displayName, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            descriptor.models.first().notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isSelected) {
                        Button(onClick = { viewModel.setDefaultProvider(descriptor.providerId) }) {
                            Text("Selected")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.setDefaultProvider(descriptor.providerId) }) {
                            Text("Use")
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        Text(stringResource(R.string.api_keys), style = MaterialTheme.typography.titleMedium)
        Text(
            "Stored locally using Android Keystore AES-256-GCM encryption. Direct client-side keys can still be extracted from a compromised device; use a backend with short-lived session tokens for production distribution.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = { Text("API key for ${selectedDescriptor.displayName}") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = endpointInput,
            onValueChange = { endpointInput = it },
            label = { Text("Optional custom endpoint (https:// or wss://)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                viewModel.saveKey(selectedDescriptor.providerId, apiKeyInput)
                viewModel.saveCustomEndpoint(selectedDescriptor.providerId, endpointInput)
                apiKeyInput = ""
            }) { Text("Save") }
            OutlinedButton(onClick = {
                viewModel.testProvider(selectedDescriptor.providerId, selectedModel.modelId, endpointInput)
            }) { Text(stringResource(R.string.test_connection)) }
            OutlinedButton(onClick = { viewModel.deleteKey(selectedDescriptor.providerId) }) {
                Text("Delete")
            }
        }

        status?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        HorizontalDivider()

        Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) }) {
                Text("English (LTR)")
            }
            OutlinedButton(onClick = { viewModel.setLanguage(AppLanguage.ARABIC) }) {
                Text("العربية (RTL)")
            }
        }
    }
}
