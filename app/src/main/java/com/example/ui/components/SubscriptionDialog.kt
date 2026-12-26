package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DriverConfig
import com.example.domain.LicenseManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SubscriptionDialog(
    config: DriverConfig,
    onDismiss: () -> Unit,
    onActivateCode: (String) -> Pair<Boolean, String>,
    onSyncServer: ((String, (Boolean, String) -> Unit) -> Unit)? = null,
    onSaveEmail: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) } // 0: Mercado Pago, 1: código manual de transición
    var driverEmailInput by remember(config.driverEmail) { mutableStateOf(config.driverEmail) }
    var activationCodeInput by remember { mutableStateOf("") }
    var activationMessage by remember { mutableStateOf<String?>(null) }
    var isSuccessMessage by remember { mutableStateOf(false) }
    var isCheckingServer by remember { mutableStateOf(false) }
    var serverStatusMessage by remember { mutableStateOf<String?>(config.lastServerSyncMessage.ifBlank { null }) }
    var isServerSuccess by remember { mutableStateOf(config.isSubscriptionValid() && config.subscriptionExpiryDate > System.currentTimeMillis()) }
    var showAdminKeygen by remember { mutableStateOf(false) }

    val trialDaysLeft = config.getTrialRemainingDays()
    val isValid = config.isSubscriptionValid()

    val statusBadgeColor = when {
        config.isPermanentlyUnlocked -> Color(0xFFF59E0B)
        config.subscriptionExpiryDate > System.currentTimeMillis() -> Color(0xFF10B981)
        trialDaysLeft > 0 -> Color(0xFF38BDF8)
        else -> Color(0xFFEF4444)
    }

    val statusBadgeBg = when {
        config.isPermanentlyUnlocked -> Color(0xFF78350F)
        config.subscriptionExpiryDate > System.currentTimeMillis() -> Color(0xFF064E3B)
        trialDaysLeft > 0 -> Color(0xFF0C4A6E)
        else -> Color(0xFF7F1D1D)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = Color(0xFF94A3B8), fontWeight = FontWeight.SemiBold)
            }
        },
        containerColor = Color(0xFF111827),
        shape = RoundedCornerShape(18.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("👑", fontSize = 22.sp)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "SUSCRIPCIÓN & LICENCIA",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Conductores Pro • Activación Híbrida",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Status Badge
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusBadgeBg,
                    border = BorderStroke(1.dp, statusBadgeColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "ESTADO DE TU CUENTA",
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = config.getSubscriptionStatusLabel(),
                                color = statusBadgeColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black
                            )
                            if (config.subscriptionExpiryDate > System.currentTimeMillis()) {
                                val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(config.subscriptionExpiryDate))
                                Text(
                                    text = "Válida hasta: $dateStr",
                                    color = Color(0xFFA7F3D0),
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                        Icon(
                            imageVector = if (isValid) Icons.Default.Check else Icons.Default.Lock,
                            contentDescription = null,
                            tint = statusBadgeColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // 2. Unique Driver ID Card
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "TU ID ÚNICO DE CONDUCTOR",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = config.driverId.ifBlank { "Generando..." },
                                color = Color(0xFF38BDF8),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Button(
                            onClick = {
                                LicenseManager.copyToClipboard(context, "ID de Conductor", config.driverId)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copiar", modifier = Modifier.size(13.dp), tint = Color.White)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copiar", fontSize = 10.5.sp, color = Color.White)
                        }
                    }
                }

                // Tabs: 0: Mercado Pago, 1: Código de transición
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color(0xFF0F172A),
                    contentColor = Color(0xFF00E676),
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = Color(0xFF00E676)
                        )
                    }
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                "💳 Mercado Pago",
                                fontSize = 11.5.sp,
                                fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == 0) Color(0xFF00E676) else Color(0xFF94A3B8)
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                "🔑 Código",
                                fontSize = 11.5.sp,
                                fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == 1) Color.White else Color(0xFF94A3B8)
                            )
                        }
                    )
                }

                when (selectedTab) {
                    // TAB 0: SUSCRIPCIÓN EXTERNA CON MERCADO PAGO (MarketAI)
                    0 -> {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1E1C)),
                            border = BorderStroke(1.dp, Color(0xFF00E676).copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Paid, contentDescription = null, tint = Color(0xFF00E676), modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "SUSCRIPCIÓN CON MERCADO PAGO",
                                        color = Color(0xFF00E676),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "La contratación se realiza desde MarketAI mediante Mercado Pago. Cuando MarketAI confirma el pago, el servidor activa o renueva tu licencia en Conductores Pro. No utilizamos Google Play Billing.",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                OutlinedTextField(
                                    value = driverEmailInput,
                                    onValueChange = { driverEmailInput = it.trim() },
                                    label = { Text("Correo de tu cuenta MarketAI") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        capitalization = KeyboardCapitalization.None,
                                        autoCorrectEnabled = false
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color(0xFF0F172A),
                                        unfocusedContainerColor = Color(0xFF0F172A),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    )
                                )
                                OutlinedButton(
                                    onClick = {
                                        val email = driverEmailInput.trim()
                                        if (email.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                                            serverStatusMessage = "Ingresá un correo válido para consultar tu licencia."
                                            isServerSuccess = false
                                        } else {
                                            onSaveEmail?.invoke(email)
                                            val syncAction = onSyncServer
                                            if (syncAction == null) {
                                                serverStatusMessage = "La consulta de licencias todavía no está conectada al servidor MarketAI."
                                                isServerSuccess = false
                                            } else {
                                                isCheckingServer = true
                                                serverStatusMessage = "Consultando licencia en MarketAI…"
                                                scope.launch {
                                                    syncAction.invoke(email) { success, message ->
                                                        isCheckingServer = false
                                                        isServerSuccess = success
                                                        serverStatusMessage = message
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isCheckingServer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isCheckingServer) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                    } else {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text("Verificar mi licencia")
                                }
                                serverStatusMessage?.let { message ->
                                    Text(
                                        text = message,
                                        color = if (isServerSuccess) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                                        fontSize = 11.sp
                                    )
                                }
                                HorizontalDivider(color = Color(0xFF334155))
                                Text(
                                    text = "Plan: ${config.paymentPriceDescription}",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Button(
                                    onClick = {
                                        val email = driverEmailInput.trim()
                                        if (email.isNotBlank()) onSaveEmail?.invoke(email)
                                        LicenseManager.openMercadoPagoCheckout(context, config.copy(driverEmail = email), email)
                                    },
                                    enabled = config.mercadopagoCheckoutUrl.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Paid, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Continuar con Mercado Pago", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                if (config.mercadopagoCheckoutUrl.isBlank()) {
                                    Text(
                                        text = "El enlace de pago seguro todavía debe ser configurado por MarketAI. No se abrirá un enlace de prueba ni uno inventado.",
                                        color = Color(0xFFFBBF24),
                                        fontSize = 10.5.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }
                    }

                    // TAB 1: CÓDIGO DE ACTIVACIÓN DE RESPALDO
                    1 -> {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "🔑 CÓDIGO DE ACTIVACIÓN DE RESPALDO",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Úsalo si adquiriste un código prepago o si estás sin conexión a internet:",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = activationCodeInput,
                                        onValueChange = { activationCodeInput = sanitizeActivationCodeInput(it) },
                                        placeholder = { Text("Ej: CP30-XXXX", fontSize = 11.5.sp, color = Color(0xFF64748B)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            capitalization = KeyboardCapitalization.None,
                                            autoCorrectEnabled = false
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("activation_code_input"),
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color(0xFF0F172A),
                                            unfocusedContainerColor = Color(0xFF0F172A),
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        )
                                    )
                                    Button(
                                        onClick = {
                                            val (success, msg) = onActivateCode(activationCodeInput)
                                            isSuccessMessage = success
                                            activationMessage = msg
                                            if (success) {
                                                activationCodeInput = ""
                                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Activar", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }

                                activationMessage?.let { msg ->
                                    Text(
                                        text = msg,
                                        color = if (isSuccessMessage) Color(0xFF34D399) else Color(0xFFF87171),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        val isDebugBuild = remember(context) {
                            (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        }
                        if (isDebugBuild) {
                            TextButton(
                                onClick = { showAdminKeygen = !showAdminKeygen },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text(
                                    text = if (showAdminKeygen) "▲ Ocultar Panel Administrador" else "▼ Generador de Códigos (Debug)",
                                    color = Color(0xFF64748B),
                                    fontSize = 11.sp
                                )
                            }

                            if (showAdminKeygen) {
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
                                    border = BorderStroke(1.dp, Color(0xFF475569)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("🛠️ Códigos para este ID (${config.driverId}):", color = Color(0xFFFBBF24), fontSize = 11.sp, fontWeight = FontWeight.Bold)

                                        listOf(
                                            "30 Días" to LicenseManager.generateActivationCode(config.driverId, 30),
                                            "90 Días" to LicenseManager.generateActivationCode(config.driverId, 90),
                                            "1 Año" to LicenseManager.generateActivationCode(config.driverId, 365),
                                            "VIP Permanente" to LicenseManager.generateActivationCode(config.driverId, -1)
                                        ).forEach { (plan, code) ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("$plan:", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(code, color = Color(0xFF38BDF8), fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                                    IconButton(
                                                        onClick = { LicenseManager.copyToClipboard(context, "Código $plan", code) },
                                                        modifier = Modifier.size(24.dp)
                                                    ) {
                                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copiar", tint = Color(0xFF94A3B8), modifier = Modifier.size(13.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    )
}

/**
 * Conserva exactamente las mayúsculas y minúsculas de los tokens firmados `CP-SIG1.`
 * (Base64URL es sensible a mayúsculas/minúsculas). Los códigos manuales heredados se
 * normalizan únicamente durante su validación en [LicenseManager.validateAndApplyCode].
 */
internal fun sanitizeActivationCodeInput(rawInput: String): String =
    rawInput.replace("\r", "").replace("\n", "")

