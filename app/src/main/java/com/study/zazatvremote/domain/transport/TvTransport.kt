package com.study.zazatvremote.domain.transport

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey

interface TvTransport {
    suspend fun sendKey(key: TvKey): TransportResult
    fun close()
}
