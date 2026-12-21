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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

private val PERMISOS_BUSCAR = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
)
private val PERMISOS_CONECTAR = arrayOf(Manifest.permission.BLUETOOTH_CONNECT)

class MainActivity : ComponentActivity() {
    private val ble by lazy { Ble(applicationContext) }
    private val fuentes by lazy { Fuentes(applicationContext) }
    private var enviando by mutableStateOf(false)

    override fun onDestroy() { ble.detener(); ble.cerrar(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        setContent { MaterialTheme(darkColorScheme()) { Pantalla() } }
    }

    /** Devuelve una función que pide los permisos y, si se aceptan todos, ejecuta [alOk]. */
    @Composable
    private fun pedirPermisos(permisos: Array<String>, alOk: () -> Unit): () -> Unit {
        val ok by rememberUpdatedState(alOk)
        val l = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            if (r.values.all { it }) ok() else ble.estado.value = "Faltan permisos: acepta Bluetooth y ubicación precisa"
        }
        return { l.launch(permisos) }
    }

    @Composable
    private fun Opciones(titulo: String, nombres: List<String>, sel: Int, al: (Int) -> Unit) {
        Text(titulo)
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            nombres.forEachIndexed { i, n -> FilterChip(sel == i, { al(i) }, { Text(n) }) }
        }
    }

    @Composable
    private fun Busqueda(alConectar: () -> Unit, volver: () -> Unit) {
        val estado by ble.estado.collectAsState()
        val equipos by ble.equipos.collectAsState()
        val buscando by ble.buscando.collectAsState()
        var soloCarteles by rememberSaveable { mutableStateOf(false) }
        val buscar = pedirPermisos(PERMISOS_BUSCAR) { ble.buscar() }
        BackHandler { volver() }
        LaunchedEffect(Unit) { buscar() }
        DisposableEffect(Unit) { onDispose { ble.detener() } }
        // Primero los posibles carteles y luego por señal (RSSI) de mayor a menor.
        val lista = equipos.filter { !soloCarteles || it.posibleCartel }
            .sortedWith(compareByDescending<Equipo> { it.posibleCartel }.thenByDescending { it.rssi })
        Scaffold { margen ->
            Column(Modifier.padding(margen).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Seleccionar cartel", style = MaterialTheme.typography.headlineMedium)
                Text(estado)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(buscar, enabled = !buscando) { Text(if (buscando) "Buscando…" else "Buscar de nuevo") }
                    OutlinedButton(volver) { Text("Volver") }
                }
                Row {
                    Switch(soloCarteles, { soloCarteles = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Solo posibles carteles")
                }
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(lista, key = { it.mac }) { e ->
                        Card({ ble.conectar(e.device, e.nombre); alConectar() }, Modifier.fillMaxWidth(), enabled = !enviando) {
                            Column(Modifier.padding(12.dp)) {
                                if (e.posibleCartel) Text("[POSIBLE CARTEL]", color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold)
                                Text(e.nombre ?: e.mac, style = MaterialTheme.typography.titleMedium)
                                Text("${e.mac} · ${e.rssi} dBm")
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Pantalla() {
        val estado by ble.estado.collectAsState()
        val listo by ble.listo.collectAsState()
        val ultimo by ble.ultimo.collectAsState()
        var enBusqueda by rememberSaveable { mutableStateOf(false) }
        var esperando by remember { mutableStateOf(false) }
        var texto by rememberSaveable { mutableStateOf("HOLA") }
        var modo by rememberSaveable { mutableIntStateOf(2) }
        var vel by rememberSaveable { mutableIntStateOf(2) }
        var brillo by rememberSaveable { mutableIntStateOf(2) }
        var fuente by rememberSaveable { mutableIntStateOf(0) }
        val reconectar = pedirPermisos(PERMISOS_CONECTAR) { ble.reconectar() }
        // Al conectarse tras elegir un equipo, se vuelve a la pantalla principal.
        LaunchedEffect(listo) { if (listo && esperando) { esperando = false; enBusqueda = false } }

        if (enBusqueda) {
            Busqueda(alConectar = { esperando = true }, volver = { esperando = false; enBusqueda = false })
            return
        }
        Scaffold { margen ->
            Column(
                Modifier.padding(margen).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Cartel LED", style = MaterialTheme.typography.headlineMedium)
                Text(estado)
                ultimo?.let { u ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Último cartel", fontWeight = FontWeight.Bold)
                            Text("${u.nombre ?: "Sin nombre"} · ${u.mac}")
                            Button(reconectar, enabled = !enviando) { Text("Reconectar") }
                        }
                    }
                }
                Button({ enBusqueda = true }, enabled = !enviando) { Text("Seleccionar cartel") }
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
