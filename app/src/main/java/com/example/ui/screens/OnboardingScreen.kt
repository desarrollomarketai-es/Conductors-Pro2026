package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// ──────────────────────────────────────────────────────────────────
// OnboardingScreen (dormant)
//
// This flow is intentionally not attached to MainActivity yet. Before enabling
// it, add a migration policy so existing installations are not unexpectedly
// forced through first-run onboarding after an app update. Payment guidance
// describes the approved MarketAI + Mercado Pago channel only.
// ──────────────────────────────────────────────────────────────────

private const val PREF_ONBOARDING_DONE = "onboarding_completed_v1"

fun isOnboardingDone(context: Context): Boolean {
    val prefs = context.getSharedPreferences("conductores_pro_onboarding", Context.MODE_PRIVATE)
    return prefs.getBoolean(PREF_ONBOARDING_DONE, false)
}

fun markOnboardingDone(context: Context) {
    val prefs = context.getSharedPreferences("conductores_pro_onboarding", Context.MODE_PRIVATE)
    prefs.edit().putBoolean(PREF_ONBOARDING_DONE, true).apply()
}

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    var currentPage by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(100)
        visible = true
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(400)) + slideInVertically(tween(400)) { it / 10 }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0A0F1E), Color(0xFF0F172A), Color(0xFF0A0F1E))
                    )
                )
        ) {
            when (currentPage) {
                0 -> PageWelcome { currentPage = 1 }
                1 -> PageHowItWorks { currentPage = 2 }
                2 -> PageAccessibilityConsent { currentPage = 3 }
                3 -> PageSubscription(context) {
                    markOnboardingDone(context)
                    onFinish()
                }
            }

            // Page dots
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(4) { i ->
                    Box(
                        modifier = Modifier
                            .size(if (i == currentPage) 10.dp else 7.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == currentPage) Color(0xFF00C853)
                                else Color(0xFF334155)
                            )
                    )
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────
// Page 1: Welcome
// ──────────────────────────────────────────────────────────────────
@Composable
private fun PageWelcome(onNext: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.height(60.dp))

        // Logo area
        Box(
            modifier = Modifier
                .size(100.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF00C853).copy(alpha = 0.15f))
                .border(2.dp, Color(0xFF00C853).copy(alpha = 0.5f), RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.DirectionsCar,
                contentDescription = null,
                tint = Color(0xFF00C853),
                modifier = Modifier.size(56.dp)
            )
        }

        Spacer(Modifier.height(28.dp))

        Text(
            "Conductores Pro",
            color = Color.White,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Tu asistente inteligente para manejar mejor",
            color = Color(0xFF94A3B8),
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )

        Spacer(Modifier.height(32.dp))

        // Features preview
        listOf(
            Triple(Icons.Default.Radar, "Escáner de viajes", "Detecta y analiza cada oferta en tiempo real"),
            Triple(Icons.Default.BarChart, "Estadísticas reales", "Ganancia por hora, por km y mucho más"),
            Triple(Icons.Default.Shield, "Zonas inteligentes", "Alertas de zonas peligrosas y seguras"),
            Triple(Icons.Default.CheckCircle, "Viaje activo siempre a mano", "Iniciá y terminá el viaje desde un acceso directo")
        ).forEach { (icon, title, desc) ->
            FeatureRow(icon, title, desc)
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(36.dp))

        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
        ) {
            Text("Comenzar →", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        Spacer(Modifier.height(80.dp))
    }
}

// ──────────────────────────────────────────────────────────────────
// Page 2: How It Works
// ──────────────────────────────────────────────────────────────────
@Composable
private fun PageHowItWorks(onNext: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.height(60.dp))

        Text("¿Cómo funciona?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("Todo ocurre en tu teléfono, sin enviar datos externos", color = Color(0xFF64748B), fontSize = 13.sp, textAlign = TextAlign.Center)

        Spacer(Modifier.height(28.dp))

        listOf(
            Triple("1", "Abrís Uber / DiDi", "Usás la app de Uber o DiDi normalmente para manejar."),
            Triple("2", "Llega una oferta de viaje", "Uber o DiDi te muestran el viaje en su pantalla."),
            Triple("3", "Conductores Pro la lee", "El servicio lee el texto de la oferta (monto, distancia) desde tu propia pantalla."),
            Triple("4", "Ves el análisis al instante", "Aparece una burbuja con la rentabilidad: $/hora, $/km, si conviene o no."),
            Triple("5", "Vos decidís", "La app NO acepta ni rechaza viajes. Solo te informa. Vos elegís.")
        ).forEach { (num, title, desc) ->
            StepCard(num, title, desc)
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(16.dp))

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F2A1A)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF00C853).copy(alpha = 0.4f))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Privacidad: La app NO guarda ni transmite ningún dato de Uber, DiDi u otras apps. Todo el procesamiento es local en tu dispositivo.",
                    color = Color(0xFF86EFAC),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        Button(
            onClick = onNext,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
        ) {
            Text("Siguiente →", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        Spacer(Modifier.height(80.dp))
    }
}

