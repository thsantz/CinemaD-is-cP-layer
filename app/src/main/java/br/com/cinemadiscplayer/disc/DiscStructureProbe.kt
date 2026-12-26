package br.com.cinemadiscplayer.disc

import br.com.cinemadiscplayer.usb.BulkOnlyTransport
import br.com.cinemadiscplayer.usb.ScsiMmc

data class DiscStructureReport(
    val iso9660: Boolean,
    val udfAnchorLbas: List<Long>,
    val descriptorVersions: List<Int>,
    val notes: List<String>
) {
    val hasUdf: Boolean get() = udfAnchorLbas.isNotEmpty()
    val summary: String
        get() = buildString {
            appendLine("ISO 9660: ${if (iso9660) "detectado" else "não detectado"}")
            appendLine("UDF Anchor: ${if (hasUdf) udfAnchorLbas.joinToString() else "não detectado"}")
            if (descriptorVersions.isNotEmpty()) appendLine("Versões de descriptor: ${descriptorVersions.distinct().joinToString()}")
            notes.forEach { appendLine(it) }
        }.trim()
}

/**
 * Read-only, bounded probe of standard optical-disc volume descriptors.
 * This is a signature probe, not a complete UDF/ISO filesystem implementation.
 */
object DiscStructureProbe {
    fun probe(bot: BulkOnlyTransport, blockSize: Int = 2048): DiscStructureReport {
        require(blockSize == 2048)
        var iso9660 = false
        val udfLbas = mutableListOf<Long>()
        val versions = mutableListOf<Int>()
        val notes = mutableListOf<String>()

        fun read(lba: Long): ByteArray? = runCatching {
            ScsiMmc.readDataBlocks(bot, lba, 1, blockSize)
        }.getOrNull()?.takeIf { it.size >= blockSize }

        val pvd = read(16)
        if (pvd != null && pvd.size >= 7) {
            iso9660 = pvd[1] == 'C'.code.toByte() &&
                pvd[2] == 'D'.code.toByte() &&
                pvd[3] == '0'.code.toByte() &&
                pvd[4] == '0'.code.toByte() &&
                pvd[5] == '1'.code.toByte()
        } else {
            notes += "Não foi possível ler o descritor ISO 9660 no LBA 16."
        }

        // UDF Anchor Volume Descriptor Pointer is normally located at LBA 256.
        // Additional common anchor locations help identify larger media layouts.
        for (lba in listOf(256L, 512L)) {
            val sector = read(lba) ?: continue
            val tagId = (sector[0].toInt() and 0xFF) or ((sector[1].toInt() and 0xFF) shl 8)
            if (tagId == 2) {
                udfLbas += lba
                val version = (sector[2].toInt() and 0xFF) or ((sector[3].toInt() and 0xFF) shl 8)
                versions += version
            }
        }

        if (!iso9660 && udfLbas.isEmpty()) {
            notes += "Nenhuma assinatura ISO 9660/UDF reconhecida nos setores de sondagem."
        }
        notes += "Sondagem limitada: não monta volumes nem percorre diretórios."
        return DiscStructureReport(iso9660, udfLbas, versions, notes)
    }
}
