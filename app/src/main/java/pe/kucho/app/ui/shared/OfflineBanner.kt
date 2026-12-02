package pe.kucho.app.ui.shared

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pe.kucho.app.data.network.NetworkChecker
import pe.kucho.app.data.repository.AdminRepository
import pe.kucho.app.data.repository.NegociacionRepository
import pe.kucho.app.data.repository.SolicitudRepository

@Composable
fun OfflineBanner(
    modifier: Modifier = Modifier,
    onReconnected: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var sinConexion by remember { mutableStateOf(!NetworkChecker.isConnected(context)) }

    DisposableEffect(context) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            onDispose {}
        } else {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    sinConexion = false
                    CoroutineScope(Dispatchers.IO).launch {
                        try { SolicitudRepository().sincronizarSolicitudesPendientes() } catch (_: Exception) {}
                        try { NegociacionRepository().sincronizarAccionesPendientes() } catch (_: Exception) {}
                        try { AdminRepository().sincronizarAccionesAdmin() } catch (_: Exception) {}
                        if (onReconnected != null) {
                            withContext(Dispatchers.Main) { onReconnected() }
                        }
                    }
                }

                override fun onLost(network: Network) {
                    sinConexion = !NetworkChecker.isConnected(context)
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            try {
                cm.registerNetworkCallback(request, callback)
            } catch (_: Throwable) {}

            onDispose {
                try {
                    cm.unregisterNetworkCallback(callback)
                } catch (_: Throwable) {}
            }
        }
    }

    AnimatedVisibility(
        visible = sinConexion,
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier
    ) {
        Surface(
            color = Color(0xFFFFFBEB),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFFFDE68A)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.WifiOff,
                    contentDescription = "Sin conexión",
                    tint = Color(0xFFD97706),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Sin conexión — tus solicitudes se guardarán localmente y se sincronizarán al volver la red.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF92400E),
                    lineHeight = 16.sp
                )
            }
        }
    }
}
