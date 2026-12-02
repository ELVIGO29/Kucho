package pe.kucho.app

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import pe.kucho.app.data.local.db.AccionPendienteSync
import pe.kucho.app.data.model.*
import pe.kucho.app.navigation.Routes

class KuchoFunctionalTest {

    private val gson = Gson()

    @Test
    fun `solicitud gps y estado pendiente_sync se preservan correctamente`() {
        val sol = SolicitudResponse(
            idSolicitud = "LOCAL-1234",
            descripcion = "Reparación eléctrica",
            distrito = "Trujillo",
            referenciaDireccion = "Av. Larco 120",
            latitud = -8.1116,
            longitud = -79.0287,
            fotoUrl = null,
            estado = "PENDIENTE_SYNC",
            precioPactado = 75.0,
            fechaCreacion = "2026-12-01T10:00:00",
            fechaProgramada = null,
            idCliente = "cli-1",
            nombreCliente = "Carlos",
            telefonoCliente = "999888777",
            idTecnico = null,
            nombreTecnico = null,
            telefonoTecnico = null,
            nombreCategoria = "Electricidad"
        )
        assertEquals("PENDIENTE_SYNC", sol.estado)
        assertEquals(-8.1116, sol.latitud!!, 0.0001)
        assertEquals(-79.0287, sol.longitud!!, 0.0001)
        assertEquals("Electricidad", sol.nombreCategoria)
    }

    @Test
    fun `payloads outbox de admin y resena serializan y deserializan con Gson`() {
        val catReq = CrearCategoriaRequest(
            nombre = "Carpintería",
            slug = "carpinteria",
            icono = "🪚"
        )
        val catJson = gson.toJson(catReq)
        val catParsed = gson.fromJson(catJson, CrearCategoriaRequest::class.java)
        assertEquals("Carpintería", catParsed.nombre)
        assertEquals("carpinteria", catParsed.slug)

        val resenaReq = CrearResenaRequest(
            idSolicitud = "sol-99",
            puntuacion = 5,
            comentario = "Excelente trabajo"
        )
        val resenaJson = gson.toJson(resenaReq)
        val resenaParsed = gson.fromJson(resenaJson, CrearResenaRequest::class.java)
        assertEquals("sol-99", resenaParsed.idSolicitud)
        assertEquals(5, resenaParsed.puntuacion)
        assertEquals("Excelente trabajo", resenaParsed.comentario)
    }

    @Test
    fun `acciones pendientes cubren los tres roles`() {
        val tipos = listOf(
            "OFERTAR_TECNICO",
            "CONTRAOFERTAR_CLIENTE",
            "ACEPTAR_NEGOCIACION",
            "RECHAZAR_NEGOCIACION",
            "ACEPTAR_SOLICITUD",
            "CANCELAR_SOLICITUD",
            "ACTUALIZAR_ESTADO_SOLICITUD",
            "CREAR_RESENA",
            "ADMIN_VERIFICAR_TECNICO",
            "ADMIN_CREAR_CATEGORIA",
            "ADMIN_ACTUALIZAR_CATEGORIA",
            "ADMIN_CAMBIAR_ESTADO_CATEGORIA"
        )
        val acciones = tipos.mapIndexed { idx, tipo ->
            AccionPendienteSync("ACT-$idx", tipo, "target-$idx", 10.0, "2026-12-01")
        }
        assertEquals(12, acciones.size)
        assertTrue(acciones.any { it.tipo.startsWith("ADMIN_") })
        assertTrue(acciones.any { it.tipo == "ACTUALIZAR_ESTADO_SOLICITUD" })
        assertTrue(acciones.any { it.tipo == "CREAR_RESENA" })
    }

    @Test
    fun `rutas de navegacion para los tres roles existen y construyen argumentos`() {
        assertEquals("auth/login", Routes.Login.route)
        assertEquals("auth/registro", Routes.Registro.route)
        assertEquals("cliente/home", Routes.ClienteHome.route)
        assertEquals("tecnico/dashboard", Routes.TecnicoDashboard.route)
        assertEquals("admin/dashboard", Routes.AdminDashboard.route)
        assertEquals("cliente/resenas/crear/sol-123", Routes.CrearResena.createRoute("sol-123"))
        assertEquals("cliente/solicitudes/crear?categoriaId=cat-1", Routes.CrearSolicitud.createRoute("cat-1"))
    }
}
