package com.study.zazatvremote.ui.ir

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.gson.Gson
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.database.IrBrandRepository
import com.study.zazatvremote.core.ir.database.IrTvBrandSummary
import com.study.zazatvremote.core.ir.database.SmartMatchSession
import com.study.zazatvremote.core.ir.protocol.FlipperIrFileParser
import com.study.zazatvremote.core.ir.protocol.ProntoHexDecoder
import com.study.zazatvremote.core.ir.verification.IrAutoVerifyOutcome
import com.study.zazatvremote.core.ir.verification.IrLanVerifier
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivityAddIrTvBinding
import com.study.zazatvremote.databinding.BottomSheetBrandPickerBinding
import com.study.zazatvremote.databinding.DialogProntoHexBinding
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.ui.common.DialogSubmissionPolicy
import com.study.zazatvremote.ui.common.HapticHelper
import com.study.zazatvremote.ui.common.IrToastPolicy
import com.study.zazatvremote.ui.common.NetworkHttpClient
import com.study.zazatvremote.ui.common.ToastDisplayer
import com.study.zazatvremote.ui.common.TransportLogFormatter
import com.study.zazatvremote.ui.remote.RemoteControlActivity
import kotlinx.coroutines.launch
import java.util.UUID

class AddIrTvActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddIrTvBinding
    private lateinit var brandRepo: IrBrandRepository
    private lateinit var savedRepo: SavedRemoteRepository
    private lateinit var transmitter: IrHardwareTransmitter
    private lateinit var irLanVerifier: IrLanVerifier
    private var selectedSummary: IrTvBrandSummary? = null
    private var currentSession: SmartMatchSession? = null
    private var linkedNearbyTv: DiscoveredWifiTv? = null
    private var initialModelHint: String? = null
    private val popularChipMap = LinkedHashMap<String, Chip>()

    private val importIrLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleImportedIrUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddIrTvBinding.inflate(layoutInflater)
        setContentView(binding.root)

        brandRepo = IrBrandRepository(this)
        savedRepo = SavedRemoteRepository(this)
        transmitter = IrHardwareTransmitter(this)
        irLanVerifier = IrLanVerifier(NetworkHttpClient.shared)

        initialModelHint = intent.getStringExtra(EXTRA_MODEL_HINT)
        linkedNearbyTv = intent.getStringExtra(EXTRA_NEARBY_TV_JSON)?.let { json ->
            runCatching { Gson().fromJson(json, DiscoveredWifiTv::class.java) }.getOrNull()
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.tvIrDbStats.text =
            "Kho offline: ${brandRepo.totalBrandCount} hãng TV • ${brandRepo.totalCodeSetCount} bộ mã thực tế"

        setupNearbyLinkedCard()
        setupPopularBrandChips()
        binding.btnSelectBrand.setOnClickListener { showBrandPickerBottomSheet() }
        binding.btnPickCodeSet.setOnClickListener { showCodeSetPickerBottomSheet() }

        val preselectId = intent.getStringExtra(EXTRA_PRESELECT_BRAND_ID)
        val initialSummary = preselectId?.let { id ->
            brandRepo.getBrandSummaries().firstOrNull { it.brandId == id }
        } ?: brandRepo.getBrandSummaries().firstOrNull()
        initialSummary?.let { selectBrand(it, forceReload = true, applyModelHint = true) }

        binding.btnTestPower.setOnClickListener { testCandidateKey(TvKey.POWER) }
        binding.btnTestVolUp.setOnClickListener { testCandidateKey(TvKey.VOL_UP) }
        binding.btnTestVolDown.setOnClickListener { testCandidateKey(TvKey.VOL_DOWN) }
        binding.btnTestMute.setOnClickListener { testCandidateKey(TvKey.MUTE) }

        binding.btnPrevCodeSet.setOnClickListener {
            val session = currentSession ?: return@setOnClickListener
            if (!session.previousCandidate()) {
                session.wrapToEnd()
                ToastDisplayer.show(
                    this,
                    "Đang ở bộ mã đầu, chuyển sang bộ mã cuối (${session.totalCandidates})"
                )
            }
            renderSession()
        }

        binding.btnNextCodeSet.setOnClickListener {
            val session = currentSession ?: return@setOnClickListener
            if (!session.nextCandidate()) {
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

        binding.btnImportIrFile.setOnClickListener {
            importIrLauncher.launch(arrayOf("*/*"))
        }
        binding.btnOpenProntoHex.setOnClickListener { showProntoHexDialog() }
    }

    private fun setupPopularBrandChips() {
        val topBrands = brandRepo.getPopularBrands(limit = 12)
        binding.chipGroupPopularBrands.removeAllViews()
        popularChipMap.clear()
        for (summary in topBrands) {
            val chip = Chip(this).apply {
                text = "${summary.brandName} (${summary.codeSetCount})"
                isCheckable = true
                setOnClickListener { selectBrand(summary) }
            }
            popularChipMap[summary.brandId] = chip
            binding.chipGroupPopularBrands.addView(chip)
        }
    }

    private fun setupNearbyLinkedCard() {
        val tv = linkedNearbyTv
        if (tv == null) {
            binding.cardNearbyLinkedTv.visibility = View.GONE
            return
        }
        binding.cardNearbyLinkedTv.visibility = View.VISIBLE
        binding.tvLinkedTvTitle.text =
            "TV gần đã nhận diện: ${tv.friendlyName} (${tv.host} • ${tv.protocol.displayName})"
        binding.etRemoteName.setText(tv.friendlyName)

        binding.btnAutoVerifyIrLan.setOnClickListener {
            val session = currentSession ?: return@setOnClickListener
            HapticHelper.tick(this)
            setNavigationEnabled(false)
            binding.tvIrTestLog.text =
                "Đang tự động bắn thử các bộ mã đầu và kiểm tra phản hồi âm thanh/nguồn của '${tv.friendlyName}' qua mạng LAN..."

            lifecycleScope.launch {
                val outcome = try {
                    irLanVerifier.autoScanUntilMatch(
                        session = session,
                        transmitter = transmitter,
                        tv = tv,
                        maxAttempts = 6
                    )
                } finally {
                    setNavigationEnabled(true)
                }
                renderSession()
                val text = when (outcome) {
                    is IrAutoVerifyOutcome.ConfirmedMatch -> outcome.detail
                    is IrAutoVerifyOutcome.NoStateChange -> outcome.detail
                    is IrAutoVerifyOutcome.ManualConfirmationNeeded -> outcome.detail
                    is IrAutoVerifyOutcome.IrHardwareMissing -> outcome.reason
                }
                binding.tvIrTestLog.text = text
                ToastDisplayer.show(this@AddIrTvActivity, text, Toast.LENGTH_LONG)
            }
        }

        binding.btnSaveHybridRemote.setOnClickListener {
            val session = currentSession ?: return@setOnClickListener
            val hybrid = session.buildHybridSavedRemote(
                customName = binding.etRemoteName.text?.toString().orEmpty(),
                discoveredTv = tv
            )
            savedRepo.save(hybrid)
            startActivity(RemoteControlActivity.createIntent(this, hybrid.id))
            finish()
        }
    }

    private fun setNavigationEnabled(enabled: Boolean) {
        binding.btnAutoVerifyIrLan.isEnabled = enabled
        binding.btnSelectBrand.isEnabled = enabled
        binding.btnPickCodeSet.isEnabled = enabled
        binding.btnPrevCodeSet.isEnabled = enabled
        binding.btnNextCodeSet.isEnabled = enabled
        popularChipMap.values.forEach { it.isEnabled = enabled }
    }

    private fun selectBrand(
        summary: IrTvBrandSummary,
        forceReload: Boolean = false,
        applyModelHint: Boolean = false
    ) {
        if (!forceReload && selectedSummary?.brandId == summary.brandId) {
            popularChipMap[summary.brandId]?.isChecked = true
            return
        }
        val brandDetail = brandRepo.getBrandById(summary.brandId)
        if (brandDetail == null || brandDetail.codeSets.isEmpty()) {
            ToastDisplayer.show(this, "Không nạp được dữ liệu hãng ${summary.brandName}")
            return
        }
        selectedSummary = summary
        currentSession = if (applyModelHint && !initialModelHint.isNullOrBlank()) {
            SmartMatchSession.createWithModelHint(brandDetail, initialModelHint)
        } else {
            SmartMatchSession(brandDetail)
        }
        binding.btnSelectBrand.text =
            "${summary.brandName} (${summary.codeSetCount} bộ mã)  •  Chạm để tìm hãng khác"
        if (linkedNearbyTv == null) {
            binding.etRemoteName.setText("TV ${summary.brandName}")
        }

        popularChipMap.forEach { (id, chip) ->
            chip.isChecked = (id == summary.brandId)
        }
        renderSession()
    }

    private fun showBrandPickerBottomSheet() {
        val dialog = BottomSheetDialog(this)
        val sheet = BottomSheetBrandPickerBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)

        sheet.tvPickerStats.text =
            "Tổng cộng ${brandRepo.totalBrandCount} hãng TV • ${brandRepo.totalCodeSetCount} bộ mã đã khử trùng lặp"

        val adapter = IrBrandAdapter { chosen ->
            dialog.dismiss()
            selectBrand(chosen)
        }
        sheet.rvBrands.layoutManager = LinearLayoutManager(this)
        sheet.rvBrands.adapter = adapter
        adapter.submitList(brandRepo.getBrandSummaries())

        sheet.etSearchBrand.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val filtered = brandRepo.searchBrands(s?.toString().orEmpty())
                adapter.submitList(filtered) {
                    sheet.rvBrands.scrollToPosition(0)
                }
                sheet.tvNoBrandMatch.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            }
        })

        dialog.show()
    }

    private fun showCodeSetPickerBottomSheet() {
        val session = currentSession ?: return
        val dialog = BottomSheetDialog(this)
        val sheet = BottomSheetBrandPickerBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)

        sheet.tvPickerTitle.text = "Chọn bộ mã / Model ${session.brand.brandName}"
        sheet.tvPickerStats.text =
            "${session.totalCandidates} bộ mã (các bộ đầu ưu tiên khác sóng Nguồn/Vol để dò nhanh)"
        sheet.etSearchBrand.hint = "Tìm mã remote/model (VD: BN59, AKB, RM-ED, Viera, RC6...)"
        sheet.tvNoBrandMatch.text = "Không có bộ mã nào khớp từ khóa."

        val adapter = IrCodeSetAdapter(
            activeIndexProvider = { session.currentIndex },
            onSelect = { chosen ->
                if (session.jumpTo(chosen.index)) {
                    renderSession()
                }
                dialog.dismiss()
            }
        )
        sheet.rvBrands.layoutManager = LinearLayoutManager(this)
        sheet.rvBrands.adapter = adapter
        adapter.submitList(session.searchCandidates("")) {
            sheet.rvBrands.scrollToPosition(session.currentIndex)
        }

        sheet.etSearchBrand.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val filtered = session.searchCandidates(s?.toString().orEmpty())
                adapter.submitList(filtered) {
                    sheet.rvBrands.scrollToPosition(0)
                }
                sheet.tvNoBrandMatch.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            }
        })

        dialog.show()
    }

    private fun renderSession() {
        val session = currentSession ?: return
        val candidate = session.currentCandidate
        binding.tvCandidateHeader.text =
            "Bộ mã ${session.currentIndex + 1}/${session.totalCandidates}: ${candidate.label}"
        binding.tvCandidateProtocol.text =
            "Giao thức: ${candidate.protocol.displayName} • Hỗ trợ ${candidate.keys.size}/26 phím"
        binding.btnPickCodeSet.text =
            "Danh sách / Tìm nhanh trong ${session.totalCandidates} bộ mã ${session.brand.brandName}"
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

    private fun handleImportedIrUri(uri: Uri) {
        val displayName = queryDisplayName(uri)
        val rawTextResult = runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val maxBytes = 1024 * 1024
                val buffer = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalArgumentException("File quá lớn (> 1 MB), không phải file .ir văn bản")
                    }
                    out.write(buffer, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: throw IllegalArgumentException("Không thể đọc nội dung file đã chọn")
        }

        val parsed = rawTextResult.fold(
            onSuccess = { FlipperIrFileParser.parse(displayName, it) },
            onFailure = { Result.failure(it) }
        )

        parsed.fold(
            onSuccess = { saved ->
                savedRepo.save(saved)
                ToastDisplayer.show(
                    this,
                    "Đã nhập remote '${saved.name}' (${saved.irKeys.size}/26 phím TV)"
                )
                startActivity(RemoteControlActivity.createIntent(this, saved.id))
                finish()
            },
            onFailure = { err ->
                ToastDisplayer.show(
                    this,
                    err.message ?: "File .ir không hợp lệ",
                    Toast.LENGTH_LONG
                )
            }
        )
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        } ?: uri.lastPathSegment
    }.getOrNull()

    companion object {
        private const val EXTRA_PRESELECT_BRAND_ID = "extra_preselect_brand_id"
        private const val EXTRA_MODEL_HINT = "extra_model_hint"
        private const val EXTRA_NEARBY_TV_JSON = "extra_nearby_tv_json"

        fun createIntent(
            context: Context,
            preselectBrandId: String? = null,
            modelHint: String? = null,
            linkedNearbyTv: DiscoveredWifiTv? = null
        ): Intent = Intent(context, AddIrTvActivity::class.java).apply {
            if (!preselectBrandId.isNullOrBlank()) putExtra(EXTRA_PRESELECT_BRAND_ID, preselectBrandId)
            if (!modelHint.isNullOrBlank()) putExtra(EXTRA_MODEL_HINT, modelHint)
            if (linkedNearbyTv != null) putExtra(EXTRA_NEARBY_TV_JSON, Gson().toJson(linkedNearbyTv))
        }
    }
}
