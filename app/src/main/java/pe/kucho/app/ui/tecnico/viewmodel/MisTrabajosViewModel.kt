package pe.kucho.app.ui.tecnico.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import pe.kucho.app.data.local.SessionDataStore
import pe.kucho.app.data.model.SolicitudResponse
import pe.kucho.app.data.model.UiState
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.repository.TecnicoRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ViewModel para MisTrabajosScreen.
 * Lista los trabajos del técnico y permite actualizar su estado.
 *
 * IMPORTANTE: Toda operación de I/O (red, almacenamiento) se ejecuta en
 * viewModelScope con Dispatchers.IO para nunca bloquear el hilo principal.
 */
class MisTrabajosViewModel(
    private val tecnicoRepository: TecnicoRepository = TecnicoRepository()
) : ViewModel() {

    private val _trabajosState = MutableStateFlow<UiState<List<SolicitudResponse>>>(UiState.Cargando)
    val trabajosState: StateFlow<UiState<List<SolicitudResponse>>> = _trabajosState.asStateFlow()

    private val _accionState = MutableStateFlow<UiState<SolicitudResponse>?>(null)
    val accionState: StateFlow<UiState<SolicitudResponse>?> = _accionState.asStateFlow()

    // Flag para evitar cargas concurrentes en ON_RESUME rápidos
    private var cargando = false

    fun resetAccionState() { _accionState.value = null }

    fun cargarTrabajos(context: Context, page: Int = 0, size: Int = 20) {
        if (cargando) return   // Ignorar si ya hay una carga en curso
        cargando = true
        viewModelScope.launch {
            val hayRed = withContext(Dispatchers.IO) { NetworkChecker.isConnected(context) }
            if (!hayRed) {
                _trabajosState.value = UiState.SinConexion
                cargando = false
                return@launch
            }
            _trabajosState.value = UiState.Cargando
            val result = withContext(Dispatchers.IO) {
                tecnicoRepository.obtenerMisTrabajos(page, size)
            }
            _trabajosState.value = result.fold(
                onSuccess = { UiState.Exito(it) },
                onFailure = { UiState.Error(it.message ?: "Error al obtener trabajos") }
            )
            cargando = false
        }
    }

    fun actualizarEstado(context: Context, idSolicitud: String, nuevoEstado: String) {
        viewModelScope.launch {
            val hayRed = withContext(Dispatchers.IO) { NetworkChecker.isConnected(context) }
            if (!hayRed) {
                _accionState.value = UiState.SinConexion
                return@launch
            }
            _accionState.value = UiState.Cargando
            val result = withContext(Dispatchers.IO) {
                tecnicoRepository.actualizarEstado(idSolicitud, nuevoEstado)
            }
            _accionState.value = result.fold(
                onSuccess = { UiState.Exito(it) },
                onFailure = { UiState.Error(it.message ?: "Error al actualizar estado") }
            )
        }
    }

    /**
     * Registra el Acta de Conformidad con Firma Digital de forma nativa en Firebase Cloud Firestore
     * y actualiza el estado de la solicitud a FINALIZADO en el backend Spring Boot.
     */
    fun registrarActaDigital(
        context: Context,
        idSolicitud: String,
        nombreCliente: String,
        categoria: String,
        distrito: String,
        monto: Double,
        observaciones: String,
        totalPuntosFirma: Int,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val hayRed = withContext(Dispatchers.IO) { NetworkChecker.isConnected(context) }
            if (!hayRed) {
                onError("Sin conexión a internet")
                return@launch
            }

            try {
                withContext(Dispatchers.IO) {
                    val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                    val fechaFormateada = sdf.format(Date())

                    val fieldsObj = JSONObject().apply {
                        put("idSolicitud", JSONObject().put("stringValue", idSolicitud))
                        put("nombreCliente", JSONObject().put("stringValue", nombreCliente))
                        put("categoria", JSONObject().put("stringValue", categoria))
                        put("distrito", JSONObject().put("stringValue", distrito))
                        put("montoPactado", JSONObject().put("doubleValue", monto))
                        put("observaciones", JSONObject().put("stringValue", observaciones))
                        put("fechaConformidad", JSONObject().put("stringValue", fechaFormateada))
                        put("trazosFirma", JSONObject().put("integerValue", totalPuntosFirma.toString()))
                        put("estado", JSONObject().put("stringValue", "CONFORME_FIRMADO"))
                        put("origen", JSONObject().put("stringValue", "Android Native (Kotlin)"))
                    }
                    val payload = JSONObject().apply {
                        put("fields", fieldsObj)
                    }

                    // 1. Enviar a Firebase Cloud Firestore (REST API directa)
                    try {
                        val client = OkHttpClient()
                        val mediaType = "application/json; charset=utf-8".toMediaType()
                        val body = payload.toString().toRequestBody(mediaType)
                        val request = Request.Builder()
                            .url("https://firestore.googleapis.com/v1/projects/kucho-a24e8/databases/(default)/documents/actas_conformidad")
                            .post(body)
                            .build()
                        client.newCall(request).execute().use { response ->
                            android.util.Log.d("KuchoActa", "Firestore response code: ${response.code}")
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("KuchoActa", "Aviso guardando en Firestore: ${e.message}", e)
                    }

                    // 2. Actualizar estado a FINALIZADO en Backend Spring Boot
                    tecnicoRepository.actualizarEstado(idSolicitud, "FINALIZADO")
                }

                // 3. Recargar lista de trabajos
                cargarTrabajos(context)
                onSuccess()
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Error al registrar acta")
            }
        }
    }

}
