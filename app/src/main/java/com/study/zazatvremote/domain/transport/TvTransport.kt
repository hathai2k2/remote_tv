package com.study.zazatvremote.domain.transport

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey

interface TvTransport {
    suspend fun sendKey(key: TvKey): TransportResult
    suspend fun submitPairingPin(pin: String): TransportResult =
        TransportResult.UnsupportedKey("Thiết bị này không sử dụng mã PIN nhập tay")
    fun close()
}
