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

    data class Sense(
        val responseCode: Int,
        val key: Int,
        val asc: Int,
        val ascq: Int
    ) {
        val description: String
            get() = when (key) {
                0x02 -> when (asc) {
                    0x3A -> "Nenhuma mídia inserida."
                    0x04 -> "Unidade ocupada ou em preparação."
                    else -> "Unidade não pronta."
                }
                0x03 -> "Erro de leitura ou mídia."
                0x05 -> "Comando ou parâmetro não suportado."
                0x06 -> "A mídia ou unidade mudou."
                0x07 -> "Proteção contra gravação."
                else -> "Sense key 0x%02X ASC 0x%02X ASCQ 0x%02X".format(key, asc, ascq)
            }
    }

    data class Capacity(val lastLba: Long, val blockLength: Long) {
        val blockCount: Long get() = lastLba + 1
        val capacityBytes: Long get() = blockCount * blockLength
    }

    data class DiscProfile(val code: Int, val name: String) {
        val isDvd: Boolean get() = code in 0x0010..0x001A
        val isBluRay: Boolean get() = code in 0x0040..0x0043
    }

    private val profileNames = mapOf(
        0x0008 to "CD-ROM", 0x0009 to "CD-R", 0x000A to "CD-RW",
        0x0010 to "DVD-ROM", 0x0011 to "DVD-R Sequential",
        0x0012 to "DVD-RAM", 0x0013 to "DVD-RW Restricted Overwrite",
        0x0014 to "DVD-RW Sequential", 0x0015 to "DVD-R DL Sequential",
        0x0016 to "DVD-R DL Layer Jump", 0x001A to "DVD+RW",
        0x001B to "DVD+R", 0x002A to "DVD+RW DL", 0x002B to "DVD+R DL",
        0x0040 to "BD-ROM", 0x0041 to "BD-R Sequential",
        0x0042 to "BD-R Random", 0x0043 to "BD-RE"
    )

    fun testUnitReady(bot: BulkOnlyTransport, lun: Int = 0) {
        bot.execute(lun, byteArrayOf(0x00, 0, 0, 0, 0, 0))
    }

    fun requestSense(bot: BulkOnlyTransport, lun: Int = 0): Sense {
        val cdb = byteArrayOf(0x03, 0, 0, 0, 18, 0)
        val bytes = bot.execute(lun, cdb, dataInLength = 18).data
        if (bytes.size < 14) throw BulkOnlyTransport.TransportException("REQUEST SENSE retornou dados insuficientes.")
        return Sense(
            responseCode = bytes[0].toInt() and 0x7F,
            key = bytes[2].toInt() and 0x0F,
            asc = bytes[12].toInt() and 0xFF,
            ascq = bytes[13].toInt() and 0xFF
        )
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

    /** GET CONFIGURATION: reports the current MMC media profile. */
    fun getDiscProfile(bot: BulkOnlyTransport, lun: Int = 0): DiscProfile {
        val cdb = byteArrayOf(
            0x46, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00,
            0x00, 0x08,
            0x00
        )
        val bytes = bot.execute(lun, cdb, dataInLength = 8).data
        if (bytes.size < 8) throw BulkOnlyTransport.TransportException("GET CONFIGURATION retornou dados insuficientes.")
        val profile = ((bytes[6].toInt() and 0xFF) shl 8) or (bytes[7].toInt() and 0xFF)
        return DiscProfile(profile, profileNames[profile] ?: "Perfil desconhecido (0x%04X)".format(profile))
    }

    /**
     * READ(10) for data sectors. Limit is intentionally small to avoid
     * large allocations and keep USB diagnostics responsive.
     */
    fun readDataBlocks(
        bot: BulkOnlyTransport,
        lba: Long,
        blockCount: Int,
        blockSize: Int = 2048,
        lun: Int = 0
    ): ByteArray {
        require(lba in 0..0xFFFFFFFFL)
        require(blockCount in 1..32)
        require(blockSize == 2048) { "READ(10) usa o tamanho lógico de bloco; leitura raw de CD exige READ CD." }
        require(lba + blockCount - 1 <= 0xFFFFFFFFL)
        val cdb = byteArrayOf(
            0x28, 0x00,
            ((lba ushr 24) and 0xFF).toByte(),
            ((lba ushr 16) and 0xFF).toByte(),
            ((lba ushr 8) and 0xFF).toByte(),
            (lba and 0xFF).toByte(),
            0x00,
            ((blockCount ushr 8) and 0xFF).toByte(),
            (blockCount and 0xFF).toByte(),
            0x00
        )
        return bot.execute(lun, cdb, dataInLength = blockCount * blockSize).data
    }

    /** READ TOC/PMA/ATIP format 0: standard track/session TOC. */
    fun readToc(bot: BulkOnlyTransport, allocationLength: Int = 804, lun: Int = 0): ByteArray {
        require(allocationLength in 4..804)
        val cdb = byteArrayOf(
            0x43, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00,
            ((allocationLength ushr 8) and 0xFF).toByte(),
            (allocationLength and 0xFF).toByte(),
            0x00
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
