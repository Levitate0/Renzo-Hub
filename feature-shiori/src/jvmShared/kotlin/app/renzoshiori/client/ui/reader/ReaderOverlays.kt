package app.renzoshiori.client.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.util.screenWidthDp

/** "FINISHED" / "UP NEXT" eyebrow — web: text-[11px] uppercase tracking-[0.15em] text-white/35. */
@Composable
private fun Eyebrow(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        letterSpacing = 1.6.sp,
        color = ReaderPalette.Text35,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit, content: (@Composable () -> Unit)? = null) {
    Button(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = RenzoColors.Secondary,
            contentColor = ReaderPalette.Text,
        ),
    ) {
        content?.invoke()
        Text(text, fontSize = 14.sp)
    }
}

/**
 * A chapter break in the continuous strip — between two chapters, and (with
 * its buttons, through [content]) at the end of the strip. Web twin:
 * ChapterBreak in app/reader/page.tsx.
 *
 * Made to be noticed mid-scroll. It used to be a few lines of dim 11sp text,
 * easy to scroll straight past and end up deep in the next chapter without
 * ever knowing one had ended:
 * - its own dark surface with the theme accent along both edges, so it stands
 *   out against any artwork and on every reader background, white included;
 * - exactly as wide as the page column, long chapter names wrapping inside it;
 * - the next chapter's name in large type.
 *
 * Height is the caller's: a break between chapters rests at 60% of the screen,
 * the end of the strip fills it.
 */
@Composable
fun ChapterBreak(
    finishedLabel: String,
    nextLabel: String?,
    modifier: Modifier = Modifier,
    /** No next chapter at all: say so where "Up next" would be. */
    caughtUp: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val accent = RenzoColors.Primary
    // web: sm: (640px) steps both chapter names up a size
    val wide = screenWidthDp() >= 640.dp
    Column(
        modifier = modifier
            // The tint over a solid base, never instead of one: on the white
            // reader background a translucent edge let the page show through.
            .background(BreakSurface)
            .background(
                Brush.verticalGradient(
                    0f to accent.copy(alpha = 0.16f),
                    0.28f to Color.Transparent,
                    0.72f to Color.Transparent,
                    1f to accent.copy(alpha = 0.16f),
                ),
            )
            .drawBehind {
                val edge = 2.dp.toPx()
                val line = accent.copy(alpha = 0.7f)
                drawRect(line, size = Size(size.width, edge))
                drawRect(line, topLeft = Offset(0f, size.height - edge), size = Size(size.width, edge))
            }
            .padding(horizontal = 24.dp, vertical = 56.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // web: lucide CheckCircle2, an outlined circle — not the filled disc
        Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, tint = accent, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        BreakEyebrow("Finished")
        Text(
            finishedLabel,
            fontSize = if (wide) 18.sp else 16.sp,
            fontWeight = FontWeight.Medium,
            color = ReaderPalette.Text80,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp).widthIn(max = 448.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 24.dp).widthIn(max = 256.dp).fillMaxWidth(),
        ) {
            Box(Modifier.weight(1f).height(1.dp).background(ReaderPalette.Hairline15))
            if (nextLabel != null) {
                Icon(
                    Icons.Filled.KeyboardDoubleArrowDown,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.padding(horizontal = 12.dp).size(20.dp),
                )
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Box(Modifier.weight(1f).height(1.dp).background(ReaderPalette.Hairline15))
        }
        if (nextLabel != null) {
            BreakEyebrow("Up next")
            Text(
                nextLabel,
                fontSize = if (wide) 30.sp else 24.sp,
                lineHeight = if (wide) 37.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp).widthIn(max = 512.dp),
            )
        } else if (caughtUp) {
            Text("You're all caught up.", fontSize = 14.sp, color = ReaderPalette.Text50)
        }
        content()
    }
}

/** The break's own surface — web: #09090b (zinc-950). */
private val BreakSurface = Color(0xFF09090B)

/** "FINISHED" / "UP NEXT" on a break — web: text-xs font-semibold uppercase tracking-[0.2em] text-white/50. */
@Composable
private fun BreakEyebrow(text: String) {
    Text(
        text.uppercase(),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.4.sp,
        color = ReaderPalette.Text50,
        textAlign = TextAlign.Center,
    )
}

