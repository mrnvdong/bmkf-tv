package com.bmkf.tv.data.livetv

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import com.bmkf.tv.data.model.EpgProgram
import java.io.InputStream
import java.util.Calendar
import java.util.TimeZone
import javax.xml.parsers.SAXParserFactory

/**
 * Low-memory streaming XMLTV parser (SAX) for `https://lichphatsong.io.vn/epg.xml`.
 * Never loads the full XML DOM into RAM; keeps only programs intersecting `[now - 1h, now + 8h]`
 * for channels actually present in our active playlist (< 2 MB heap on a 2 GB TV box),
 * and runs identically on Android ART and standard JVM unit tests.
 */
object XmlTvEpgParser {

    private const val ONE_HOUR_MS = 60L * 60L * 1000L
    private const val EIGHT_HOURS_MS = 8L * 60L * 60L * 1000L
    private val UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")
    private val utcCalendarPool = ThreadLocal.withInitial { Calendar.getInstance(UTC_TZ) }

    fun parseStream(
        inputStream: InputStream,
        wantedChannelIds: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, List<EpgProgram>> {
        val normalizedWanted = wantedChannelIds
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toHashSet()
        if (normalizedWanted.isEmpty()) return emptyMap()

        val windowStart = nowMs - ONE_HOUR_MS
        val windowEnd = nowMs + EIGHT_HOURS_MS
        val result = HashMap<String, MutableList<EpgProgram>>(normalizedWanted.size.coerceAtMost(256))

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            // Hardening against XML External Entity (XXE) and DTD entity-expansion attacks
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { isXIncludeAware = false }
        }
        val parser = factory.newSAXParser()

        val handler = object : DefaultHandler() {
            private var inRelevantProgramme = false
            private var currentChannelId = ""
            private var currentStartMs = 0L
            private var currentEndMs = 0L
            private val titleBuf = StringBuilder()
            private val descBuf = StringBuilder()
            private var hasTitle = false
            private var hasDesc = false
            private var activeTextTag = ""

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = (qName ?: localName).orEmpty().lowercase()
                when (tag) {
                    "programme" -> {
                        val chId = attributes?.getValue("channel")?.trim()?.lowercase().orEmpty()
                        if (chId in normalizedWanted) {
                            val startMs = parseXmlTvTimestamp(attributes?.getValue("start"))
                            val endMs = parseXmlTvTimestamp(attributes?.getValue("stop"))
                            if (startMs != null && endMs != null && endMs > startMs &&
                                endMs >= windowStart && startMs <= windowEnd
                            ) {
                                inRelevantProgramme = true
                                currentChannelId = chId
                                currentStartMs = startMs
                                currentEndMs = endMs
                                titleBuf.setLength(0)
                                descBuf.setLength(0)
                                hasTitle = false
                                hasDesc = false
                                activeTextTag = ""
                            } else {
                                inRelevantProgramme = false
                            }
                        } else {
                            inRelevantProgramme = false
                        }
                    }
                    "title" -> if (inRelevantProgramme && !hasTitle) activeTextTag = "title"
                    "desc" -> if (inRelevantProgramme && !hasDesc) activeTextTag = "desc"
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (!inRelevantProgramme || ch == null || length <= 0) return
                when (activeTextTag) {
                    "title" -> titleBuf.append(ch, start, length)
                    "desc" -> if (descBuf.length < 220) descBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (qName ?: localName).orEmpty().lowercase()
                when (tag) {
                    "title" -> {
                        if (activeTextTag == "title") {
                            hasTitle = titleBuf.isNotEmpty()
                            activeTextTag = ""
                        }
                    }
                    "desc" -> {
                        if (activeTextTag == "desc") {
                            hasDesc = descBuf.isNotEmpty()
                            activeTextTag = ""
                        }
                    }
                    "programme" -> {
                        if (inRelevantProgramme) {
                            val title = titleBuf.toString().trim()
                            if (title.isNotEmpty()) {
                                val desc = descBuf.toString().trim().take(180)
                                val list = result.getOrPut(currentChannelId) { ArrayList(6) }
                                list += EpgProgram(
                                    channelId = currentChannelId,
                                    title = title,
                                    description = desc,
                                    startEpochMs = currentStartMs,
                                    endEpochMs = currentEndMs
                                )
                            }
                        }
                        inRelevantProgramme = false
                        activeTextTag = ""
                    }
                }
            }
        }

        parser.parse(inputStream, handler)
        return result.mapValues { (_, list) -> list.sortedBy { it.startEpochMs } }
    }

    /**
     * Parses XMLTV date strings like `20261214190000 +0700` or `20261214190000`.
     * Defaults missing timezone offsets to `+07:00` (Asia/Ho_Chi_Minh).
     */
    internal fun parseXmlTvTimestamp(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.length < 14) return null

        val year = trimmed.substring(0, 4).toIntOrNull() ?: return null
        val month = trimmed.substring(4, 6).toIntOrNull() ?: return null
        val day = trimmed.substring(6, 8).toIntOrNull() ?: return null
        val hour = trimmed.substring(8, 10).toIntOrNull() ?: return null
        val minute = trimmed.substring(10, 12).toIntOrNull() ?: return null
        val second = trimmed.substring(12, 14).toIntOrNull() ?: return null

        val tzPart = trimmed.substring(14).trim()
        val offsetMinutes = parseOffsetMinutes(tzPart) ?: (7 * 60)

        val cal = utcCalendarPool.get() ?: Calendar.getInstance(UTC_TZ)
        cal.clear()
        cal.set(year, month - 1, day, hour, minute, second)
        return cal.timeInMillis - offsetMinutes * 60_000L
    }

    private fun parseOffsetMinutes(tzPart: String): Int? {
        if (tzPart.isEmpty()) return null
        if (tzPart.equals("Z", ignoreCase = true) || tzPart.equals("UTC", ignoreCase = true)) return 0
        val clean = tzPart.replace(":", "")
        if (clean.length < 5) return null
        val sign = when (clean[0]) {
            '+' -> 1
            '-' -> -1
            else -> return null
        }
        val hh = clean.substring(1, 3).toIntOrNull() ?: return null
        val mm = clean.substring(3, 5).toIntOrNull() ?: return null
        return sign * (hh * 60 + mm)
    }
}
