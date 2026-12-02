package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TvKey
import java.util.Locale
import java.util.UUID

object FlipperIrFileParser {

    fun parse(fileName: String?, content: String): Result<SavedTvRemote> {
        val lines = content.lineSequence().map { it.trim() }.toList()
        val hasHeader = lines.any { it.equals("Filetype: IR signals file", ignoreCase = true) }
        if (!hasHeader) {
            return Result.failure(IllegalArgumentException("Không phải file .ir chuẩn của Flipper Zero"))
        }

        var metaBrand: String? = null
        var metaModel: String? = null
        val mappedKeys = LinkedHashMap<TvKey, IrKeySpec>()
        val block = LinkedHashMap<String, String>()
        var powerOnFallback: IrKeySpec? = null

        fun flushBlock() {
            val rawName = block["name"]
            if (!rawName.isNullOrBlank()) {
                val spec = decodeBlock(block)
                if (spec != null) {
                    val key = mapButtonNameToTvKey(rawName)
                    if (key != null && !mappedKeys.containsKey(key)) {
                        mappedKeys[key] = spec
                    } else if (isPowerOnFallback(rawName) && powerOnFallback == null) {
                        powerOnFallback = spec
                    }
                }
            }
            block.clear()
        }

        for (line in lines) {
            if (line.startsWith("#")) {
                val comment = line.removePrefix("#").trim()
                if (comment.startsWith("Brand:", ignoreCase = true)) {
                    metaBrand = comment.substringAfter(":").trim().takeIf { it.isNotEmpty() }
                } else if (comment.startsWith("Device Model:", ignoreCase = true)) {
                    metaModel = comment.substringAfter(":").trim().takeIf { it.isNotEmpty() }
                }
                flushBlock()
                continue
            }
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val k = line.substring(0, colonIdx).trim().lowercase(Locale.ROOT)
            val v = line.substring(colonIdx + 1).trim()
            if (k == "name" && block.containsKey("name")) {
                flushBlock()
            }
            if (k == "data" && block.containsKey("data")) {
                block[k] = "${block[k]} $v"
            } else {
                block[k] = v
            }
        }
        flushBlock()

        if (!mappedKeys.containsKey(TvKey.POWER) && powerOnFallback != null) {
            mappedKeys[TvKey.POWER] = powerOnFallback!!
        }

        if (mappedKeys.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("File .ir không có nút TV hợp lệ nào (Nguồn, Âm lượng, Kênh, Điều hướng...)")
            )
        }

        val stem = fileName.orEmpty()
            .substringAfterLast('/')
            .removeSuffix(".ir")
            .removeSuffix(".IR")
            .replace('_', ' ')
            .trim()
        val finalBrand = metaBrand ?: stem.substringBefore(' ').ifEmpty { "Flipper .ir" }
        val finalName = when {
            !metaBrand.isNullOrBlank() && !metaModel.isNullOrBlank() -> "${metaBrand!!} ${metaModel!!}"
            stem.isNotEmpty() -> stem
            else -> "TV Nhập file .ir"
        }

