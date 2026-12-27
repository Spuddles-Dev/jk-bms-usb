package com.horse.jk_bms.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.protocol.ConfigFieldValidator
import com.horse.jk_bms.protocol.ConfigSchema
import com.horse.jk_bms.repository.BmsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConfigReview(val baseline: BmsConfig, val desired: BmsConfig, val changes: List<String>)

data class SettingsState(
    val config: BmsConfig? = null,
    val inputs: Map<String, String> = emptyMap(),
    val dirtyFields: Set<String> = emptySet(),
    val conflicts: Set<String> = emptySet(),
    val review: ConfigReview? = null,
    val isWriting: Boolean = false,
    val writeSuccess: Boolean? = null,
    val error: String? = null,
) {
    val editConfig: BmsConfig?
        get() = config?.let { original ->
            ConfigSchema.fields.fold(original) { draft, field ->
                field.parse(inputs[field.name].orEmpty())?.let { field.withRaw(draft, it) } ?: draft
            }
        }

    val hasUnsavedChanges: Boolean get() = dirtyFields.isNotEmpty()

    val invalidFields: Set<String>
        get() {
            val draft = editConfig ?: return emptySet()
            return ConfigFieldValidator.validateAll(draft).filterValues { !it }.keys +
                ConfigSchema.fields.filter { it.parse(inputs[it.name].orEmpty()) == null }.map { it.name }
        }

    val isValid: Boolean get() = config != null && invalidFields.isEmpty() && conflicts.isEmpty()
}

@HiltViewModel
class SettingsViewModel @Inject constructor(private val repository: BmsRepository) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()
    private var generation = 0L

    init {
        viewModelScope.launch {
            repository.config.collect { incoming ->
                if (incoming == null) {
                    generation++
                    _state.value = SettingsState()
                } else {
                    val cfg = ConfigSchema.snapshot(incoming)
                    val old = _state.value
                    val inputs = ConfigSchema.fields.associate { field ->
                        field.name to if (field.name in old.dirtyFields) old.inputs.getValue(field.name)
                            else field.text(cfg)
                    }
                    val dirty = ConfigSchema.fields.filter { it.parse(inputs.getValue(it.name)) != it.raw(cfg) }
                        .map { it.name }.toSet()
                    val conflicts = old.conflicts + ConfigSchema.fields.filter { field ->
                        field.name in dirty && old.config != null && field.name in old.dirtyFields &&
                            field.raw(old.config) != field.raw(cfg)
                    }.map { it.name }
                    val changed = old.config == null || ConfigSchema.differences(old.config, cfg).isNotEmpty() ||
                        !old.config.enableFlags.contentEquals(cfg.enableFlags)
                    _state.value = old.copy(
                        config = cfg, inputs = inputs, dirtyFields = dirty, conflicts = conflicts.intersect(dirty),
                        review = if (changed && !old.isWriting) null else old.review,
                    )
                }
            }
        }
    }

    fun updateInput(name: String, text: String) {
        val old = _state.value
        if (old.isWriting) return
        val cfg = old.config ?: return
        val field = ConfigSchema.byName.getValue(name)
        val dirty = if (field.parse(text) == field.raw(cfg)) old.dirtyFields - name else old.dirtyFields + name
        _state.value = old.copy(
            inputs = old.inputs + (name to text), dirtyFields = dirty, conflicts = old.conflicts - name,
            review = null, writeSuccess = null, error = null,
        )
    }

    fun resetEdits() {
        val old = _state.value
        if (old.isWriting) return
        val cfg = old.config ?: return
        _state.value = SettingsState(config = cfg, inputs = ConfigSchema.fields.associate { it.name to it.text(cfg) })
    }

    fun prepareWrite() {
        val old = _state.value
        if (old.isWriting || !old.isValid || !old.hasUnsavedChanges) return
        val desired = ConfigSchema.snapshot(old.editConfig ?: return)
        val baseline = ConfigSchema.snapshot(old.config ?: return)
        val changes = ConfigSchema.fields.filter { it.name in old.dirtyFields }.map {
            "${it.label}: ${it.text(baseline)} → ${it.text(desired)} ${it.unit}".trim()
        }
        _state.value = old.copy(review = ConfigReview(baseline, desired, changes))
    }

    fun dismissReview() {
        if (!_state.value.isWriting) _state.value = _state.value.copy(review = null)
    }

    fun writeConfig() {
        val old = _state.value
        val review = old.review ?: return
        if (old.isWriting || !old.isValid) return
        val writingGeneration = generation
        _state.value = old.copy(isWriting = true, writeSuccess = null, error = null)
        viewModelScope.launch {
            try {
                val result = repository.writeConfig(review.desired, review.baseline)
                if (generation == writingGeneration) {
                    _state.value = _state.value.copy(
                        writeSuccess = result.isSuccess, error = result.exceptionOrNull()?.message,
                    )
                }
            } catch (error: CancellationException) {
                if (!currentCoroutineContext().isActive) throw error
                if (generation == writingGeneration) {
                    _state.value = _state.value.copy(
                        writeSuccess = false, error = "USB connection ended; write unverified. Refresh before retrying.",
                    )
                }
            } finally {
                if (generation == writingGeneration) _state.value = _state.value.copy(isWriting = false, review = null)
            }
        }
    }
}
