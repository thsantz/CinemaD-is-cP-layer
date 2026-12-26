package br.com.cinemadiscplayer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import br.com.cinemadiscplayer.disc.DiscStructureProbe
import br.com.cinemadiscplayer.usb.BulkOnlyTransport
import br.com.cinemadiscplayer.usb.ScsiMmc
import br.com.cinemadiscplayer.usb.UsbDriveInspector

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
                    if (granted && device != null) {
                        statusText.text = "Permissão concedida. Analisando dispositivo…"
                        probeDevice(device)
                    } else {
                        statusText.text = "Permissão USB não concedida."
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
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun refreshDevices() {
        deviceList.removeAllViews()
        val devices = usbManager.deviceList.values.toList()
        statusText.text = if (devices.isEmpty()) {
            "Nenhum dispositivo USB conectado. Conecte um leitor óptico usando um adaptador OTG."
        } else {
            "${devices.size} dispositivo(s) USB detectado(s). Toque em um dispositivo para analisar."
        }

        devices.forEach { device ->
            val report = UsbDriveInspector.inspect(device)
            val item = TextView(this).apply {
                text = report.formatted() + "\n\nTOQUE PARA SOLICITAR PERMISSÃO E TESTAR"
                textSize = 13f
                setTextColor(0xFFE6EDF7.toInt())
                setBackgroundColor(0xFF202938.toInt())
                setPadding(18, 18, 18, 18)
                setOnClickListener { requestUsbPermission(device) }
            }
            deviceList.addView(item, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 })
        }
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val intent = PendingIntent.getBroadcast(
            this,
            device.deviceId,
            Intent(permissionAction).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        usbManager.requestPermission(device, intent)
    }

    /**
     * Performs blocking USB I/O off the main thread. Only probes standard
     * Mass Storage Bulk-Only interfaces; UAS and vendor-specific transports
     * are reported but are not yet driven by this prototype.
     */
    private fun probeDevice(device: UsbDevice) {
        Thread {
            val log = StringBuilder()
            try {
                val report = UsbDriveInspector.inspect(device)
                log.append(report.formatted()).append("\n\n")
                val candidate = (0 until device.interfaceCount)
                    .map { device.getInterface(it) }
                    .firstOrNull { intf ->
                        intf.interfaceClass == 8 && intf.interfaceProtocol == 0x50 &&
                            (0 until intf.endpointCount).any {
                                val ep = intf.getEndpoint(it)
                                ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                                    ep.direction == UsbConstants.USB_DIR_IN
                            } &&
                            (0 until intf.endpointCount).any {
                                val ep = intf.getEndpoint(it)
                                ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                                    ep.direction == UsbConstants.USB_DIR_OUT
                            }
                    }

                if (candidate == null) {
                    log.append("Não foi encontrada interface USB Mass Storage BOT padrão.\n")
                    log.append("Pode ser UAS, dispositivo proprietário ou leitor não exposto ao Android.")
                } else {
                    val input = (0 until candidate.endpointCount)
                        .map { candidate.getEndpoint(it) }
                        .first { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN }
                    val output = (0 until candidate.endpointCount)
                        .map { candidate.getEndpoint(it) }
                        .first { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_OUT }
                    val connection = usbManager.openDevice(device)
                        ?: error("Android não conseguiu abrir o dispositivo USB.")
                    try {
                        BulkOnlyTransport(connection, candidate, input, output).use { bot ->
                        if (!bot.claim()) error("Não foi possível reivindicar a interface USB.")
                        val inquiry = ScsiMmc.inquiry(bot)
                        log.append("SCSI INQUIRY:\n")
                        log.append("Fabricante: ${inquiry.vendor}\n")
                        log.append("Produto: ${inquiry.product}\n")
                        log.append("Revisão: ${inquiry.revision}\n")
                        log.append("Peripheral Device Type: ${inquiry.peripheralType}\n")
                        log.append("Dispositivo óptico (tipo 05h): ${inquiry.isOpticalDevice}\n")
                        if (inquiry.isOpticalDevice) {
                            val ready = runCatching { ScsiMmc.testUnitReady(bot) }
                            if (ready.isSuccess) {
                                log.append("TEST UNIT READY: mídia/unidade pronta.\n")
                                runCatching { ScsiMmc.getDiscProfile(bot) }
                                    .onSuccess { profile ->
                                        log.append("MMC PROFILE: ${profile.name} (0x%04X)\n".format(profile.code))
                                    }
                                    .onFailure { log.append("GET CONFIGURATION: ${it.message}\n") }
                                runCatching { ScsiMmc.readToc(bot) }
                                    .onSuccess { log.append("READ TOC: ${it.size} bytes recebidos.\n") }
                                    .onFailure { log.append("READ TOC: ${it.message}\n") }
                                runCatching { DiscStructureProbe.probe(bot) }
                                    .onSuccess { structure -> log.append("\\nESTRUTURA DO DISCO:\\n${structure.summary}\\n") }
                                    .onFailure { log.append("SONDAGEM UDF/ISO: ${it.message}\\n") }
                            } else {
                                log.append("TEST UNIT READY: ${ready.exceptionOrNull()?.message}\n")
                                runCatching { ScsiMmc.requestSense(bot) }
                                    .onSuccess { sense ->
                                        log.append("REQUEST SENSE: ${sense.description} (key=0x%02X ASC=0x%02X ASCQ=0x%02X)\n".format(sense.key, sense.asc, sense.ascq))
                                    }
                                    .onFailure { log.append("REQUEST SENSE: ${it.message}\n") }
                            }
                        } else {
                            log.append("O dispositivo respondeu ao INQUIRY, mas não se identificou como unidade óptica.\n")
                        }
                        }
                    } finally {
                        connection.close()
                    }
                    connectionCloseHint(log)
                }
            } catch (t: Throwable) {
                log.append("FALHA NA ANÁLISE: ${t.javaClass.simpleName}: ${t.message}")
            }
            runOnUiThread {
                statusText.text = log.toString()
            }
        }.start()
    }

    private fun connectionCloseHint(log: StringBuilder) {
        log.append("\n\nCamada BOT liberada. Teste inicial de comunicação concluído.")
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbReceiver) }
        super.onDestroy()
    }
}
