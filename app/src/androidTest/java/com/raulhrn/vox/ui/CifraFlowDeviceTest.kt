package com.raulhrn.vox.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.raulhrn.vox.MainActivity
import com.raulhrn.vox.data.CifraStore
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Adding chord sheets on a real device or emulator: by hand and by pasting an arrangement. */
@RunWith(AndroidJUnit4::class)
class CifraFlowDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun openCifras() {
        rule.waitUntil(5_000) { CifraStore.loaded.value }
        rule.onAllNodesWithText("Cifras")[0].performClick()
        rule.waitForIdle()
    }

    @Test
    fun writesAnArrangementByHand() {
        rule.onNodeWithContentDescription("Adicionar cifra").performClick()
        rule.onNodeWithText("Nome da música (opcional)").performTextInput("Só Tu És Santo")
        rule.onNodeWithText("Artista *").performTextInput("MORADA")
        rule.onNodeWithText("Letra e acordes *").performTextInput("Tom: D\n\nIntro:\nD9 | G6(9)\n\nRefrão 2x:\nBm7(11)/F# | A4/E | G6(9)/D")
        rule.onNodeWithText("Salvar").assertIsEnabled().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("TOM").assertExists()
        assertTrue(CifraStore.cifras.any { it.title == "Só Tu És Santo" && it.artist == "MORADA" })
    }

    @Test
    fun importsAPastedArrangement() {
        rule.onNodeWithContentDescription("Importar cifras").performClick()
        rule.onNodeWithText("Colar texto").performClick()
        rule.onNodeWithText("Cole aqui a cifra").performTextInput(
            "Título: Meia Noite\nArtista: fhop music\nTom: Bm\n\nVerso:\nBm | G | Em\n\nRefrão:\nG | D | Em7 | G | A",
        )
        rule.onNodeWithText("Ler o texto").performScrollTo().performClick()
        rule.onNodeWithText("Importar cifra").assertIsEnabled().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("TOM").assertExists()
        assertTrue(CifraStore.cifras.any { it.title == "Meia Noite" })
    }
}
