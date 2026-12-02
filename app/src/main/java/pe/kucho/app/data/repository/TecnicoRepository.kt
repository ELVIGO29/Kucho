package pe.kucho.app.data.repository

import com.google.gson.reflect.TypeToken
import java.io.IOException
import org.json.JSONObject
import pe.kucho.app.KuchoApplication
import pe.kucho.app.data.local.db.AccionPendienteDao
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.model.*
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.network.RetrofitClient

class TecnicoRepository {
    private val api = RetrofitClient.apiService
    private val cacheDao by lazy {
        try {
            AccionPendienteDao(KuchoDbHelper.getInstance(KuchoApplication.instance))
        } catch (_: Exception) { null }
    }

    private fun hayRed(): Boolean = try {
        NetworkChecker.isConnected(KuchoApplication.instance)
    } catch (_: Throwable) { true }

    suspend fun obtenerMiPerfil(): Result<TecnicoResponse> {
        val type = object : TypeToken<TecnicoResponse>() {}
        if (hayRed()) {
            try {
                val res = api.obtenerMiPerfilTecnico()
                if (res.isSuccessful && res.body() != null) {
                    cacheDao?.putCache("tecnico_perfil", res.body()!!)
                    return Result.success(res.body()!!)
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                cacheDao?.getCache("tecnico_perfil", type)?.let { return Result.success(it) }
                return Result.failure(e)
            }
        }
        return cacheDao?.getCache("tecnico_perfil", type)?.let { Result.success(it) }
            ?: Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
    }

    suspend fun actualizarMiPerfil(request: ActualizarPerfilTecnicoRequest): Result<TecnicoResponse> {
        return try {
            val res = api.actualizarMiPerfilTecnico(request)
            if (res.isSuccessful && res.body() != null) Result.success(res.body()!!)
            else Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al actualizar perfil (${res.code()})"))
        } catch (e: IOException) {
            Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun registrarDocumento(request: RegistroDocumentoRequest): Result<TecnicoResponse> {
        return try {
            val res = api.registrarDocumentoTecnico(request)
            if (res.isSuccessful && res.body() != null) Result.success(res.body()!!)
            else Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al registrar documento (${res.code()})"))
        } catch (e: IOException) {
            Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
        } catch (e: Exception) { Result.failure(e) }
    }

    /**
     * Obtiene los trabajos del técnico autenticado con paginación.
     * Por defecto carga la primera página de 20 elementos.
     */
    suspend fun obtenerMisTrabajos(page: Int = 0, size: Int = 20): Result<List<SolicitudResponse>> {
        val type = object : TypeToken<List<SolicitudResponse>>() {}
        if (hayRed()) {
            try {
                try { NegociacionRepository().sincronizarAccionesPendientes() } catch (_: Exception) {}
                val res = api.obtenerMisTrabajosTecnico(page, size)
                if (res.isSuccessful) {
                    val lista = res.body() ?: emptyList()
                    if (page == 0) cacheDao?.putCache("mis_trabajos_tec", lista)
                    return Result.success(lista)
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                cacheDao?.getCache("mis_trabajos_tec", type)?.let { return Result.success(it) }
                return Result.failure(e)
            }
        }
        return cacheDao?.getCache("mis_trabajos_tec", type)?.let { Result.success(it) }
            ?: Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
    }

    suspend fun actualizarEstado(idSolicitud: String, nuevoEstado: String): Result<SolicitudResponse> {
        val type = object : TypeToken<List<SolicitudResponse>>() {}
        if (hayRed()) {
            try {
                val res = api.actualizarEstadoSolicitud(idSolicitud, ActualizarEstadoSolicitudRequest(nuevoEstado))
                if (res.isSuccessful && res.body() != null) return Result.success(res.body()!!)
                return Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al actualizar estado (${res.code()})"))
            } catch (_: IOException) {
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        cacheDao?.enqueue("ACTUALIZAR_ESTADO_SOLICITUD", "$idSolicitud|$nuevoEstado")
        val actuales = cacheDao?.getCache("mis_trabajos_tec", type) ?: emptyList()
        var actualizado: SolicitudResponse? = null
        val nuevaLista = actuales.map {
            if (it.idSolicitud == idSolicitud) {
                it.copy(estado = nuevoEstado).also { u -> actualizado = u }
            } else it
        }
        cacheDao?.putCache("mis_trabajos_tec", nuevaLista)
        return Result.success(
            actualizado ?: SolicitudResponse(
                idSolicitud = idSolicitud,
                descripcion = "",
                distrito = "",
                referenciaDireccion = null,
                latitud = null,
                longitud = null,
                fotoUrl = null,
                estado = nuevoEstado,
                precioPactado = null,
                fechaCreacion = "",
                fechaProgramada = null,
                idCliente = "",
                nombreCliente = null,
                telefonoCliente = null,
                idTecnico = null,
                nombreTecnico = null,
                telefonoTecnico = null,
                nombreCategoria = "Servicio General"
            )
        )
    }

    suspend fun obtenerTecnicosActivos(): Result<List<TecnicoResponse>> {
        return try {
            val res = api.obtenerTecnicosActivos()
            if (res.isSuccessful) Result.success(res.body() ?: emptyList())
            else Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al obtener técnicos (${res.code()})"))
        } catch (e: IOException) {
            Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun obtenerTecnicoPorId(idTecnico: String): Result<TecnicoResponse> {
        return try {
            val res = api.obtenerTecnicosActivos()
            if (res.isSuccessful) {
                val tec = res.body()?.find { it.idUsuario == idTecnico }
                if (tec != null) Result.success(tec)
                else Result.failure(Exception("Técnico no encontrado"))
            } else {
                Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error (${res.code()})"))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseError(json: String?): String? {
        if (json.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(json)
            if (obj.has("error")) obj.getString("error")
            else if (obj.has("message")) obj.getString("message")
            else null
        } catch (e: Exception) { null }
    }
}
