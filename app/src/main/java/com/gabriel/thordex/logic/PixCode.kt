package com.gabriel.thordex.logic

import java.text.Normalizer

/**
 * Gera o "Pix Copia e Cola" (BR Code / EMV) estático, sem valor definido.
 * O mesmo texto vai dentro do QR code; qualquer app de banco lê.
 */
object PixCode {

    private fun field(id: String, value: String): String = id + value.length.toString().padStart(2, '0') + value

    /** Nome e cidade: sem acentos, maiúsculas, limites do padrão (25 e 15 caracteres). */
    private fun clean(s: String, max: Int): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .uppercase().replace(Regex("[^A-Z0-9 ]"), "").trim().take(max)

    fun payload(key: String, name: String, city: String, txid: String = "***"): String {
        val account = field("00", "br.gov.bcb.pix") + field("01", key.trim())
        val body = field("00", "01") +
            field("26", account) +
            field("52", "0000") +
            field("53", "986") +          // BRL
            field("58", "BR") +
            field("59", clean(name, 25).ifEmpty { "N" }) +
            field("60", clean(city, 15).ifEmpty { "C" }) +
            field("62", field("05", txid)) +
            "6304"
        return body + crc16(body)
    }

    /** CRC16-CCITT (polinômio 0x1021, inicial 0xFFFF), exigido pelo padrão do Pix. */
    private fun crc16(s: String): String {
        var crc = 0xFFFF
        for (b in s.toByteArray(Charsets.UTF_8)) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc.toString(16).uppercase().padStart(4, '0')
    }
}
