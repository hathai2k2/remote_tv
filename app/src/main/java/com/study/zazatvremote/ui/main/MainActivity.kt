package com.study.zazatvremote.ui.main

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.databinding.ActivityMainBinding
import com.study.zazatvremote.ui.common.IrToastPolicy
import com.study.zazatvremote.ui.common.ToastDisplayer
import com.study.zazatvremote.ui.connect.SmartConnectActivity
import com.study.zazatvremote.ui.ir.AddIrTvActivity
import com.study.zazatvremote.ui.remote.RemoteControlActivity
import com.study.zazatvremote.ui.wifi.AddWifiTvActivity

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: SavedRemoteRepository
    private lateinit var irTransmitter: IrHardwareTransmitter
    private lateinit var adapter: SavedRemoteAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = SavedRemoteRepository(this)
        irTransmitter = IrHardwareTransmitter(this)
        ToastDisplayer.show(
            this,
            IrToastPolicy.startupMessage(
                status = irTransmitter.checkAvailability(),
                isFirstCreate = savedInstanceState == null
            )
        )

        adapter = SavedRemoteAdapter(
            onOpen = { remote ->
                startActivity(RemoteControlActivity.createIntent(this, remote.id))
            },
            onDelete = { remote ->
                repository.delete(remote.id)
                refreshRemotes()
            }
        )

        binding.rvSavedRemotes.layoutManager = LinearLayoutManager(this)
        binding.rvSavedRemotes.adapter = adapter

        binding.btnSmartConnectHub.setOnClickListener {
            startActivity(Intent(this, SmartConnectActivity::class.java))
        }
        binding.btnAddIrTv.setOnClickListener {
            ToastDisplayer.show(
                this,
                IrToastPolicy.enterIrFlowMessage(irTransmitter.checkAvailability())
            )
            startActivity(Intent(this, AddIrTvActivity::class.java))
        }
        binding.btnAddWifiTv.setOnClickListener {
            startActivity(Intent(this, AddWifiTvActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHardwareBanner()
        refreshRemotes()
    }

    private fun refreshHardwareBanner() {
        binding.tvIrHardwareStatus.text = "IR: ${irTransmitter.describeHardwareStatus()}"

        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val active = cm?.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        binding.tvWifiNetworkStatus.text = if (onWifi) {
            "Wi-Fi: Đang kết nối mạng nội bộ (sẵn sàng quét SSDP & điều khiển LAN)"
        } else {
            "Wi-Fi: Chưa kết nối Wi-Fi (hãy bật Wi-Fi cùng mạng với Smart TV)"
        }
    }

    private fun refreshRemotes() {
        val list = repository.getAll()
        adapter.submitList(list)
        binding.tvEmptyState.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }
}
