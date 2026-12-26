package br.com.cinemadiscplayer.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice

data class UsbInterfaceReport(
    val index: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val endpointSummary: String,
    val hasBulkIn: Boolean,
    val hasBulkOut: Boolean
) {
    val isMassStorageBulkOnly: Boolean
        get() = interfaceClass == 8 && interfaceProtocol == 0x50 && hasBulkIn && hasBulkOut
}

data class UsbDeviceReport(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val interfaces: List<UsbInterfaceReport>
) {
    val hasBulkOnlyStorage: Boolean
        get() = interfaces.any { it.isMassStorageBulkOnly }

    val hasUasInterface: Boolean
        get() = interfaces.any { it.interfaceClass == 8 && it.interfaceProtocol == 0x62 }

    fun formatted(): String = buildString {
        appendLine("USB: $deviceName")
        appendLine("VID: 0x%04X  PID: 0x%04X".format(vendorId, productId))
        appendLine("USB Mass Storage BOT: ${if (hasBulkOnlyStorage) "sim" else "não identificado"}")
        appendLine("USB Attached SCSI (UAS): ${if (hasUasInterface) "interface anunciada" else "não identificado"}")
        interfaces.forEach {
            appendLine("Interface ${it.index}: class=0x%02X subclass=0x%02X protocol=0x%02X".format(
                it.interfaceClass, it.interfaceSubclass, it.interfaceProtocol
            ))
            appendLine("  Endpoints: ${it.endpointSummary}")
        }
        append("Nota: BOT/UAS identifica transporte de armazenamento, não comprova que o dispositivo seja uma unidade óptica.")
    }
}

object UsbDriveInspector {
    fun inspect(device: UsbDevice): UsbDeviceReport {
        val reports = (0 until device.interfaceCount).map { index ->
            val usbInterface = device.getInterface(index)
            var bulkIn = false
            var bulkOut = false
            val endpoints = (0 until usbInterface.endpointCount).map { endpointIndex ->
                val endpoint = usbInterface.getEndpoint(endpointIndex)
                if (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (endpoint.direction == UsbConstants.USB_DIR_IN) bulkIn = true
                    if (endpoint.direction == UsbConstants.USB_DIR_OUT) bulkOut = true
                }
                val direction = if (endpoint.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                val type = when (endpoint.type) {
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                    UsbConstants.USB_ENDPOINT_XFER_INT -> "INT"
                    UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISO"
                    else -> "CONTROL"
                }
                "$direction/$type/ep${endpoint.address}/max${endpoint.maxPacketSize}"
            }
            UsbInterfaceReport(
                index = index,
                interfaceClass = usbInterface.interfaceClass,
                interfaceSubclass = usbInterface.interfaceSubclass,
                interfaceProtocol = usbInterface.interfaceProtocol,
                endpointSummary = endpoints.joinToString(),
                hasBulkIn = bulkIn,
                hasBulkOut = bulkOut
            )
        }
        return UsbDeviceReport(device.deviceName, device.vendorId, device.productId, reports)
    }
}
