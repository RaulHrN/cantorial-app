package com.raulhrn.vox.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.mutableStateOf
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Text shared with the app or opened with it, waiting to go to the chord sheet import. */
object IncomingImport {
    class Shared(val text: String, val name: String?)

    val pending = mutableStateOf<Shared?>(null)

    /** Largest file read, far above any chord sheet. */
    private const val MAX_BYTES = 1 shl 20

    /** Picks up text from a share (ACTION_SEND) or an opened file (ACTION_VIEW). */
    fun handle(context: Context, intent: Intent?) {
        intent ?: return
        val shared = when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val stream = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                when {
                    !text.isNullOrBlank() -> Shared(text, intent.getStringExtra(Intent.EXTRA_SUBJECT))
                    stream != null -> read(context, stream)
                    else -> null
                }
            }
            Intent.ACTION_VIEW -> intent.data?.let { read(context, it) }
            else -> null
        }
        if (shared != null && shared.text.isNotBlank()) pending.value = shared
    }

    /** Reads a text file the user picked or shared; null if it cannot be read. */
    fun read(context: Context, uri: Uri): Shared? = try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(MAX_BYTES)
            var n = 0
            while (n < buf.size) {
                val r = input.read(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            buf.copyOf(n)
        }
        bytes?.let { Shared(decode(it), displayName(context, uri)) }
    } catch (_: Exception) {
        null
    }

    /** UTF-8 when the bytes are valid UTF-8, otherwise Windows-1252 (old Brazilian .txt files). */
    fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    } ?: uri.lastPathSegment
}
