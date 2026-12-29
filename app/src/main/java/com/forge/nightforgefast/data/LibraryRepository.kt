package com.forge.nightforgefast.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.forge.nightforgefast.data.model.Book
import com.forge.nightforgefast.data.model.Chapter
import com.forge.nightforgefast.data.parser.EpubParser
import com.forge.nightforgefast.data.parser.TxtParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class LibraryRepository(
    private val context: Context,
    /**
     * The voice new imports start on, and the one stock-voice books adopt when
     * the user changes the default in Settings. Defaults to the stock English
     * voice so existing callers/tests of `LibraryRepository(context)` keep
     * working; AppContainer wires this to `settings.defaultVoice`.
     */
    private val defaultVoiceProvider: () -> String = { STOCK_VOICE },
) {

    @PublishedApi internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val root: File get() = File(context.filesDir, "library").apply { mkdirs() }

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books.asStateFlow()

    init { reload() }

    @Synchronized
    fun reload() {
        val defaultVoice = defaultVoiceProvider().ifBlank { STOCK_VOICE }
        _books.value = root.listFiles { f -> f.isDirectory }
            ?.mapNotNull { dir ->
                runCatching {
                    json.decodeFromString<Book>(File(dir, "book.json").readText())
                }.getOrNull()
            }
            ?.map { book ->
                // A book still on the stock English voice has never had a voice
                // chosen for it: let it follow the default picked in Settings.
                // Books on any other voice are explicit choices and stay put.
                if (shouldAdoptDefaultVoice(book.voice, defaultVoice, book.voiceExplicit)) {
                    book.voice = defaultVoice
                    runCatching {
                        val dir = dirFor(book.id).apply { mkdirs() }
                        File(dir, "book.json").writeText(json.encodeToString(Book.serializer(), book))
                    }
                }
                book
            }
            ?.sortedByDescending { it.importedAtEpochMs }
            ?: emptyList()
    }

    /**
     * Settings default changed to [voice]: books still on the stock English
     * voice adopt it immediately (so their pages show it on next open), while
     * books with an explicit voice are left alone. [skipBookId] protects a book
     * that is forging right now - its run already snapshotted the old voice, so
     * changing it mid-render would make the label disagree with the audio.
     * Returns how many books were updated.
     */
    @Synchronized
    fun adoptDefaultVoice(voice: String, skipBookId: String? = null): Int {
        if (voice.isBlank() || voice == STOCK_VOICE) return 0
        var changed = 0
        _books.value.toList().forEach { book ->
            if (book.id != skipBookId && !book.voiceExplicit && book.voice == STOCK_VOICE) {
                book.voice = voice
                save(book)
                changed++
            }
        }
        return changed
    }

    /**
     * Settings "Apply to all books": set every existing book's voice to
     * [voice], overriding per-book choices. Any per-book pin is cleared so the
     * books count as "using the default" again. [skipBookId] protects a book
     * that is forging right now (see [adoptDefaultVoice]). Returns how many
     * books were updated.
     */
    @Synchronized
    fun applyVoiceToAll(voice: String, skipBookId: String? = null): Int {
        if (voice.isBlank()) return 0
        var changed = 0
        _books.value.toList().forEach { book ->
            if (book.id != skipBookId && (book.voice != voice || book.voiceExplicit)) {
                book.voice = voice
                book.voiceExplicit = false
                save(book)
                changed++
            }
        }
        return changed
    }

    fun book(id: String?): Book? = _books.value.firstOrNull { it.id == id }

    fun dirFor(bookId: String): File = File(root, bookId)

    fun audioDir(bookId: String): File = File(dirFor(bookId), "audio")

    /**
     * Removes the book entirely: source file, rendered chapters, and database
     * record. A tombstone marker blocks any late writes from a worker that is
     * still tearing down; call [deleteBook] again after ~2 s to sweep anything
     * the dying worker managed to recreate.
     */
    @Synchronized
    fun deleteBook(bookId: String) {
        runCatching { tombstoneFile(bookId).createNewFile() }
        dirFor(bookId).deleteRecursively()
        reload()
    }

    private fun tombstoneFile(bookId: String): File = File(root, ".$bookId.deleted")

    @Synchronized
    fun save(book: Book) {
        // A book pending deletion must never be resurrected by a dying worker's
        // final progress write.
        if (tombstoneFile(book.id).exists()) return
        val dir = dirFor(book.id).apply { mkdirs() }
        File(dir, "book.json").writeText(json.encodeToString(Book.serializer(), book))
        _books.value = _books.value.toList() // poke observers
    }

    sealed interface ImportResult {
        data class Success(val book: Book) : ImportResult
        data class Error(val message: String) : ImportResult
    }

    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        try {
            val cr = context.contentResolver
            val display_name = queryDisplayName(uri) ?: ""

            val id = UUID.randomUUID().toString().take(8)
            val dir = dirFor(id).apply { mkdirs() }
            val download = File(dir, "download")
            cr.openInputStream(uri)!!.use { input ->
                download.outputStream().use { input.copyTo(it) }
            }

            // Trust content over filenames: SAF display names are unreliable
            // (null, missing extensions, wrong extensions all happen).
            val head = download.inputStream().use { input ->
                val buf = ByteArray(4); val n = input.read(buf); buf.copyOf(n)
            }
            val looksEpub = head.size >= 2 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() // "PK" zip magic
            val looksPdf = head.size >= 4 && head[0] == '%'.code.toByte() &&
                head[1] == 'P'.code.toByte() && head[2] == 'D'.code.toByte() && head[3] == 'F'.code.toByte()
            val nameExt = display_name.substringAfterLast('.', "").lowercase()
            val ext = when (nameExt) {
                "epub" -> "epub"
                "txt", "text" -> "txt"
                "md", "markdown", "mdown", "mkd" -> "md"
                "pdf" -> "pdf"
                else -> when {
                    looksEpub -> "epub"
                    looksPdf -> "pdf"
                    else -> "txt"
                }
            }
            val sourceFile = File(dir, "source.$ext")
            if (!download.renameTo(sourceFile)) {
                download.copyTo(sourceFile, overwrite = true)
                download.delete()
            }

            val parsed = when (ext) {
                "epub" -> EpubParser.parse(sourceFile.inputStream())
                "pdf" -> com.forge.nightforgefast.data.parser.PdfParser.parse(sourceFile)
                "md" -> com.forge.nightforgefast.data.parser.MarkdownParser.parse(sourceFile)
                else -> TxtParser.parse(sourceFile)
            }

            val book = Book(
                id = id,
                title = parsed.title
                    ?: display_name.substringBeforeLast('.').ifBlank { "Untitled" },
                author = parsed.author ?: "",
                sourceFileName = sourceFile.name,
                importedAtEpochMs = System.currentTimeMillis(),
                chapters = parsed.chapters.mapIndexed { i, ch ->
                    Chapter(index = i, title = ch.title, text = ch.text)
                },
                voice = defaultVoiceProvider().ifBlank { STOCK_VOICE },
            )
            save(book)
            reload()
            ImportResult.Success(book)
        } catch (t: Throwable) {
            ImportResult.Error(t.message ?: t.javaClass.simpleName)
        }
    }

    @Synchronized
    fun delete(book: Book) {
        dirFor(book.id).deleteRecursively()
        reload()
    }

    private fun queryDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    companion object {
        /** Stock English voice every book starts on; the Settings default replaces it. */
        const val STOCK_VOICE = "af_heart"

        /**
         * True when a book's current voice is still the stock English default
         * and should follow the user's default picked in Settings. A book on any
         * other voice is an explicit choice and is left alone, and so is a book
         * whose voice was picked on its own page ([explicit] = true) even if it
         * happens to be `af_heart`. Pure so the rule can be unit-tested without
         * Android.
         */
        fun shouldAdoptDefaultVoice(
            currentVoice: String,
            defaultVoice: String,
            explicit: Boolean = false,
        ): Boolean = !explicit && currentVoice == STOCK_VOICE &&
            defaultVoice.isNotBlank() && defaultVoice != STOCK_VOICE
    }
}
