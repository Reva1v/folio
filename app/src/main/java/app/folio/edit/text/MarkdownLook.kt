package app.folio.edit.text

import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.MetricAffectingSpan
import android.text.style.UpdateAppearance

/**
 * The source stays as typed; marks are coloured and headings stand out. The spans are our own and not parcelable, so
 * that a copy does not carry them into other apps. Only the lines given are styled again, so a key costs one line.
 */
internal class MarkdownLook {
    /** Read while drawing, so the night sheet needs no new spans. */
    var markColor = 0

    private inner class Mark : CharacterStyle(), UpdateAppearance {
        override fun updateDrawState(paint: TextPaint) {
            paint.color = markColor
        }
    }

    private class Bold : MetricAffectingSpan() {
        override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
        override fun updateMeasureState(paint: TextPaint) {
            paint.isFakeBoldText = true
        }
    }

    private class Heading(private val scale: Float) : MetricAffectingSpan() {
        override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
        override fun updateMeasureState(paint: TextPaint) {
            paint.textSize *= scale
            paint.isFakeBoldText = true
        }
    }

    /** Styles the whole lines that [from]..[to] touches. */
    fun style(text: Spannable, from: Int, to: Int) {
        val first = text.lineStart(from)
        val last = text.lineEnd(to)
        for (kind in listOf(Mark::class.java, Bold::class.java, Heading::class.java)) {
            for (span in text.getSpans(first, last, kind)) text.removeSpan(span)
        }
        var start = first
        while (start <= last) {
            val end = text.lineEnd(start)
            line(text, start, end)
            start = end + 1
        }
    }

    private fun line(text: Spannable, start: Int, end: Int) {
        val line = text.subSequence(start, end).toString()
        fun put(span: Any, from: Int, to: Int) = text.setSpan(span, start + from, start + to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        LINE_MARK.find(line)?.value?.let { mark ->
            put(Mark(), 0, mark.length)
            if (mark.startsWith('#')) put(Heading(if (mark.length == 2) 22f / 16f else 18f / 16f), 0, line.length)
        }
        if ("**" in line) for (bold in BOLD.findAll(line)) put(Bold(), bold.range.first, bold.range.last + 1)
    }

    private companion object {
        val BOLD = Regex("\\*\\*[^*]+\\*\\*")
    }
}
