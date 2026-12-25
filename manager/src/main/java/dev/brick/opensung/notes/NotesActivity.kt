package dev.brick.opensung.notes

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.brick.opensung.core.Store
import dev.brick.opensung.core.ThemeMode
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opensung Notes: its own launcher entry, its own task, sharing the module's APK.
 *
 * Shipping it inside the same package is deliberate - the module installs and updates
 * one APK, so a second APK would need a second install path, a second signature and a
 * second place to break. A second `MAIN`/`LAUNCHER` activity gives it its own icon and
 * its own window while keeping one thing to build and ship.
 */
class NotesActivity : ComponentActivity() {

    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    private var notes by mutableStateOf<List<Note>>(emptyList())
    private var open by mutableStateOf<Note?>(null)
    private var loading by mutableStateOf(true)

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importPdf(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpensungTheme(mode = themeMode) {
                if (open != null) {
                    NoteEditorScreen(
                        note = open!!,
                        onNoteChange = ::updateNote,
                        onBack = ::closeNote,
                        onImportPdf = { pickPdf.launch(arrayOf("application/pdf")) },
                        onDelete = ::deleteOpenNote,
                    )
                } else {
                    NoteListScreen(
                        notes = notes,
                        loading = loading,
                        onOpen = ::openNote,
                        onNew = ::newNote,
                        onImportPdf = { pickPdf.launch(arrayOf("application/pdf")) },
                        onBack = { finish() },
                    )
                }
            }
        }
        lifecycleScope.launch {
            themeMode = withContext(Dispatchers.IO) { Store.load(this@NotesActivity).themeMode }
            reload()
        }
    }

    private suspend fun reload() {
        val list = withContext(Dispatchers.IO) { NoteStore.list(this@NotesActivity) }
        notes = list
        loading = false
    }

    private fun openNote(note: Note) {
        lifecycleScope.launch {
            val full = withContext(Dispatchers.IO) { NoteStore.load(this@NotesActivity, note.id) }
            open = full ?: note
        }
    }

    private fun updateNote(note: Note) {
        open = note
        notes = (notes.filter { it.id != note.id } + note.copy(pages = emptyList()))
            .sortedByDescending { it.modified }
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { NoteStore.save(this@NotesActivity, note) }
        }
    }

    private fun newNote() {
        val note = NoteStore.newNote()
        updateNote(note)
        open = note
    }

    private fun closeNote() {
        open = null
        lifecycleScope.launch { reload() }
    }

    private fun deleteOpenNote() {
        val note = open ?: return
        open = null
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { NoteStore.delete(this@NotesActivity, note.id) }
            reload()
        }
    }

    private fun importPdf(uri: Uri) {
        lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) { displayName(uri) }
            val imported = withContext(Dispatchers.IO) {
                PdfImport.import(this@NotesActivity, uri, name)
            }
            if (imported == null) {
                toast("That PDF could not be read")
                return@launch
            }
            withContext(Dispatchers.IO) { NoteStore.save(this@NotesActivity, imported.note) }
            open = imported.note
            notes = (notes + imported.note.copy(pages = emptyList())).sortedByDescending { it.modified }
            if (imported.skipped > 0) {
                toast("Imported ${imported.note.pages.size} pages (${imported.skipped} left out)")
            }
        }
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    } catch (t: Throwable) {
        null
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
