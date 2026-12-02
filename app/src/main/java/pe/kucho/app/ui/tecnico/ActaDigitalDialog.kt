package pe.kucho.app.ui.tecnico

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pe.kucho.app.data.model.SolicitudResponse

/**
 * Diálogo nativo de Acta de Conformidad y Firma Digital en Jetpack Compose.
 * Permite al cliente firmar con el dedo directamente en la app del técnico,
 * registrando el acta en Firebase Firestore y finalizando el servicio en el backend.
 */
@Composable
fun ActaDigitalDialog(
    solicitud: SolicitudResponse,
    enviando: Boolean,
    onDismiss: () -> Unit,
    onConfirmar: (observaciones: String, totalPuntosFirma: Int) -> Unit
) {
    var observaciones by remember {
        mutableStateOf("Servicio realizado a entera satisfacción. Se realizaron las pruebas de funcionamiento.")
    }

    // Trazos de la firma
    val trazos = remember { mutableStateListOf<List<Offset>>() }
    var trazoActual by remember { mutableStateOf<List<Offset>>(emptyList()) }

    val tieneFirma = trazos.isNotEmpty() || trazoActual.isNotEmpty()
    val scrollState = rememberScrollState()

    Dialog(
        onDismissRequest = { if (!enviando) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.92f),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                // Header con botón de cerrar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFFF6F00).copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = "ACTA DIGITAL",
                                color = Color(0xFFFF6F00),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = "Firebase Sync",
                                color = Color(0xFF10B981),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        enabled = !enviando
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color(0xFF64748B))
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Acta de Conformidad y Entrega",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0F172A)
                )

                Text(
                    text = "El cliente certifica la culminación conforme del servicio técnico brindado.",
                    fontSize = 12.sp,
                    color = Color(0xFF64748B)
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Contenido scrollable
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Tarjeta de Resumen del Servicio
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFFF8FAFC),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Cliente:", fontSize = 12.sp, color = Color(0xFF64748B))
                                Text(solicitud.nombreCliente ?: "Cliente", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Servicio:", fontSize = 12.sp, color = Color(0xFF64748B))
                                Text(solicitud.nombreCategoria, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Distrito:", fontSize = 12.sp, color = Color(0xFF64748B))
                                Text(solicitud.distrito ?: "Trujillo", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                            }
                            if (solicitud.precioPactado != null) {
                                Divider(color = Color(0xFFE2E8F0), thickness = 0.8.dp, modifier = Modifier.padding(vertical = 4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Monto Total Acordado:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                                    Text(
                                        "S/ ${String.format("%.2f", solicitud.precioPactado)}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF166534)
                                    )
                                }
                            }
                        }
                    }

                    // Campo de Observaciones
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Observaciones y Pruebas Realizadas",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF334155)
                        )
                        OutlinedTextField(
                            value = observaciones,
                            onValueChange = { observaciones = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                        )
                    }

                    // Lienzo de Firma Digital
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("✍️", fontSize = 14.sp)
                                Text(
                                    text = "Firma del Cliente",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF0F172A)
                                )
                            }
                            if (tieneFirma) {
                                TextButton(
                                    onClick = {
                                        trazos.clear()
                                        trazoActual = emptyList()
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Limpiar", tint = Color(0xFFEF4444), modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Limpiar", fontSize = 11.sp, color = Color(0xFFEF4444))
                                }
                            }
                        }

                        // Caja interactiva con Canvas de trazos
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .background(Color(0xFFFCFDFE), shape = RoundedCornerShape(14.dp))
                                .border(1.5.dp, if (tieneFirma) Color(0xFF4F46E5) else Color(0xFFCBD5E1), RoundedCornerShape(14.dp))
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            trazoActual = listOf(offset)
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            trazoActual = trazoActual + change.position
                                        },
                                        onDragEnd = {
                                            if (trazoActual.isNotEmpty()) {
                                                trazos.add(trazoActual)
                                                trazoActual = emptyList()
                                            }
                                        },
                                        onDragCancel = {
                                            trazoActual = emptyList()
                                        }
                                    )
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                // Dibujar trazos consolidados
                                for (trazo in trazos) {
                                    for (i in 0 until trazo.size - 1) {
                                        drawLine(
                                            color = Color(0xFF1E293B),
                                            start = trazo[i],
                                            end = trazo[i + 1],
                                            strokeWidth = 5f,
                                            cap = StrokeCap.Round
                                        )
                                    }
                                }
                                // Dibujar trazo en curso
                                for (i in 0 until trazoActual.size - 1) {
                                    drawLine(
                                        color = Color(0xFF1E293B),
                                        start = trazoActual[i],
                                        end = trazoActual[i + 1],
                                        strokeWidth = 5f,
                                        cap = StrokeCap.Round
                                    )
                                }
                            }

                            // Mensaje de placeholder cuando aún no hay firma
                            if (!tieneFirma) {
                                Text(
                                    text = "Dibuja tu firma aquí con el dedo...",
                                    fontSize = 12.sp,
                                    color = Color(0xFF94A3B8),
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }
                        }

                        Text(
                            text = "Certificación de conformidad válida respaldada en Firebase Cloud Firestore.",
                            fontSize = 10.sp,
                            color = Color(0xFF94A3B8),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Botones de acción
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !enviando,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Text("Cancelar", color = Color(0xFF64748B), fontSize = 13.sp)
                    }

                    Button(
                        onClick = {
                            val puntosTotales = trazos.sumOf { it.size } + trazoActual.size
                            onConfirmar(observaciones, puntosTotales)
                        },
                        enabled = tieneFirma && !enviando,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6F00)),
                        modifier = Modifier
                            .weight(1.6f)
                            .height(46.dp)
                    ) {
                        if (enviando) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("Registrar Acta", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
