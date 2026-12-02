package com.study.zazatvremote.ui.wifi

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.study.zazatvremote.core.wifi.discovery.NearbyTvScanner
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivityAddWifiTvBinding
import com.study.zazatvremote.databinding.DialogManualWifiBinding
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.ui.common.DialogSubmissionPolicy
import com.study.zazatvremote.ui.common.ManualWifiInputValidator
import com.study.zazatvremote.ui.common.NetworkHttpClient
import com.study.zazatvremote.ui.remote.RemoteControlActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

class AddWifiTvActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddWifiTvBinding
    private lateinit var scanner: NearbyTvScanner
    private lateinit var repository: SavedRemoteRepository
    private lateinit var adapter: DiscoveredTvAdapter
    private var scanJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddWifiTvBinding.inflate(layoutInflater)
        setContentView(binding.root)

        scanner = NearbyTvScanner(this, NetworkHttpClient.shared)
        repository = SavedRemoteRepository(this)
        adapter = DiscoveredTvAdapter { tv ->
            val saved = tv.toSavedRemote()
            repository.save(saved)
            startActivity(RemoteControlActivity.createIntent(this, saved.id))
            finish()
        }

        binding.rvDiscoveredTvs.layoutManager = LinearLayoutManager(this)
        binding.rvDiscoveredTvs.adapter = adapter

        binding.btnBackWifi.setOnClickListener { finish() }
        binding.btnScanSsdp.setOnClickListener { startLanScan() }
        binding.btnManualIp.setOnClickListener { showManualIpDialog() }

        startLanScan()
    }

    private fun startLanScan() {
        scanJob?.cancel()
        adapter.clear()
        var foundCount = 0

        scanJob = lifecycleScope.launch {
            scanner.scanNearby(timeoutMs = 4000L)
                .onStart {
                    binding.progressScan.visibility = View.VISIBLE
                    binding.btnScanSsdp.isEnabled = false
                    binding.tvScanStatus.text =
                        "Đang quét TV gần đây qua mDNS (_androidtvremote2 / _googlecast / _viziocast) + SSDP..."
                }
                .catch { e ->
                    binding.tvScanStatus.text =
                        "Lỗi quét mạng LAN: ${e.message ?: e.javaClass.simpleName}"
                }
                .onCompletion { cause ->
                    if (cause is kotlinx.coroutines.CancellationException) return@onCompletion
                    binding.progressScan.visibility = View.GONE
                    binding.btnScanSsdp.isEnabled = true
                    if (adapter.itemCount == 0) {
                        binding.tvScanStatus.text =
                            "Không tìm thấy TV phản hồi mDNS/SSDP. Kiểm tra TV đã bật cùng mạng Wi-Fi hoặc bấm 'Nhập IP thủ công'."
                    } else {
                        binding.tvScanStatus.text =
                            "Hoàn tất quét LAN: phát hiện ${adapter.itemCount} Smart TV gần đây."
                    }
                }
                .collect { tv ->
                    adapter.addDevice(tv)
                    foundCount = adapter.itemCount
                    binding.tvScanStatus.text = "Đã tìm thấy ${adapter.itemCount} thiết bị..."
                }
        }
    }

    private fun showManualIpDialog() {
        val dialogBinding = DialogManualWifiBinding.inflate(layoutInflater)
        val protocols = WifiTvProtocol.entries
        dialogBinding.spinnerManualProtocol.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            protocols.map { "${it.displayName} (mặc định :${it.defaultPort})" }
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle("Thêm Smart TV Wi-Fi thủ công")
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
                val saved = validated.getOrThrow()
                repository.save(saved)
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
