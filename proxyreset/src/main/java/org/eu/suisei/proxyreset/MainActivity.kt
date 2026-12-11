package org.eu.suisei.proxyreset

import android.content.Context
import android.content.SharedPreferences
import android.app.ActivityManager
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import org.eu.suisei.proxyreset.ui.SettingsScreen
import org.eu.suisei.proxyreset.ui.components.PowerButton
import org.eu.suisei.proxyreset.ui.theme.*
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var proxies: ProxyRepository
    private lateinit var xray: XrayController
    private val worker = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var hasPermission by mutableStateOf(false)
    private var isConnected by mutableStateOf(false)
    private var targetProxy by mutableStateOf("127.0.0.1:2080")
    private var busy by mutableStateOf(false)

    /** null = not checked yet. With root the switch controls Xray; without it, it only resets the proxy. */
    private var root by mutableStateOf<Boolean?>(null)
    private var xrayState by mutableStateOf<XrayState?>(null)
    private var xrayConfig by mutableStateOf(XrayConfig())
    private var bootReset by mutableStateOf(true)
    private var tab by mutableStateOf(0)

    /** The switch can act: as root, or (without root) with WRITE_SECURE_SETTINGS to reset the proxy. */
    private val canControl: Boolean get() = root == true || (root == false && hasPermission)

    private val proxyObserver = object : ContentObserver(uiHandler) {
        override fun onChange(selfChange: Boolean) {
            if (!busy) scheduleRefresh()
        }
    }

    // Several proxy settings change together; refresh once (each root status check runs su).
    private val refreshRunnable = Runnable { refreshState() }

    private fun scheduleRefresh() {
        uiHandler.removeCallbacks(refreshRunnable)
        uiHandler.postDelayed(refreshRunnable, 300)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        prefs = getSharedPreferences("anywhere_proxy_prefs", Context.MODE_PRIVATE)
        proxies = ProxyRepository(this)
        xray = XrayController(this, proxies)
        xrayConfig = xray.config()
        bootReset = BootResetSettings.isEnabled(this)

        setContent {
            AnywhereTheme {
                AppScaffold()
            }
        }
        checkRoot()
    }

    /** Asks su once; the answer decides how the switch behaves. */
    private fun checkRoot() {
        root = null
        worker.execute {
            val available = RootShell.isAvailable()
            uiHandler.post {
                if (isDestroyed) return@post
                root = available
                refreshState()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        listOf(Settings.Global.HTTP_PROXY, "global_http_proxy_host", "global_http_proxy_port", "global_proxy_pac_url")
            .forEach { contentResolver.registerContentObserver(Settings.Global.getUriFor(it), false, proxyObserver) }
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        refreshState()
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(proxyObserver)
        super.onStop()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        if (isFinishing && !isChangingConfigurations) {
            // Task removal also lets Android kill cached/frozen processes. This handles a final
            // Activity destruction delivered to us, without a service or background polling.
            uiHandler.post {
                val manager = getSystemService(ActivityManager::class.java)
                if (manager.appTasks.none { (it.taskInfo?.numActivities ?: 0) > 0 }) {
                    manager.runningAppProcesses.orEmpty()
                        // The tile's process ends itself when it is done; it may be mid-toggle.
                        .filter { it.uid == Process.myUid() && it.pid != Process.myPid() && it.processName?.endsWith(":tile") != true }
                        .forEach { Process.killProcess(it.pid) }
                    Process.killProcess(Process.myPid())
                }
            }
        }
    }

    private fun refreshState() {
        hasPermission = proxies.hasPermission()
        val current = proxies.current()
        if (root != true) isConnected = current != null
        targetProxy = ProxyEndpoint.target(current, prefs.getString("target_proxy", null))
        if (current != null && prefs.getString("target_proxy", null) != targetProxy) {
            prefs.edit().putString("target_proxy", targetProxy).commit()
        }
        if (root == true) refreshXray()
        if (root == false) XrayTileState.publish(this, TileStatus.withoutRoot(hasPermission, current != null))
    }

    /** Root mode: connected means Xray is up with the proxy set (or the custom state command says so). */
    private fun refreshXray() {
        val target = targetProxy
        worker.execute {
            val state = xray.status(target)
            uiHandler.post {
                if (isDestroyed || busy) return@post
                if (state == null) {
                    // su stopped answering: fall back to the proxy-only mode until rechecked.
                    root = false
                    refreshState()
                    return@post
                }
                xrayState = state
                isConnected = state == XrayState.ON
                XrayTileState.publish(this, TileStatus.of(state))
            }
        }
    }

    private fun toggleProxy() {
        if (busy) return
        refreshState()
        when (root) {
            true -> toggleXray()
            false -> {
                // Without root the switch only puts the proxy back to the default; Xray and
                // setting a proxy need root.
                if (!hasPermission) return
                writeProxy(null) { error ->
                    Toast.makeText(this, error ?: getString(R.string.msg_proxy_reset_no_root), Toast.LENGTH_LONG).show()
                }
            }
            null -> Unit
        }
    }

    /** Like Honoka's Xray switch: connected -> turn off; anything else (off, exited, half set) -> turn on. */
    private fun toggleXray() {
        val target = targetProxy
        busy = true
        worker.execute {
            val toggle = xray.toggle(target)
            val state = toggle.before
            uiHandler.post {
                if (isDestroyed) return@post
                busy = false
                toggle.result.exceptionOrNull()?.let { Toast.makeText(this, it.message ?: getString(R.string.msg_failed), Toast.LENGTH_LONG).show() }
                if (state == null) root = false
                refreshState()
            }
        }
    }

    private fun saveProxy(input: String, onResult: (String?) -> Unit) {
        if (busy) return
        refreshState()
        if (!canControl) {
            onResult(getString(R.string.status_permission_required))
            return
        }
        val endpoint = ProxyEndpoint.parse(input)
        if (endpoint == null) {
            onResult(getString(R.string.msg_invalid_address))
            return
        }
        if (root == true && isConnected) {
            // Connected through Xray: switch the system proxy to the new address as root.
            busy = true
            worker.execute {
                val result = xray.setProxy(endpoint)
                uiHandler.post {
                    if (isDestroyed) return@post
                    busy = false
                    val saved = result.isSuccess && prefs.edit().putString("target_proxy", endpoint.toString()).commit()
                    refreshState()
                    onResult(when {
                        result.isFailure -> result.exceptionOrNull()?.message ?: getString(R.string.msg_apply_failed)
                        !saved -> getString(R.string.msg_save_address_failed)
                        else -> null
                    })
                }
            }
        } else if (prefs.edit().putString("target_proxy", endpoint.toString()).commit()) {
            targetProxy = endpoint.toString()
            onResult(null)
        } else {
            onResult(getString(R.string.msg_save_address_failed))
        }
    }

    private fun writeProxy(endpoint: ProxyEndpoint?, onResult: (String?) -> Unit) {
        busy = true
        worker.execute {
            val result = proxies.setAndVerify(endpoint)
            uiHandler.post {
                if (isDestroyed) return@post
                busy = false
                val saved = result.isSuccess && (endpoint == null ||
                    prefs.edit().putString("target_proxy", endpoint.toString()).commit())
                refreshState()
                onResult(when {
                    result.isFailure -> result.exceptionOrNull()?.message ?: getString(R.string.msg_apply_failed)
                    !saved -> getString(R.string.msg_save_address_failed)
                    else -> null
                })
            }
        }
    }

    @Composable
    private fun AppScaffold() {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_home)) },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_settings)) },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (tab == 0) {
                    HomeScreen()
                } else {
                    SettingsScreen(
                        root = root,
                        hasPermission = hasPermission,
                        config = xrayConfig,
                        bootReset = bootReset,
                        enabled = !busy,
                        onRecheckRoot = ::checkRoot,
                        onSaveConfig = { config ->
                            if (xray.save(config)) {
                                xrayConfig = config
                                refreshState()
                                true
                            } else {
                                false
                            }
                        },
                        onBootResetChange = { on ->
                            if (BootResetSettings.setEnabled(this@MainActivity, on)) bootReset = on
                        },
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun HomeScreen() {
        var showingSheet by remember { mutableStateOf(false) }
        var sheetInputValue by remember { mutableStateOf(targetProxy) }
        var inputError by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(canControl) {
            if (!canControl) showingSheet = false
        }

        val isDark = isSystemInDarkTheme()
        val gradientStart by animateColorAsState(
            targetValue = when {
                isConnected && isDark -> GradientConnectedStartDark
                isConnected -> GradientConnectedStartLight
                isDark -> GradientDisconnectedStartDark
                else -> GradientDisconnectedStartLight
            },
            animationSpec = tween(600),
            label = "gradientStart"
        )
        val gradientEnd by animateColorAsState(
            targetValue = when {
                isConnected && isDark -> GradientConnectedEndDark
                isConnected -> GradientConnectedEndLight
                isDark -> GradientDisconnectedEndDark
                else -> GradientDisconnectedEndLight
            },
            animationSpec = tween(600),
            label = "gradientEnd"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(gradientStart, gradientEnd)))
                .statusBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top App Bar: Title Only
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 22.sp
                        ),
                        color = if (isConnected) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // Power Button
                PowerButton(
                    isConnected = isConnected,
                    enabled = canControl && !busy,
                    onClick = ::toggleProxy
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Status Text
                Text(
                    text = stringResource(
                        when {
                            root == null -> R.string.status_checking_root
                            !canControl -> R.string.status_permission_required
                            busy -> R.string.status_applying
                            isConnected -> R.string.status_connected
                            root == true && xrayState == XrayState.EXITED -> R.string.status_error_01
                            root == true && xrayState == XrayState.PROXY_OFF -> R.string.status_error_10
                            else -> R.string.status_not_connected
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (isConnected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (root == false && canControl) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.status_permission_denied),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isConnected) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // Target Proxy Selector Card
                Card(
                    enabled = canControl && !busy,
                    onClick = {
                        sheetInputValue = targetProxy
                        inputError = null
                        showingSheet = true
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isConnected) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_cloud),
                            contentDescription = null,
                            tint = if (isConnected) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = targetProxy,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = if (isConnected) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_down),
                            contentDescription = null,
                            tint = if (isConnected) Color.White.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                }
            }

            // Modal Bottom Sheet
            if (showingSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showingSheet = false },
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .padding(bottom = 36.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.proxy_sheet_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(bottom = 16.dp)
                        )

                        OutlinedTextField(
                            value = sheetInputValue,
                            onValueChange = { sheetInputValue = it; inputError = null },
                            enabled = canControl && !busy,
                            isError = inputError != null,
                            supportingText = inputError?.let { error -> { Text(error) } },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showingSheet = false },
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text(stringResource(R.string.action_cancel))
                            }

                            Button(
                                enabled = canControl && !busy,
                                onClick = {
                                    saveProxy(sheetInputValue) { error ->
                                        inputError = error
                                        if (error == null) showingSheet = false
                                    }
                                },
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                    }
                }
            }
        }
    }
}
