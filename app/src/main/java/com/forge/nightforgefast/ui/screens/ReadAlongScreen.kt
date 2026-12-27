package com.forge.nightforgefast.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.forge.nightforgefast.R
import com.forge.nightforgefast.di.LocalAppContainer
import com.forge.nightforgefast.playback.sentenceSpans
import com.forge.nightforgefast.ui.READ_ALONG_MAX_FONT_SP
import com.forge.nightforgefast.ui.READ_ALONG_MIN_FONT_SP
import com.forge.nightforgefast.ui.fmtListen
import com.forge.nightforgefast.ui.readAlongCenterOffset
import com.forge.nightforgefast.ui.stepReadAlongFont

/**
 * Full-screen read-along for live listening: the chapter text owns the whole
 * display. The current sentence is highlighted and followed automatically,
 * tapping a sentence jumps playback there, playback controls stay at the
 * bottom, and the status/navigation bars are hidden (swipe to reveal them
 * temporarily). The screen stays awake while this view is open, and closing
 * it (back / X) returns to the book page with listening still running.
 */
@Composable
fun ReadAlongScreen(bookId: String?, onClose: () -> Unit) {
    // Back / back-gesture leaves full screen only; listening keeps playing.
    BackHandler { onClose() }
    val container = LocalAppContainer.current
    val books by container.library.books.collectAsState()
    val listenUi by container.realtime.ui.collectAsState()
    val book = books.firstOrNull { it.id == bookId }
    val listening = listenUi.visible && listenUi.bookId == bookId
    val context = LocalContext.current
    val view = LocalView.current

    // Immersive full screen: hide the system bars and keep the display awake
    // while reading. Restored when this screen leaves composition.
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousKeepScreenOn = view.keepScreenOn
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = previousKeepScreenOn
        }
    }

    // If listening ends (stopped from the notification, a book switch, ...),
    // leave full screen rather than showing a frozen page.
    LaunchedEffect(listening, book == null) {
        if (!listening || book == null) onClose()
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (book == null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(24.dp),
            ) {
                Text(
                    stringResource(R.string.read_along_book_missing),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onClose) { Text(stringResource(R.string.action_back)) }
            }
            return@Box
        }

        val chapterIndex =
            listenUi.chapterIndex.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
        val chapter = book.chapters.getOrNull(chapterIndex)
        val chapterTitle = chapter?.title.orEmpty()
        val chapterText = chapter?.text.orEmpty()
        val spans = remember(chapterText) { sentenceSpans(chapterText) }
        val current = listenUi.sentenceIndex.coerceIn(0, (spans.size - 1).coerceAtLeast(0))
        var fontSizeSp by rememberSaveable { mutableFloatStateOf(22f) }
        val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.5f).sp,
        )

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.read_along_close),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        chapterTitle.ifBlank { listenUi.chapterTitle },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val smaller = stringResource(R.string.read_along_text_smaller)
                val larger = stringResource(R.string.read_along_text_larger)
                IconButton(
                    onClick = { fontSizeSp = stepReadAlongFont(fontSizeSp, larger = false) },
                    enabled = fontSizeSp > READ_ALONG_MIN_FONT_SP,
                    modifier = Modifier.semantics { contentDescription = smaller },
                ) {
                    Text("A-", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                }
                IconButton(
                    onClick = { fontSizeSp = stepReadAlongFont(fontSizeSp, larger = true) },
                    enabled = fontSizeSp < READ_ALONG_MAX_FONT_SP,
                    modifier = Modifier.semantics { contentDescription = larger },
                ) {
                    Text("A+", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                }
            }

            if (spans.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.read_along_empty_chapter),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                // Fresh list state per chapter so a chapter change starts at the top.
                key(chapterIndex) {
                    val listState = rememberLazyListState()
                    LaunchedEffect(current, spans.size) {
                        // Wait one frame so the viewport height is known before centring.
                        withFrameNanos { }
                        val offset = readAlongCenterOffset(listState.layoutInfo.viewportSize.height)
                        listState.animateScrollToItem(
                            current.coerceIn(0, spans.lastIndex),
                            offset,
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(spans, key = { index, _ -> index }) { index, span ->
                            val isCurrent = index == current
                            Text(
                                text = span.text,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent
                                    )
                                    .clickable { container.realtime.seekTo(chapterIndex, index) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                style = bodyStyle,
                            )
                        }
                    }
                }
            }

            Text(
                stringResource(
                    R.string.listen_position,
                    current + 1,
                    spans.size.coerceAtLeast(1),
                    fmtListen(listenUi.elapsedMs),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { container.realtime.skipChapter(-1) }) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = stringResource(R.string.listen_prev_chapter),
                    )
                }
                IconButton(onClick = { container.realtime.skipSentence(-1) }) {
                    Icon(
                        Icons.Filled.FastRewind,
                        contentDescription = stringResource(R.string.listen_prev_sentence),
                    )
                }
                FilledIconButton(
                    onClick = { container.realtime.toggle() },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        if (listenUi.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (listenUi.playing) R.string.listen_pause else R.string.listen_play
                        ),
                    )
                }
                IconButton(onClick = { container.realtime.skipSentence(1) }) {
                    Icon(
                        Icons.Filled.FastForward,
                        contentDescription = stringResource(R.string.listen_next_sentence),
                    )
                }
                IconButton(onClick = { container.realtime.skipChapter(1) }) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = stringResource(R.string.listen_next_chapter),
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
