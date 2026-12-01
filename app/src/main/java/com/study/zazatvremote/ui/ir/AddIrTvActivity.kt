package com.study.zazatvremote.ui.ir

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.database.IrBrandRepository
import com.study.zazatvremote.core.ir.database.IrTvBrand
import com.study.zazatvremote.core.ir.database.SmartMatchSession
import com.study.zazatvremote.core.ir.protocol.ProntoHexDecoder
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivityAddIrTvBinding
import com.study.zazatvremote.databinding.DialogProntoHexBinding
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.ui.common.DialogSubmissionPolicy
import com.study.zazatvremote.ui.common.HapticHelper
import com.study.zazatvremote.ui.common.IrToastPolicy
import com.study.zazatvremote.ui.common.ToastDisplayer
import com.study.zazatvremote.ui.common.TransportLogFormatter
import com.study.zazatvremote.ui.remote.RemoteControlActivity
import java.util.UUID

class AddIrTvActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddIrTvBinding
    private lateinit var brandRepo: IrBrandRepository
    private lateinit var savedRepo: SavedRemoteRepository
    private lateinit var transmitter: IrHardwareTransmitter
    private var brands: List<IrTvBrand> = emptyList()
    private var currentSession: SmartMatchSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddIrTvBinding.inflate(layoutInflater)
        setContentView(binding.root)

        brandRepo = IrBrandRepository(this)
        savedRepo = SavedRemoteRepository(this)
        transmitter = IrHardwareTransmitter(this)
        brands = brandRepo.getBrands()

        binding.btnBack.setOnClickListener { finish() }

        val brandNames = brands.map { "${it.brandName} (${it.codeSets.size} bộ mã)" }
        binding.spinnerBrand.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            brandNames
        )
        binding.spinnerBrand.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = brands.getOrNull(position) ?: return
                currentSession = SmartMatchSession(selected)
                binding.etRemoteName.setText("TV ${selected.brandName}")
                renderSession()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.btnTestPower.setOnClickListener { testCandidateKey(TvKey.POWER) }
        binding.btnTestVolUp.setOnClickListener { testCandidateKey(TvKey.VOL_UP) }
        binding.btnTestMute.setOnClickListener { testCandidateKey(TvKey.MUTE) }

        binding.btnNextCodeSet.setOnClickListener {
            val session = currentSession ?: return@setOnClickListener
            if (!session.markCurrentRejected()) {
                session.resetToStart()
                ToastDisplayer.show(this, "Đã hết bộ mã của hãng này, quay lại bộ mã 1")
            }
            renderSession()
        }

        binding.btnConfirmSaveIr.setOnClickListener {
            val session = currentSession ?: return@setOnClickListener
            val saved = session.buildSavedRemote(binding.etRemoteName.text?.toString().orEmpty())
            savedRepo.save(saved)
            startActivity(RemoteControlActivity.createIntent(this, saved.id))
            finish()
        }

        binding.btnOpenProntoHex.setOnClickListener { showProntoHexDialog() }
    }

    private fun renderSession() {
        val session = currentSession ?: return
        val candidate = session.currentCandidate
        binding.tvCandidateHeader.text =
            "Bộ mã ${session.currentIndex + 1}/${session.totalCandidates}: ${candidate.label}"
        binding.tvCandidateProtocol.text = "Giao thức: ${candidate.protocol.displayName}"
    }

    private fun testCandidateKey(key: TvKey) {
        val session = currentSession ?: return
        HapticHelper.tick(this)
        val res = session.transmitTestKey(key, transmitter)
        binding.tvIrTestLog.text = TransportLogFormatter.format(key, res)
        ToastDisplayer.show(this, IrToastPolicy.transmitResultMessage(key, res))
    }

    private fun showProntoHexDialog() {
        val dialogBinding = DialogProntoHexBinding.inflate(layoutInflater)
        dialogBinding.etProntoHexPower.setText(
            "0000 006D 0002 0000 0156 00AB 0016 0040"
        )
        val dialog = AlertDialog.Builder(this)
            .setTitle("Nhập mã Pronto Hex (Phím Nguồn)")
            .setView(dialogBinding.root)
            .setNeutralButton("Phát thử", null)
            .setPositiveButton("Lưu Remote", null)
            .setNegativeButton("Đóng", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                HapticHelper.tick(this)
                val raw = dialogBinding.etProntoHexPower.text?.toString().orEmpty()
                val decoded = ProntoHexDecoder.decode(raw)
                val msg = decoded.fold(
                    onSuccess = { TransportLogFormatter.format(TvKey.POWER, transmitter.transmit(it)) },
                    onFailure = { "Lỗi Pronto Hex: ${it.message}" }
                )
                binding.tvIrTestLog.text = msg
                ToastDisplayer.show(this, msg)
                if (DialogSubmissionPolicy.shouldDismissOnPreview()) {
                    dialog.dismiss()
                }
            }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = dialogBinding.etProntoHexPower.text?.toString().orEmpty()
                val decoded = ProntoHexDecoder.decode(raw)
                if (!DialogSubmissionPolicy.shouldDismissOnSave(decoded)) {
                    ToastDisplayer.show(
                        this,
                        decoded.exceptionOrNull()?.message ?: "Mã lỗi",
                        Toast.LENGTH_LONG
                    )
                    return@setOnClickListener
                }
                val customName = dialogBinding.etProntoName.text?.toString()?.trim()
                    .orEmpty()
                    .ifEmpty { "TV Pronto Hex" }
                val baseKeys = currentSession?.currentCandidate?.keys.orEmpty().toMutableMap()
                baseKeys[TvKey.POWER] = IrKeySpec(
                    protocol = IrProtocolType.PRONTO_HEX,
                    prontoHex = raw.trim()
                )
                val saved = SavedTvRemote(
                    id = "ir_pronto_${UUID.randomUUID().toString().take(8)}",
                    name = customName,
                    brand = "Pronto Custom",
                    mode = RemoteMode.IR,
                    irKeys = baseKeys
                )
                savedRepo.save(saved)
                dialog.dismiss()
                startActivity(RemoteControlActivity.createIntent(this, saved.id))
                finish()
            }
        }
        dialog.show()
    }
}
