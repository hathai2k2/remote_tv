package com.study.zazatvremote.ui.connect

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.database.IrBrandRepository
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.core.wifi.discovery.NearbyTvScanner
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivitySmartConnectBinding
import com.study.zazatvremote.databinding.DialogManualWifiBinding
import com.study.zazatvremote.domain.model.MajorBrandCatalog
import com.study.zazatvremote.domain.model.MajorBrandEntry
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.ui.common.DialogSubmissionPolicy
import com.study.zazatvremote.ui.common.ManualWifiInputValidator
import com.study.zazatvremote.ui.common.NetworkHttpClient
import com.study.zazatvremote.ui.ir.AddIrTvActivity
import com.study.zazatvremote.ui.remote.RemoteControlActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * Trung tâm kết nối TV thông minh:
 * - Lưới 3x5 gồm 15 hãng & nền tảng lớn (Android, Google TV, Fire TV, Roku, Samsung, TCL, Haier,
 *   LG, Sony, Sharp, Panasonic, Philips, Vizio, Toshiba, Acer).
 * - Tự động quét TV gần đó qua mDNS + SSDP, liên kết trực tiếp vào thẻ hãng tương ứng.
 * - Hỗ trợ kết nối thẳng qua Wi-Fi hoặc chuyển sang tự động Check IR / lưu Hybrid (Wi-Fi + IR).
 */
class SmartConnectActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySmartConnectBinding
    private lateinit var scanner: NearbyTvScanner
    private lateinit var brandRepo: IrBrandRepository
    private lateinit var savedRepo: SavedRemoteRepository
    private lateinit var irTransmitter: IrHardwareTransmitter
    private lateinit var gridAdapter: MajorBrandGridAdapter
    private lateinit var nearbyAdapter: NearbyTvBannerAdapter

    private val discoveredByHost = LinkedHashMap<String, DiscoveredWifiTv>()
    private var scanJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySmartConnectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        scanner = NearbyTvScanner(this, NetworkHttpClient.shared)
        brandRepo = IrBrandRepository(this)
        savedRepo = SavedRemoteRepository(this)
        irTransmitter = IrHardwareTransmitter(this)

        val countMap = brandRepo.getBrandSummaries().associate { it.brandId to it.codeSetCount }

        nearbyAdapter = NearbyTvBannerAdapter(
            onConnectWifi = { tv -> saveAndOpenWifiTv(tv) },
            onCheckIr = { tv ->
                val irBrandId = MajorBrandCatalog.resolvePrimaryIrBrandId(tv)
                startActivity(
                    AddIrTvActivity.createIntent(
                        context = this,
                        preselectBrandId = irBrandId,
                        modelHint = "${tv.friendlyName} ${tv.modelName}".trim(),
                        linkedNearbyTv = tv
                    )
                )
            }
        )
        binding.rvNearbyTvs.layoutManager = LinearLayoutManager(this)
        binding.rvNearbyTvs.adapter = nearbyAdapter

        gridAdapter = MajorBrandGridAdapter(
            entries = MajorBrandCatalog.featuredEntries,
            irCountLookup = { brandId -> countMap[brandId] ?: 0 },
            onSelectBrand = { entry -> showBrandConnectSheet(entry, countMap[entry.irBrandId] ?: 0) }
        )
        binding.rvMajorBrandsGrid.layoutManager = GridLayoutManager(this, 3)
        binding.rvMajorBrandsGrid.adapter = gridAdapter

        binding.btnBackHub.setOnClickListener { finish() }
        binding.btnRescanNearby.setOnClickListener { startNearbyScan() }
        binding.btnAllOtherIrBrands.setOnClickListener {
            startActivity(Intent(this, AddIrTvActivity::class.java))
        }

        startNearbyScan()
    }

    private fun startNearbyScan() {
        scanJob?.cancel()
        discoveredByHost.clear()
        refreshDiscoveredLists()

        scanJob = lifecycleScope.launch {
            scanner.scanNearby(timeoutMs = 4200L)
                .onStart {
                    binding.progressHubScan.visibility = View.VISIBLE
                    binding.btnRescanNearby.isEnabled = false
                    binding.tvHubScanStatus.text =
                        "Đang quét TV gần đây qua mDNS (_androidtvremote2 / _googlecast / _viziocast) + SSDP..."
                }
                .catch { e ->
                    binding.tvHubScanStatus.text =
                        "Không thể quét mạng LAN (${e.message ?: e.javaClass.simpleName}) — bạn vẫn có thể chọn hãng bên dưới."
                }
                .onCompletion { cause ->
                    if (cause is kotlinx.coroutines.CancellationException) return@onCompletion
                    binding.progressHubScan.visibility = View.GONE
                    binding.btnRescanNearby.isEnabled = true
                    val count = discoveredByHost.size
                    binding.tvHubScanStatus.text = if (count > 0) {
                        "Đã tìm thấy $count TV trong mạng gần đây — chạm vào TV hoặc hãng bên dưới để kết nối Wi-Fi / Check IR."
                    } else {
                        "Chưa phát hiện TV bật cùng Wi-Fi — chọn một hãng bên dưới để dò Hồng ngoại (IR) hoặc nhập IP Wi-Fi."
                    }
                }
                .collect { tv ->
                    discoveredByHost[tv.host] = tv
                    refreshDiscoveredLists()
                    binding.tvHubScanStatus.text =
                        "Đang quét... đã phát hiện ${discoveredByHost.size} TV gần đây."
                }
        }
    }

    private fun refreshDiscoveredLists() {
        val list = discoveredByHost.values.toList()
        nearbyAdapter.submitList(list)
        binding.rvNearbyTvs.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        gridAdapter.updateDiscoveredTvs(list)
    }

    private fun showBrandConnectSheet(entry: MajorBrandEntry, irCount: Int) {
        val options = SmartConnectActionBuilder.buildOptionsForBrand(
            entry = entry,
            discoveredTvs = discoveredByHost.values.toList(),
            hasIrHardware = irTransmitter.hasHardwareIr,
            irCodeSetCount = irCount
        )
        val labels = options.map { it.label }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Kết nối ${entry.displayName}")
            .setItems(labels) { _, which ->
                when (val picked = options[which]) {
                    is BrandConnectOption.ConnectNearbyWifi -> saveAndOpenWifiTv(picked.tv)
                    is BrandConnectOption.VerifyIrWithNearbyTv -> {
                        startActivity(
                            AddIrTvActivity.createIntent(
                                context = this,
                                preselectBrandId = picked.irBrandId,
                                modelHint = "${picked.tv.friendlyName} ${picked.tv.modelName}".trim(),
                                linkedNearbyTv = picked.tv
                            )
                        )
                    }
                    is BrandConnectOption.OpenBrandIrMatcher -> {
                        startActivity(
                            AddIrTvActivity.createIntent(
                                context = this,
                                preselectBrandId = picked.irBrandId
                            )
                        )
                    }
                    is BrandConnectOption.ManualWifiByIp -> {
                        showManualIpDialogForBrand(picked.entry)
                    }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun saveAndOpenWifiTv(tv: DiscoveredWifiTv) {
        val saved = tv.toSavedRemote()
        savedRepo.save(saved)
        startActivity(RemoteControlActivity.createIntent(this, saved.id))
        finish()
    }

    private fun showManualIpDialogForBrand(entry: MajorBrandEntry) {
        val dialogBinding = DialogManualWifiBinding.inflate(layoutInflater)
        val protocols = WifiTvProtocol.entries
        dialogBinding.spinnerManualProtocol.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            protocols.map { "${it.displayName} (:${it.defaultPort})" }
        )
        val defaultIdx = protocols.indexOf(entry.defaultWifiProtocol).coerceAtLeast(0)
        dialogBinding.spinnerManualProtocol.setSelection(defaultIdx)
        dialogBinding.etManualName.setText("TV ${entry.displayName}")
        dialogBinding.etManualPort.setText(entry.defaultWifiProtocol.defaultPort.toString())
        dialogBinding.spinnerManualProtocol.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                dialogBinding.etManualPort.setText(protocols[position].defaultPort.toString())
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Nhập IP Wi-Fi • ${entry.displayName}")
            .setView(dialogBinding.root)
            .setPositiveButton("Lưu & Mở", null)
            .setNegativeButton("Hủy", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val proto = protocols[dialogBinding.spinnerManualProtocol.selectedItemPosition]
                val validated = ManualWifiInputValidator.validate(
                    name = dialogBinding.etManualName.text?.toString().orEmpty(),
                    host = dialogBinding.etManualHost.text?.toString().orEmpty(),
                    portText = dialogBinding.etManualPort.text?.toString().orEmpty(),
                    protocol = proto
                )
                if (!DialogSubmissionPolicy.shouldDismissOnSave(validated)) {
                    Toast.makeText(
                        this,
                        validated.exceptionOrNull()?.message ?: "Thông tin không hợp lệ",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                val saved = validated.getOrThrow().copy(brand = entry.displayName)
                savedRepo.save(saved)
                dialog.dismiss()
                startActivity(RemoteControlActivity.createIntent(this, saved.id))
                finish()
            }
        }
        dialog.show()
    }

    override fun onDestroy() {
        scanJob?.cancel()
        super.onDestroy()
    }
}
