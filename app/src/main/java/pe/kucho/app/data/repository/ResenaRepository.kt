package pe.kucho.app.data.repository

import com.google.gson.Gson
import java.io.IOException
import org.json.JSONObject
import pe.kucho.app.KuchoApplication
import pe.kucho.app.data.local.db.AccionPendienteDao
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.model.CrearResenaRequest
import pe.kucho.app.data.model.ResenaResponse
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.network.RetrofitClient

class ResenaRepository {
    private val api = RetrofitClient.apiService
    private val gson = Gson()
    private val accionDao by lazy {
        try { AccionPendienteDao(KuchoDbHelper.getInstance(KuchoApplication.instance)) } catch (_: Exception) { null }
    }

    suspend fun crearResena(idSolicitud: String, puntuacion: Int, comentario: String?): Result<ResenaResponse> {
        val req = CrearResenaRequest(idSolicitud, puntuacion, comentario)
        val hayRed = try { NetworkChecker.isConnected(KuchoApplication.instance) } catch (_: Throwable) { true }

        if (hayRed) {
            try {
                val res = api.crearResena(req)
                if (res.isSuccessful && res.body() != null) return Result.success(res.body()!!)
                val errMsg = parseError(res.errorBody()?.string()) ?: "Error al publicar la reseña (${res.code()})"
                return Result.failure(Exception(errMsg))
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val item = accionDao?.enqueue("CREAR_RESENA", gson.toJson(req))
        return Result.success(
            ResenaResponse(
                idResena = item?.idLocal ?: "RES-LOCAL",
                idSolicitud = idSolicitud,
                puntuacion = puntuacion,
                comentario = comentario,
                fechaCreacion = item?.fechaCreacion ?: "",
                idEvaluador = "",
                nombreEvaluador = "Tú (Pendiente de sincronización)"
            )
        )
    }

    private fun parseError(json: String?): String? {
        if (json.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(json)
            when {
                obj.has("message") && !obj.isNull("message") -> obj.getString("message")
                obj.has("error") && !obj.isNull("error") -> obj.getString("error")
                else -> null
            }
        } catch (_: Exception) { null }
    }

    /**
     * Obtiene reseñas de un técnico con paginación.
     * Por defecto carga 10 reseñas por página.
     */
    suspend fun obtenerResenasPorTecnico(
        idTecnico: String,
        page: Int = 0,
        size: Int = 10
    ): Result<List<ResenaResponse>> {
        return try {
            val res = api.obtenerResenasPorTecnico(idTecnico, page, size)
            if (res.isSuccessful) Result.success(res.body() ?: emptyList())
            else Result.failure(Exception("Error al cargar reseñas (${res.code()})"))
        } catch (e: IOException) {
            Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
        } catch (e: Exception) { Result.failure(e) }
    }
}
