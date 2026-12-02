package pe.kucho.app.data.repository

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pe.kucho.app.KuchoApplication
import pe.kucho.app.data.local.SessionDataStore
import pe.kucho.app.data.local.db.AccionPendienteDao
import pe.kucho.app.data.local.db.CategoriaDao
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.model.Categoria
import pe.kucho.app.data.model.CrearCategoriaRequest
import pe.kucho.app.data.model.EstadisticasDashboard
import pe.kucho.app.data.model.PageResponse
import pe.kucho.app.data.model.SolicitudResponse
import pe.kucho.app.data.model.TecnicoResponse
import pe.kucho.app.data.model.VerificarTecnicoRequest
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.network.RetrofitClient

class AdminRepository {
    companion object {
        private val syncMutex = Mutex()
    }

    private val api = RetrofitClient.apiService
    private val gson = Gson()
    private val dbHelper by lazy { KuchoDbHelper.getInstance(KuchoApplication.instance) }
    private val cacheDao by lazy {
        try { AccionPendienteDao(dbHelper) } catch (_: Exception) { null }
    }
    private val categoriaDao by lazy {
        try { CategoriaDao(dbHelper) } catch (_: Exception) { null }
    }

    private fun hayRed(): Boolean = try {
        NetworkChecker.isConnected(KuchoApplication.instance)
    } catch (_: Throwable) { true }

