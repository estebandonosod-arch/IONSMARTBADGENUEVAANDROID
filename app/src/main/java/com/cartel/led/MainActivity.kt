package com.cartel.led

import android.Manifest
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val ble by lazy { Ble(applicationContext) }
    private val fuentes by lazy { Fuentes(applicationContext) }
    private var enviando by mutableStateOf(false)

    override fun onDestroy() { ble.detener(); ble.cerrar(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        setContent { MaterialTheme(darkColorScheme()) { Pantalla() } }
    }

    @Composable
    private fun Opciones(titulo: String, nombres: List<String>, sel: Int, al: (Int) -> Unit) {
        Text(titulo)
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            nombres.forEachIndexed { i, n -> FilterChip(sel == i, { al(i) }, { Text(n) }) }
        }
    }

    @Suppress("MissingPermission")
    @Composable
    private fun Pantalla() {
        val estado by ble.estado.collectAsState()
        val listo by ble.listo.collectAsState()
        val equipos by ble.equipos.collectAsState()
        var texto by rememberSaveable { mutableStateOf("HOLA") }
        var modo by rememberSaveable { mutableIntStateOf(2) }
        var vel by rememberSaveable { mutableIntStateOf(2) }
        var brillo by rememberSaveable { mutableIntStateOf(2) }
        var fuente by rememberSaveable { mutableIntStateOf(0) }
        val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it.values.all { ok -> ok }) ble.buscar()
            else ble.estado.value = "Faltan permisos: acepta Bluetooth y ubicación precisa"
        }
        Scaffold { margen ->
            Column(
                Modifier.padding(margen).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Cartel LED", style = MaterialTheme.typography.headlineMedium)
                Text(estado)
                Button(
                    onClick = {
                        permisos.launch(arrayOf(
                            Manifest.permission.BLUETOOTH_SCAN,
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ))
                    },
                    enabled = !enviando
                ) { Text("Buscar dispositivos") }
                if (equipos.isNotEmpty()) Text("Toca tu cartel para conectarte (${equipos.size}):")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(equipos, key = { it.device.address }) { e ->
                        OutlinedButton({ ble.conectar(e.device) }, Modifier.fillMaxWidth(), enabled = !enviando) {
                            Text(e.nombre?.let { "$it\n${e.device.address}" } ?: e.device.address)
                        }
                    }
                }
                OutlinedTextField(texto, { texto = it }, Modifier.fillMaxWidth(),
                    label = { Text("Mensajes (uno por línea, máximo 8)") })
                Opciones("Efecto", listOf("Fijo", "Izq. a der.", "Der. a izq.", "Bajar", "Subir", "Parpadeo"), modo) { modo = it }
                Opciones("Velocidad", listOf("1", "2", "3", "4", "5"), vel) { vel = it }
                Opciones("Brillo", listOf("Bajo", "Medio", "Alto"), brillo) { brillo = it; if (listo && !enviando) ble.brillo(0x31 + it) }
                Opciones("Fuente", listOf("Normal", "Negrita", "Fina"), fuente) { fuente = it }
                val codigo = listOf(1, 2, 0)[fuente]
                if (!fuentes.tieneXml(codigo)) Text("Usando la fuente del sistema (falta el XML en assets).")
                Button(enabled = listo && !enviando && texto.isNotBlank(), onClick = {
                    val lineas = texto.lines().filter { it.isNotBlank() }.take(8)
                    if (lineas.any { it.toByteArray().size > 255 || fuentes.paginas(it, codigo).size > 8 }) {
                        ble.estado.value = "Un mensaje es demasiado largo"
                    } else {
                        val paquetes = lineas.flatMapIndexed { i, s ->
                            val pags = fuentes.paginas(s, codigo)
                            listOf(Protocolo.config(i + 1, 0x10 + modo, 0x21 + vel, pags.size, 0x31 + brillo, codigo)) +
                                Protocolo.puntos(i + 1, pags) + Protocolo.texto(i + 1, s)
                        }
                        enviando = true
                        lifecycleScope.launch { try { ble.enviar(paquetes) } finally { enviando = false } }
                    }
                }) { Text("Enviar al cartel") }
                Text("Al enviar se reemplazan los mensajes guardados en el cartel.")
            }
        }
    }
}
