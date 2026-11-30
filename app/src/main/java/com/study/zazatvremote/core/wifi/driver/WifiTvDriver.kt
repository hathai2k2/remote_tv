package com.study.zazatvremote.core.wifi.driver

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey

interface WifiTvDriver {
    suspend fun sendKey(key: TvKey): TransportResult
    fun close()
}