/**
 * Footer of a continuous chapter. With infinite scroll on, the next chapter is
 * appended before this is reached, so it mostly surfaces at the end of a series
 * or when appending failed. The caller makes it fill the screen deliberately: a
 * late-shrinking last-page image needs guaranteed scroll distance below it for
 * the page tracker to register the final page and mark the chapter read. Same
 * block as a break, so when the next chapter lands and a break takes its
 * place, it reads as the same thing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EndOfChapter(
    chapterLabel: String,
    nextLabel: String?,
    hasNext: Boolean,
    hasPrev: Boolean,
    infinite: Boolean,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    /** Set when an infinite-scroll append failed; shown with a Retry. */
    appendError: String? = null,
    appending: Boolean = false,
    onRetryAppend: () -> Unit = {},
    /** Name of the paid chapter infinite scroll stopped at; Open shows its buy screen. */
    appendLockedName: String? = null,
    onOpenLocked: () -> Unit = {},
) {
    ChapterBreak(
        finishedLabel = chapterLabel,
        nextLabel = if (hasNext) nextLabel else null,
        caughtUp = !hasNext,
        modifier = modifier,
    ) {
        Spacer(Modifier.height(32.dp))
        // web: flex flex-wrap items-center justify-center gap-2
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasPrev) {
                SecondaryButton("Previous", onPrev) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            if (hasNext) {
                Button(onClick = onNext, shape = MaterialTheme.shapes.small) {
                    Text("Next chapter", fontSize = 14.sp)
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            } else {
                SecondaryButton("Back to series", onExit)
            }
        }
        if (hasNext) {
            when {
                appending -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 16.dp),
                ) {
                    CircularProgressIndicator(
                        color = ReaderPalette.Text70,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Loading the next chapter…", fontSize = 12.sp, color = ReaderPalette.Text40)
                }

                // Web: the "{name} is a paid chapter" pill (Lock, violet border,
                // Open) — here in the end block, where the append failure shows.
                appendLockedName != null -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .border(1.dp, Color(0x4DA78BFA), RoundedCornerShape(999.dp)) // violet-400/30
                        .background(Color(0xCC000000)) // black/80
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = ReaderPalette.Violet400,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "$appendLockedName is a paid chapter",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.9f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Open",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.1f))
                            .clickable(onClick = onOpenLocked)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }

                appendError != null -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 16.dp),
                ) {
                    Text(
                        appendError,
                        fontSize = 12.sp,
                        color = ReaderPalette.Text40,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Try again", onRetryAppend)
                }

                else -> Text(
                    if (infinite) "keep scrolling to continue" else "or tap the right side",
                    fontSize = 12.sp,
                    color = ReaderPalette.Text40,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}

/**
 * Paged-mode chapter transition — its own "page" between two chapters. Taps flow
 * through to the reader's page-turn zones (one tap forward enters the next
 * chapter); the buttons are the explicit way to jump.
 */
@Composable
fun ChapterTransition(
    finishedLabel: String,
    nextLabel: String?,
    hasNext: Boolean,
    hasPrev: Boolean,
    onNext: () -> Unit,
    onPrevPage: () -> Unit,
    onPrevChapter: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Eyebrow("Finished")
        Text(
            finishedLabel,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = ReaderPalette.Text85,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(24.dp))
        if (hasNext && nextLabel != null) {
            Eyebrow("Up next")
            Text(
                nextLabel,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = RenzoColors.Primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            Text("You're all caught up.", fontSize = 14.sp, color = ReaderPalette.Text50)
        }
        Spacer(Modifier.height(24.dp))
        // Web puts these in one wrapping row; on a phone they stack vertically.
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SecondaryButton("Back a page", onPrevPage) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            if (hasPrev) SecondaryButton("Previous chapter", onPrevChapter)
            if (hasNext) {
                Button(onClick = onNext, shape = MaterialTheme.shapes.small) {
                    Text("Next chapter", fontSize = 14.sp)
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            } else {
                SecondaryButton("Back to series", onExit)
            }
        }
    }
}

/**
 * Locked/paid chapter view. Purchase happens on the source site (extensions
 * expose no in-app buy), so the button opens it in the browser. Living in the
 * reader means unlocking never requires exiting and re-entering.
 */
@Composable
fun LockedChapterScreen(
    chapterLabel: String,
    url: String?,
    hasPrev: Boolean,
    hasNext: Boolean,
    checking: Boolean,
    onCheckNow: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onExit: () -> Unit,
    /** Auto-buy is buying this chapter on the source right now. */
    autoBuying: Boolean = false,
    /** Why auto-buy couldn't buy it (which requirement failed), or null. */
    autoBuyError: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = ReaderPalette.Violet400,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(24.dp))
        Eyebrow("Locked chapter")
        Text(
            chapterLabel,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = ReaderPalette.Text85,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            "This is a paid chapter. Buy it on the source site, then come back here — " +
                "it checks automatically and opens the chapter once it's unlocked.",
            fontSize = 14.sp,
            lineHeight = 19.sp,
            color = ReaderPalette.Text50,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
        if (autoBuying) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0x4DA78BFA), RoundedCornerShape(8.dp)) // violet-400/30
                    .background(Color(0x1A8B5CF6)) // violet-500/10
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFFEDE9FE),
                )
                Spacer(Modifier.width(8.dp))
                Text("Auto-buy is buying this chapter on the source…", fontSize = 14.sp, color = Color(0xFFEDE9FE))
            }
            Spacer(Modifier.height(16.dp))
        }
        if (autoBuyError != null) {
            Column(
                modifier = Modifier
                    .widthIn(max = 384.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0x4DFBBF24), RoundedCornerShape(8.dp)) // amber-400/30
                    .background(Color(0x1AF59E0B)) // amber-500/10
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Auto-buy couldn't buy this chapter", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFFEF3C7))
                Text(
                    autoBuyError,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    color = Color(0xCCFEF3C7),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        if (url != null) {
            Button(
                onClick = {
                    top.levitatemedia.renzo.hub.core.HubPlatform.openExternal(url)
                },
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF8B5CF6), // violet-500
                    contentColor = Color.White,
                ),
            ) {
                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Buy / unlock on source", fontSize = 14.sp)
            }
        } else {
            Text(
                "No purchase link is available from the source.",
                fontSize = 14.sp,
                color = ReaderPalette.Text40,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(8.dp))
                .background(Color(0x0FFFFFFF))
                .clickable(enabled = !checking, onClick = onCheckNow)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            if (checking) {
                CircularProgressIndicator(
                    color = ReaderPalette.Text70,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Checking…", fontSize = 14.sp, color = ReaderPalette.Text80)
            } else {
                Text("I bought it — check again", fontSize = 14.sp, color = ReaderPalette.Text80)
            }
        }
        Spacer(Modifier.height(20.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (hasPrev) {
                SecondaryButton("Previous", onPrev) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            if (hasNext) {
                SecondaryButton("Next", onNext) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                "Back to series",
                fontSize = 14.sp,
                color = ReaderPalette.Text70,
                modifier = Modifier.clickable(onClick = onExit).padding(8.dp),
            )
        }
    }
}

/**
 * The break between two chapters in the continuous strip: [ChapterBreak] at
 * its resting height, with the hint and a way out — the moment someone
 * notices a chapter has ended is the moment they may want to stop. Web: the
 * divider render in app/reader/page.tsx.
 */
@Composable
fun ChapterDivider(
    finishedLabel: String,
    nextLabel: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ChapterBreak(finishedLabel = finishedLabel, nextLabel = nextLabel, modifier = modifier) {
        Text(
            "keep scrolling to continue",
            fontSize = 12.sp,
            color = ReaderPalette.Text40,
            modifier = Modifier.padding(top = 24.dp),
        )
        // web: mt-3 rounded-full border border-white/15 px-3 py-1 text-xs text-white/60
        Text(
            "Back to series",
            fontSize = 12.sp,
            color = ReaderPalette.Text60,
            modifier = Modifier
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(50))
                .border(1.dp, ReaderPalette.Hairline15, RoundedCornerShape(50))
                .clickable(onClick = onExit)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}
