package com.horse.jk_bms.ui

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.test.platform.app.InstrumentationRegistry
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.protocol.ConfigSchema
import com.horse.jk_bms.ui.screen.settings.SettingsContent
import com.horse.jk_bms.viewmodel.ConfigReview
import com.horse.jk_bms.viewmodel.SettingsState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun initialState(): SettingsState {
        val cfg = ConfigSchema.fields.fold(BmsConfig()) { config, field ->
            field.withRaw(config, field.parse(field.min.toString())!!)
        }
        return SettingsState(
            config = cfg,
            inputs = ConfigSchema.fields.associate { it.name to it.text(cfg) } + ("volSmartSleep" to "3.300"),
            dirtyFields = setOf("volSmartSleep"),
        )
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.filesDir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    @Test
    fun testClearedFieldRemainsEmptyAndBlocksReview() {
        val state = mutableStateOf(initialState())
        compose.setContent {
            MaterialTheme {
                SettingsContent(state.value, {}, { name, input ->
                    state.value = state.value.copy(inputs = state.value.inputs + (name to input))
                }, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Review changes").assertIsEnabled()
        compose.onNodeWithText("Vol. Smart Sleep").performTextClearance()
        compose.onNodeWithText("Review changes").assertIsNotEnabled()
        compose.onNodeWithText("Vol. Smart Sleep").assertTextContains("")
        compose.runOnIdle { assertEquals("", state.value.inputs["volSmartSleep"]) }
        screenshot("settings-invalid-input")
    }

    @Test
    fun testConfirmationShowsWireValueAndDisablesDuplicateWrite() {
        val state = mutableStateOf(initialState())
        var writes = 0
        compose.setContent {
            MaterialTheme {
                SettingsContent(state.value, {}, { _, _ -> }, {}, {
                    state.value = state.value.copy(review = ConfigReview(
                        state.value.config!!, state.value.editConfig!!, listOf("Vol. Smart Sleep: 1.2 → 3.3 V"),
                    ))
                }, {}, {
                    writes++
                    state.value = state.value.copy(isWriting = true)
                })
            }
        }
        compose.onNodeWithText("Review changes").performClick()
        compose.onNodeWithText("Vol. Smart Sleep: 1.2 → 3.3 V").assertExists()
        screenshot("settings-confirmation")
        compose.onNodeWithText("Write and verify").performClick()
        compose.onNodeWithText("Verifying…").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, writes) }
    }
}
