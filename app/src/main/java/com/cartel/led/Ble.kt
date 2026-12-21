@file:Suppress("MissingPermission")
package com.cartel.led

import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.*
import java.util.*

private fun uuid(x: String) = UUID.fromString("E68ADC$x-70CC-42F2-9502-2185A12A675A")
private val SERVICIO = uuid("60"); private val TX = uuid("61"); private val RX = uuid("62")
private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

data class Equipo(val device: BluetoothDevice, val nombre: String?, val rssi: Int, val anunciaUuid: Boolean) {
    val mac: String get() = device.address
    /** MAC pública: bit de administración local (0x02 del primer byte) en 0. */
    val macPublica: Boolean get() = (mac.substring(0, 2).toInt(16) and 0x02) == 0
    val posibleCartel: Boolean get() = anunciaUuid || macPublica
}

data class CartelGuardado(val mac: String, val nombre: String?)

class Ble(private val ctx: Context) {
    private val adaptador = ctx.getSystemService(BluetoothManager::class.java).adapter
    private val prefs = ctx.getSharedPreferences("cartel", Context.MODE_PRIVATE)
    val equipos = MutableStateFlow<List<Equipo>>(emptyList())
    val estado = MutableStateFlow("Desconectado")
    val listo = MutableStateFlow(false)
    val buscando = MutableStateFlow(false)
    val ultimo = MutableStateFlow(prefs.getString("mac", null)?.let { CartelGuardado(it, prefs.getString("nombre", null)) })
    private var nombreActual: String? = null
    private var gatt: BluetoothGatt? = null
    private val avisos = Channel<ByteArray>(Channel.UNLIMITED)
    private val escrito = Channel<Boolean>(Channel.CONFLATED)
    private var escaneo: ScanCallback? = null
    private val reloj = Handler(Looper.getMainLooper())
    private val finBusqueda = Runnable {
        detener()
        estado.value = "Búsqueda terminada: ${equipos.value.size} equipos"
    }

    fun buscar() {
        val s = adaptador?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (s == null) { estado.value = "Activa el Bluetooth"; return }
        detener(); equipos.value = emptyList(); estado.value = "Buscando…"
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                val d = r.device
                val nombre = r.scanRecord?.deviceName ?: d.name
                val uuid = r.scanRecord?.serviceUuids?.any { it.uuid.toString().startsWith("e68adc60", true) } == true
                val lista = equipos.value
                val i = lista.indexOfFirst { it.device.address == d.address }
                if (i < 0) equipos.value = lista + Equipo(d, nombre, r.rssi, uuid)
                else {
                    val o = lista[i]
                    // Suaviza el RSSI para que la lista no salte constantemente.
                    val nuevo = o.copy(nombre = nombre ?: o.nombre, rssi = (o.rssi * 0.7 + r.rssi * 0.3).toInt(),
                        anunciaUuid = o.anunciaUuid || uuid)
                    equipos.value = lista.toMutableList().also { it[i] = nuevo }
                }
            }
            override fun onScanFailed(e: Int) { detener(); estado.value = "Error de búsqueda $e" }
        }
        escaneo = cb
        val ajustes = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        s.startScan(null, ajustes, cb) // filters = null: todos los dispositivos
        buscando.value = true
        reloj.postDelayed(finBusqueda, 15_000)
    }

    fun detener() {
        reloj.removeCallbacks(finBusqueda)
        escaneo?.let { adaptador?.bluetoothLeScanner?.stopScan(it) }
        escaneo = null; buscando.value = false
    }

    fun conectar(d: BluetoothDevice, nombre: String?) {
        detener(); cerrar(); estado.value = "Conectando…"; nombreActual = nombre
        gatt = d.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun reconectar() {
        val u = ultimo.value ?: return
        val d = runCatching { adaptador?.getRemoteDevice(u.mac) }.getOrNull()
        if (d == null) estado.value = "Activa el Bluetooth" else conectar(d, u.nombre)
    }

    fun cerrar() { gatt?.close(); gatt = null; listo.value = false }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, s: Int, n: Int) {
            if (n == BluetoothProfile.STATE_CONNECTED && s == 0) g.discoverServices()
            else { g.close(); listo.value = false; estado.value = "Desconectado" }
        }
        override fun onServicesDiscovered(g: BluetoothGatt, s: Int) {
            val c = g.getService(SERVICIO)?.getCharacteristic(RX)
            val d = c?.getDescriptor(CCCD)
            if (d == null) { estado.value = "Equipo no compatible"; g.disconnect(); return }
            g.setCharacteristicNotification(c, true)
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, s: Int) {
            if (s != 0) return
            // Servicio y característica verificados: es un cartel compatible, se guarda su MAC.
            val mac = g.device.address
            prefs.edit().putString("mac", mac).putString("nombre", nombreActual).apply()
            ultimo.value = CartelGuardado(mac, nombreActual)
            listo.value = true; estado.value = "Conectado"
            val t = Calendar.getInstance()
            escribir(Protocolo.hora(t[Calendar.HOUR_OF_DAY], t[Calendar.MINUTE]))
        }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, s: Int) {
            escrito.trySend(s == 0)
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray) {
            avisos.trySend(v)
        }
    }

    private fun escribir(p: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = g.getService(SERVICIO)?.getCharacteristic(TX) ?: return false
        return g.writeCharacteristic(c, p, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
    }

    /** Escribe y espera el ACK 0x84; byte 3 == 1 pide reenvío. */
    private suspend fun confirmar(p: ByteArray, borrado: Boolean = false) {
        repeat(5) {
            while (avisos.tryReceive().isSuccess) {}
            escrito.tryReceive()
            if (escribir(p) && withTimeoutOrNull(2000) { escrito.receive() } == true) {
                val ack = withTimeoutOrNull(3000) {
                    var a = avisos.receive()
                    while (a.size < 4 || a[0] != 0x84.toByte() || (borrado && a[2] != 3.toByte())) a = avisos.receive()
                    a
                }
                if (ack != null && ack[3] != 1.toByte()) return
            } else delay(300)
        }
        error("El cartel no respondió")
    }

    suspend fun enviar(paquetes: List<ByteArray>) {
        try {
            estado.value = "Borrando mensajes anteriores…"
            confirmar(Protocolo.BORRAR, true)
            paquetes.forEachIndexed { i, p -> estado.value = "Enviando ${i + 1}/${paquetes.size}"; confirmar(p) }
            check(escribir(Protocolo.FIN)) { "No se pudo finalizar" }
            estado.value = "¡Mensaje enviado!"
        } catch (e: IllegalStateException) { estado.value = e.message ?: "Error" }
    }

    fun brillo(b: Int) { escribir(pkt(0x8C, b, 0xFF)) }
}
