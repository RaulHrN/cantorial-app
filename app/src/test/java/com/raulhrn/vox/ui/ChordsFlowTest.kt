package com.raulhrn.vox.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.raulhrn.vox.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The chord calculator as a person uses it: taps on the neck and reads the name. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ChordsFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun openCalculator() {
        rule.onNodeWithText("Acordes").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Calculadora").performClick()
        rule.waitForIdle()
    }

    private fun press(string: Int, fret: Int) {
        rule.onNodeWithContentDescription("Corda $string, casa $fret").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test
    fun namesTheChordWhileItIsDrawn() {
        press(5, 3)
        press(4, 2)
        press(2, 1)
        // The 6th string still sounds open.
        rule.onNodeWithText("C/E").assertExists()
        rule.onNodeWithContentDescription("Corda 6: solta").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("C").assertExists()
        rule.onNodeWithText("x32010").assertExists()

        // Lifting the finger of the 2nd string leaves the open B: C7M.
        press(2, 1)
        rule.onNodeWithText("C7M").assertExists()
    }

    @Test
    fun reachesTheHighFretsAndClears() {
        press(1, 15)
        rule.onNodeWithContentDescription("Corda 1: casa 15").assertExists()
        rule.onNodeWithContentDescription("Limpar o braço").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("000000").assertExists()
    }

    @Test
    fun listeningAsksForTheMicrophone() {
        rule.onNodeWithText("Reconhecer").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Preciso ouvir o instrumento").assertExists()
    }
}
