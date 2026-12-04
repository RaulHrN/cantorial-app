package com.raulhrn.vox.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raulhrn.vox.core.Chords
import com.raulhrn.vox.core.Cifra
import com.raulhrn.vox.core.CifraImport
import com.raulhrn.vox.data.CifraStore
import com.raulhrn.vox.data.IncomingImport
import com.raulhrn.vox.ui.Header
import com.raulhrn.vox.ui.IconBtn
import com.raulhrn.vox.ui.Nav
import com.raulhrn.vox.ui.Panel
import com.raulhrn.vox.ui.Route
import com.raulhrn.vox.ui.ScreenPadding
import com.raulhrn.vox.ui.Section
import com.raulhrn.vox.ui.Stepper
import com.raulhrn.vox.ui.Vox
import com.raulhrn.vox.ui.VoxButton
import com.raulhrn.vox.ui.VoxIcons
import com.raulhrn.vox.ui.VoxType
import com.raulhrn.vox.ui.fieldColors
import java.util.UUID

/**
 * Imports chord sheets from files (.txt and ChordPro), from pasted text or from a share. Each
 * sheet found can be checked and completed before saving; only the lyrics and the artist are
 * required.
 */
@Composable
fun CifraImportScreen(nav: Nav, sharedText: String?, sharedName: String?) {
    val c = Vox.colors
    val context = LocalContext.current
    val drafts = remember { mutableStateListOf<CifraImport.Draft>() }
    var pasting by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    fun add(text: String, name: String?) {
        val found = CifraImport.parse(text, name)
        if (found.isEmpty()) {
            message = "Não encontrei uma cifra" + (name?.let { " em \"$it\"" } ?: " no texto") + "."
        } else {
            drafts.addAll(found)
            message = null
        }
    }

    LaunchedEffect(sharedText) {
        if (sharedText != null && drafts.isEmpty()) add(sharedText, sharedName)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val unreadable = ArrayList<String>()
        for (uri in uris) {
            val file = IncomingImport.read(context, uri)
            if (file == null) unreadable.add(uri.lastPathSegment ?: "arquivo") else add(file.text, file.name)
        }
        if (unreadable.isNotEmpty()) message = "Não consegui ler: " + unreadable.joinToString(", ")
    }

    fun save() {
        val now = System.currentTimeMillis()
        val list = drafts.mapIndexed { i, d ->
            Cifra(
                id = UUID.randomUUID().toString(),
                title = d.title.trim().ifBlank { "Sem título" },
                artist = d.artist.trim(),
                text = d.text,
                createdAt = now - i,
                capo = d.capo,
            )
        }
        CifraStore.addAll(list)
        if (list.size == 1) nav.replace(Route.CifraView(list[0].id)) else nav.pop()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = ScreenPadding)) {
        Header("Importar cifras", onBack = { nav.pop() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                "Arquivos de texto (.txt) com os acordes acima da letra, como nos sites de cifras, ou arquivos ChordPro " +
                    "(.cho, .chopro, .pro). Linhas como \"Título:\", \"Artista:\", \"Capotraste: 2ª casa\" e \"Tom: G\" " +
                    "são reconhecidas. Também dá para compartilhar uma cifra de outro app com o Cantorial.",
                style = VoxType.small,
                color = c.muted,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VoxButton(
                    "Escolher arquivos",
                    { picker.launch(arrayOf("text/*", "application/octet-stream", "application/x-chordpro")) },
                    Modifier.weight(1f),
                    icon = VoxIcons.File,
                    primary = drafts.isEmpty(),
                )
                VoxButton("Colar texto", { pasting = !pasting }, Modifier.weight(1f), primary = false)
            }
            if (pasting) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    label = { Text("Cole aqui a cifra") },
                    minLines = 8,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                VoxButton(
                    "Ler o texto",
                    {
                        add(pasted, null)
                        if (message == null) {
                            pasted = ""
                            pasting = false
                        }
                    },
                    Modifier.fillMaxWidth(),
                    enabled = pasted.isNotBlank(),
                )
            }
            message?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = VoxType.small, color = c.bad)
            }
            if (drafts.isNotEmpty()) Section(if (drafts.size == 1) "Cifra encontrada" else "${drafts.size} cifras encontradas")
            drafts.forEachIndexed { i, d ->
                DraftCard(
                    draft = d,
                    onChange = { drafts[i] = it },
                    onRemove = { drafts.removeAt(i) },
                )
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
        val waiting = drafts.count { !it.ready }
        if (drafts.isNotEmpty() && waiting > 0) {
            Text(
                if (waiting == 1) "Complete a cifra marcada para importar." else "Complete as $waiting cifras marcadas para importar.",
                style = VoxType.small,
                color = c.bad,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        VoxButton(
            if (drafts.size <= 1) "Importar cifra" else "Importar ${drafts.size} cifras",
            { save() },
            Modifier.fillMaxWidth(),
            icon = VoxIcons.Import,
            enabled = drafts.isNotEmpty() && waiting == 0,
        )
        Spacer(Modifier.height(12.dp))
    }
}

/** One imported sheet: title, artist and capo can be completed; a preview shows the start. */
@Composable
private fun DraftCard(draft: CifraImport.Draft, onChange: (CifraImport.Draft) -> Unit, onRemove: () -> Unit) {
    val c = Vox.colors
    val key = remember(draft.text) { Chords.keyOf(draft.text) }
    val chords = remember(draft.text) { Chords.chords(draft.text).size }
    val lines = remember(draft.text) { draft.text.lines() }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(
                    key?.let { "Tom ${Chords.keyName(it)}" },
                    if (chords == 0) "sem acordes" else "$chords acordes",
                    "${lines.size} linhas",
                ).joinToString(" · "),
                style = VoxType.small,
                color = c.muted,
                modifier = Modifier.weight(1f),
            )
            IconBtn(VoxIcons.Close, "Descartar", onRemove, tint = c.muted)
        }
        OutlinedTextField(
            value = draft.title,
            onValueChange = { onChange(draft.copy(title = it)) },
            label = { Text("Título (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = draft.artist,
            onValueChange = { onChange(draft.copy(artist = it)) },
            label = { Text("Artista *") },
            singleLine = true,
            isError = draft.artist.isBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors(),
        )
        Stepper(
            "Capotraste",
            if (draft.capo == 0) "Sem" else "${draft.capo}ª casa",
            { onChange(draft.copy(capo = (draft.capo - 1).coerceAtLeast(0))) },
            { onChange(draft.copy(capo = (draft.capo + 1).coerceAtMost(12))) },
        )
        Text(
            lines.take(8).joinToString("\n") + if (lines.size > 8) "\n…" else "",
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp),
            color = c.text,
            maxLines = 9,
            softWrap = false,
            modifier = Modifier.padding(top = 6.dp),
        )
        val problems = draft.problems
        if (problems.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(problems.joinToString(" · "), style = VoxType.label, color = c.bad)
        }
    }
}
