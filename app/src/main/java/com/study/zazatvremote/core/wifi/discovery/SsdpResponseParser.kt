package com.study.zazatvremote.core.wifi.discovery

import java.util.Locale

data class SsdpHeaders(
    val senderIp: String,
    val location: String?,
    val st: String?,
    val usn: String?,
    val server: String?
)

object SsdpResponseParser {
    fun parse(rawPacket: String, senderIp: String): SsdpHeaders? {
        val lines = rawPacket.split("\r\n", "\n")
        if (lines.isEmpty()) return null
        val statusLine = lines.first().trim().uppercase(Locale.US)
        if (!statusLine.startsWith("HTTP/1.1 200") && !statusLine.startsWith("NOTIFY ")) {
            return null
        }

        val map = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val key = line.substring(0, colonIdx).trim().lowercase(Locale.US)
            val value = line.substring(colonIdx + 1).trim()
            map[key] = value
        }

        val location = map["location"]
        val st = map["st"] ?: map["nt"]
        val usn = map["usn"]
        val server = map["server"]
        if (location == null && usn == null && st == null) return null

        return SsdpHeaders(
            senderIp = senderIp,
            location = location,
            st = st,
            usn = usn,
            server = server
        )
    }
}
