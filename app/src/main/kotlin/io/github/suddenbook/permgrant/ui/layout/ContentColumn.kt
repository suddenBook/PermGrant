package io.github.suddenbook.permgrant.ui.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The widest the content column grows; a wider window gets margins on both sides instead of longer lines. */
val ContentMaxWidth = 840.dp

/** The space a screen's list keeps around its content, on top of what the bars and the system insets take. */
val ScreenContentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp)

/**
 * Takes the offered width up to [ContentMaxWidth].
 *
 * Meant for the items of a list that spans the window and centres its items: the content stays a readable column
 * while the list can still be scrolled from the margins.
 */
fun Modifier.contentColumnWidth(): Modifier = widthIn(max = ContentMaxWidth).fillMaxWidth()
