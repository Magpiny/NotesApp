package com.magpiny.notafo.core

import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * A [VisualTransformation] that applies real-time Markdown syntax highlighting.
 * Uses [OffsetMapping.Identity] so cursor navigation, text selection, and backspacing
 * remain 100% accurate and fluid while editing.
 */
class MarkdownVisualTransformation : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val result = parseMarkdown(text.text, stripMarkers = false)
        return TransformedText(
            text = result.annotatedString,
            offsetMapping = result.offsetMapping
        )
    }
}
