package dev.brick.opensung.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * "Open PDF, save as note".
 *
 * Each PDF page is rendered once by the framework's own PdfRenderer and stored in the
 * note, so the note keeps working if the original file is moved or deleted, and stays
 * writable on top (the rendered page becomes the page background and ink goes over it).
 */
object PdfImport {

    /** Rendering every page of a 500-page document would fill the tablet; 60 is plenty. */
    const val MAX_PAGES = 60

    data class Imported(val note: Note, val skipped: Int)

    fun import(context: Context, uri: Uri, displayName: String?): Imported? {
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
            renderer = PdfRenderer(descriptor)
            val pages = ArrayList<Page>()
            val count = minOf(renderer.pageCount, MAX_PAGES)
            for (index in 0 until count) {
                renderer.openPage(index).use { page ->
                    val bitmap = Bitmap.createBitmap(
                        RENDER_WIDTH,
                        (RENDER_WIDTH * page.height / page.width.toFloat()).toInt()
                            .coerceAtLeast(1),
                        Bitmap.Config.ARGB_8888,
                    )
                    // PdfRenderer draws text as transparent holes unless the canvas is
                    // filled white first, which is the classic "blank white PDF" bug
                    android.graphics.Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pages.add(Page(background = NoteStore.encode(bitmap, 74)))
                    bitmap.recycle()
                }
            }
            if (pages.isEmpty()) return null
            val now = System.currentTimeMillis()
            val thumb = thumbOf(pages.first().background)
            Imported(
                note = Note(
                    id = "p" + now.toString(36) + (0..9999).random(),
                    title = displayName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                        ?: "PDF",
                    created = now,
                    modified = now,
                    pages = pages,
                    thumb = thumb,
                ),
                skipped = renderer.pageCount - count,
            )
        } catch (t: Throwable) {
            null
        } finally {
            try {
                renderer?.close()
            } catch (t: Throwable) {
            }
            try {
                descriptor?.close()
            } catch (t: Throwable) {
            }
        }
    }

    /** A small JPEG of page one for the note list. */
    fun thumbOf(background: String?): String? {
        val bitmap = NoteStore.decode(background) ?: return null
        val width = 320
        val height = (width * bitmap.height / bitmap.width.toFloat()).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val encoded = NoteStore.encode(scaled, 60)
        if (scaled !== bitmap) scaled.recycle()
        return encoded
    }

    private const val RENDER_WIDTH = 1080
}
