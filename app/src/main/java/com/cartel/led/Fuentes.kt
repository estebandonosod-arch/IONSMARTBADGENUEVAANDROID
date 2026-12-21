package com.cartel.led

import android.content.Context
import android.graphics.*
import org.xmlpull.v1.XmlPullParser
import android.util.Xml

/** Matriz de 11 filas; cada página tiene 48 columnas (6 bytes por fila, MSB primero). */
class Fuentes(private val ctx: Context) {
    private val cache = mutableMapOf<String, Map<Int, IntArray>>()

    private fun cargar(nombre: String) = cache.getOrPut(nombre) {
        runCatching {
            ctx.assets.open(nombre).use { entrada ->
                val x = Xml.newPullParser().apply { setInput(entrada, "utf-8") }
                buildMap {
                    while (x.next() != XmlPullParser.END_DOCUMENT) {
                        if (x.eventType != XmlPullParser.START_TAG || !x.name.equals("word", true)) continue
                        val id = x.getAttributeValue(null, "id").trim().toInt(16)
                        val filas = x.nextText().trim().chunked(2).map { it.toInt(16) }
                        if (filas.size == 11) put(id, filas.toIntArray())
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun tieneXml(fuente: Int) = cargar(archivo(fuente)).isNotEmpty()

    private fun archivo(f: Int) = when (f) { 2 -> "font_bold.xml"; 0 -> "font_thin.xml"; else -> "font_base.xml" }

    private fun columnas(c: Char, fuente: Int): List<BooleanArray> {
        val mapa = cargar(archivo(fuente))
        val g = mapa[c.code] ?: mapa['&'.code].takeIf { mapa.isNotEmpty() }
        if (g != null) {
            val bits = g.fold(0) { a, b -> a or b }
            val ancho = if (bits == 0) 1 else 8 - Integer.numberOfTrailingZeros(bits)
            return List(ancho + 1) { x -> BooleanArray(11) { y -> x < 8 && g[y] and (0x80 shr x) != 0 } }
        }
        // Respaldo si no hay XML: se dibuja con la fuente del sistema.
        val p = Paint().apply { textSize = 11f; typeface = Typeface.MONOSPACE; color = Color.WHITE; isFakeBoldText = fuente == 2 }
        val w = p.measureText(c.toString()).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, 11, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawText(c.toString(), 0f, 9f, p)
        return List(w + 1) { x -> BooleanArray(11) { y -> x < w && Color.alpha(bmp.getPixel(x, y)) > 110 } }
    }

    fun paginas(texto: String, fuente: Int): List<ByteArray> {
        val cols = texto.flatMap { columnas(it, fuente) }
        return cols.chunked(48).map { pagina ->
            ByteArray(66).also { out ->
                pagina.forEachIndexed { x, col ->
                    for (y in 0..10) if (col[y]) {
                        val i = y * 6 + x / 8
                        out[i] = (out[i].toInt() or (0x80 shr (x % 8))).toByte()
                    }
                }
            }
        }
    }
}
