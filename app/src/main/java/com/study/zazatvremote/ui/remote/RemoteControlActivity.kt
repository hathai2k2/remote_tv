package com.study.zazatvremote.ui.remote

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.study.zazatvremote.core.hybrid.HybridTvTransport
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.IrTvTransport
import com.study.zazatvremote.core.wifi.WifiTvTransport
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivityRemoteControlBinding
import com.study.zazatvremote.databinding.BottomSheetNumpadBinding
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.transport.TvTransport
import com.study.zazatvremote.ui.common.HapticHelper
import com.study.zazatvremote.ui.common.IrToastPolicy
import com.study.zazatvremote.ui.common.NetworkHttpClient
import com.study.zazatvremote.ui.common.ToastDisplayer
import com.study.zazatvremote.ui.common.TransportLogFormatter
import kotlinx.coroutines.launch
import java.io.File

class RemoteControlActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemoteControlBinding
    private lateinit var repository: SavedRemoteRepository
    private var transport: TvTransport? = null
    private var currentRemote: SavedTvRemote? = null
    private var activePinDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemoteControlBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = SavedRemoteRepository(this)
        val remoteId = intent.getStringExtra(EXTRA_REMOTE_ID).orEmpty()
        val remote = repository.getById(remoteId)
        if (remote == null) {
            ToastDisplayer.show(this, "Không tìm thấy dữ liệu điều khiển")
            finish()
            return
        }
        currentRemote = remote
        setupHeaderAndTransport(remote, isFirstCreate = savedInstanceState == null)
        bindAllButtons()
    }

    private fun setupHeaderAndTransport(remote: SavedTvRemote, isFirstCreate: Boolean) {
        binding.tvRemoteTitle.text = remote.name
        val certDir = File(noBackupFilesDir, "atv_cert")

        when (remote.mode) {
            RemoteMode.IR -> {
                val proto = remote.irKeys.values.firstOrNull()?.protocol?.displayName ?: "IR"
                binding.tvRemoteConnectionMeta.text = "Hồng ngoại (IR) • ${remote.brand} • $proto"
                val irTx = IrHardwareTransmitter(this)
                if (isFirstCreate) {
                    ToastDisplayer.show(this, IrToastPolicy.enterIrFlowMessage(irTx.checkAvailability()))
                }
                transport = IrTvTransport(remote, irTx)
            }

            RemoteMode.HYBRID -> {
                val wifiProto = remote.wifiProtocol?.displayName ?: "Wi-Fi"
                binding.tvRemoteConnectionMeta.text =
                    "Hybrid (Wi-Fi + IR) • ${remote.wifiHost} • $wifiProto"
                val irTx = IrHardwareTransmitter(this)
                val wifiTx = buildWifiTransport(remote, certDir)
                val irTransport = IrTvTransport(remote, irTx)
                transport = HybridTvTransport(wifiTx, irTransport, irTx)
            }

            RemoteMode.WIFI -> {
                val proto = remote.wifiProtocol?.displayName ?: "Wi-Fi"
                binding.tvRemoteConnectionMeta.text =
                    "Wi-Fi LAN • ${remote.wifiHost}:${remote.wifiPort} • $proto"
                transport = buildWifiTransport(remote, certDir)
            }
        }
    }

    private fun buildWifiTransport(remote: SavedTvRemote, certDir: File): WifiTvTransport =
        WifiTvTransport(
            remote = remote,
            httpClient = NetworkHttpClient.shared,
            certDir = certDir,
            onTokenUpdated = { newToken ->
                repository.updateAuthToken(remote.id, newToken)
                if (newToken.isNotBlank()) {
                    runOnUiThread {
                        binding.tvDiagnosticBar.text =
                            "[ĐÃ LƯU KHÓA] Ghép đôi thành công, khóa xác thực đã được lưu cho các lần mở sau."
                    }
                }
            }
        )

    private fun bindAllButtons() {
        binding.btnBackRemote.setOnClickListener { finish() }
        binding.btnOpenNumpad.setOnClickListener { showNumpadSheet() }

        val keyMap = mapOf(
            binding.btnKeyPower to TvKey.POWER,
            binding.btnKeySource to TvKey.SOURCE,
            binding.btnKeyMute to TvKey.MUTE,
            binding.btnKeyUp to TvKey.DPAD_UP,
            binding.btnKeyDown to TvKey.DPAD_DOWN,
            binding.btnKeyLeft to TvKey.DPAD_LEFT,
            binding.btnKeyRight to TvKey.DPAD_RIGHT,
            binding.btnKeyOk to TvKey.DPAD_CENTER,
            binding.btnKeyBack to TvKey.BACK,
            binding.btnKeyHome to TvKey.HOME,
            binding.btnKeyMenu to TvKey.MENU,
            binding.btnKeyExit to TvKey.EXIT,
            binding.btnKeyVolUp to TvKey.VOL_UP,
            binding.btnKeyVolDown to TvKey.VOL_DOWN,
            binding.btnKeyChUp to TvKey.CH_UP,
            binding.btnKeyChDown to TvKey.CH_DOWN
        )

        for ((button, tvKey) in keyMap) {
            button.setOnClickListener { dispatchKey(tvKey) }
        }
    }

    private fun showNumpadSheet() {
        val dialog = BottomSheetDialog(this)
        val sheet = BottomSheetNumpadBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)

        val digitMap = mapOf(
            sheet.btnNum0 to TvKey.NUM_0,
            sheet.btnNum1 to TvKey.NUM_1,
            sheet.btnNum2 to TvKey.NUM_2,
            sheet.btnNum3 to TvKey.NUM_3,
            sheet.btnNum4 to TvKey.NUM_4,
            sheet.btnNum5 to TvKey.NUM_5,
            sheet.btnNum6 to TvKey.NUM_6,
            sheet.btnNum7 to TvKey.NUM_7,
            sheet.btnNum8 to TvKey.NUM_8,
            sheet.btnNum9 to TvKey.NUM_9
        )

        for ((btn, key) in digitMap) {
            btn.setOnClickListener { dispatchKey(key) }
        }
        dialog.show()
    }

    private fun dispatchKey(key: TvKey) {
        val activeTransport = transport ?: return
        HapticHelper.tick(this)
        binding.tvDiagnosticBar.text = "Đang gửi phím '${key.labelVi}'..."
        lifecycleScope.launch {
            val result = activeTransport.sendKey(key)
            binding.tvDiagnosticBar.text = TransportLogFormatter.format(key, result)

            when (result) {
                is TransportResult.PairingPinRequired -> {
                    showPairingPinDialog(result, retryKey = key)
                }
                is TransportResult.PairingRequired -> {
                    ToastDisplayer.show(this@RemoteControlActivity, result.instruction, Toast.LENGTH_LONG)
                }
                else -> {
                    ToastDisplayer.show(
                        this@RemoteControlActivity,
                        IrToastPolicy.transmitResultMessage(key, result)
                    )
                }
            }
        }
    }

    private fun showPairingPinDialog(pinReq: TransportResult.PairingPinRequired, retryKey: TvKey) {
        val activeTransport = transport ?: return
        activePinDialog?.dismiss()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            hint = pinReq.pinHint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            isSingleLine = true
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Nhập mã ghép đôi trên TV")
            .setMessage(pinReq.instruction)
            .setView(container)
            .setPositiveButton("Xác nhận & Gửi phím", null)
            .setNegativeButton("Hủy", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pinText = input.text?.toString().orEmpty().trim()
                if (pinText.isEmpty()) {
                    ToastDisplayer.show(this, "Hãy nhập mã hiển thị trên màn hình TV")
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                lifecycleScope.launch {
                    val verifyRes = activeTransport.submitPairingPin(pinText)
                    if (isFinishing || isDestroyed || !dialog.isShowing) return@launch
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    when (verifyRes) {
                        is TransportResult.Success -> {
                            dialog.dismiss()
                            ToastDisplayer.show(this@RemoteControlActivity, verifyRes.detail)
                            dispatchKey(retryKey)
                        }
                        is TransportResult.PairingPinRequired -> {
                            binding.tvDiagnosticBar.text = verifyRes.instruction
                            ToastDisplayer.show(this@RemoteControlActivity, verifyRes.instruction, Toast.LENGTH_LONG)
                        }
                        is TransportResult.NetworkError -> {
                            dialog.dismiss()
                            binding.tvDiagnosticBar.text = verifyRes.reason
                            ToastDisplayer.show(this@RemoteControlActivity, verifyRes.reason, Toast.LENGTH_LONG)
                        }
                        else -> dialog.dismiss()
                    }
                }
            }
        }
        activePinDialog = dialog
        dialog.show()
    }

    override fun onDestroy() {
        activePinDialog?.dismiss()
        activePinDialog = null
        transport?.close()
        transport = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_REMOTE_ID = "extra_remote_id"

        fun createIntent(context: Context, remoteId: String): Intent =
            Intent(context, RemoteControlActivity::class.java).putExtra(EXTRA_REMOTE_ID, remoteId)
    }
}
