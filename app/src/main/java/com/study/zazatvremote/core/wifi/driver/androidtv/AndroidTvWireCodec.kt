package com.study.zazatvremote.core.wifi.driver.androidtv

import com.study.zazatvremote.domain.model.TvKey
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey

/**
 * Bộ mã hóa/giải mã khung nhị phân Protobuf varint-delimited cho Android TV Remote v2:
 * - Polo Pairing (:6467): PairingRequest(10), PairingOption(20), PairingConfiguration(30), PairingSecret(40)
 * - RemoteMessage (:6466): RemoteConfigure(1), RemoteSetActive(2), RemotePingRequest(8), RemotePingResponse(9), RemoteKeyInject(10)
 */
object AndroidTvWireCodec {

    const val PROTOCOL_VERSION = 2
    const val STATUS_OK = 200

    data class ParsedPairingMessage(
        val status: Int = 0,
        val hasRequestAck: Boolean = false,
        val hasOption: Boolean = false,
        val hasConfigAck: Boolean = false,
        val hasSecretAck: Boolean = false
    )

    data class ParsedRemoteMessage(
        val hasConfigure: Boolean = false,
        val hasSetActive: Boolean = false,
        val hasError: Boolean = false,
        val pingRequestVal: Int? = null,
        val pingResponseVal: Int? = null,
        val injectedKeyCode: Int? = null
    )

    fun writeVarintFrame(out: OutputStream, payload: ByteArray) {
        val frame = ByteArrayOutputStream(payload.size + 5)
        writeRawVarintUnsigned(frame, payload.size)
        frame.write(payload)
        out.write(frame.toByteArray())
        out.flush()
    }

    fun readVarintFrame(inp: InputStream, maxBytes: Int = 65_536): ByteArray? {
        var shift = 0
        var length = 0
        while (shift < 35) {
            val b = inp.read()
            if (b < 0) {
                if (shift == 0) return null
                throw EOFException("Đóng luồng giữa chừng khi đọc độ dài khung Android TV")
            }
            length = length or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        if (length == 0) return ByteArray(0)
        if (length < 0 || length > maxBytes) {
            throw IOException("Kích thước khung Android TV vượt ngưỡng an toàn: $length")
        }
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val r = inp.read(buf, offset, length - offset)
            if (r < 0) throw EOFException("Đóng luồng khi đọc nội dung khung Android TV")
            offset += r
        }
        return buf
    }

    fun buildPairingRequest(
        serviceName: String = "atvremote",
        clientName: String = "Zaza TV Remote"
    ): ByteArray {
        val inner = pbString(1, serviceName) + pbString(2, clientName)
        return pbVarintField(1, PROTOCOL_VERSION) + pbVarintField(2, STATUS_OK) + pbBytes(10, inner)
    }

    fun buildPairingOption(): ByteArray {
        val encoding = pbVarintField(1, 3) + pbVarintField(2, 6)
        val inner = pbBytes(1, encoding) + pbVarintField(3, 1)
        return pbVarintField(1, PROTOCOL_VERSION) + pbVarintField(2, STATUS_OK) + pbBytes(20, inner)
    }

    fun buildPairingConfiguration(): ByteArray {
        val encoding = pbVarintField(1, 3) + pbVarintField(2, 6)
        val inner = pbBytes(1, encoding) + pbVarintField(2, 1)
        return pbVarintField(1, PROTOCOL_VERSION) + pbVarintField(2, STATUS_OK) + pbBytes(30, inner)
    }

    fun buildPairingSecret(secretDigest: ByteArray): ByteArray {
        val inner = pbBytes(1, secretDigest)
        return pbVarintField(1, PROTOCOL_VERSION) + pbVarintField(2, STATUS_OK) + pbBytes(40, inner)
    }

    fun buildServerAckForTest(fieldTag: Int, status: Int = STATUS_OK): ByteArray =
        pbVarintField(1, PROTOCOL_VERSION) + pbVarintField(2, status) + pbBytes(fieldTag, ByteArray(0))

    fun parsePairingMessage(bytes: ByteArray): ParsedPairingMessage {
        var status = 0
        var reqAck = false
        var opt = false
        var cfgAck = false
        var secAck = false
        scanProtobufFields(bytes) { fieldNum, wireType, valueInt, _ ->
            when {
                fieldNum == 2 && wireType == 0 -> status = valueInt
                fieldNum == 11 -> reqAck = true
                fieldNum == 20 -> opt = true
                fieldNum == 31 -> cfgAck = true
                fieldNum == 41 -> secAck = true
            }
        }
        return ParsedPairingMessage(status, reqAck, opt, cfgAck, secAck)
    }

