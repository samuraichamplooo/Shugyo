package dev.shugyo.scan

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.zip.ZipInputStream

/**
 * Lecture slides from a PowerPoint (.pptx) file: each slide's title, bullet points, tables and the
 * speaker notes, in slide order, as one page in the basket. (A .pptx is a zip of XML files.)
 */
object Slides {
    private val SLIDE = Regex("^ppt/slides/slide(\\d+)\\.xml$")
    private val NOTES = Regex("^ppt/notesSlides/notesSlide(\\d+)\\.xml$")
    private val RELS = Regex("^ppt/slides/_rels/slide(\\d+)\\.xml\\.rels$")
    private val NOTES_TARGET = Regex("notesSlides/notesSlide(\\d+)\\.xml")
    private val SHAPE = Regex("<p:sp[ >].*?</p:sp>", RegexOption.DOT_MATCHES_ALL)
    private val TABLE = Regex("<a:tbl>.*?</a:tbl>", RegexOption.DOT_MATCHES_ALL)
    private val ROW = Regex("<a:tr[ >].*?</a:tr>", RegexOption.DOT_MATCHES_ALL)
    private val CELL = Regex("<a:tc[ >].*?</a:tc>|<a:tc/>", RegexOption.DOT_MATCHES_ALL)
    private val PARA = Regex("<a:p>.*?</a:p>|<a:p .*?</a:p>", RegexOption.DOT_MATCHES_ALL)
    private val RUN = Regex("<a:t>(.*?)</a:t>|<a:t xml:space=\"preserve\">(.*?)</a:t>", RegexOption.DOT_MATCHES_ALL)
    private val LEVEL = Regex("<a:pPr[^>]*lvl=\"(\\d)\"")
    private val TITLE = Regex("<p:ph[^>]*type=\"(title|ctrTitle)\"")

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    private fun paragraphs(xml: String): List<Pair<String, Int>> = PARA.findAll(xml).mapNotNull { m ->
        val p = m.value
        val text = RUN.findAll(p).joinToString("") { unescape(it.groupValues[1].ifEmpty { it.groupValues[2] }) }.trim()
        if (text.isEmpty()) null else text to (LEVEL.find(p)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
    }.toList()

    fun name(context: Context, uri: Uri): String = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }?.substringBeforeLast('.') ?: "Lecture slides"

    /** The slides as blocks for one basket page, or an empty list if it isn't a readable .pptx. */
    fun read(context: Context, uri: Uri): List<Block> =
        context.contentResolver.openInputStream(uri)?.use { parse(it) } ?: emptyList()

    fun parse(input: java.io.InputStream): List<Block> {
        val slides = HashMap<Int, String>()
        val notes = HashMap<Int, String>()
        // Which notes file belongs to which slide (they aren't always numbered the same).
        val notesOf = HashMap<Int, Int>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                SLIDE.find(e.name)?.let { slides[it.groupValues[1].toInt()] = zip.readBytes().toString(Charsets.UTF_8) }
                NOTES.find(e.name)?.let { notes[it.groupValues[1].toInt()] = zip.readBytes().toString(Charsets.UTF_8) }
                RELS.find(e.name)?.let { m ->
                    NOTES_TARGET.find(zip.readBytes().toString(Charsets.UTF_8))?.let { t -> notesOf[m.groupValues[1].toInt()] = t.groupValues[1].toInt() }
                }
            }
        }
        val blocks = ArrayList<Block>()
        for (n in slides.keys.sorted()) {
            var xml = slides.getValue(n)
            val tables = TABLE.findAll(xml).map { t ->
                ROW.findAll(t.value).map { r -> CELL.findAll(r.value).map { c -> paragraphs(c.value).joinToString(" ") { it.first } }.toList() }.toList()
            }.filter { it.isNotEmpty() }.toList()
            xml = TABLE.replace(xml, "")
            var title = ""
            val body = ArrayList<Pair<String, Int>>()
            for (shape in SHAPE.findAll(xml)) {
                val ps = paragraphs(shape.value)
                if (ps.isEmpty()) continue
                if (title.isEmpty() && TITLE.containsMatchIn(shape.value)) title = ps.joinToString(" ") { it.first }
                else body.addAll(ps)
            }
            if (title.isEmpty() && body.isNotEmpty()) title = body.removeAt(0).first
            blocks.add(Block("h", "Slide $n: ${title.ifEmpty { "(untitled)" }}", 2))
            body.forEach { (text, lvl) -> blocks.add(Block("li", "  ".repeat(lvl) + text)) }
            tables.forEach { rows -> blocks.add(Block("table", title, rows = rows)) }
            // Speaker notes often hold what the instructor says about the slide.
            (if (notesOf.isEmpty()) notes[n] else notesOf[n]?.let { notes[it] })?.let { nx ->
                val said = paragraphs(nx).map { it.first }.filter { it.length > 3 && it.toIntOrNull() == null }
                if (said.isNotEmpty()) blocks.add(Block("p", "Instructor notes: " + said.joinToString(" ")))
            }
        }
        return if (blocks.any { it.kind != "h" }) blocks else emptyList()
    }
}
