package br.com.cinemadiscplayer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var usbManager: UsbManager
    private lateinit var statusText: TextView
    private lateinit var deviceList: LinearLayout
    private val permissionAction = "br.com.cinemadiscplayer.USB_PERMISSION"

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> {
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    statusText.text = if (granted && device != null) {
                        "Permissão USB concedida: ${device.deviceName}"
                    } else {
                        "Permissão USB não concedida."
                    }
                    refreshDevices()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED,
                UsbManager.ACTION_USB_DEVICE_DETACHED -> refreshDevices()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        buildScreen()
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshDevices()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
            setBackgroundColor(0xFF10131A.toInt())
        }
        val title = TextView(this).apply {
            text = "CINEMA DISC PLAYER"
            textSize = 24f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        val subtitle = TextView(this).apply {
            text = "DVD • BLU-RAY • USB OTG"
            textSize = 13f
            setTextColor(0xFF9DA9BA.toInt())
            setPadding(0, 8, 0, 24)
        }
        statusText = TextView(this).apply {
            text = "Preparando detecção USB…"
            textSize = 15f
            setTextColor(0xFFE6EDF7.toInt())
            setPadding(0, 12, 0, 18)
        }
        val scan = TextView(this).apply {
            text = "⟳  ATUALIZAR DISPOSITIVOS"
            textSize = 14f
            setTextColor(0xFF8CC8FF.toInt())
            setPadding(0, 12, 0, 20)
            setOnClickListener { refreshDevices() }
        }
        deviceList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(title)
        root.addView(subtitle)
        root.addView(statusText)
        root.addView(scan)
        root.addView(deviceList)
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
    }

    private fun refreshDevices() {
        deviceList.removeAllViews()
        val devices = usbManager.deviceList.values.toList()
        statusText.text = if (devices.isEmpty()) {
            "Nenhum dispositivo USB conectado. Conecte um leitor óptico usando um adaptador OTG."
        } else {
            "${devices.size} dispositivo(s) USB detectado(s). Isso ainda não confirma que seja um leitor óptico."
        }

        devices.forEach { device ->
            val item = TextView(this).apply {
                text = buildString {
                    append(if (looksLikeOpticalDrive(device)) "LEITOR ÓPTICO?\n" else "DISPOSITIVO USB\n")
                    append("Fabricante ID: 0x${device.vendorId.toString(16)}\n")
                    append("Produto ID: 0x${device.productId.toString(16)}\n")
                    append("Nome: ${device.deviceName}\n")
                    append("Interfaces: ${device.interfaceCount}\n")
                    append("Classe USB: ${device.deviceClass}")
                    append("\n\nTOQUE PARA SOLICITAR PERMISSÃO")
                }
                textSize = 13f
                setTextColor(0xFFE6EDF7.toInt())
                setBackgroundColor(0xFF202938.toInt())
                setPadding(18, 18, 18, 18)
                setOnClickListener { requestUsbPermission(device) }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            deviceList.addView(item, params)
        }
    }

    // Heurística provisória: a confirmação real exige inspeção das interfaces
    // e comandos SCSI/MMC; classe USB mass-storage não prova que seja óptico.
    private fun looksLikeOpticalDrive(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val usbInterface = device.getInterface(i)
            if (usbInterface.interfaceClass == 8) return true
        }
        return false
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val intent = PendingIntent.getBroadcast(
            this,
            0,
            Intent(permissionAction).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        usbManager.requestPermission(device, intent)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbReceiver) }
        super.onDestroy()
    }
}
