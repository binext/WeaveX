package com.binext.weavex.features.items.chat

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/** Parse only the revoke system command, not XML quoted inside ordinary messages. */
internal object RecallXml {
    data class Result(
        val id: Long?,
        val reason: String,
        val hasNewMsgId: Boolean,
    )

    private val rootPrefix = Regex(
        """^\s*(?:<\?xml\b[^?]*\?>\s*)?<(sysmsg|revokemsg)(?=[\s>/])"""
    )
    private val cdataId = Regex("""^<!\[CDATA\[\s*([0-9]+)\s*]]>$""")
    private val digits = Regex("[0-9]+")

    private fun positiveId(value: String): Long? {
        val text = value.trim()
        val plain = cdataId.matchEntire(text)?.groupValues?.get(1) ?: text
        if (!digits.matches(plain)) return null
        return plain.toLongOrNull()?.takeIf { it > 0 }
    }

    /**
     * null = unrelated XML. A Result without an ID = confirmed revoke command but missing,
     * invalid or ambiguous ID. Never use msgid/fromnewmsgid as substitutes.
     */
    fun parse(xml: String, hostFields: Map<String, Any?> = emptyMap()): Result? {
        if (!xml.contains("revokemsg") || xml.length > 128 * 1024 || xml.contains("<!DOCTYPE", ignoreCase = true)) return null
        val prefix = rootPrefix.find(xml.removePrefix("\uFEFF")) ?: return null
        val rootName = prefix.groupValues[1]
        var command = rootName == "revokemsg"
        var revokeDepth = 0
        var revokeCount = 0
        var fieldCount = 0
        var id: Long? = null
        var invalid = false
        var malformed = false
        var rootClosed = false

        try {
            val parser = Xml.newPullParser()
            // DTDs are rejected above; do not set unsupported optional parser features.
            parser.setInput(StringReader(xml.removePrefix("\uFEFF")))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.DOCDECL) return null
                if (event == XmlPullParser.START_TAG) {
                    val depth = parser.depth
                    val name = parser.name
                    if (depth == 1) {
                        if (name != rootName) return null
                        if (name == "sysmsg") {
                            val type = parser.getAttributeValue(null, "type")
                            if (!type.isNullOrBlank() && type != "revokemsg") return null
                            command = type == "revokemsg"
                        } else {
                            revokeDepth = 1
                            revokeCount++
                        }
                    } else if (rootName == "sysmsg" && depth == 2 && name == "revokemsg") {
                        command = true
                        revokeDepth = depth
                        revokeCount++
                    } else if (revokeDepth > 0 && depth == revokeDepth + 1 && name == "newmsgid") {
                        fieldCount++
                        val value = parser.nextText()
                        id = positiveId(value)
                        if (id == null) invalid = true
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    if (parser.depth == revokeDepth && parser.name == "revokemsg") revokeDepth = 0
                    if (parser.depth == 1 && parser.name == rootName) rootClosed = true
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            malformed = true
        }
        if (!rootClosed || revokeDepth != 0) malformed = true
        if (!command) return null
        if (fieldCount > 1 || revokeCount > 1) return Result(null, "duplicate_nodes", fieldCount > 0)
        if (invalid) return Result(null, "invalid_id", true)
        if (!malformed && revokeCount == 1 && id != null) return Result(id, "ok", true)

        // Compatibility fallback: the host parser's exact revoke-node key, not a search
        // for arbitrary digits or similar tag names in the raw XML. Only use it for a
        // structurally identified command whose isolated field failed to parse.
        if (malformed && revokeCount == 1) {
            val hostIds = listOf(".sysmsg.revokemsg.newmsgid", "\$.sysmsg.revokemsg.newmsgid", ".revokemsg.newmsgid")
                .mapNotNull { hostFields[it]?.toString() }
            val parsed = hostIds.mapNotNull(::positiveId).distinct()
            if (parsed.size == 1 && hostIds.all { positiveId(it) == parsed.single() } &&
                (id == null || id == parsed.single())) {
                return Result(parsed.single(), "host_field", true)
            }
        }
        return Result(null, if (malformed) "malformed_xml" else if (revokeCount == 0) "missing_revoke_node" else "missing_id",
            fieldCount > 0)
    }
}
