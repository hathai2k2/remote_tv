package com.study.zazatvremote.ui.connect

import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.domain.model.MajorBrandCatalog
import com.study.zazatvremote.domain.model.MajorBrandEntry

sealed class BrandConnectOption(val label: String) {
    data class ConnectNearbyWifi(val tv: DiscoveredWifiTv) : BrandConnectOption(
        "Kết nối Wi-Fi ngay: ${tv.friendlyName} (${tv.host} • ${tv.protocol.displayName})"
    )

    data class VerifyIrWithNearbyTv(val tv: DiscoveredWifiTv, val irBrandId: String) : BrandConnectOption(
        "Tự động Check IR & Lưu Hybrid (Wi-Fi + IR): ${tv.friendlyName}"
    )

    data class OpenBrandIrMatcher(val irBrandId: String, val displayName: String, val codeSetCount: Int) : BrandConnectOption(
        "Dò mã Hồng ngoại (IR) cho $displayName ($codeSetCount bộ mã)"
    )

    data class ManualWifiByIp(val entry: MajorBrandEntry) : BrandConnectOption(
        "Nhập địa chỉ IP Wi-Fi thủ công (${entry.defaultWifiProtocol.displayName})"
    )
}

object SmartConnectActionBuilder {

    fun filterMatchingTvs(entry: MajorBrandEntry, discoveredTvs: List<DiscoveredWifiTv>): List<DiscoveredWifiTv> =
        discoveredTvs.filter { tv -> entry.id in MajorBrandCatalog.matchHubIds(tv) }

    fun buildCardSubtitle(
        entry: MajorBrandEntry,
        discoveredTvs: List<DiscoveredWifiTv>,
        irCodeSetCount: Int
    ): String {
        val matched = filterMatchingTvs(entry, discoveredTvs)
        return if (matched.isNotEmpty()) {
            "• ${matched.size} TV gần đây"
        } else {
            "$irCodeSetCount mã IR • Wi-Fi"
        }
    }

    fun buildOptionsForBrand(
        entry: MajorBrandEntry,
        discoveredTvs: List<DiscoveredWifiTv>,
        hasIrHardware: Boolean,
        irCodeSetCount: Int
    ): List<BrandConnectOption> {
        val options = ArrayList<BrandConnectOption>()
        val matched = filterMatchingTvs(entry, discoveredTvs)

        for (tv in matched) {
            options.add(BrandConnectOption.ConnectNearbyWifi(tv))
            if (hasIrHardware) {
                val bestIrBrand = MajorBrandCatalog.resolvePrimaryIrBrandId(tv)
                options.add(BrandConnectOption.VerifyIrWithNearbyTv(tv, bestIrBrand))
            }
        }

        if (hasIrHardware) {
            options.add(BrandConnectOption.OpenBrandIrMatcher(entry.irBrandId, entry.displayName, irCodeSetCount))
            options.add(BrandConnectOption.ManualWifiByIp(entry))
        } else {
            options.add(BrandConnectOption.ManualWifiByIp(entry))
            options.add(BrandConnectOption.OpenBrandIrMatcher(entry.irBrandId, entry.displayName, irCodeSetCount))
        }

        return options
    }
}
