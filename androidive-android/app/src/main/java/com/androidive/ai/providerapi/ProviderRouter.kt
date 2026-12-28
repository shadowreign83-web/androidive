package com.androidive.ai.providerapi

import com.androidive.core.common.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class ProviderRoutingState(
    val selectedProviderId: String = "gemini-live",
    val selectedModelId: String = "gemini-2.0-flash-exp",
    val fallbackProviderIds: List<String> = emptyList(),
    val lastFallbackReason: String? = null,
    val lastSelectionError: String? = null
)

/**
 * Coordinates provider selection, capability validation, and explicit safe fallback.
 *
 * Safety invariant:
 * - Never silently switches providers while an agent action is actively executing.
 * - Always validates requested capabilities before selecting or falling back.
 */
@Singleton
class ProviderRouter @Inject constructor(
    private val registry: ProviderCapabilityRegistry,
    private val providers: Map<String, @JvmSuppressWildcards AIProvider>
) {
    private val _state = MutableStateFlow(ProviderRoutingState())
    val state: StateFlow<ProviderRoutingState> = _state.asStateFlow()

    fun selectProvider(
        providerId: String,
        modelId: String? = null,
        requirements: ProviderRequirements = ProviderRequirements(),
        isActionInProgress: Boolean = false
    ): AppResult<AIProvider> {
        if (isActionInProgress) {
            val msg = "Cannot switch providers while an agent action is executing."
            _state.value = _state.value.copy(lastSelectionError = msg)
            return AppResult.Error(msg)
        }
        val provider = providers[providerId] ?: run {
            val msg = "Provider '$providerId' is not registered."
            _state.value = _state.value.copy(lastSelectionError = msg)
            return AppResult.Error(msg)
        }
        val descriptor = registry.descriptorFor(providerId) ?: run {
            val msg = "No capability descriptor found for provider '$providerId'."
            _state.value = _state.value.copy(lastSelectionError = msg)
            return AppResult.Error(msg)
        }
        val resolvedModel = modelId?.takeIf { it.isNotBlank() } ?: descriptor.models.first().modelId
        val caps = registry.capabilitiesFor(providerId, resolvedModel) ?: provider.capabilities
        val missing = registry.validateRequirements(caps, requirements)
        if (missing.isNotEmpty()) {
            val msg = "${descriptor.displayName} ($resolvedModel) lacks required capabilities: ${missing.joinToString(", ")}."
            _state.value = _state.value.copy(lastSelectionError = msg)
            return AppResult.Error(msg)
        }

        _state.value = _state.value.copy(
            selectedProviderId = providerId,
            selectedModelId = resolvedModel,
            lastSelectionError = null
        )
        return AppResult.Success(provider)
    }

    fun configureFallbackOrder(providerIds: List<String>) {
        _state.value = _state.value.copy(
            fallbackProviderIds = providerIds.distinct().filter { providers.containsKey(it) }
        )
    }

    /**
     * Resolves an explicit fallback provider after a disconnect/failure.
     * Refuses silent fallback if an action is actively executing.
     */
    fun resolveFallback(
        failedProviderId: String,
        reason: String,
        requirements: ProviderRequirements = ProviderRequirements(),
        isActionInProgress: Boolean = false
    ): AppResult<Pair<String, AIProvider>> {
        if (isActionInProgress) {
            return AppResult.Error("Fallback blocked while an agent action is executing. Pause or take over first.")
        }
        val candidates = _state.value.fallbackProviderIds.filter { it != failedProviderId }
        for (candidateId in candidates) {
            val provider = providers[candidateId] ?: continue
            val descriptor = registry.descriptorFor(candidateId) ?: continue
            val defaultModel = descriptor.models.first()
            val missing = registry.validateRequirements(defaultModel, requirements)
            if (missing.isEmpty()) {
                _state.value = _state.value.copy(
                    selectedProviderId = candidateId,
                    selectedModelId = defaultModel.modelId,
                    lastFallbackReason = "Switched from $failedProviderId to $candidateId: $reason",
                    lastSelectionError = null
                )
                return AppResult.Success(candidateId to provider)
            }
        }
        return AppResult.Error("No compatible fallback provider available for current requirements.")
    }
}
