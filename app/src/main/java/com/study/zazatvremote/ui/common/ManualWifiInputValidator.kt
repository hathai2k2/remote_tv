package com.study.zazatvremote.ui.common

import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.WifiTvProtocol
import java.util.UUID

object ManualWifiInputValidator {

    private val HOST_REGEX = Regex("^([a-zA-Z0-9-]+\\.)*[a-zA-Z0-9-]+$")

    fun validate(
        name: String,
        host: String,
        portText: String,
        protocol: WifiTvProtocol
    ): Result<SavedTvRemote> = runCatching {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty() || !HOST_REGEX.matches(cleanHost)) {
            throw IllegalArgumentException("Địa chỉ IP hoặc tên miền nội bộ không hợp lệ")
        }

        val port = if (portText.trim().isEmpty()) {
            protocol.defaultPort
        } else {
            val parsed = portText.trim().toIntOrNull()
                ?: throw IllegalArgumentException("Cổng mạng phải là số nguyên từ 1 đến 65535")
            if (parsed !in 1..65535) {
                throw IllegalArgumentException("Cổng mạng vượt ngoài khoảng 1..65535")
            }
            parsed
        }

        val cleanName = name.trim().ifEmpty { "${protocol.displayName.substringBefore(" ")} ($cleanHost)" }
        SavedTvRemote(
            id = "wifi_manual_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            brand = protocol.displayName.substringBefore(" "),
            mode = RemoteMode.WIFI,
            wifiHost = cleanHost,
            wifiPort = port,
            wifiProtocol = protocol
        )
    }
}
