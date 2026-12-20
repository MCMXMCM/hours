package com.matthewmccarty.neumes.core

import java.security.MessageDigest

/**
 * The SHA-256 of what an Office shows, as the compiler pins it: each section's kind, title, Latin, English, rubric and
 * chant (its GABC and review status), encoded as Swift's `JSONEncoder` encodes them with sorted keys and unescaped
 * slashes. An Office whose digest does not match is refused, so that a fault in reading the packed edition cannot
 * show a different Office.
 */
object VisibleContentDigest {
    fun calculate(sections: List<OfficeSection>): String {
        val json = StringBuilder()
        json.append('[')
        sections.forEachIndexed { index, section ->
            if (index > 0) json.append(',')
            json.append("{\"chant\":")
            val chant = section.chant
            if (chant == null) {
                json.append("null")
            } else {
                json.append("{\"gabc\":")
                appendString(json, chant.gabc)
                json.append(",\"reviewStatus\":")
                appendString(json, chant.reviewStatus.raw)
                json.append('}')
            }
            json.append(",\"english\":")
            appendOptional(json, section.english)
            json.append(",\"kind\":")
            appendString(json, section.kind.raw)
            json.append(",\"latin\":")
            appendString(json, section.latin)
            json.append(",\"rubric\":")
            appendOptional(json, section.rubric)
            json.append(",\"title\":")
            appendString(json, section.title)
            json.append('}')
        }
        json.append(']')
        val hash = MessageDigest.getInstance("SHA-256").digest(json.toString().toByteArray(Charsets.UTF_8))
        return hash.joinToString("") { "%02x".format(it) }
    }

    fun validate(office: OfficeDocument) {
        if (office.format?.preservesSourceOrder != true) return
        val name = if (office.isMass) "${office.date}:Mass" else "${office.date}:${office.hour.raw}"
        val expected = office.visibleContentDigest
        if (expected.isNullOrEmpty()) throw ContentRepositoryException.InvalidContent("$name has no visible-content digest.")
        if (!calculate(office.sections).equals(expected, ignoreCase = true)) {
            throw ContentRepositoryException.InvalidContent("$name does not match its pinned visible-content digest.")
        }
    }

    private fun appendOptional(json: StringBuilder, value: String?) {
        if (value == null) json.append("null") else appendString(json, value)
    }

    /** A string as Swift's JSONEncoder writes it, its slashes unescaped. */
    private fun appendString(json: StringBuilder, value: String) {
        json.append('"')
        for (c in value) {
            when (c) {
                '"' -> json.append("\\\"")
                '\\' -> json.append("\\\\")
                '\n' -> json.append("\\n")
                '\r' -> json.append("\\r")
                '\t' -> json.append("\\t")
                '\b' -> json.append("\\b")
                '\u000C' -> json.append("\\f")
                else -> if (c < ' ') json.append("\\u%04x".format(c.code)) else json.append(c)
            }
        }
        json.append('"')
    }
}
