package com.study.zazatvremote.core.wifi.driver

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey

interface WifiTvDriver {
    suspend fun sendKey(key: TvKey): TransportResult
    suspend fun submitPairingPin(pin: String): TransportResult =
        TransportResult.UnsupportedKey("Giao thức này không yêu cầu nhập mã PIN")
    fun close()
}
