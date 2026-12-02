package pe.kucho.app.data.repository

import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pe.kucho.app.KuchoApplication
import pe.kucho.app.data.local.SessionDataStore
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.local.db.SolicitudDao
import pe.kucho.app.data.model.*
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.network.RetrofitClient

class SolicitudRepository {
    companion object {
        // Evita ejecuciones paralelas de sincronización (p. ej. NetworkCallback + pull-to-refresh)
        private val syncMutex = Mutex()
    }

    private val api = RetrofitClient.apiService
    private val solicitudDao by lazy {
        try {
            SolicitudDao(KuchoDbHelper.getInstance(KuchoApplication.instance))
        } catch (_: Exception) {
            null
        }
    }
    private val accionDao by lazy {
        try {
            pe.kucho.app.data.local.db.AccionPendienteDao(KuchoDbHelper.getInstance(KuchoApplication.instance))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Sincroniza todas las solicitudes creadas localmente mientras no había conexión (Outbox Pattern).
     * Protegido con Mutex para evitar envíos duplicados y verifica sesión activa por seguridad.
     * Retorna el número de solicitudes sincronizadas exitosamente con el backend.
     */
    suspend fun sincronizarSolicitudesPendientes(): Int = syncMutex.withLock {
        val token = try {
            SessionDataStore(KuchoApplication.instance).getTokenBlocking()
        } catch (_: Exception) { null }
        if (token.isNullOrBlank()) return@withLock 0

        val dao = solicitudDao ?: return@withLock 0
        val pendientes = dao.obtenerSolicitudesPendientes()
        if (pendientes.isEmpty()) return@withLock 0

        var sincronizadas = 0
        for (item in pendientes) {
            try {
                val req = CrearSolicitudRequest(
                    idCategoria = item.idCategoria,
                    descripcion = item.descripcion,
                    distrito = item.distrito,
                    referenciaDireccion = item.referenciaDireccion,
                    latitud = item.latitud,
                    longitud = item.longitud,
                    precioPactado = item.precioPactado
                )
                val res = api.crearSolicitud(req)
                if (res.isSuccessful && res.body() != null) {
                    val creada = res.body()!!
                    // 1. Eliminar de la cola outbox
                    dao.eliminarSolicitudPendiente(item.idLocal)
                    // 2. Eliminar el marcador local temporal del caché
                    dao.eliminarSolicitudCache(item.idLocal)
                    // 3. Guardar la solicitud real asignada por el servidor
                    dao.guardarSolicitudes(listOf(creada))
                    sincronizadas++
                } else if (res.code() == 401 || res.code() == 403) {
                    // Sesión expirada o no autorizada: detener sincronización
                    break
                }
            } catch (_: Exception) {
                // Si aún falla la red, se mantiene en la cola para el próximo reintento
            }
        }
        return@withLock sincronizadas
    }

    /**
     * Crea una solicitud con soporte OFFLINE-FIRST:
     * - Si hay red: envía directamente a la API de Spring Boot.
     * - Si NO hay red (o hay error de socket IOException): encola la solicitud en SQLite local
     *   con estado PENDIENTE_SYNC para no interrumpir la experiencia del usuario,
     *   y la sincroniza automáticamente en cuanto regrese la conectividad.
     */
    suspend fun crearSolicitud(request: CrearSolicitudRequest): Result<SolicitudResponse> {
        val hayRed = try {
            NetworkChecker.isConnected(KuchoApplication.instance)
        } catch (_: Throwable) { true }

        if (hayRed) {
            try {
                val res = api.crearSolicitud(request)
                if (res.isSuccessful && res.body() != null) {
                    val solCreada = res.body()!!
                    solicitudDao?.guardarSolicitudes(listOf(solCreada))
                    // Intentar sincronizar cualquier otra que haya quedado pendiente
                    try { sincronizarSolicitudesPendientes() } catch (_: Exception) {}
                    return Result.success(solCreada)
                } else {
                    return Result.failure(Exception("Error al crear solicitud (${res.code()})"))
                }
            } catch (_: IOException) {
                // Red falló en vuelo: fallback a persistencia offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        // --- MODO OFFLINE: Persistir localmente en SQLite (Outbox) ---
        return try {
            val idLocal = "LOCAL-" + UUID.randomUUID().toString().take(8)
            val fechaActual = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date())

            val pendiente = SolicitudPendienteSync(
                idLocal = idLocal,
                idCategoria = request.idCategoria,
                descripcion = request.descripcion,
                distrito = request.distrito,
                referenciaDireccion = request.referenciaDireccion,
                latitud = request.latitud,
                longitud = request.longitud,
                precioPactado = request.precioPactado,
                fechaCreacion = fechaActual,
                nombreCategoria = "Servicio Solicitado"
            )

            val localResponse = SolicitudResponse(
                idSolicitud = idLocal,
                descripcion = request.descripcion,
                distrito = request.distrito,
                referenciaDireccion = request.referenciaDireccion,
                latitud = request.latitud,
                longitud = request.longitud,
                fotoUrl = null,
                estado = "PENDIENTE_SYNC",
                precioPactado = request.precioPactado,
                fechaCreacion = fechaActual,
                fechaProgramada = request.fechaProgramada,
                idCliente = "",
                nombreCliente = "Tú (Guardado Offline)",
                telefonoCliente = null,
                idTecnico = null,
                nombreTecnico = null,
                telefonoTecnico = null,
                nombreCategoria = "Servicio Solicitado"
            )

            // Guardar en cola de sincronización y en caché para visualización inmediata
            solicitudDao?.guardarSolicitudPendiente(pendiente)
            solicitudDao?.guardarSolicitudes(listOf(localResponse))

            Result.success(localResponse)
        } catch (e: Exception) {
            Result.failure(Exception("Error al registrar solicitud localmente: ${e.message}"))
        }
    }

    /**
     * Obtiene las solicitudes del cliente autenticado.
     * Si hay conexión: sincroniza pendientes y consulta la API remota.
     * Si no hay conexión: devuelve el caché local SQLite que incluye las solicitudes
     * guardadas previamente y las pendientes de sincronización.
     */
    suspend fun obtenerMisSolicitudesCliente(page: Int = 0, size: Int = 20): Result<List<SolicitudResponse>> {
        val hayRed = try {
            NetworkChecker.isConnected(KuchoApplication.instance)
        } catch (_: Throwable) { true }

        if (hayRed) {
            try {
                // 1. Sincronizar pendientes antes de listar
                sincronizarSolicitudesPendientes()

                val res = api.obtenerMisSolicitudesCliente(page, size)
                if (res.isSuccessful) {
                    val lista = res.body() ?: emptyList()
                    if (lista.isNotEmpty() && page == 0) {
                        solicitudDao?.guardarSolicitudes(lista)
                    }

                    // Si aún quedase alguna pendiente local no sincronizada, anexarla al inicio
                    val pendientesLocales = solicitudDao?.obtenerSolicitudesPendientes() ?: emptyList()
                    val localesAsResponse = pendientesLocales.map {
                        SolicitudResponse(
                            idSolicitud = it.idLocal,
                            descripcion = it.descripcion,
                            distrito = it.distrito,
                            referenciaDireccion = it.referenciaDireccion,
                            latitud = it.latitud,
                            longitud = it.longitud,
                            fotoUrl = null,
                            estado = "PENDIENTE_SYNC",
                            precioPactado = it.precioPactado,
                            fechaCreacion = it.fechaCreacion,
                            fechaProgramada = null,
                            idCliente = "",
                            nombreCliente = "Tú (Guardado Offline)",
                            telefonoCliente = null,
                            idTecnico = null,
                            nombreTecnico = null,
                            telefonoTecnico = null,
                            nombreCategoria = it.nombreCategoria
                        )
                    }
                    return Result.success(localesAsResponse + lista)
                }
            } catch (_: IOException) {
                // Fallback a caché local
            } catch (e: Exception) {
                val cached = solicitudDao?.obtenerSolicitudes() ?: emptyList()
                if (cached.isNotEmpty()) return Result.success(cached)
                return Result.failure(e)
            }
        }

        // Sin conexión: leer de la base de datos local SQLite
        val cached = solicitudDao?.obtenerSolicitudes() ?: emptyList()
        return if (cached.isNotEmpty()) {
            Result.success(cached)
        } else {
            Result.failure(Exception("Sin conexión a internet y sin datos en caché."))
        }
    }

    suspend fun cancelarSolicitud(idSolicitud: String): Result<Unit> {
        if (idSolicitud.startsWith("LOCAL-")) {
            solicitudDao?.eliminarSolicitudPendiente(idSolicitud)
            solicitudDao?.eliminarSolicitudCache(idSolicitud)
            return Result.success(Unit)
        }
        val hayRed = try { NetworkChecker.isConnected(KuchoApplication.instance) } catch (_: Throwable) { true }
        if (hayRed) {
            try {
                val res = api.cancelarSolicitud(idSolicitud)
                if (res.isSuccessful) return Result.success(Unit)
                return Result.failure(Exception("Error al cancelar solicitud (${res.code()})"))
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        accionDao?.enqueue("CANCELAR_SOLICITUD", idSolicitud)
        solicitudDao?.eliminarSolicitudCache(idSolicitud)
        return Result.success(Unit)
    }

    /**
     * Obtiene solicitudes disponibles para técnicos con filtro de distrito y paginación.
     * Si no hay conexión, devuelve el caché local SQLite.
     */
    suspend fun obtenerSolicitudesDisponibles(
        distrito: String? = null,
        page: Int = 0,
        size: Int = 20
    ): Result<List<SolicitudResponse>> {
        val hayRed = try {
            NetworkChecker.isConnected(KuchoApplication.instance)
        } catch (_: Throwable) { true }

        if (hayRed) {
            try {
                try { NegociacionRepository().sincronizarAccionesPendientes() } catch (_: Exception) {}
                val res = api.obtenerSolicitudesDisponibles(distrito, page, size)
                if (res.isSuccessful) {
                    val lista = res.body() ?: emptyList()
                    if (lista.isNotEmpty() && page == 0) {
                        solicitudDao?.guardarSolicitudes(lista)
                    }
                    return Result.success(lista)
                }
            } catch (_: IOException) {
                // Fallback a caché local SQLite
            } catch (e: Exception) {
                val cached = solicitudDao?.obtenerSolicitudes() ?: emptyList()
                if (cached.isNotEmpty()) return Result.success(cached)
                return Result.failure(e)
            }
        }

        val cached = solicitudDao?.obtenerSolicitudes() ?: emptyList()
        return if (cached.isNotEmpty()) Result.success(cached)
        else Result.failure(Exception("Sin conexión y sin datos en caché."))
    }

    suspend fun aceptarSolicitud(idSolicitud: String): Result<SolicitudResponse> {
        val hayRed = try {
            NetworkChecker.isConnected(KuchoApplication.instance)
        } catch (_: Throwable) { true }

        if (hayRed) {
            try {
                val res = api.aceptarSolicitud(idSolicitud)
                if (res.isSuccessful && res.body() != null) return Result.success(res.body()!!)
                else return Result.failure(Exception("No se pudo aceptar el trabajo (${res.code()})"))
            } catch (_: IOException) {
                // Fallback a Outbox offline
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val accion = accionDao?.enqueue("ACEPTAR_SOLICITUD", idSolicitud)
        val cached = solicitudDao?.obtenerSolicitudes()?.find { it.idSolicitud == idSolicitud }
        return Result.success(
            cached?.copy(estado = "PENDIENTE_SYNC") ?: SolicitudResponse(
                idSolicitud = idSolicitud,
                descripcion = "Aceptado en modo offline",
                distrito = "",
                referenciaDireccion = null,
                latitud = null,
                longitud = null,
                fotoUrl = null,
                estado = "PENDIENTE_SYNC",
                precioPactado = null,
                fechaCreacion = accion?.fechaCreacion ?: "",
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

    suspend fun obtenerSolicitudPorId(idSolicitud: String): Result<SolicitudResponse> {
        return try {
            val res = api.obtenerSolicitudPorId(idSolicitud)
            if (res.isSuccessful && res.body() != null) Result.success(res.body()!!)
            else Result.failure(Exception("No se pudo obtener la solicitud (${res.code()})"))
        } catch (e: IOException) {
            Result.failure(Exception("Sin conexión a internet. Verifica tu red."))
        } catch (e: Exception) { Result.failure(e) }
    }
}