// ──────────────────────────────────────────────────────────────────
// Page 3: Accessibility Consent
// ──────────────────────────────────────────────────────────────────
@Composable
private fun PageAccessibilityConsent(onNext: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(60.dp))

        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(Color(0xFF1E3A5F)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Accessibility, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(44.dp))
        }

        Spacer(Modifier.height(20.dp))

        Text("Permiso de Accesibilidad", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            "Para funcionar, la app necesita que habilites el Servicio de Accesibilidad. Leé esto antes de hacerlo:",
            color = Color(0xFF94A3B8),
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )

        Spacer(Modifier.height(24.dp))

        // What we read
        ConsentSection(
            icon = Icons.Default.Visibility,
            iconColor = Color(0xFF38BDF8),
            title = "¿Qué lee la app?",
            items = listOf(
                "El texto de la pantalla de Uber Driver, DiDi Driver y Cabify",
                "Solo cuando hay una oferta de viaje activa",
                "Monto ofrecido, distancia al pasajero y destino del viaje"
            )
        )

        Spacer(Modifier.height(14.dp))

        // What we DON'T do
        ConsentSection(
            icon = Icons.Default.Block,
            iconColor = Color(0xFFF87171),
            title = "¿Qué NO hace la app?",
            items = listOf(
                "No acepta ni rechaza viajes automáticamente",
                "No guarda ni transmite datos de Uber, DiDi u otras apps",
                "No lee contraseñas, mensajes ni datos bancarios",
                "No accede a apps que no sean de transporte de pasajeros"
            )
        )

        Spacer(Modifier.height(14.dp))

        // Purpose
        ConsentSection(
            icon = Icons.Default.Info,
            iconColor = Color(0xFFFBBF24),
            title = "¿Para qué se usa?",
            items = listOf(
                "Mostrar en tu pantalla el análisis de rentabilidad del viaje",
                "Ayudarte a decidir si un viaje conviene antes de aceptarlo",
                "Asistir a conductores que tienen dificultad para leer la pantalla pequeña mientras manejan"
            )
        )

        Spacer(Modifier.height(20.dp))

        // Consent checkbox
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (accepted) Color(0xFF0F2A1A) else Color(0xFF1E293B)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { accepted = !accepted },
            border = androidx.compose.foundation.BorderStroke(
                1.5.dp,
                if (accepted) Color(0xFF00C853) else Color(0xFF334155)
            )
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = { accepted = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF00C853),
                        uncheckedColor = Color(0xFF64748B)
                    )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Entiendo y acepto que el Servicio de Accesibilidad de Conductores Pro leerá el contenido de las apps de transporte para analizar las ofertas de viaje.",
                    color = if (accepted) Color(0xFFD1FAE5) else Color(0xFF94A3B8),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onNext,
            enabled = accepted,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFF59E0B),
                disabledContainerColor = Color(0xFF1E293B)
            )
        ) {
            Text(
                if (accepted) "Acepto y Continuar →" else "Marcá la casilla para continuar",
                color = if (accepted) Color.Black else Color(0xFF475569),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        Spacer(Modifier.height(80.dp))
    }
}

// ──────────────────────────────────────────────────────────────────
// Page 4: Subscription / Registration
// ──────────────────────────────────────────────────────────────────
@Composable
private fun PageSubscription(context: Context, onFinish: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(60.dp))

        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(Color(0xFF1A1A2E)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(44.dp))
        }

        Spacer(Modifier.height(20.dp))

        Text("Período de Prueba Gratuito", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            "Tenés días de prueba gratuita para explorar todas las funciones sin restricciones.",
            color = Color(0xFF94A3B8),
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )

        Spacer(Modifier.height(28.dp))

        // Trial info card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF00C853).copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("✅ Acceso completo durante el período de prueba", color = Color(0xFF86EFAC), fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 20.sp)
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = Color(0xFF1E293B))
                Spacer(Modifier.height(16.dp))
                Text("¿Querés continuar después de la prueba?", color = Color(0xFFCBD5E1), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Podrás suscribirte desde MarketAI mediante Mercado Pago. Durante la transición también podrás activar un código de acceso.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        // Suscripción externa mediante Mercado Pago
        Button(
            onClick = onFinish,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
        ) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Comenzar con 7 Días de Prueba Gratis", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }

        Spacer(Modifier.height(10.dp))

        // Skip / already have code
        OutlinedButton(
            onClick = onFinish,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
        ) {
            Text("Usar período de prueba →", color = Color(0xFF94A3B8), fontWeight = FontWeight.Medium, fontSize = 14.sp)
        }

        Spacer(Modifier.height(24.dp))

        // Sponsor
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text("Desarrollado por ", color = Color(0xFF475569), fontSize = 11.sp)
            Text("MarketAi", color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(" & ", color = Color(0xFF475569), fontSize = 11.sp)
            Text("Entre Viajes y Pasajeros", color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(4.dp))
            Surface(
                shape = RoundedCornerShape(3.dp),
                color = Color(0xFFFF0000),
                modifier = Modifier.clickable {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/@entreviajesypasajero"))
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                }
            ) {
                Text("▶ YT", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp))
            }
        }

        Spacer(Modifier.height(80.dp))
    }
}

// ──────────────────────────────────────────────────────────────────
// Helper composables
// ──────────────────────────────────────────────────────────────────

@Composable
private fun FeatureRow(icon: ImageVector, title: String, desc: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101D35))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = Color(0xFF64748B), fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun StepCard(number: String, title: String, desc: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101D35))
            .padding(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0xFF00C853).copy(alpha = 0.2f))
                .border(1.dp, Color(0xFF00C853).copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = Color(0xFF00C853), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = Color(0xFF64748B), fontSize = 11.5.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun ConsentSection(icon: ImageVector, iconColor: Color, title: String, items: List<String>) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            items.forEach { item ->
                Row(modifier = Modifier.padding(vertical = 2.dp)) {
                    Text("•  ", color = iconColor, fontSize = 12.sp)
                    Text(item, color = Color(0xFF94A3B8), fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}
