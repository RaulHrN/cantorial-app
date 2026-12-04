package com.raulhrn.vox.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.raulhrn.vox.MainActivity
import com.raulhrn.vox.data.CifraStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * The real app on the JVM: opens the Cifras tab and adds chord sheets the ways a person does,
 * by writing one, by picking files and by pasting text.
 */
@RunWith(AndroidJUnit4::class)
// A common phone screen, so the layout is the one people see.
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CifraFlowTest {
    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    /** When a step fails, the screen as it was goes to the test log. */
    @get:Rule(order = 2)
    val screenOnFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description?) {
            runCatching { println(rule.onRoot().printToString(maxDepth = 30)) }
        }
    }

    @Before
    fun openCifras() {
        rule.waitUntil(5_000) { CifraStore.loaded.value }
        rule.onAllNodesWithText("Cifras")[0].performClick()
        rule.waitForIdle()
    }

    @Test
    fun writesAChordSheetByHand() {
        rule.onNodeWithContentDescription("Adicionar cifra").performClick()
        rule.onNodeWithText("Nome da música (opcional)").performTextInput("Só Tu És Santo")
        rule.onNodeWithText("Artista *").performTextInput("MORADA")
        rule.onNodeWithText("Letra e acordes *").performTextInput("Tom: D\n\nIntro:\nD9 | G6(9)\n\nRefrão 2x:\nBm7(11)/F# | A4/E | G6(9)/D")
        rule.onNodeWithText("Salvar").assertIsEnabled().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Só Tu És Santo").assertExists()
        assertEquals("MORADA", CifraStore.cifras.first().artist)
    }

    @Test
    fun importsTheAcampFiles() {
        val files = File(javaClass.getResource("/cifras")!!.toURI()).listFiles()!!.sortedBy { it.name }
        rule.onNodeWithContentDescription("Importar cifras").performClick()
        rule.onNodeWithText("Escolher arquivos").performClick()
        rule.waitForIdle()

        val started = shadowOf(rule.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
        val uris = files.map { Uri.fromFile(it) }
        val data = Intent().apply {
            clipData = ClipData.newRawUri(null, uris[0]).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
        }
        shadowOf(rule.activity).receiveResult(started.intent, Activity.RESULT_OK, data)
        rule.waitForIdle()

        rule.onNodeWithText("${files.size} CIFRAS ENCONTRADAS").performScrollTo().assertExists()
        rule.onNodeWithText("Importar ${files.size} cifras").assertIsEnabled().performClick()
        rule.waitForIdle()

        val titles = CifraStore.cifras.map { it.title }
        for (t in listOf("Tudo é Teu (Take It All)", "Só Tu És Santo", "Canção Eterna", "Sublime")) {
            assertTrue("$t in $titles", t in titles)
        }
    }

    @Test
    fun importsPastedText() {
        rule.onNodeWithContentDescription("Importar cifras").performClick()
        rule.onNodeWithText("Colar texto").performClick()
        rule.onNodeWithText("Cole aqui a cifra").performTextInput(
            "Título: Meia Noite\nArtista: fhop music\nTom: Bm\n\nVerso:\nBm | G | Em\n\nRefrão:\nG | D | Em7 | G | A",
        )
        rule.onNodeWithText("Ler o texto").performScrollTo().performClick()
        rule.onNodeWithText("Importar cifra").assertIsEnabled().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Meia Noite").assertExists()
    }
}