        return Result.success(
            SavedTvRemote(
                id = "ir_import_${UUID.randomUUID().toString().take(8)}",
                name = finalName,
                brand = finalBrand,
                mode = RemoteMode.IR,
                irKeys = mappedKeys
            )
        )
    }

    private fun decodeBlock(sig: Map<String, String>): IrKeySpec? {
        val type = sig["type"]?.lowercase(Locale.ROOT) ?: return null
        if (type == "raw") {
            val freq = sig["frequency"]?.toIntOrNull()?.takeIf { it in 15000..65000 } ?: 38000
            val tokens = sig["data"].orEmpty().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            if (tokens.size < 4) return null
            val pulses = ArrayList<Int>(tokens.size + 1)
            for (tok in tokens) {
                val v = tok.toIntOrNull() ?: return null
                if (v <= 0) return null
                pulses.add(v)
            }
            if (pulses.size % 2 == 1) {
                pulses.add(40000)
            }
            return IrKeySpec(
                protocol = IrProtocolType.RAW,
                frequencyHz = freq,
                rawPattern = pulses
            )
        }

        if (type != "parsed") return null
        val proto = sig["protocol"]?.trim() ?: return null
        val addrBytes = parseHexBytes4(sig["address"]) ?: return null
        val cmdBytes = parseHexBytes4(sig["command"]) ?: return null
        val b0 = addrBytes[0]
        val b1 = addrBytes[1]
        val b2 = addrBytes[2]
        val b3 = addrBytes[3]
        val c0 = cmdBytes[0]
        val c1 = cmdBytes[1]

        return when (proto) {
            "NEC" -> IrKeySpec(IrProtocolType.NEC, address = b0, command = c0)
            "Pioneer" -> {
                val sub = if (b1 != 0) b1 else ((b0 xor 0xFF) and 0xFF)
                IrKeySpec(IrProtocolType.NEC_EXT, address = b0, subdevice = sub, command = c0)
            }
            "NECext" -> {
                if ((b0 xor b1) == 0xFF && ((c0 xor c1) == 0xFF || c1 == 0)) {
                    IrKeySpec(IrProtocolType.NEC, address = b0, command = c0)
                } else {
                    val cmdVal = if (c1 != 0 && (c0 xor c1) != 0xFF) (c0 or (c1 shl 8)) else c0
                    IrKeySpec(IrProtocolType.NEC_EXT, address = b0, subdevice = b1, command = cmdVal)
                }
            }
            "NEC42" -> IrKeySpec(
                IrProtocolType.NEC42,
                address = (b0 or (b1 shl 8)) and 0x1FFF,
                command = c0 and 0xFF
            )
            "NEC42ext" -> IrKeySpec(
                IrProtocolType.NEC42_EXT,
                address = (b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)) and 0x3FFFFFF,
                command = (c0 or (c1 shl 8)) and 0xFFFF
            )
            "Samsung32" -> IrKeySpec(IrProtocolType.SAMSUNG32, address = b0, command = c0)
            "SIRC" -> IrKeySpec(IrProtocolType.SONY_SIRC, address = b0 and 0x1F, command = c0 and 0x7F, bitCount = 12)
            "SIRC15" -> IrKeySpec(IrProtocolType.SONY_SIRC, address = b0 and 0xFF, command = c0 and 0x7F, bitCount = 15)
            "SIRC20" -> IrKeySpec(
                IrProtocolType.SONY_SIRC,
                address = (b0 or (b1 shl 8)) and 0x1FFF,
                command = c0 and 0x7F,
                bitCount = 20
            )
            "RC5" -> IrKeySpec(IrProtocolType.RC5, address = b0 and 0x1F, command = c0 and 0x3F)
            "RC5X" -> IrKeySpec(IrProtocolType.RC5, address = b0 and 0x1F, command = (c0 and 0x3F) or 0x40)
            "RC6" -> IrKeySpec(IrProtocolType.RC6, address = b0 and 0xFF, command = c0 and 0xFF)
            "RCA" -> IrKeySpec(
                IrProtocolType.RCA,
                address = reverseBits(b0 and 0x0F, 4),
                command = reverseBits(c0 and 0xFF, 8)
            )
            "Kaseikyo" -> {
                val oemId = ((b2 shl 8) or b1).let { if (it == 0) 0x2002 else it }
                val genre1 = (b0 ushr 4) and 0x0F
                val dataWord = (c1 shl 8) or c0
                val sub8 = (b0 and 0x0F) or ((dataWord and 0x0F) shl 4)
                val cmd8 = ((dataWord ushr 4) and 0x3F) or ((b3 and 0x03) shl 6)
                IrKeySpec(
                    protocol = IrProtocolType.KASEIKYO,
                    address = genre1,
                    subdevice = sub8,
                    command = cmd8,
                    oemId = oemId
                )
            }
            "JVC" -> IrKeySpec(IrProtocolType.JVC, address = b0 and 0xFF, command = c0 and 0xFF)
            "Sharp" -> IrKeySpec(IrProtocolType.SHARP, address = b0 and 0x1F, command = c0 and 0xFF)
            else -> null
        }
    }

    private fun parseHexBytes4(raw: String?): IntArray? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val out = IntArray(4)
        for (i in 0 until minOf(parts.size, 4)) {
            val tok = parts[i]
            if (tok.length > 2) return null
            out[i] = tok.toIntOrNull(16)?.takeIf { it in 0..0xFF } ?: return null
        }
        return out
    }

    private fun reverseBits(value: Int, width: Int): Int {
        var out = 0
        for (i in 0 until width) {
            if (((value ushr i) and 1) == 1) {
                out = out or (1 shl (width - 1 - i))
            }
        }
        return out
    }

    private fun normalizeKeyToken(rawName: String): String {
        var s = rawName.trim().lowercase(Locale.ROOT)
            .replace(NON_KEY_TOKEN_REGEX, "_")
            .trim('_')
        if (s.startsWith("key_")) s = s.removePrefix("key_")
        if (s.endsWith("_r")) s = s.removeSuffix("_r")
        if (s.endsWith("_tcl")) s = s.removeSuffix("_tcl")
        return s
    }

    private fun isPowerOnFallback(rawName: String): Boolean =
        normalizeKeyToken(rawName) in setOf("power_on", "pwr_on", "on")

    private fun mapButtonNameToTvKey(rawName: String): TvKey? {
        val s = normalizeKeyToken(rawName)
        if (s.isEmpty() || "pip" in s || s in setOf("power_off", "pwr_off", "standby_off")) return null
        return when (s) {
            "0", "digit_0", "digit_0_10", "num_0", "zero" -> TvKey.NUM_0
            "1", "digit_1", "num_1", "one" -> TvKey.NUM_1
            "2", "digit_2", "num_2", "two" -> TvKey.NUM_2
            "3", "digit_3", "num_3", "three" -> TvKey.NUM_3
            "4", "digit_4", "num_4", "four" -> TvKey.NUM_4
            "5", "digit_5", "num_5", "five" -> TvKey.NUM_5
            "6", "digit_6", "num_6", "six" -> TvKey.NUM_6
            "7", "digit_7", "num_7", "seven" -> TvKey.NUM_7
            "8", "digit_8", "num_8", "eight" -> TvKey.NUM_8
            "9", "digit_9", "num_9", "nine" -> TvKey.NUM_9
            "power", "pwr", "power_toggle", "standby", "on_off", "power_on_off", "tv_power", "power2", "standby_on" -> TvKey.POWER
            "mute", "muting", "volume_mute", "volume_mute_toggle", "vol_mute", "audio_mute" -> TvKey.MUTE
            "vol+", "vol_up", "volume_up", "volume+", "vol_plus", "volumeup", "volup", "vol_more", "vma" -> TvKey.VOL_UP
            "vol-", "vol_dn", "vol_down", "volume_down", "volume-", "vol_minus", "volumedown", "voldown", "vol_less", "vme" -> TvKey.VOL_DOWN
            "ch+", "ch_up", "ch_next", "channel_up", "channel+", "prog+", "prog_up", "p+", "chup", "chan_up", "channelup" -> TvKey.CH_UP
            "ch-", "ch_dn", "ch_down", "ch_prev", "channel_down", "channel-", "prog-", "prog_down", "p-", "chdown", "chan_down", "channeldown" -> TvKey.CH_DOWN
            "source", "input", "tv_av", "av", "input_select", "tv_video", "video", "ext", "hdmi", "aux", "av_tv" -> TvKey.SOURCE
            "up", "cursor_up", "dpad_up", "nav_up", "dir_up", "arrow_up", "high" -> TvKey.DPAD_UP
            "down", "dn", "cursor_down", "dpad_down", "nav_down", "dir_down", "arrow_down" -> TvKey.DPAD_DOWN
            "left", "cursor_left", "dpad_left", "nav_left", "dir_left", "arrow_left" -> TvKey.DPAD_LEFT
            "right", "cursor_right", "dpad_right", "nav_right", "dir_right", "arrow_right" -> TvKey.DPAD_RIGHT
            "ok", "enter", "select", "cursor_enter", "dpad_center", "confirm", "center" -> TvKey.DPAD_CENTER
            "back", "return", "prev_ch", "channel_previous", "last", "recall", "prev" -> TvKey.BACK
            "home", "smart", "smart_hub", "hub", "portal", "internet", "apps", "homee", "mi" -> TvKey.HOME
            "menu", "setup", "settings", "main_menu", "system_menu", "options", "tools", "more", "hamberg" -> TvKey.MENU
            "exit", "cancel", "clear", "quit", "end" -> TvKey.EXIT
            else -> null
        }
    }

    private val WHITESPACE_REGEX = "\\s+".toRegex()
    private val NON_KEY_TOKEN_REGEX = "[^a-z0-9+_-]+".toRegex()
}
