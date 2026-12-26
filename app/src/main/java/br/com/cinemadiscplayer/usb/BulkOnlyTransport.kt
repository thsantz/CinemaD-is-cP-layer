package br.com.cinemadiscplayer.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.Closeable
import java.util.concurrent.atomic.AtomicInteger

/**
 * USB Mass Storage Bulk-Only Transport (BOT).
 *
 * This is a transport layer only. It does not mount filesystems and does not
 * bypass disc encryption. Call it from a worker thread, never the UI thread.
 */
class BulkOnlyTransport(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint,
    private val timeoutMs: Int = 5_000
) : Closeable {

    data class CommandResult(
        val data: ByteArray,
        val residue: Long,
        val status: Int
    )

    class TransportException(message: String) : Exception(message)

    private val tagCounter = AtomicInteger(1)
    private var claimed = false

    init {
        require(bulkIn.type == UsbConstants.USB_ENDPOINT_XFER_BULK)
        require(bulkOut.type == UsbConstants.USB_ENDPOINT_XFER_BULK)
        require(bulkIn.direction == UsbConstants.USB_DIR_IN)
        require(bulkOut.direction == UsbConstants.USB_DIR_OUT)
    }

    fun claim(): Boolean {
        if (claimed) return true
        claimed = connection.claimInterface(usbInterface, true)
        return claimed
    }

    @Synchronized
    @Throws(TransportException::class)
    fun execute(lun: Int, cdb: ByteArray, dataInLength: Int = 0, dataOut: ByteArray? = null): CommandResult {
        if (!claimed) throw TransportException("Interface USB não reivindicada.")
        if (lun !in 0..15) throw TransportException("LUN fora do intervalo BOT.")
        if (cdb.isEmpty() || cdb.size > 16) throw TransportException("CDB SCSI inválido.")
        if (dataInLength < 0) throw TransportException("Comprimento de leitura inválido.")
        if (dataInLength > 0 && dataOut != null) throw TransportException("Direção de dados ambígua.")

        val transferLength = if (dataOut != null) dataOut.size else dataInLength
        val tag = tagCounter.getAndIncrement()
        val cbw = ByteArray(31)
        putLe32(cbw, 0, 0x43425355L)
        putLe32(cbw, 4, tag.toLong() and 0xFFFFFFFFL)
        putLe32(cbw, 8, transferLength.toLong())
        cbw[12] = if (dataInLength > 0) 0x80.toByte() else 0x00
        cbw[13] = lun.toByte()
        cbw[14] = cdb.size.toByte()
        cdb.copyInto(cbw, 15)

        bulkOut(cbw, "CBW")
        val data = when {
            dataInLength > 0 -> bulkIn(dataInLength, "data")
            dataOut != null -> {
                bulkOut(dataOut, "data")
                ByteArray(0)
            }
            else -> ByteArray(0)
        }

        val csw = bulkIn(13, "CSW")
        val signature = getLe32(csw, 0)
        val returnedTag = getLe32(csw, 4)
        val residue = getLe32(csw, 8)
        val status = csw[12].toInt() and 0xFF

        if (signature != 0x53425355L) throw TransportException("Assinatura CSW inválida.")
        if (returnedTag != (tag.toLong() and 0xFFFFFFFFL)) throw TransportException("Tag CSW não corresponde ao CBW.")
        if (status == 2) throw TransportException("Falha BOT: status phase error.")
        if (status != 0) throw TransportException("Comando SCSI rejeitado (CSW status=$status).")

        return CommandResult(data, residue, status)
    }

    private fun bulkOut(bytes: ByteArray, stage: String) {
        val sent = connection.bulkTransfer(bulkOut, bytes, bytes.size, timeoutMs)
        if (sent != bytes.size) throw TransportException("$stage: envio incompleto ($sent/${bytes.size}).")
    }

    private fun bulkIn(length: Int, stage: String): ByteArray {
        val buffer = ByteArray(length)
        val received = connection.bulkTransfer(bulkIn, buffer, length, timeoutMs)
        if (received < 0) throw TransportException("$stage: leitura USB falhou ($received).")
        return if (received == length) buffer else buffer.copyOf(received)
    }

    override fun close() {
        if (claimed) {
            runCatching { connection.releaseInterface(usbInterface) }
            claimed = false
        }
    }

    private fun putLe32(target: ByteArray, offset: Int, value: Long) {
        for (i in 0..3) target[offset + i] = ((value ushr (8 * i)) and 0xFF).toByte()
    }

    private fun getLe32(source: ByteArray, offset: Int): Long =
        (source[offset].toLong() and 0xFF) or
            ((source[offset + 1].toLong() and 0xFF) shl 8) or
            ((source[offset + 2].toLong() and 0xFF) shl 16) or
            ((source[offset + 3].toLong() and 0xFF) shl 24)
}
