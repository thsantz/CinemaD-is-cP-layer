package br.com.cinemadiscplayer.usb

/**
 * Small SCSI/MMC command set used to identify a device and query optical media.
 * Commands are sent through USB BOT; actual drive support varies by firmware.
 */
object ScsiMmc {
    data class Inquiry(
        val peripheralType: Int,
        val removable: Boolean,
        val vendor: String,
        val product: String,
        val revision: String
    ) {
        val isOpticalDevice: Boolean get() = peripheralType == 5
    }

    data class Capacity(val lastLba: Long, val blockLength: Long) {
        val blockCount: Long get() = lastLba + 1
        val capacityBytes: Long get() = blockCount * blockLength
    }

    fun testUnitReady(bot: BulkOnlyTransport, lun: Int = 0) {
        bot.execute(lun, byteArrayOf(0x00, 0, 0, 0, 0, 0))
    }

    fun inquiry(bot: BulkOnlyTransport, lun: Int = 0): Inquiry {
        val cdb = byteArrayOf(0x12, 0, 0, 0, 96, 0)
        val bytes = bot.execute(lun, cdb, dataInLength = 96).data
        if (bytes.size < 36) throw BulkOnlyTransport.TransportException("INQUIRY retornou dados insuficientes.")
        return Inquiry(
            peripheralType = bytes[0].toInt() and 0x1F,
            removable = (bytes[1].toInt() and 0x80) != 0,
            vendor = ascii(bytes, 8, 8),
            product = ascii(bytes, 16, 16),
            revision = ascii(bytes, 32, 4)
        )
    }

    fun readCapacity10(bot: BulkOnlyTransport, lun: Int = 0): Capacity {
        val cdb = byteArrayOf(0x25, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        val bytes = bot.execute(lun, cdb, dataInLength = 8).data
        if (bytes.size < 8) throw BulkOnlyTransport.TransportException("READ CAPACITY retornou dados insuficientes.")
        val lastLba = be32(bytes, 0)
        val blockLength = be32(bytes, 4)
        if (blockLength == 0L) throw BulkOnlyTransport.TransportException("Tamanho de bloco inválido.")
        return Capacity(lastLba, blockLength)
    }

    /** READ TOC/PMA/ATIP format 0: standard track/session TOC. */
    fun readToc(bot: BulkOnlyTransport, allocationLength: Int = 804, lun: Int = 0): ByteArray {
        require(allocationLength in 4..804)
        val cdb = byteArrayOf(
            0x43, 0x00, 0x00, 0x00, 0x00, 0x00,
            ((allocationLength ushr 8) and 0xFF).toByte(),
            (allocationLength and 0xFF).toByte(),
            0x00, 0x00
        )
        return bot.execute(lun, cdb, dataInLength = allocationLength).data
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String =
        bytes.copyOfRange(offset, offset + length).toString(Charsets.US_ASCII).trim()

    private fun be32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
