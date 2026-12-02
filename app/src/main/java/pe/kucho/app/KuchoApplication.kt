package pe.kucho.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pe.kucho.app.data.local.SessionDataStore
import pe.kucho.app.data.local.db.KuchoDbHelper
import pe.kucho.app.data.network.RetrofitClient
import pe.kucho.app.data.repository.SolicitudRepository
import pe.kucho.app.fcm.KuchoNotificationChannels

class KuchoApplication : Application() {

    companion object {
        lateinit var instance: KuchoApplication
            private set
    }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this

        // Inicializar persistencia local SQLite (cache offline)
        KuchoDbHelper.getInstance(this)

        // Inicializar Retrofit con el proveedor de Token cifrado de la sesion
        val sessionDataStore = SessionDataStore(this)
        RetrofitClient.init {
            sessionDataStore.getTokenBlocking()
        }

        // Crear canales de notificacion push (obligatorio Android 8+)
        KuchoNotificationChannels.crearCanales(this)

        // Registrar listener de red para sincronización automática de operaciones offline
        registrarSincronizadorConectividad()
    }

    private fun registrarSincronizadorConectividad() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    applicationScope.launch {
                        try {
                            SolicitudRepository().sincronizarSolicitudesPendientes()
                        } catch (_: Exception) {}
                    }
                }
            })
        } catch (_: Throwable) {
            // Manejo seguro en caso de restricciones de entorno
        }
    }
}
