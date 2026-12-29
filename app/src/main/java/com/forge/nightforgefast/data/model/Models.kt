package com.forge.nightforgefast.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class ChapterStatus { PENDING, RENDERING, DONE, FAILED }

@Serializable
data class Chapter(
    val index: Int,
    val title: String,
    val text: String,
    val charCount: Int = text.length,
    var audioFile: String? = null,
    var durationMs: Long = 0L,
    var status: ChapterStatus = ChapterStatus.PENDING,
)

@Serializable
data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val sourceFileName: String,
    val importedAtEpochMs: Long,
    val chapters: List<Chapter>,
    // The app offers nine voices across four languages (see ParadeeVoices):
    // five English voices - four from Paradee-8M-v1.3 plus the fast v2f_lite
    // voice - and Hindi/French/Spanish. Stored by name so a model update
    // cannot silently remap a book to a different speaker. "af_heart" is the
    // stock default: a book still on it follows the Settings default voice.
    var voice: String = "af_heart",
    // True once the user picked a voice on this book's own page. A pinned book
    // keeps its voice even when it is the stock "af_heart" - otherwise choosing
    // English on a book while the default is Hindi would be undone at the next
    // startup/default change. (Old book.json files lack it: default false.)
    var voiceExplicit: Boolean = false,
    var speed: Float = 1.0f,
    // Where live listening ("Listen now") left off, so it can continue later.
    var resumeChapter: Int = 0,
    var resumeCharOffset: Int = 0,
    var resumeMs: Long = 0L,
) {
    val doneCount: Int get() = chapters.count { it.status == ChapterStatus.DONE }
}
