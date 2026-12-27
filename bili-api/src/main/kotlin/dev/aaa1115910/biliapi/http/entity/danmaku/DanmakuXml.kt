package dev.aaa1115910.biliapi.http.entity.danmaku

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import javax.xml.parsers.SAXParserFactory

/** Parse the XML feed incrementally, without retaining a DOM alongside the player data. */
internal object DanmakuXml {
    fun parse(input: InputStream): DanmakuResponse {
        val values = mutableMapOf<String, String>()
        val items = ArrayList<DanmakuData>()
        val handler = object : DefaultHandler() {
            private val text = StringBuilder()
            private var params: String? = null
            private var textBudget = 2 * 1024 * 1024

            override fun resolveEntity(publicId: String?, systemId: String?) =
                InputSource("".reader())

            override fun startElement(uri: String?, localName: String?, name: String, attrs: Attributes) {
                text.setLength(0)
                if (name == "d") params = attrs.getValue("p")
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                textBudget -= length
                require(textBudget >= 0) { "Danmaku feed too large" }
                if (text.length < 512) text.append(ch, start, minOf(length, 512 - text.length))
            }

            override fun endElement(uri: String?, localName: String?, name: String) {
                when (name) {
                    "d" -> {
                        val raw = params ?: return
                        if (items.size >= 12_000 || raw.length > 512) return
                        runCatching { DanmakuData.fromString(raw, text.toString()) }
                            .getOrNull()?.let(items::add)
                    }
                    "chatserver", "chatid", "maxlimit", "state", "real_name", "source" ->
                        values[name] = text.toString().trim()
                }
            }
        }
        SAXParserFactory.newInstance().newSAXParser().parse(input, handler)
        return DanmakuResponse(
            values["chatserver"].orEmpty(), values["chatid"]?.toLongOrNull() ?: 0,
            values["maxlimit"]?.toIntOrNull() ?: 0, values["state"]?.toIntOrNull() ?: 0,
            values["real_name"]?.toIntOrNull() ?: 0, values["source"].orEmpty(), items
        )
    }
}
