package com.cartel.led

fun pkt(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

object Protocolo {
    val BORRAR = pkt(0x8E, 0x44, 0xFF)
    val FIN = pkt(0x85, 0x05, 0xFF)
    fun hora(h: Int, m: Int) = pkt(0x83, h, m, 0xFF)

    fun config(n: Int, modo: Int, vel: Int, paginas: Int, brillo: Int, fuente: Int) =
        pkt(0x8A, n, modo, vel, paginas, brillo, fuente, 0xFF)

    /** Cada página de 66 bytes viaja en 5 paquetes: 14+14+14+14+10. */
    fun puntos(n: Int, paginas: List<ByteArray>): List<ByteArray> =
        paginas.flatMap { it.asList().chunked(14) }.mapIndexed { i, d ->
            pkt(0x8B, n, paginas.size * 5, i, d.size) + d.toByteArray() + pkt(0xFF)
        }

    /** Cabecera de texto y bloques UTF-8 de 20 bytes. */
    fun texto(n: Int, s: String): List<ByteArray> {
        val b = s.toByteArray()
        require(b.size <= 255) { "Mensaje demasiado largo" }
        val partes = b.asList().chunked(14)
        return listOf(pkt(0x82, n, b.size, 0xFF)) + partes.mapIndexed { i, d ->
            pkt(0x81, n, partes.size, i, d.size) + d.toByteArray().copyOf(14) + pkt(0xFF)
        }
    }
}