    /**
     * Sincroniza acciones administrativas encoladas en modo offline
     * (verificar técnicos, crear/editar/activar categorías), protegido con Mutex.
     */
    suspend fun sincronizarAccionesAdmin(): Int = syncMutex.withLock {
        val token = try {
            SessionDataStore(KuchoApplication.instance).getTokenBlocking()
        } catch (_: Exception) { null }
        if (token.isNullOrBlank()) return@withLock 0

        val dao = cacheDao ?: return@withLock 0
        val pendientes = dao.obtenerPendientes().filter { it.tipo.startsWith("ADMIN_") }
        if (pendientes.isEmpty()) return@withLock 0

        var sincronizadas = 0
        for (item in pendientes) {
            try {
                val ok = when (item.tipo) {
                    "ADMIN_VERIFICAR_TECNICO" -> {
                        val verificado = (item.monto ?: 0.0) >= 0.5
                        val res = api.verificarTecnico(item.targetId, VerificarTecnicoRequest(verificado))
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() == 409
                    }
                    "ADMIN_CREAR_CATEGORIA" -> {
                        val req = gson.fromJson(item.targetId, CrearCategoriaRequest::class.java)
                        val res = api.crearCategoria(req)
                        if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                        res.isSuccessful || res.code() == 409
                    }
                    "ADMIN_ACTUALIZAR_CATEGORIA" -> {
                        val parts = item.targetId.split("|", limit = 2)
                        if (parts.size == 2) {
                            val req = gson.fromJson(parts[1], CrearCategoriaRequest::class.java)
                            val res = api.actualizarCategoria(parts[0], req)
                            if (res.code() == 401 || res.code() == 403) return@withLock sincronizadas
                            res.isSuccessful || res.code() == 409
                        } else true
                    }
                    "ADMIN_CAMBIAR_ESTADO_CATEGORIA" -> {
                        val activo = (item.monto ?: 0.0) >= 0.5
                        val res = api.cambiarEstadoCategoria(item.targetId, activo)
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
                // Mantener en cola para el siguiente reintento
            }
        }
        return@withLock sincronizadas
    }

    suspend fun obtenerEstadisticas(): Result<EstadisticasDashboard> {
        val type = object : TypeToken<EstadisticasDashboard>() {}
        if (hayRed()) {
            try {
                try { sincronizarAccionesAdmin() } catch (_: Exception) {}
                val res = api.obtenerEstadisticasDashboard()
                if (res.isSuccessful && res.body() != null) {
                    cacheDao?.putCache("admin_stats", res.body()!!)
                    return Result.success(res.body()!!)
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                cacheDao?.getCache("admin_stats", type)?.let { return Result.success(it) }
                return Result.failure(e)
            }
        }
        return cacheDao?.getCache("admin_stats", type)?.let { Result.success(it) }
            ?: Result.failure(Exception("Sin conexión a internet y sin datos en caché."))
    }

    suspend fun obtenerTecnicosActivos(): Result<List<TecnicoResponse>> {
        val type = object : TypeToken<List<TecnicoResponse>>() {}
        if (hayRed()) {
            try {
                val res = api.obtenerTecnicosActivos()
                if (res.isSuccessful) {
                    val lista = res.body() ?: emptyList()
                    cacheDao?.putCache("admin_tecnicos", lista)
                    return Result.success(lista)
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                cacheDao?.getCache("admin_tecnicos", type)?.let { return Result.success(it) }
                return Result.failure(e)
            }
        }
        return cacheDao?.getCache("admin_tecnicos", type)?.let { Result.success(it) }
            ?: Result.failure(Exception("Sin conexión a internet y sin datos en caché."))
    }

    suspend fun obtenerSolicitudesAdmin(page: Int = 0, size: Int = 100): Result<PageResponse<SolicitudResponse>> {
        val type = object : TypeToken<PageResponse<SolicitudResponse>>() {}
        if (hayRed()) {
            try {
                val res = api.obtenerSolicitudesAdmin(page, size)
                if (res.isSuccessful && res.body() != null) {
                    if (page == 0) cacheDao?.putCache("admin_solicitudes", res.body()!!)
                    return Result.success(res.body()!!)
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                cacheDao?.getCache("admin_solicitudes", type)?.let { return Result.success(it) }
                return Result.failure(e)
            }
        }
        return cacheDao?.getCache("admin_solicitudes", type)?.let { Result.success(it) }
            ?: Result.failure(Exception("Sin conexión a internet y sin datos en caché."))
    }

    /**
     * Aprueba o revoca un técnico. En modo offline encola la acción y actualiza el caché local.
     * Retorna true si se guardó en modo offline (PENDIENTE_SYNC).
     */
    suspend fun verificarTecnico(idTecnico: String, verificado: Boolean): Result<Boolean> {
        if (hayRed()) {
            try {
                val res = api.verificarTecnico(idTecnico, VerificarTecnicoRequest(verificado))
                if (res.isSuccessful) return Result.success(false)
                return Result.failure(Exception("Error al verificar técnico (${res.code()})"))
            } catch (_: IOException) {
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        cacheDao?.enqueue("ADMIN_VERIFICAR_TECNICO", idTecnico, if (verificado) 1.0 else 0.0)
        // Actualizar caché local para reflejar el cambio en UI inmediatamente
        val type = object : TypeToken<List<TecnicoResponse>>() {}
        cacheDao?.getCache("admin_tecnicos", type)?.let { lista ->
            val actualizada = lista.map {
                if (it.idUsuario == idTecnico) it.copy(dniVerificado = verificado) else it
            }
            cacheDao?.putCache("admin_tecnicos", actualizada)
        }
        return Result.success(true)
    }

    suspend fun crearCategoria(request: CrearCategoriaRequest): Result<Boolean> {
        if (hayRed()) {
            try {
                val res = api.crearCategoria(request)
                if (res.isSuccessful) return Result.success(false)
                return Result.failure(Exception("Error al crear categoría (${res.code()})"))
            } catch (_: IOException) {
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        val accion = cacheDao?.enqueue("ADMIN_CREAR_CATEGORIA", gson.toJson(request))
        val actuales = categoriaDao?.obtenerCategorias() ?: emptyList()
        categoriaDao?.guardarCategorias(
            actuales + Categoria(
                idCategoria = accion?.idLocal ?: "CAT-LOCAL",
                nombre = request.nombre,
                slug = request.slug,
                icono = request.icono,
                activo = true
            )
        )
        return Result.success(true)
    }

    suspend fun actualizarCategoria(idCategoria: String, request: CrearCategoriaRequest): Result<Boolean> {
        if (hayRed()) {
            try {
                val res = api.actualizarCategoria(idCategoria, request)
                if (res.isSuccessful) return Result.success(false)
                return Result.failure(Exception("Error al actualizar categoría (${res.code()})"))
            } catch (_: IOException) {
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        cacheDao?.enqueue("ADMIN_ACTUALIZAR_CATEGORIA", "$idCategoria|${gson.toJson(request)}")
        val actuales = categoriaDao?.obtenerCategorias() ?: emptyList()
        categoriaDao?.guardarCategorias(
            actuales.map {
                if (it.idCategoria == idCategoria) it.copy(nombre = request.nombre, slug = request.slug, icono = request.icono)
                else it
            }
        )
        return Result.success(true)
    }

    suspend fun cambiarEstadoCategoria(idCategoria: String, activo: Boolean): Result<Boolean> {
        if (hayRed()) {
            try {
                val res = api.cambiarEstadoCategoria(idCategoria, activo)
                if (res.isSuccessful) return Result.success(false)
                return Result.failure(Exception("Error al cambiar estado (${res.code()})"))
            } catch (_: IOException) {
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
        cacheDao?.enqueue("ADMIN_CAMBIAR_ESTADO_CATEGORIA", idCategoria, if (activo) 1.0 else 0.0)
        val actuales = categoriaDao?.obtenerCategorias() ?: emptyList()
        categoriaDao?.guardarCategorias(
            actuales.map { if (it.idCategoria == idCategoria) it.copy(activo = activo) else it }
        )
        return Result.success(true)
    }
}
