package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class FaqItem(
    val id: String,
    val category: String,
    val icon: ImageVector,
    val question: String,
    val answer: String,
    val keyPoints: List<String> = emptyList(),
    val actionType: FaqActionType? = null
)

enum class FaqActionType {
    OPEN_OVERLAY_SETTINGS,
    OPEN_ACCESSIBILITY_SETTINGS
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelpFaqDialog(
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Todos") }

    // State of expanded items - keep first 2 open by default
    val expandedStates = remember {
        mutableStateMapOf<String, Boolean>(
            "permisos" to true,
            "funcionamiento" to true
        )
    }

    val faqItems = remember {
        listOf(
            // 1. PERMISOS
            FaqItem(
                id = "permisos",
                category = "Permisos",
                icon = Icons.Default.Security,
                question = "¿Qué permisos necesita Conductores Pro y para qué sirve cada uno?",
                answer = "Para asistirte mientras conduces sin que tengas que cambiar de aplicación, la app requiere permisos específicos del sistema Android:",
                keyPoints = listOf(
                    "• Mostrar sobre otras aplicaciones (Overlay): Obligatorio para proyectar la tarjeta flotante con la ganancia neta, $/km y alertas directamente encima de Uber, DiDi o Cabify en cuanto entra una oferta.",
                    "• Captura de Pantalla (MediaProjection): Permite leer el importe, distancia, tiempo y dirección de la oferta mediante reconocimiento óptico (OCR) en tu propio teléfono.",
                    "• Servicio de Accesibilidad (Opcional): Método alternativo de lectura directa de texto en segundo plano con consumo mínimo de batería.",
                    "• Acceso a notificaciones (Recomendado): Permite detectar ofertas desde las notificaciones de Uber, DiDi y Cabify cuando la oferta no está visible como texto en pantalla.",
                    "• Notificaciones y Servicio en Primer Plano: Mantiene el asistente activo en segundo plano para que Android no lo cierre mientras manejas."
                ),
                actionType = FaqActionType.OPEN_OVERLAY_SETTINGS
            ),
            FaqItem(
                id = "seguridad_permisos",
                category = "Permisos",
                icon = Icons.Default.Security,
                question = "¿Es seguro el permiso de captura de pantalla? ¿Graba mis datos o contraseñas?",
                answer = "¡Es 100% seguro y privado! El sistema no graba video ni envía imágenes a ningún servidor externo. El reconocimiento óptico de caracteres (OCR) se ejecuta de forma local en el procesador de tu propio teléfono únicamente cuando entra una oferta de viaje, y los datos se descartan al instante tras calcular la ganancia.",
                keyPoints = listOf(
                    "• Privacidad absoluta: No se suben capturas a internet ni a servidores.",
                    "• No lee chats privados, fotos personales ni contraseñas.",
                    "• No requiere root ni modifica tus aplicaciones oficiales de chofer."
                )
            ),

            // 2. ESCÁNER Y HUD FLOTANTE
            FaqItem(
                id = "funcionamiento",
                category = "Escáner y HUD",
                icon = Icons.Default.Speed,
                question = "¿Cómo funciona la detección automática y la ventana flotante HUD?",
                answer = "El funcionamiento es rápido y automático para que tomes decisiones en menos de un segundo:",
                keyPoints = listOf(
                    "1. En la pestaña 'Escáner', activa el switch o pulsa 'INICIAR LECTOR DE PANTALLA'.",
                    "2. En el cartel de Android, elige 'Toda la pantalla' y pulsa 'Iniciar ahora'.",
                    "3. Abre Uber, DiDi o Cabify normalmente (puedes cargar viajes de InDrive o particulares de forma manual).",
                    "4. En cuanto aparezca una oferta de viaje, la tarjeta flotante se desplegará instantáneamente mostrando: Ganancia Neta limpia en mano, Tarifa $/km, Ganancia por hora proyectada y recomendación (Excelente, Rentable, Regular o No Conviene)."
                )
            ),
            FaqItem(
                id = "hud_nocturno",
                category = "Escáner y HUD",
                icon = Icons.Default.Speed,
                question = "¿Para qué sirve el botón 'Modo HUD Nocturno'?",
                answer = "El Modo Nocturno ajusta la paleta de colores de la tarjeta flotante a tonos oscuros de alto contraste y bajo brillo. Esto evita el encandilamiento en el parabrisas y la fatiga visual durante turnos de noche o madrugadas."
            ),
            FaqItem(
                id = "asistente_voz",
                category = "Escáner y HUD",
                icon = Icons.Default.Speed,
                question = "¿Cómo funciona el Asistente de Voz para no mirar la pantalla?",
                answer = "Si habilitas la opción 'Alertas de voz' en Ajustes, el sintetizador de voz de tu teléfono te anunciará en voz alta por el altavoz o tus auriculares Bluetooth el dinero limpio del viaje y la recomendación al instante (ej: 'Ganancia neta 3.800 pesos, viaje rentable')."
            ),

            // 3. ACEPTACIÓN Y CIERRE
            FaqItem(
                id = "aceptacion_manual",
                category = "Aceptación y Cierre",
                icon = Icons.Default.TouchApp,
                question = "¿Por qué la aceptación de viajes es 100% manual y no automática?",
                answer = "Para proteger la exactitud de tus números y cierres de caja. La aceptación automática falla con frecuencia (por ejemplo, si el viaje ya lo tomó otro chofer o si lo rechazaste), lo que provocaba que se registren 50 viajes cuando en realidad solo hiciste 8. Con la aceptación manual:",
                keyPoints = listOf(
                    "• Las ofertas detectadas quedan registradas como ofertas leídas, pero NO se suman a tus ganancias del día hasta que tú confirmes que hiciste el viaje.",
                    "• Tienes el control total de qué viajes realmente completaste.",
                    "• Tu cierre de caja y estadísticas coincidirán exactamente con lo que te pagaron en tus cuentas bancarias."
                )
            ),
            FaqItem(
                id = "marcar_aceptado",
                category = "Aceptación y Cierre",
                icon = Icons.Default.CheckCircle,
                question = "¿Cómo marco un viaje como aceptado en el historial?",
                answer = "Es sumamente sencillo y toma 1 toque:",
                keyPoints = listOf(
                    "1. En la pestaña 'Escáner', busca el viaje en la lista 'HISTORIAL DE VIAJES'.",
                    "2. Toca el botón verde '+ MARCAR COMO ACEPTADO (SUMAR)'.",
                    "3. El viaje pasará a tener borde verde y la etiqueta '✓ CONTADO EN CIERRE DEL DÍA', sumándose inmediatamente al total de hoy.",
                    "4. Si te equivocaste, puedes tocar '• Desmarcar' para revertirlo cuando quieras."
                )
            ),
            FaqItem(
                id = "viaje_manual",
                category = "Aceptación y Cierre",
                icon = Icons.Default.ReceiptLong,
                question = "¿Cómo registro un viaje manual si una app no lo leyó o lo hice por fuera?",
                answer = "En la pestaña 'Escáner', junto a los filtros del historial, tienes el botón 'Viaje Manual':",
                keyPoints = listOf(
                    "• Te permite cargar en 5 segundos cualquier viaje (Uber, DiDi, Cabify, InDrive o Particular).",
                    "• Ingresas el importe cobrado, los kilómetros y los minutos.",
                    "• El sistema calcula automáticamente el combustible, el desgaste y la ganancia neta, y lo suma a tus estadísticas del día."
                )
            ),
            FaqItem(
                id = "cierre_dia",
                category = "Aceptación y Cierre",
                icon = Icons.Default.ReceiptLong,
                question = "¿Cómo y cuándo debo realizar el Cierre del Día ('Cargar Día')?",
                answer = "El cierre de jornada se hace únicamente al finalizar tu día completo de trabajo (no cada vez que apagas el escáner):",
                keyPoints = listOf(
                    "1. En la tarjeta 'MONITOR EN VIVO (EL AUTOMÁTICO)', toca el botón verde 'Cargar Día' (o en la pestaña Estadísticas).",
                    "2. Revisa la sección 'ESTIMACIÓN AUTOMÁTICA DEL ESCÁNER'.",
                    "3. Toca '⚡ Autocompletar con Datos del Escáner' para rellenar los datos de tus viajes aceptados.",
                    "4. Si cobraste propinas o efectivo extra, ajusta los importes reales y toca 'Guardar Cierre'.",
                    "5. La app te mostrará la 'Comparativa Real vs Estimado' para ver la exactitud de tu rendimiento."
                )
            ),

            // 4. EL AUTOMÁTICO Y METAS
            FaqItem(
                id = "monitor_automatico",
                category = "El Automático y Metas",
                icon = Icons.Default.TrendingUp,
                question = "¿Qué es la tarjeta 'MONITOR EN VIVO (EL AUTOMÁTICO)' y cómo calcula mis horas?",
                answer = "Es tu panel de control inteligente para saber en todo momento cómo va tu día de trabajo:",
                keyPoints = listOf(
                    "• Contador Real: Muestra cuántos viajes aceptados llevas frente a cuántas ofertas detectó el escáner (ej: '8 / 50 ofertas').",
                    "• Ganancia Neta y Ritmo Horario: Te indica tu ganancia limpia acumulada y a cuántos pesos por hora ($/h) estás rindiendo.",
                    "• Barra de Meta Diaria: Indica cuánto dinero te falta para llegar al objetivo que fijaste.",
                    "• Estimación en Tiempo Real: Te calcula automáticamente: 'Te faltan ~X.X hs de trabajo' y '~Y viajes más' para llegar a tu dinero deseado."
                )
            ),

            // 5. MODO BONO
            FaqItem(
                id = "modo_bono",
                category = "Modo Bono",
                icon = Icons.Default.Timer,
                question = "¿Qué es el Modo Bono Multi-Tramo y cómo me ayuda a ganar misiones?",
                answer = "Muchas plataformas (como Uber y DiDi) ofrecen promociones donde te pagan un bono extra si completas una cantidad fija de viajes (ej: 15 viajes = +$20.000):",
                keyPoints = listOf(
                    "• Al encender el switch 'MODO BONO' en la pantalla principal, el asistente prioriza viajes cortos por duración (ej: menos de 15 o 20 minutos).",
                    "• De esta manera completas la misión rápido y sumas el bono sin desgastar el vehículo con viajes largos poco rentables.",
                    "• Soporta múltiples tramos escalonados y cuenta tus viajes con una barra de progreso en vivo."
                )
            ),

            // 6. COMBUSTIBLE Y GASTOS
            FaqItem(
                id = "combustible_config",
                category = "Combustible y Gastos",
                icon = Icons.Default.LocalGasStation,
                question = "¿Cómo configuro mi combustible (Nafta, GNC, Diésel o Eléctrico)?",
                answer = "En la pestaña 'Ajustes' puedes configurar exactamente los parámetros de tu vehículo:",
                keyPoints = listOf(
                    "• Tipo de Combustible: Gasolina/Nafta, GNC/GNV, Diésel o Eléctrico.",
                    "• Precio por Unidad: Ingresa el valor actual que pagas en el surtidor por litro o metro cúbico.",
                    "• Rendimiento del Auto: Ajusta cuántos kilómetros rinde tu auto por litro o m³ en tráfico urbano.",
                    "• Comisión de Apps: Define el porcentaje de comisión de cada plataforma (Uber, DiDi, Cabify u otras apps manuales)."
                )
            ),
            FaqItem(
                id = "gasto_rapido",
                category = "Combustible y Gastos",
                icon = Icons.Default.LocalGasStation,
                question = "¿Para qué sirve el botón '⛽ Gasto Rápido' y el recordatorio de combustible?",
                answer = "Permite registrar egresos en la calle con 2 toques:",
                keyPoints = listOf(
                    "• Presiona '⛽ Gasto Rápido' en la pantalla principal para anotar cargas de Nafta, GNC, Peajes u otros gastos con montos sugeridos.",
                    "• Si activas el 'Recordatorio de Combustible', la app cuenta los kilómetros que vas recorriendo y te alertará visualmente cuando alcances tu límite habitual (ej. 150 km en GNC) para que cargues a tiempo."
                )
            ),

            // 7. SEGURIDAD Y FILTROS
            FaqItem(
                id = "filtros_pasajero",
                category = "Seguridad y Filtros",
                icon = Icons.Default.Star,
                question = "¿Cómo funcionan los Filtros de Calificación y Viajes del Pasajero?",
                answer = "En 'Ajustes > Filtros de Pasajero y Seguridad' puedes activar protecciones personalizadas:",
                keyPoints = listOf(
                    "• Filtro de Calificación (Estrellas): Fija una nota mínima (ej. 4.75★ o 4.80★). Si el pasajero tiene una nota inferior, el HUD te alertará con aviso amarillo o rojo.",
                    "• Filtro de Cantidad de Viajes: Configura un mínimo de viajes previos (ej. 10 o 20 viajes). Te alertará si la cuenta del pasajero es nueva (0 viajes) o tiene muy poco historial.",
                    "• Detección automática en Uber, DiDi y Cabify."
                )
            ),
            FaqItem(
                id = "zonas_peligrosas",
                category = "Seguridad y Filtros",
                icon = Icons.Default.Security,
                question = "¿Cómo funcionan las Zonas a Evitar / Zonas Peligrosas?",
                answer = "Protege tu seguridad física y la de tu vehículo frente a zonas de riesgo:",
                keyPoints = listOf(
                    "• Agrega barrios, asentamientos, villas o calles que prefieras evitar (ej. 'Villa 1-11-14', 'Fuerte Apache', 'Trujui', etc.).",
                    "• Si la oferta de viaje tiene su origen o destino en alguna de esas zonas, la app activará una ALERTA ROJA '⛔ ZONA MARCADA A EVITAR'.",
                    "• Puedes encender o pausar este filtro en cualquier momento desde Ajustes con un toque."
                )
            ),

            // 8. LICENCIA Y PAGOS
            FaqItem(
                id = "suscripcion_prueba",
                category = "Licencia y Pagos",
                icon = Icons.Default.Paid,
                question = "¿Cómo funciona el período de prueba gratuito de 7 días?",
                answer = "Al instalar la app por primera vez, dispones de 7 días completos de prueba sin restricciones con todas las funciones desbloqueadas, para que puedas comprobar cuánto aumenta tu ganancia real.",
                keyPoints = listOf(
                    "• No requiere tarjeta ni ningún pago previo para probar.",
                    "• Puedes ver los días restantes en la barra superior de la app.",
                    "• Al finalizar los 7 días, puedes suscribirte de forma mensual."
                )
            ),
            FaqItem(
                id = "suscripcion_automatica",
                category = "Licencia y Pagos",
                icon = Icons.Default.Bolt,
                question = "¿Cómo funciona la suscripción mediante Mercado Pago?",
                answer = "La contratación de Conductores Pro se gestiona desde MarketAI y el pago se procesa mediante Mercado Pago:",
                keyPoints = listOf(
                    "1. Ingresas a tu cuenta MarketAI y eliges la suscripción mensual.",
                    "2. Mercado Pago procesa el cobro; MarketAI verifica la notificación del pago en su servidor.",
                    "3. Cuando el servidor confirma el pago, activa o renueva la licencia de Conductores Pro.",
                    "4. Google Play Billing no se utiliza para contratar ni renovar esta suscripción."
                )
            ),
            FaqItem(
                id = "suscripcion_codigo_manual",
                category = "Licencia y Pagos",
                icon = Icons.Default.VpnKey,
                question = "¿Puedo ingresar un código de activación o clave de rescate?",
                answer = "¡Sí! Si cuentas con un código de promoción o clave de respaldo:",
                keyPoints = listOf(
                    "• En la pestaña '🔑 Código' de la ventana de Suscripción puedes ingresar cualquier código prepago o clave offline para activar la app de inmediato."
                )
            ),

            // 9. MARKETAI
            FaqItem(
                id = "privacidad_datos",
                category = "MarketAi",
                icon = Icons.Default.Security,
                question = "¿Dónde se guardan mis datos y ganancias? ¿Son compartidos?",
                answer = "Tu información es 100% privada y permanece en tu teléfono:",
                keyPoints = listOf(
                    "• Base de datos local (Room SQLite) en tu propio almacenamiento interno.",
                    "• Ningún dato de tus viajes, ingresos, rutas o combustible se comparte ni se vende a terceros ni a las plataformas de transporte.",
                    "• Puedes exportar todo a Excel / CSV o vaciar el historial cuando lo desees."
                )
            ),
            FaqItem(
                id = "empresa_marketai",
                category = "MarketAi",
                icon = Icons.Default.Person,
                question = "¿Quién desarrolló Conductores Pro y qué es MarketAi?",
                answer = "Conductores Pro es un producto desarrollado e impulsado por MarketAi.",
                keyPoints = listOf(
                    "• Sobre MarketAi: Empresa especializada en ingeniería de software, inteligencia artificial, visión computacional y modelos analíticos de rentabilidad para el ecosistema de movilidad urbana.",
                    "• Misión: Empoderar a los choferes y trabajadores de aplicaciones con tecnología inteligente para maximizar sus ingresos reales y proteger su seguridad en cada turno de trabajo.",
                    "• Propiedad Intelectual: © 2026 MarketAi. Todos los derechos reservados."
                )
            )
        )
    }

    val categories = listOf("Todos", "Permisos", "Escáner y HUD", "Aceptación y Cierre", "El Automático y Metas", "Modo Bono", "Combustible y Gastos", "Seguridad y Filtros", "Licencia y Pagos", "MarketAi")

    val filteredFaq = faqItems.filter { item ->
        val matchesCategory = selectedCategory == "Todos" || item.category == selectedCategory
        val matchesSearch = searchQuery.isBlank() ||
                item.question.contains(searchQuery, ignoreCase = true) ||
                item.answer.contains(searchQuery, ignoreCase = true) ||
                item.keyPoints.any { it.contains(searchQuery, ignoreCase = true) }
        matchesCategory && matchesSearch
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            border = BorderStroke(1.dp, Color(0xFF334155)),
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF064E3B),
                            border = BorderStroke(1.dp, Color(0xFF00E676)),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Help,
                                    contentDescription = null,
                                    tint = Color(0xFF00E676),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Conductores Pro",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xFF0284C7)
                                ) {
                                    Text(
                                        text = "AYUDA",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Desarrollado por MarketAi • Guía y Preguntas Frecuentes",
                                color = Color(0xFF38BDF8),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismissRequest,
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFF1E293B), CircleShape)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Cerrar",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Search Input Field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            "Buscar tema (ej. permisos, combustible, filtros)...",
                            color = Color(0xFF64748B),
                            fontSize = 12.5.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Limpiar",
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF1E293B),
                        unfocusedContainerColor = Color(0xFF1E293B),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color(0xFF00E676),
                        unfocusedIndicatorColor = Color(0xFF334155)
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Category Filter Chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    categories.forEach { cat ->
                        val isSelected = selectedCategory == cat
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (isSelected) Color(0xFF00C853) else Color(0xFF1E293B),
                            border = BorderStroke(1.dp, if (isSelected) Color(0xFF00E676) else Color(0xFF334155)),
                            modifier = Modifier.clickable { selectedCategory = cat }
                        ) {
                            Text(
                                text = cat,
                                color = if (isSelected) Color.Black else Color(0xFFCBD5E1),
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Q&A List
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredFaq.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Default.Help,
                                        contentDescription = null,
                                        tint = Color(0xFF475569),
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "No se encontraron preguntas para '$searchQuery'",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredFaq, key = { it.id }) { item ->
                            val isExpanded = expandedStates[item.id] == true
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isExpanded) Color(0xFF1E293B) else Color(0xFF131C2E)
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (isExpanded) Color(0xFF00E676).copy(alpha = 0.6f) else Color(0xFF334155)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedStates[item.id] = !isExpanded
                                        }
                                        .padding(14.dp)
                                ) {
                                    // Question Header
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                item.icon,
                                                contentDescription = null,
                                                tint = if (isExpanded) Color(0xFF00E676) else Color(0xFF38BDF8),
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = item.question,
                                                color = Color.White,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                lineHeight = 18.sp
                                            )
                                        }
                                        Icon(
                                            if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                            contentDescription = if (isExpanded) "Contraer" else "Expandir",
                                            tint = if (isExpanded) Color(0xFF00E676) else Color(0xFF64748B),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }

                                    // Expandable Answer Section
                                    AnimatedVisibility(
                                        visible = isExpanded,
                                        enter = fadeIn() + expandVertically(),
                                        exit = fadeOut() + shrinkVertically()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(top = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = item.answer,
                                                color = Color(0xFFE2E8F0),
                                                fontSize = 12.5.sp,
                                                lineHeight = 18.sp
                                            )

                                            if (item.keyPoints.isNotEmpty()) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
                                                        .padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    item.keyPoints.forEach { point ->
                                                        Text(
                                                            text = point,
                                                            color = Color(0xFFCBD5E1),
                                                            fontSize = 12.sp,
                                                            lineHeight = 17.sp
                                                        )
                                                    }
                                                }
                                            }

                                            // Optional direct action buttons for permissions
                                            when (item.actionType) {
                                                FaqActionType.OPEN_OVERLAY_SETTINGS -> {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Button(
                                                        onClick = {
                                                            val intent = Intent(
                                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                                Uri.parse("package:${context.packageName}")
                                                            )
                                                            context.startActivity(intent)
                                                        },
                                                        shape = RoundedCornerShape(8.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text("Configurar 'Mostrar sobre otras apps'", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                FaqActionType.OPEN_ACCESSIBILITY_SETTINGS -> {
                                                    var showDisclosure by remember { mutableStateOf(false) }
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Button(
                                                        onClick = { showDisclosure = true },
                                                        shape = RoundedCornerShape(8.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text("Abrir Ajustes de Accesibilidad", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                    if (showDisclosure) {
                                                        androidx.compose.material3.AlertDialog(
                                                            onDismissRequest = { showDisclosure = false },
                                                            containerColor = Color(0xFF181D27),
                                                            title = {
                                                                Text(
                                                                    "Uso del Servicio de Accesibilidad",
                                                                    color = Color.White,
                                                                    fontWeight = FontWeight.Bold,
                                                                    fontSize = 15.sp
                                                                )
                                                            },
                                                            text = {
                                                                Text(
                                                                    "Conductores Pro utiliza el Servicio de Accesibilidad (AccessibilityService API) únicamente para leer en tiempo real los datos de ofertas entrantes en Uber, DiDi y Cabify (tarifa, km, tiempo, destino y calificación) y calcular tu ganancia neta al instante.\n\nNo recopila, almacena ni comparte datos personales, chats, contraseñas ni información de otras aplicaciones.",
                                                                    color = Color(0xFFCBD5E1),
                                                                    fontSize = 12.5.sp,
                                                                    lineHeight = 18.sp
                                                                )
                                                            },
                                                            confirmButton = {
                                                                Button(
                                                                    onClick = {
                                                                        showDisclosure = false
                                                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                                                    },
                                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                                                                ) {
                                                                    Text("Aceptar e ir a Ajustes", color = Color.Black, fontWeight = FontWeight.Bold)
                                                                }
                                                            },
                                                            dismissButton = {
                                                                androidx.compose.material3.TextButton(onClick = { showDisclosure = false }) {
                                                                    Text("Ahora no", color = Color(0xFF94A3B8))
                                                                }
                                                            }
                                                        )
                                                    }
                                                }
                                                null -> {}
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Company Credit & Copyright Section
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF031625)),
                            border = BorderStroke(1.dp, Color(0xFF0284C7).copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "Conductores Pro",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = Color(0xFF064E3B),
                                        border = BorderStroke(1.dp, Color(0xFF00E676))
                                    ) {
                                        Text(
                                            text = "v1.4.6",
                                            color = Color(0xFF00E676),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "Desarrollado por MarketAi",
                                    color = Color(0xFF38BDF8),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                Text(
                                    text = "© 2026 MarketAi. Todos los derechos reservados.",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )

                                Text(
                                    text = "Soluciones inteligentes para conductores de Uber, DiDi y Cabify.",
                                    color = Color(0xFF64748B),
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}
