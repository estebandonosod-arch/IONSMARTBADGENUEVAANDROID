# Protocolo IUL8

Servicio `E68ADC60-70CC-42F2-9502-2185A12A675A`; escritura `E68ADC61-…`; notificación `E68ADC62-…` (CCCD 0x2902).
Nombre del equipo: empieza por `Smart` o `IUL8`.

| Paquete | Bytes |
|---|---|
| Hora (al conectar) | `83 hh mm FF` |
| Borrar mensajes | `8E 44 FF` |
| Configuración | `8A n modo vel páginas brillo fuente FF` |
| Puntos | `8B n totalPaquetes índice largo datos(≤14) FF` |
| Cabecera de texto | `82 n largo FF` |
| Texto UTF-8 | `81 n bloques índice largo datos(14, relleno 0) FF` |
| Fin | `85 05 FF` |
| Brillo | `8C valor FF` |
| Batería / leer mensajes / reposo | `8E 42 FF` / `8E 41 FF` / `8E 43 FF` |

- n: 1–8. Modo: 10 fijo, 11 izq→der, 12 der→izq, 13 arriba→abajo, 14 abajo→arriba, 15 parpadeo (hex).
- Velocidad: 21–25. Brillo: 31–33. Fuente: 01 normal, 02 negrita, 00 fina.
- ACK: `84 n estado reintentar total índice`; estado 03 = borrado hecho; reintentar 01 = reenviar.
- Orden: borrar → por cada mensaje (configuración, puntos, texto), un paquete por ACK → fin.
- Página: 48×11 puntos = 66 bytes, 6 por fila, bit alto a la izquierda; 5 paquetes por página.
- XML: `<word id="códigoHex">22 dígitos hex</word>`, un byte por fila; ancho = último bit encendido + 1 columna de separación.
