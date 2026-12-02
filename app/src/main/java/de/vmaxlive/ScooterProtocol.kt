package de.vmaxlive

import java.util.UUID

/** Anfrage, die zyklisch oder beim Verbinden an den Scooter geschrieben wird (UUIDs per Praefix gefunden). */
class PollRequest(val servicePrefix: String, val characteristicPrefix: String, val payload: ByteArray)

/**
 * Parser fuer den VMAX VX2 Pro (Zydtech/Hobbywing-Controller, Bluetooth "HW_...").
 * Grundlage: Mitschnitt der Original-App (net.vmaxglobal.vmax) aus einem Android-Bugreport
 * (EasyBLE-Log mit allen Schreib- und Notify-Werten) sowie github.com/Ennar1991/ZydDash (BLE_Telemetry.md).
 *
 * Ablauf der Original-App:
 *  1. Verbinden, MTU 251, Notifications auf 0000f1f2 und 0000f2f2 einschalten.
 *  2. Auf 0000f1f1 5x "A5 FF 00 00 00 00 00 5A" schreiben (Start/Handshake).
 *  3. Danach etwa alle 0,5-0,6 s "A5 02 FD 5A" auf 0000f1f1 schreiben.
 *  4. Der Scooter sendet auf 0000f1f2 abwechselnd zwei 25-Byte-Pakete (ca. alle 120 ms), beginnend mit AB.
 *
 * Paket (25 Byte): [AB][Subadresse][Laenge=0x19] ... [CRC Low][CRC High] (CRC16-MODBUS, alle Pakete geprueft).
 *  Paket 1 (Subadresse 0x00):
 *    Byte 4      Fahrstufe (0 = Stufe 1, 2 = Stufe 2; beobachtet 0 und 2)
 *    Byte 5      Akku in %
 *    Byte 6/7    Geschwindigkeit in km/h * 0,001 (Bytes 8/9 sind dasselbe nochmal)
 *    Byte 10/11  Akkuspannung in V * 0,1
 *    Byte 12/13  Strom in A * 0,01 (vorzeichenbehaftet, negativ = Rekuperation)
 *    Byte 14     Temperatur in Grad C (Byte 15 ein zweiter Temperaturwert)
 *  Paket 2 (Subadresse 0x01): Konfigurationsdaten, bleibt konstant, wird ignoriert.
 *  Leistung = Spannung x Strom.
 * Es werden keine Konfigurationsbefehle (Gaenge, Sperre, Licht) gesendet.
 */
object ScooterProtocol {
    const val SERVICE_PREFIX = "0000f1f0"
    const val WRITE_PREFIX = "0000f1f1"
    const val NOTIFY_PREFIX = "0000f1f2"

    private var buf = ByteArray(0)

    /** Beim Start einer neuen Sitzung aufrufen. */
    fun reset() {
        buf = ByteArray(0)
    }

    private fun u(p: ByteArray, i: Int): Int = p[i].toInt() and 0xFF

    private fun isHeader(b: Byte): Boolean {
        val v = b.toInt() and 0xFF
        return v == 0xAF || v == 0xAB || v == 0xA5
    }

    private fun crcOk(p: ByteArray): Boolean {
        var crc = 0xFFFF
        for (i in 0 until p.size - 2) {
            crc = crc xor u(p, i)
            repeat(8) { crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return u(p, p.size - 2) == (crc and 0xFF) && u(p, p.size - 1) == (crc ushr 8)
    }

    private fun decode(p: ByteArray): ScooterUpdate? {
        if (p.size < 15 || u(p, 1) != 0x00) return null   // nur Paket 1
        val gear = if (u(p, 4) == 0) 1 else 2   // beobachtet: 0 und 2
        val soc = u(p, 5).toFloat()
        val speed = ((u(p, 6) shl 8) or u(p, 7)) * 0.001f
        val volts = ((u(p, 10) shl 8) or u(p, 11)) * 0.1f
        val amps = ((u(p, 12) shl 8) or u(p, 13)).toShort() * 0.01f
        val temp = u(p, 14).toFloat()
        return ScooterUpdate(gear = gear, speedKmh = speed, powerW = volts * amps, tempC = temp, soc = soc)
    }

    /** Wird fuer jede empfangene Notification aufgerufen; setzt Pakete aus dem Datenstrom zusammen. */
    fun parse(characteristic: UUID, data: ByteArray): ScooterUpdate? {
        if (!characteristic.toString().startsWith(NOTIFY_PREFIX, ignoreCase = true)) return null
        buf += data
        if (buf.size > 512) buf = buf.copyOfRange(buf.size - 512, buf.size)

        var result: ScooterUpdate? = null
        while (true) {
            val start = buf.indexOfFirst { isHeader(it) }
            if (start < 0) { buf = ByteArray(0); break }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 3) break
            val len = u(buf, 2)
            if (len < 8 || len > 64) { buf = buf.copyOfRange(1, buf.size); continue }
            if (buf.size < len) break
            val pkt = buf.copyOfRange(0, len)
            if (crcOk(pkt)) {
                buf = buf.copyOfRange(len, buf.size)
                result = decode(pkt) ?: result
            } else {
                buf = buf.copyOfRange(1, buf.size)
            }
        }
        return result
    }

    private const val DEFAULT_POLL = "A5 02 FD 5A"

    /**
     * Anfrage, die alle POLL_INTERVAL_MS an f1f1 geschrieben wird (config.ini: poll_hex).
     * Standard wie die Original-App: "A5 02 FD 5A". Der frueher gesetzte Platzhalter "00" wird durch den Standard ersetzt.
     * Leer lassen = nicht pollen.
     */
    fun pollRequest(): PollRequest? {
        val raw = AppConfig.pollHex.trim()
        val hex = (if (raw == "00") DEFAULT_POLL else raw).filter { it.isLetterOrDigit() }
        if (hex.length < 2 || hex.length % 2 != 0) return null
        val bytes = hex.chunked(2).map { it.toIntOrNull(16) ?: return null }.map { it.toByte() }.toByteArray()
        return PollRequest(SERVICE_PREFIX, WRITE_PREFIX, bytes)
    }

    /** Wie die Original-App: direkt nach dem Verbinden 5x der Start-Befehl (nur wenn poll_hex nicht leer ist). */
    fun initRequests(): List<PollRequest> {
        if (pollRequest() == null) return emptyList()
        val payload = byteArrayOf(0xA5.toByte(), 0xFF.toByte(), 0, 0, 0, 0, 0, 0x5A)
        return List(5) { PollRequest(SERVICE_PREFIX, WRITE_PREFIX, payload) }
    }
}
