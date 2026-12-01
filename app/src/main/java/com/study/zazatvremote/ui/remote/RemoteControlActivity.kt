package com.study.zazatvremote.ui.remote

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.IrTvTransport
import com.study.zazatvremote.core.wifi.WifiTvTransport
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivityRemoteControlBinding
import com.study.zazatvremote.databinding.BottomSheetNumpadBinding
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.transport.TvTransport
import com.study.zazatvremote.ui.common.HapticHelper
import com.study.zazatvremote.ui.common.IrToastPolicy
import com.study.zazatvremote.ui.common.NetworkHttpClient
import com.study.zazatvremote.ui.common.ToastDisplayer
import com.study.zazatvremote.ui.common.TransportLogFormatter
import kotlinx.coroutines.launch

class RemoteControlActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemoteControlBinding
    private lateinit var repository: SavedRemoteRepository
    private var transport: TvTransport? = null
    private var currentRemote: SavedTvRemote? = null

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
        if (remote.mode == RemoteMode.IR) {
            val proto = remote.irKeys.values.firstOrNull()?.protocol?.displayName ?: "IR"
            binding.tvRemoteConnectionMeta.text = "Hồng ngoại (IR) • ${remote.brand} • $proto"
            val irTx = IrHardwareTransmitter(this)
            if (isFirstCreate) {
                ToastDisplayer.show(this, IrToastPolicy.enterIrFlowMessage(irTx.checkAvailability()))
            }
            transport = IrTvTransport(remote, irTx)
        } else {
            val proto = remote.wifiProtocol?.displayName ?: "Wi-Fi"
            binding.tvRemoteConnectionMeta.text = "Wi-Fi LAN • ${remote.wifiHost}:${remote.wifiPort} • $proto"
            transport = WifiTvTransport(
                remote = remote,
                httpClient = NetworkHttpClient.shared,
                onTokenUpdated = { newToken ->
                    repository.updateAuthToken(remote.id, newToken)
                    if (newToken.isNotBlank()) {
                        runOnUiThread {
                            binding.tvDiagnosticBar.text =
                                "[ĐÃ LƯU TOKEN] Ghép đôi thành công, khóa xác thực đã được lưu cho các lần mở sau."
                        }
                    }
                }
            )
        }
    }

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
            ToastDisplayer.show(
                this@RemoteControlActivity,
                IrToastPolicy.transmitResultMessage(key, result)
            )
        }
    }

    override fun onDestroy() {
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
