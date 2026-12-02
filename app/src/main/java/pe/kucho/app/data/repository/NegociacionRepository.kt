package pe.kucho.app.data.repository

import com.google.gson.reflect.TypeToken
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import pe.kucho.app.KuchoApplication
import pe.kucho.app.data.local.SessionDataStore
import pe.kucho.app.data.local.db.AccionPendienteDao
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.model.NegociacionResponse
import pe.kucho.app.data.model.OfertarPrecioRequest
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.network.RetrofitClient

class NegociacionRepository {
    companion object {
        private val syncMutex = Mutex()
    }

    private val api = RetrofitClient.apiService
    private val accionDao by lazy {
        try {
            AccionPendienteDao(KuchoDbHelper.getInstance(KuchoApplication.instance))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Sincroniza todas las acciones de negociación y aceptación de trabajos
     * encoladas en modo offline (Outbox Pattern), protegido con Mutex.
     */
    suspend fun sincronizarAccionesPendientes(): Int = syncMutex.withLock {
        val token = try {
            SessionDataStore(KuchoApplication.instance).getTokenBlocking()
        } catch (_: Exception) { null }
        if (token.isNullOrBlank()) return@withLock 0

        val dao = accionDao ?: return@withLock 0
        val pendientes = dao.obtenerPendientes()
        if (pendientes.isEmpty()) return@withLock 0

        var sincronizadas = 0
        for (item in pendientes) {
            try {
                val ok = when (item.tipo) {
                    "OFERTAR_TECNICO" -> {
                        val monto = item.monto ?: 0.0
                        val res = api.ofertarComoTecnico(item.targetId, OfertarPrecioRequest(monto))
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() in 400..499
                    }
                    "CONTRAOFERTAR_CLIENTE" -> {
                        val monto = item.monto ?: 0.0
                        val res = api.contraofertarComoCliente(item.targetId, OfertarPrecioRequest(monto))
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() in 400..499
                    }
                    "ACEPTAR_NEGOCIACION" -> {
                        val res = api.aceptarNegociacion(item.targetId)
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() in 400..499
                    }
                    "RECHAZAR_NEGOCIACION" -> {
                        val res = api.rechazarNegociacion(item.targetId)
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() in 400..499
                    }
                    "ACEPTAR_SOLICITUD" -> {
                        val res = api.aceptarSolicitud(item.targetId)
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() == 409
                    }
                    "CANCELAR_SOLICITUD" -> {
                        val res = api.cancelarSolicitud(item.targetId)
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() == 404 || res.code() == 409
                    }
                    "ACTUALIZAR_ESTADO_SOLICITUD" -> {
                        val parts = item.targetId.split("|", limit = 2)
                        if (parts.size == 2) {
                            val res = api.actualizarEstadoSolicitud(
                                parts[0],
                                pe.kucho.app.data.model.ActualizarEstadoSolicitudRequest(parts[1])
                            )
                            if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                            res.isSuccessful || res.code() == 409
                        } else true
                    }
                    "CREAR_RESENA" -> {
                        val req = com.google.gson.Gson().fromJson(
                            item.targetId,
                            pe.kucho.app.data.model.CrearResenaRequest::class.java
                        )
                        val res = api.crearResena(req)
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() == 409
                    }
                    else -> false
                }
                if (ok) {
                    dao.eliminar(item.idLocal)
                    sincronizadas++
                }
            } catch (_: Exception) {
                // Red aún inestable: mantener en cola para el siguiente reintento
            }
        }
        return@withLock sincronizadas
    }

    private fun hayRed(): Boolean = try {
        NetworkChecker.isConnected(KuchoApplication.instance)
    } catch (_: Throwable) { true }

    private fun crearNegociacionPendiente(
        idNegociacion: String,
        idSolicitud: String,
        monto: Double,
        ultimoEnOfertar: String,
        fecha: String
    ) = NegociacionResponse(
        idNegociacion = idNegociacion,
        idSolicitud = idSolicitud,
        idTecnico = "",
        nombreTecnico = "Pendiente de sincronización",
        precioActual = monto,
        ultimoEnOfertar = ultimoEnOfertar,
        estado = "PENDIENTE_SYNC",
        fechaActualizacion = fecha
    )

    suspend fun ofertarComoTecnico(idSolicitud: String, monto: Double): Result<NegociacionResponse> {
        if (hayRed()) {
            try {
                val res = api.ofertarComoTecnico(idSolicitud, OfertarPrecioRequest(monto))
                if (res.isSuccessful && res.body() != null) {
                    val body = res.body()!!
                    accionDao?.putCache("mi_neg_$idSolicitud", body)
                    return Result.success(body)
                } else {
                    return Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al enviar la oferta (${res.code()})"))
                }
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val item = accionDao?.enqueue("OFERTAR_TECNICO", idSolicitud, monto)
        val localNeg = crearNegociacionPendiente(
            idNegociacion = item?.idLocal ?: "ACT-LOCAL",
            idSolicitud = idSolicitud,
            monto = monto,
            ultimoEnOfertar = "TECNICO",
            fecha = item?.fechaCreacion ?: ""
        )
        accionDao?.putCache("mi_neg_$idSolicitud", localNeg)
        return Result.success(localNeg)
    }

    suspend fun contraofertarComoCliente(idNegociacion: String, monto: Double): Result<NegociacionResponse> {
        if (hayRed()) {
            try {
                val res = api.contraofertarComoCliente(idNegociacion, OfertarPrecioRequest(monto))
                if (res.isSuccessful && res.body() != null) return Result.success(res.body()!!)
                else return Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al enviar contraoferta (${res.code()})"))
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val item = accionDao?.enqueue("CONTRAOFERTAR_CLIENTE", idNegociacion, monto)
        return Result.success(
            crearNegociacionPendiente(
                idNegociacion = idNegociacion,
                idSolicitud = "",
                monto = monto,
                ultimoEnOfertar = "CLIENTE",
                fecha = item?.fechaCreacion ?: ""
            )
        )
    }

    suspend fun aceptarNegociacion(idNegociacion: String): Result<NegociacionResponse> {
        if (hayRed()) {
            try {
                val res = api.aceptarNegociacion(idNegociacion)
                if (res.isSuccessful && res.body() != null) return Result.success(res.body()!!)
                else return Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al aceptar negociación (${res.code()})"))
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val item = accionDao?.enqueue("ACEPTAR_NEGOCIACION", idNegociacion)
        return Result.success(
            crearNegociacionPendiente(
                idNegociacion = idNegociacion,
                idSolicitud = "",
                monto = 0.0,
                ultimoEnOfertar = "CLIENTE",
                fecha = item?.fechaCreacion ?: ""
            )
        )
    }

    suspend fun rechazarNegociacion(idNegociacion: String): Result<NegociacionResponse> {
        if (hayRed()) {
            try {
                val res = api.rechazarNegociacion(idNegociacion)
                if (res.isSuccessful && res.body() != null) return Result.success(res.body()!!)
                else return Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al rechazar negociación (${res.code()})"))
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val item = accionDao?.enqueue("RECHAZAR_NEGOCIACION", idNegociacion)
        return Result.success(
            crearNegociacionPendiente(
                idNegociacion = idNegociacion,
                idSolicitud = "",
                monto = 0.0,
                ultimoEnOfertar = "CLIENTE",
                fecha = item?.fechaCreacion ?: ""
            )
        )
    }

    suspend fun obtenerNegociacionesPorSolicitud(idSolicitud: String): Result<List<NegociacionResponse>> {
        val type = object : TypeToken<List<NegociacionResponse>>() {}
        if (hayRed()) {
            try {
                val res = api.obtenerNegociacionesPorSolicitud(idSolicitud)
                if (res.isSuccessful) {
                    val lista = res.body() ?: emptyList()
                    accionDao?.putCache("negs_sol_$idSolicitud", lista)
                    return Result.success(lista)
                } else {
                    val cached = accionDao?.getCache("negs_sol_$idSolicitud", type)
                    if (cached != null) return Result.success(cached)
                    return Result.failure(Exception(parseError(res.errorBody()?.string()) ?: "Error al cargar negociaciones (${res.code()})"))
                }
            } catch (_: IOException) {
                // Fallback a caché
            } catch (e: Exception) {
                val cached = accionDao?.getCache("negs_sol_$idSolicitud", type)
                if (cached != null) return Result.success(cached)
                return Result.failure(e)
            }
        }
        return Result.success(accionDao?.getCache("negs_sol_$idSolicitud", type) ?: emptyList())
    }

    suspend fun obtenerMiNegociacion(idSolicitud: String): Result<NegociacionResponse?> {
        val type = object : TypeToken<NegociacionResponse>() {}
        if (hayRed()) {
            try {
                val res = api.obtenerMiNegociacion(idSolicitud)
                if (res.isSuccessful) {
                    val body = res.body()
                    if (body != null) accionDao?.putCache("mi_neg_$idSolicitud", body)
                    return Result.success(body)
                } else {
                    return Result.success(accionDao?.getCache("mi_neg_$idSolicitud", type))
                }
            } catch (_: IOException) {
                // Fallback a caché
            } catch (_: Exception) {
                return Result.success(accionDao?.getCache("mi_neg_$idSolicitud", type))
            }
        }
        return Result.success(accionDao?.getCache("mi_neg_$idSolicitud", type))
    }

    private fun parseError(json: String?): String? {
        if (json.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(json)
            when {
                obj.has("message") && !obj.isNull("message") -> obj.getString("message")
                obj.has("error") && !obj.isNull("error") -> obj.getString("error")
                obj.has("data") && !obj.isNull("data") -> obj.getString("data")
                else -> null
            }
        } catch (e: Exception) { null }
    }
}
