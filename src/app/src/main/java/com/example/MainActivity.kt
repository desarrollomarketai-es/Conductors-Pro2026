package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import java.lang.ref.WeakReference
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.example.domain.FloatingHubService
import com.example.domain.Localization
import com.example.domain.ScreenCaptureService
import com.example.ui.components.CopilotSheet
import com.example.ui.components.HelpFaqDialog
import com.example.ui.screens.DemandMapScreen
import com.example.ui.screens.MoreScreen
import com.example.ui.screens.OfferScannerScreen
import com.example.ui.screens.StatisticsScreen
import com.example.ui.screens.TripManagementScreen
import com.example.ui.theme.CalculadoraConductorTheme
import com.example.ui.viewmodel.AppViewModel

sealed class NavigationTab(val route: String, val stringKey: String, val fallbackTitle: String, val icon: ImageVector) {
    object Scanner : NavigationTab("scanner", "tab_scanner", "Escáner", Icons.Default.Radar)
    object Trips : NavigationTab("trips", "tab_trips", "Viajes", Icons.Default.List)
    object Map : NavigationTab("map", "tab_map", "Mapa", Icons.Default.Map)
    object Statistics : NavigationTab("statistics", "tab_stats", "Estadísticas", Icons.Default.BarChart)
    object More : NavigationTab("more", "tab_more", "Más", Icons.Default.MoreHoriz)
}

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val started = ScreenCaptureService.start(this, result.resultCode, result.data!!)
            if (started) {
                viewModel.setScannerEnabled(true)
                Toast.makeText(this, "✅ Lector de pantalla en tiempo real iniciado", Toast.LENGTH_SHORT).show()
            } else {
                viewModel.setScannerEnabled(false)
                val errorMsg = ScreenCaptureService.lastError.value
                    ?: "No se pudo iniciar el lector de pantalla"
                Toast.makeText(this, errorMsg, Toast.LENGTH_LONG).show()
            }
        } else {
            viewModel.setScannerEnabled(false)
            Toast.makeText(this, "Permiso de captura cancelado", Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled gracefully when notifications are posted */ }

    fun requestScreenCapture() {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instanceRef = WeakReference(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#121620")),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0F172A"))
        )

        requestPostNotificationsIfNeeded()

        setContent {
            CalculadoraConductorTheme {
                MainAppScaffold(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // GPS optativo: solo se graba con la app visible.
        viewModel.resumeRouteRecordingIfNeeded()
    }

    override fun onStop() {
        viewModel.pauseRouteRecording()
        super.onStop()
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onDestroy() {
        if (instanceRef?.get() == this) {
            instanceRef = null
        }
        super.onDestroy()
    }

    companion object {
        private var instanceRef: WeakReference<MainActivity>? = null
        const val EXTRA_TARGET_TAB = "extra_target_tab"
        const val TAB_TRIPS = "trips"
        const val TAB_MAP = "map"

        fun launchScreenCapture(context: Context) {
            instanceRef?.get()?.requestScreenCapture()
        }
    }
}

@Composable
fun MainAppScaffold(viewModel: AppViewModel) {
    val activityContext = LocalContext.current
    val initialTargetTab = remember {
        val intentTab = (activityContext as? android.app.Activity)?.intent?.getStringExtra(MainActivity.EXTRA_TARGET_TAB)
        when (intentTab) {
            MainActivity.TAB_TRIPS -> NavigationTab.Trips.route
            MainActivity.TAB_MAP -> NavigationTab.Map.route
            else -> NavigationTab.Scanner.route
        }
    }
    var selectedTab by rememberSaveable { mutableStateOf<String>(initialTargetTab) }
    var pendingInspectTripId by rememberSaveable { mutableStateOf<Long?>(null) }
    val config by viewModel.config.collectAsState()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (android.provider.Settings.canDrawOverlays(activityContext)) {
            FloatingHubService.ensureStarted(activityContext)
        }
    }
    val showHelpDialog by viewModel.showHelpDialog.collectAsState()
    var showCopilotSheet by rememberSaveable { mutableStateOf(false) }
    val trips by viewModel.trips.collectAsState()
    val dailyShifts by viewModel.dailyShifts.collectAsState()
    val maintenanceLogs by viewModel.maintenanceLogs.collectAsState()
    val incidents by viewModel.incidents.collectAsState()
    val activeTrip = remember(trips) {
        com.example.hub.engine.TripLifecycle.activeTrips(trips).firstOrNull()
    }

    BackHandler(enabled = selectedTab != NavigationTab.Scanner.route) {
        selectedTab = NavigationTab.Scanner.route
    }

    if (showHelpDialog) {
        HelpFaqDialog(
            onDismissRequest = { viewModel.closeHelpDialog() }
        )
    }

    if (showCopilotSheet) {
        CopilotSheet(
            trips = trips,
            dailyShifts = dailyShifts,
            maintenanceLogs = maintenanceLogs,
            incidents = incidents,
            config = config,
            onDismiss = { showCopilotSheet = false }
        )
    }

    val tabs = listOf(
        NavigationTab.Scanner,
        NavigationTab.Trips,
        NavigationTab.Map,
        NavigationTab.Statistics,
        NavigationTab.More
    )

    Scaffold(
        topBar = {
            Surface(
                color = Color(0xFF0F172A),
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.img_app_icon),
                            contentDescription = "Conductores Pro Logo",
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Conductores Pro",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xFF064E3B),
                                    border = BorderStroke(1.dp, Color(0xFF00E676))
                                ) {
                                    Text(
                                        text = "PRO",
                                        color = Color(0xFF00E676),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Desarrollado por MarketAi",
                                color = Color(0xFF38BDF8),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xFF064E3B),
                            border = BorderStroke(1.dp, Color(0xFF00E676).copy(alpha = 0.7f)),
                            modifier = Modifier.clickable { showCopilotSheet = true }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    Icons.Default.RecordVoiceOver,
                                    contentDescription = "Abrir Copiloto",
                                    tint = Color(0xFF00E676),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Copiloto",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Botón de Ayuda / FAQ
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xFF1E293B),
                            border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.6f)),
                            modifier = Modifier.clickable { viewModel.openHelpDialog() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    Icons.Default.HelpOutline,
                                    contentDescription = "Ayuda y FAQ",
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Ayuda",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0F172A),
                contentColor = Color(0xFF00C853)
            ) {
                tabs.forEach { tab ->
                    val isSelected = selectedTab == tab.route
                    val tabTitle = Localization.getText(tab.stringKey, config.language).ifBlank { tab.fallbackTitle }
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { selectedTab = tab.route },
                        icon = { Icon(tab.icon, contentDescription = tabTitle) },
                        label = {
                            Text(
                                text = tabTitle,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.Black,
                            selectedTextColor = Color(0xFF00C853),
                            indicatorColor = Color(0xFF00C853),
                            unselectedIconColor = Color(0xFF64748B),
                            unselectedTextColor = Color(0xFF64748B)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Banner global: el viaje activo se ve desde cualquier pantalla.
            if (activeTrip != null && selectedTab != NavigationTab.Trips.route) {
                Surface(
                    color = Color(0xFF064E3B),
                    border = BorderStroke(1.dp, Color(0xFF00E676)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clickable { selectedTab = NavigationTab.Trips.route },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Viaje en curso · ${activeTrip.platform}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val route = listOf(activeTrip.origin, activeTrip.destination)
                                .filter { it.isNotBlank() }
                                .joinToString(" → ")
                            Text(
                                text = route.ifBlank { "Tocá para abrir el viaje activo" },
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Ver",
                            color = Color(0xFF00E676),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when (selectedTab) {
                    NavigationTab.Scanner.route -> OfferScannerScreen(viewModel = viewModel)
                    NavigationTab.Trips.route -> TripManagementScreen(
                        viewModel = viewModel,
                        onOpenDemandMap = { selectedTab = NavigationTab.Map.route },
                        initialInspectTripId = pendingInspectTripId,
                        onInspectTripConsumed = { pendingInspectTripId = null }
                    )
                    NavigationTab.Map.route -> DemandMapScreen(
                        viewModel = viewModel,
                        onInspectTrip = { trip ->
                            pendingInspectTripId = trip.id
                            selectedTab = NavigationTab.Trips.route
                        }
                    )
                    NavigationTab.Statistics.route -> StatisticsScreen(viewModel = viewModel)
                    NavigationTab.More.route -> MoreScreen(viewModel = viewModel)
                }
            }
        }
    }
}