    fun certFingerprintSha256(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256")
            .digest(cert.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun computePairingSecretHash(
        clientCert: X509Certificate,
        serverCert: X509Certificate,
        pinCode: String
    ): Result<ByteArray> = runCatching {
        val clean = pinCode.trim().uppercase()
        require(clean.length == 6 && clean.all { it in '0'..'9' || it in 'A'..'F' }) {
            "Mã PIN Android TV / Google TV phải gồm đúng 6 ký tự hệ thập lục phân (0-9, A-F)"
        }
        val expectedCheckByte = clean.substring(0, 2).toInt(16)
        val suffixNonce = byteArrayOf(
            clean.substring(2, 4).toInt(16).toByte(),
            clean.substring(4, 6).toInt(16).toByte()
        )

        val clientPub = clientCert.publicKey as? RSAPublicKey
            ?: throw IllegalStateException("Chứng chỉ client không phải khóa RSA")
        val serverPub = serverCert.publicKey as? RSAPublicKey
            ?: throw IllegalStateException("Chứng chỉ TV không phải khóa RSA")

        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(unsignedBigEndian(clientPub.modulus))
            update(unsignedBigEndian(clientPub.publicExponent))
            update(unsignedBigEndian(serverPub.modulus))
            update(unsignedBigEndian(serverPub.publicExponent))
            update(suffixNonce)
        }.digest()

        val actualFirstByte = digest[0].toInt() and 0xFF
        require(actualFirstByte == expectedCheckByte) {
            "Mã PIN '$clean' không khớp mã hiển thị trên màn hình TV (sai byte kiểm tra)"
        }
        digest
    }

    fun buildRemoteConfigure(
        model: String = "ZazaRemote",
        vendor: String = "Study",
        packageName: String = "com.study.zazatvremote",
        appVersion: String = "1.0.0"
    ): ByteArray {
        val devInfo = pbString(1, model) +
            pbString(2, vendor) +
            pbVarintField(3, 1) +
            pbString(4, "1") +
            pbString(5, packageName) +
            pbString(6, appVersion)
        val cfg = pbVarintField(1, 622) + pbBytes(2, devInfo)
        return pbBytes(1, cfg)
    }

    fun buildRemoteSetActive(activeFlags: Int = 622): ByteArray =
        pbBytes(2, pbVarintField(1, activeFlags))

    fun buildRemotePingResponse(val1: Int): ByteArray =
        pbBytes(9, pbVarintField(1, val1))

    fun buildServerPingRequestForTest(val1: Int): ByteArray =
        pbBytes(8, pbVarintField(1, val1))

    fun buildRemoteKeyInject(key: TvKey): ByteArray {
        val keyCode = mapAndroidKeyCode(key)
        val inner = pbVarintField(1, keyCode) + pbVarintField(2, 3)
        return pbBytes(10, inner)
    }

    fun parseRemoteMessage(bytes: ByteArray): ParsedRemoteMessage {
        var hasCfg = false
        var hasActive = false
        var hasErr = false
        var pingReq: Int? = null
        var pingResp: Int? = null
        var keyInject: Int? = null

        scanProtobufFields(bytes) { fieldNum, wireType, _, subBytes ->
            when (fieldNum) {
                1 -> hasCfg = true
                2 -> hasActive = true
                3 -> hasErr = true
                8 -> if (wireType == 2 && subBytes != null) {
                    pingReq = extractFirstVarintTag1(subBytes) ?: 0
                }
                9 -> if (wireType == 2 && subBytes != null) {
                    pingResp = extractFirstVarintTag1(subBytes) ?: 0
                }
                10 -> if (wireType == 2 && subBytes != null) {
                    keyInject = extractFirstVarintTag1(subBytes)
                }
            }
        }
        return ParsedRemoteMessage(hasCfg, hasActive, hasErr, pingReq, pingResp, keyInject)
    }

    fun mapAndroidKeyCode(key: TvKey): Int = when (key) {
        TvKey.POWER -> 26
        TvKey.SOURCE -> 178
        TvKey.MUTE -> 164
        TvKey.VOL_UP -> 24
        TvKey.VOL_DOWN -> 25
        TvKey.CH_UP -> 166
        TvKey.CH_DOWN -> 167
        TvKey.DPAD_UP -> 19
        TvKey.DPAD_DOWN -> 20
        TvKey.DPAD_LEFT -> 21
        TvKey.DPAD_RIGHT -> 22
        TvKey.DPAD_CENTER -> 23
        TvKey.BACK -> 4
        TvKey.HOME -> 3
        TvKey.MENU -> 82
        TvKey.EXIT -> 111
        TvKey.NUM_0 -> 7
        TvKey.NUM_1 -> 8
        TvKey.NUM_2 -> 9
        TvKey.NUM_3 -> 10
        TvKey.NUM_4 -> 11
        TvKey.NUM_5 -> 12
        TvKey.NUM_6 -> 13
        TvKey.NUM_7 -> 14
        TvKey.NUM_8 -> 15
        TvKey.NUM_9 -> 16
    }

    private fun extractFirstVarintTag1(bytes: ByteArray): Int? {
        var found: Int? = null
        scanProtobufFields(bytes) { f, w, v, _ ->
            if (f == 1 && w == 0 && found == null) found = v
        }
        return found
    }

    private fun scanProtobufFields(
        bytes: ByteArray,
        visitor: (fieldNum: Int, wireType: Int, varintVal: Int, subBytes: ByteArray?) -> Unit
    ) {
        var idx = 0
        while (idx < bytes.size) {
            val tagPair = readVarintFromArray(bytes, idx) ?: break
            val tag = tagPair.first
            idx = tagPair.second
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07
            when (wireType) {
                0 -> {
                    val valPair = readVarintFromArray(bytes, idx) ?: break
                    idx = valPair.second
                    visitor(fieldNum, 0, valPair.first, null)
                }
                1 -> {
                    if (idx + 8 > bytes.size) break
                    idx += 8
                    visitor(fieldNum, 1, 0, null)
                }
                2 -> {
                    val lenPair = readVarintFromArray(bytes, idx) ?: break
                    val len = lenPair.first
                    idx = lenPair.second
                    if (len < 0 || idx + len > bytes.size) break
                    val sub = bytes.copyOfRange(idx, idx + len)
                    idx += len
                    visitor(fieldNum, 2, 0, sub)
                }
                5 -> {
                    if (idx + 4 > bytes.size) break
                    idx += 4
                    visitor(fieldNum, 5, 0, null)
                }
                else -> break
            }
        }
    }

    /**
     * Đọc đầy đủ Protobuf varint tối đa 10 byte (64-bit) để hỗ trợ cả int32 âm (sign-extended 10 byte) và uint64.
     */
    private fun readVarintFromArray(bytes: ByteArray, start: Int): Pair<Int, Int>? {
        var idx = start
        var shift = 0
        var result = 0L
        while (idx < bytes.size && shift < 70) {
            val b = bytes[idx++].toLong() and 0xFFL
            result = result or ((b and 0x7FL) shl shift)
            if ((b and 0x80L) == 0L) return result.toInt() to idx
            shift += 7
        }
        return null
    }

    private fun pbVarintField(fieldNum: Int, value: Int): ByteArray {
        val out = ByteArrayOutputStream(12)
        writeRawVarintUnsigned(out, (fieldNum shl 3) or 0)
        writeRawVarintSigned32(out, value)
        return out.toByteArray()
    }

    private fun pbString(fieldNum: Int, value: String): ByteArray =
        pbBytes(fieldNum, value.toByteArray(Charsets.UTF_8))

    private fun pbBytes(fieldNum: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 10)
        writeRawVarintUnsigned(out, (fieldNum shl 3) or 2)
        writeRawVarintUnsigned(out, payload.size)
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeRawVarintUnsigned(out: OutputStream, value: Int) {
        var v = value
        while ((v and -128) != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v and 0x7F)
    }

    private fun writeRawVarintSigned32(out: OutputStream, value: Int) {
        if (value >= 0) {
            writeRawVarintUnsigned(out, value)
        } else {
            var v = value.toLong()
            while ((v and -128L) != 0L) {
                out.write(((v and 0x7FL) or 0x80L).toInt())
                v = v ushr 7
            }
            out.write((v and 0x7FL).toInt())
        }
    }

    fun unsignedBigEndian(bi: BigInteger): ByteArray {
        val raw = bi.toByteArray()
        return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
    }
}
