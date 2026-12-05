package com.github.kusl.scribblepad

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Compose UI tests, run on the JVM by Robolectric. */
@RunWith(RobolectricTestRunner::class)
class PadTest {
    @get:Rule
    val compose = createComposeRule()

    private val strokes = mutableStateListOf<List<Offset>>()
    private val locationOn = mutableStateOf(false)
    private val saving = mutableStateOf(false)
    private var saves = 0
    private var savesTo = 0

    private fun show() = compose.setContent {
        Pad(
            strokes = strokes,
            layer = rememberGraphicsLayer(),
            locationOn = locationOn.value,
            saving = saving.value,
            onUndo = { strokes.removeLastOrNull() },
            onClear = { strokes.clear() },
            onToggleLocation = { locationOn.value = !locationOn.value },
            onSaveTo = { savesTo++ },
            onSave = { saves++ },
        )
    }

    @Test
    fun drawingAddsStrokesAndUndoRemovesThem() {
        show()
        compose.onNodeWithTag(PAPER_TAG).performTouchInput { swipe(Offset(10f, 10f), Offset(200f, 120f)) }
        compose.onNodeWithTag(PAPER_TAG).performTouchInput { swipe(Offset(30f, 200f), Offset(60f, 260f)) }
        compose.runOnIdle {
            assertEquals(2, strokes.size)
            assertTrue(strokes.all { it.size > 1 })
        }
        compose.onNodeWithText("Undo").performClick()
        compose.runOnIdle { assertEquals(1, strokes.size) }
        compose.onNodeWithText("Clear").performClick()
        compose.runOnIdle { assertTrue(strokes.isEmpty()) }
    }

    @Test
    fun locationToggleReportsItsState() {
        show()
        val location = compose.onNodeWithTag(LOCATION_TAG)
        location.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
        location.performClick()
        location.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
        compose.onNodeWithText("✓ Location").assertExists()
    }

    @Test
    fun saveButtonsCallBackAndLockWhileSaving() {
        show()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Save to…").performClick()
        compose.runOnIdle { assertEquals(1 to 1, saves to savesTo) }
        saving.value = true
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.onNodeWithText("Save to…").assertIsNotEnabled()
    }
}
