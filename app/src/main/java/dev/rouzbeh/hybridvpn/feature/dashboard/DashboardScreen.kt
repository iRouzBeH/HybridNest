package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.designsystem.TactileSurface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.Image
import dev.rouzbeh.hybridvpn.core.designsystem.HybridMotion
import dev.rouzbeh.hybridvpn.core.designsystem.hybridTactileClickable
import dev.rouzbeh.hybridvpn.core.designsystem.rememberHybridTransientPulse
import dev.rouzbeh.hybridvpn.core.designsystem.rememberReducedMotionEnabled
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.VpnService
import android.provider.Settings
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.rouzbeh.hybridvpn.R
import dev.rouzbeh.hybridvpn.core.designsystem.BackgroundDark
import dev.rouzbeh.hybridvpn.core.designsystem.BorderGlass
import dev.rouzbeh.hybridvpn.core.designsystem.PrimaryCyan
import dev.rouzbeh.hybridvpn.core.designsystem.SoraFamily
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceDark
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceGlass
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceMenu
import dev.rouzbeh.hybridvpn.core.designsystem.TextPrimary
import dev.rouzbeh.hybridvpn.core.designsystem.TextSecondary
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelDraft
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelError
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.CountryConfidence
import dev.rouzbeh.hybridvpn.service.HybridVpnService
import dev.rouzbeh.hybridvpn.service.IpConfidence
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import dev.rouzbeh.hybridvpn.service.VpnProtocol
import dev.rouzbeh.hybridvpn.service.VpnStateManager
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private val FlagEmojiRegex = Regex("[\\uD83C\\uDDE6-\\uD83C\\uDDFF]{2}")

val StopIcon: androidx.compose.ui.graphics.vector.ImageVector
    get() = androidx.compose.ui.graphics.vector.ImageVector.Builder(
        name = "Stop",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White)
        ) {
            moveTo(6.0f, 6.0f)
            lineTo(18.0f, 6.0f)
            lineTo(18.0f, 18.0f)
            lineTo(6.0f, 18.0f)
            close()
        }
    }.build()

val androidx.compose.material.icons.Icons.Filled.Stop: androidx.compose.ui.graphics.vector.ImageVector
    get() = StopIcon

val AsteriskVisualTransformation = androidx.compose.ui.text.input.VisualTransformation { text ->
    androidx.compose.ui.text.input.TransformedText(
        androidx.compose.ui.text.AnnotatedString("*".repeat(text.text.length)),
        androidx.compose.ui.text.input.OffsetMapping.Identity
    )
}

/**
 * Strips emoji and emoji-modifier code points while preserving everything else
 * (letters, digits, Persian/Arabic text, ZWNJ, punctuation). Used to keep
 * AnyConnect username/password fields emoji-free for both keyboard and paste.
 */
object EmojiFilter {
    fun strip(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            if (!isEmoji(cp)) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    private fun isEmoji(cp: Int) =
        cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF ||
        cp in 0x2B00..0x2BFF || cp in 0x2194..0x21AA || cp in 0xE0020..0xE007F ||
        cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D || cp == 0x20E3
}

private val FlagContrastColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        setToScale(1.15f, 1.15f, 1.15f, 1f)
    }
)

private val NetworkCardTextShadowStyle = TextStyle(
    fontFamily = SoraFamily,
    shadow = Shadow(color = Color.Black, offset = Offset(2f, 3f), blurRadius = 4f)
)

@Composable
internal fun rememberReducedMotionForDashboard(): Boolean {
    val view = LocalView.current
    if (view.isInEditMode) return false
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Shared transient pulse driver (`0f..1f`) that only creates an [InfiniteTransition]
 * while [active] is true and system animations are enabled. Returns `null` in all
 * idle, steady-connected, and reduced-motion states.
 */
fun Modifier.bounceClick(
    enabled: Boolean = true,
    pressScale: Float = HybridMotion.ControlPressScale,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = hybridTactileClickable(enabled = enabled, pressScale = pressScale, onLongClick = onLongClick, onClick = onClick)

enum class VpnProtocolDisplay(val title: String, val iconResId: Int) {
    OpenConnect("OpenConnect", R.drawable.ic_openconnect),
    WireGuard("WireGuard", R.drawable.ic_wireguard),
    V2rayNG("v2rayNG", R.drawable.ic_v2rayng)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = viewModel()
) {
    // Only 3 root-level StateFlows are observed here; all Dashboard-home, Split Tunneling,
    // Server Management, Live Logs, and Subscription Sync flows live inside scoped child hosts.
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val selectedProtocol by viewModel.selectedProtocol.collectAsStateWithLifecycle()
    val hasServers by viewModel.hasProfilesForSelectedProtocol.collectAsStateWithLifecycle()

    // The home host leaves composition during full-screen navigation. Keep its saved mask,
    // while continuing to discard the transient public-address reveal and live route data.
    val homeState = rememberSaveableStateHolder()
    val drawerState =
        androidx.compose.material3.rememberDrawerState(initialValue = androidx.compose.material3.DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var activeDrawerModal by remember { mutableStateOf(DrawerModalType.NONE) }
    var disconnectWarningMessage by remember { mutableStateOf<String?>(null) }

    var showAddServerSheet by remember { mutableStateOf(false) }
    var showServerListSheet by remember { mutableStateOf(false) }
    var showAppRoutingScreen by remember { mutableStateOf(false) }
    var showLiveLogScreen by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var dashboardToastMessage by remember { mutableStateOf<String?>(null) }

    val currentConnectionState by rememberUpdatedState(connectionState)
    val onShowToast = remember { { msg: String -> dashboardToastMessage = msg } }
    val onShowDisconnectWarning = remember {
        { msg: String ->
            if (ConnectionLockGuard.isLocked(currentConnectionState) && disconnectWarningMessage == null) {
                disconnectWarningMessage = msg
            }
        }
    }
    val onOpenDrawer = remember(scope, drawerState) { { scope.launch { drawerState.open() }; Unit } }
    val onOpenLiveLog = remember { { showLiveLogScreen = true } }
    val onOpenSplitTunneling = remember(viewModel) {
        {
            viewModel.openSplitTunnelEditor(enableDraft = false)
            showAppRoutingScreen = true
        }
    }
    val onOpenServerList = remember { { showServerListSheet = true } }
    val onOpenAddServer = remember { { showAddServerSheet = true } }
    val onStopVpn = remember(viewModel, context) { { viewModel.initiateDisconnect(context) { /* handled in VM */ } } }
    val onCancelVpn = remember(viewModel, context) { { viewModel.cancelConnection(context) } }

    val currentProtocolDisplay = remember(selectedProtocol) {
        VpnProtocolDisplay.entries.find { it.title == selectedProtocol }
            ?: VpnProtocolDisplay.OpenConnect
    }

    BackHandler(enabled = showServerListSheet && hasServers) {
        showServerListSheet = false
    }
    BackHandler(enabled = showLiveLogScreen) {
        showLiveLogScreen = false
    }

    LaunchedEffect(dashboardToastMessage) {
        if (dashboardToastMessage != null) {
            delay(2500L)
            dashboardToastMessage = null
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.toastMessage.collect { message ->
            dashboardToastMessage = message
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpn(context)
        } else {
            viewModel.resetState()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Handled automatically by the OS */ }

    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Box(modifier = Modifier.fillMaxSize()) {
        androidx.compose.material3.ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen && activeDrawerModal == DrawerModalType.NONE,
            drawerContent = {
                androidx.compose.material3.ModalDrawerSheet(
                    modifier = Modifier.fillMaxWidth(0.80f),
                    drawerContainerColor = SurfaceMenu,
                    windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
                ) {
                    HybridNestDrawerContent(
                        isDrawerOpen = drawerState.isOpen,
                        onSelectModal = { modal ->
                            scope.launch { drawerState.close() }
                            when (modal) {
                                DrawerModalType.ANYCONNECT,
                                DrawerModalType.WIREGUARD,
                                DrawerModalType.V2RAY,
                                DrawerModalType.FEATURES -> {
                                    when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                        LockActionOutcome.ALLOW -> activeDrawerModal = modal
                                        LockActionOutcome.SHOW_LOCK_WARNING -> {
                                            onShowDisconnectWarning("Cannot modify settings while VPN is connected. Please disconnect your active connection and try again.\n\nWould you like to disconnect now?")
                                        }
                                        LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                    }
                                }
                                DrawerModalType.CHECK_UPDATE,
                                DrawerModalType.ABOUT -> {
                                    activeDrawerModal = modal
                                }
                                DrawerModalType.NONE -> Unit
                            }
                        }
                    )
                }
            }
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showAppRoutingScreen,
                    enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + fadeIn(tween(180)),
                    exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180))
                ) {
                    SplitTunnelingOverlayHost(
                        viewModel = viewModel,
                        connectionState = connectionState,
                        onClose = { showAppRoutingScreen = false },
                        onShowDisconnectWarning = onShowDisconnectWarning
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showServerListSheet && hasServers,
                    enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + fadeIn(tween(180)),
                    exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180))
                ) {
                    ServerListOverlayHost(
                        viewModel = viewModel,
                        protocol = selectedProtocol,
                        hasServers = hasServers,
                        connectionState = connectionState,
                        dashboardToastMessage = dashboardToastMessage,
                        onShowToast = onShowToast,
                        onEdit = { profile -> editingProfile = profile },
                        onNavigateBack = { showServerListSheet = false },
                        onShowDisconnectWarning = onShowDisconnectWarning
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showLiveLogScreen,
                    enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + fadeIn(tween(180)),
                    exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180))
                ) {
                    LiveLogFullScreen(
                        logsFlow = viewModel.currentLogs,
                        protocol = selectedProtocol,
                        onClear = { viewModel.clearLogs(selectedProtocol) },
                        onNavigateBack = { showLiveLogScreen = false },
                        onCaptureLogs = { viewModel.captureLogs(it) }
                    )
                }

                if (!showAppRoutingScreen && !(showServerListSheet && hasServers) && !showLiveLogScreen) {
                    homeState.SaveableStateProvider("dashboard") {
                        DashboardHomeHost(
                            viewModel = viewModel,
                            connectionState = connectionState,
                            selectedProtocol = selectedProtocol,
                            hasServers = hasServers,
                            dashboardToastMessage = dashboardToastMessage,
                            dashboardVisible = drawerState.isClosed &&
                                activeDrawerModal == DrawerModalType.NONE &&
                                !showAddServerSheet && !showServerListSheet && editingProfile == null,
                            onOpenDrawer = onOpenDrawer,
                            onOpenLiveLog = onOpenLiveLog,
                            onOpenSplitTunneling = onOpenSplitTunneling,
                            onOpenServerList = onOpenServerList,
                            onOpenAddServer = onOpenAddServer,
                            onRequestVpnStart = {
                                val intent = VpnService.prepare(context)
                                if (intent != null) {
                                    vpnPermissionLauncher.launch(intent)
                                } else {
                                    viewModel.startVpn(context)
                                }
                            },
                            onStopVpn = onStopVpn,
                            onCancelVpn = onCancelVpn,
                            onShowDisconnectWarning = onShowDisconnectWarning
                        )
                    }

                    if (showAddServerSheet) {
                        ModalBottomSheet(
                            onDismissRequest = { showAddServerSheet = false },
                            sheetState = sheetState,
                            containerColor = SurfaceMenu,
                            contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
                            dragHandle = null
                        ) {
                            ServerEditorSheetHost(
                                viewModel = viewModel,
                                protocol = currentProtocolDisplay,
                                hasServers = hasServers,
                                editingProfile = null,
                                onClose = { showAddServerSheet = false },
                                onShowToast = onShowToast
                            )
                        }
                    }

                    if (showServerListSheet && !hasServers) {
                        ModalBottomSheet(
                            onDismissRequest = { showServerListSheet = false },
                            sheetState = sheetState,
                            containerColor = SurfaceMenu,
                            contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
                            dragHandle = null
                        ) {
                            EmptyServerListSheetHost(
                                viewModel = viewModel,
                                connectionState = connectionState,
                                onDismiss = { showServerListSheet = false },
                                onEdit = { profile ->
                                    editingProfile = profile
                                    showServerListSheet = false
                                },
                                onShowToast = onShowToast,
                                onShowDisconnectWarning = onShowDisconnectWarning
                            )
                        }
                    }
                }

                if (editingProfile != null) {
                    ModalBottomSheet(
                        onDismissRequest = { editingProfile = null },
                        sheetState = sheetState,
                        containerColor = SurfaceMenu,
                        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
                        dragHandle = null
                    ) {
                        ServerEditorSheetHost(
                            viewModel = viewModel,
                            protocol = currentProtocolDisplay,
                            hasServers = hasServers,
                            editingProfile = editingProfile,
                            onClose = { editingProfile = null },
                            onShowToast = onShowToast
                        )
                    }
                }

                SubscriptionUpdateOverlayHost(
                    stateFlow = viewModel.subscriptionUpdateState,
                    onCancel = { viewModel.cancelSubscriptionUpdate() }
                )
            }
        }

        DrawerModalHost(
            activeModal = activeDrawerModal,
            onDismiss = { activeDrawerModal = DrawerModalType.NONE },
            viewModel = viewModel,
            connectionState = connectionState,
            onShowConnectionWarning = { message ->
                onShowDisconnectWarning(message)
            }
        )
    }

    LaunchedEffect(connectionState) {
        if (!ConnectionLockGuard.isLocked(connectionState) || ConnectionLockGuard.shouldAutoDismissLockFeedback(connectionState)) {
            disconnectWarningMessage = null
        }
    }

    ActiveConnectionWarningDialog(
        message = disconnectWarningMessage,
        onDismiss = { disconnectWarningMessage = null },
        onDisconnect = {
            disconnectWarningMessage = null
            viewModel.initiateDisconnect(context) { /* handled in VM */ }
        }
    )
}

@Composable
private fun DashboardHomeHost(
    viewModel: DashboardViewModel,
    connectionState: ConnectionState,
    selectedProtocol: String,
    hasServers: Boolean,
    dashboardToastMessage: String?,
    dashboardVisible: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenLiveLog: () -> Unit,
    onOpenSplitTunneling: () -> Unit,
    onOpenServerList: () -> Unit,
    onOpenAddServer: () -> Unit,
    onRequestVpnStart: () -> Unit,
    onStopVpn: () -> Unit,
    onCancelVpn: () -> Unit,
    onShowDisconnectWarning: (String) -> Unit
) {
    val networkInfo by viewModel.networkInfo.collectAsStateWithLifecycle()
    val currentIpv4Observation by viewModel.currentIpv4Observation.collectAsStateWithLifecycle()
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val displayedActiveProfile by viewModel.displayedActiveProfile.collectAsStateWithLifecycle()
    val isConnectivityDegraded by viewModel.connectivityDegraded.collectAsStateWithLifecycle()
    val isWaitingForNetwork by viewModel.isWaitingForNetwork.collectAsStateWithLifecycle()
    val routingSummary by viewModel.dashboardRoutingSummary.collectAsStateWithLifecycle()

    val onProtocolSelected = remember(viewModel) { { proto: String -> viewModel.setProtocol(proto) } }
    val onTestPing = remember(viewModel) { { viewModel.testPing() } }
    val onRetryIpFetch = remember(viewModel) { { viewModel.retryFetchIp() } }

    DashboardContent(
        fallbackUptimeStartFlow = viewModel.fallbackUptimeStart,
        connectionState = connectionState,
        networkInfo = networkInfo,
        currentIpv4Observation = currentIpv4Observation,
        isConnectivityDegraded = isConnectivityDegraded,
        isWaitingForNetwork = isWaitingForNetwork,
        hasServers = hasServers,
        activeProfile = activeProfile,
        displayedActiveProfile = displayedActiveProfile,
        rawSpeedFlow = VpnStateManager.rawSpeed,
        pingResultFlow = viewModel.pingResult,
        selectionLockedFlow = VpnStateManager.selectionLocked,
        selectedProtocol = selectedProtocol,
        routingSummary = routingSummary,
        dashboardToastMessage = dashboardToastMessage,
        dashboardVisible = dashboardVisible,
        onProtocolSelected = onProtocolSelected,
        onStartVpn = onRequestVpnStart,
        onStopVpn = onStopVpn,
        onCancelVpn = onCancelVpn,
        onTestPing = onTestPing,
        onOpenSplitTunneling = onOpenSplitTunneling,
        onOpenServerList = onOpenServerList,
        onOpenAddServer = onOpenAddServer,
        onOpenLiveLog = onOpenLiveLog,
        onOpenDrawer = onOpenDrawer,
        onRetryIpFetch = onRetryIpFetch,
        onShowDisconnectWarning = onShowDisconnectWarning
    )
}

@Composable
private fun SplitTunnelingOverlayHost(
    viewModel: DashboardViewModel,
    connectionState: ConnectionState,
    onClose: () -> Unit,
    onShowDisconnectWarning: (String) -> Unit
) {
    val context = LocalContext.current
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val installedPackageNames by viewModel.installedPackageNames.collectAsStateWithLifecycle()
    val installedAppsLoaded by viewModel.installedAppsLoaded.collectAsStateWithLifecycle()
    val isRefreshingApps by viewModel.isRefreshingApps.collectAsStateWithLifecycle()
    val splitTunnelState by viewModel.splitTunnelState.collectAsStateWithLifecycle()
    val splitTunnelDraft by viewModel.splitTunnelDraft.collectAsStateWithLifecycle()
    val splitTunnelEditorContext by viewModel.splitTunnelEditorContext.collectAsStateWithLifecycle()
    val isSplitTunnelBusy by viewModel.isSplitTunnelBusy.collectAsStateWithLifecycle()
    val isSplitTunnelSaving by viewModel.isSplitTunnelSaving.collectAsStateWithLifecycle()
    val splitTunnelExitWarning by viewModel.splitTunnelExitWarning.collectAsStateWithLifecycle()
    val splitTunnelDialog by viewModel.splitTunnelDialog.collectAsStateWithLifecycle()
    val isRoutingPending by viewModel.isRoutingPending.collectAsStateWithLifecycle()

    SplitTunnelingScreen(
        apps = installedApps,
        installedPackageNames = installedPackageNames,
        appsLoaded = installedAppsLoaded,
        isRefreshingApps = isRefreshingApps,
        splitTunnelState = splitTunnelState,
        splitTunnelDraft = splitTunnelDraft,
        editorContext = splitTunnelEditorContext,
        isBusy = isSplitTunnelBusy,
        isSaving = isSplitTunnelSaving,
        isPending = isRoutingPending,
        exitWarning = splitTunnelExitWarning,
        dialogState = splitTunnelDialog,
        onDismissExitWarning = { viewModel.dismissSplitTunnelExitWarning() },
        onDiscardDraft = { viewModel.discardSplitTunnelDraft(onClose) },
        onUseGlobalMode = { viewModel.switchToGlobalMode(onClose) },
        onSelectGlobalMode = { viewModel.requestSelectGlobalMode() },
        onSelectProfile = { viewModel.requestSelectProfile(it) },
        onOpenCreateProfileDialog = viewModel::requestOpenCreateProfileDialog,
        onOpenRenameProfileDialog = { viewModel.requestOpenRenameProfileDialog(it) },
        onOpenDeleteProfileDialog = { viewModel.requestOpenDeleteProfileDialog(it) },
        onDismissDialog = { viewModel.dismissSplitTunnelDialog() },
        onSubmitCreateProfile = { name, mode -> viewModel.submitCreateProfileDialog(name, mode) },
        onSubmitRenameProfile = { id, name, isUnsaved, onErr ->
            viewModel.submitRenameProfileDialog(id, name, isUnsaved, onErr)
        },
        onConfirmDeleteProfile = { viewModel.confirmDeleteProfileDialog(it) },
        onSaveProfile = { viewModel.saveSplitTunnelDraft() },
        onReconnect = { viewModel.reconnectWithLatestPolicy(context) },
        onBypassModeChange = { viewModel.setDraftBypassMode(it) },
        onToggleApp = { viewModel.toggleDraftAppSelection(it) },
        onNavigateBack = { viewModel.requestExitSplitTunnelEditor(onClose) },
        onSelectAllVisibleApps = { viewModel.selectAllVisibleDraftApps(it) },
        onDeselectAllApps = { viewModel.deselectAllDraftApps() },
        connectionState = connectionState,
        onShowDisconnectWarning = onShowDisconnectWarning
    )
}

@Composable
private fun ServerListOverlayHost(
    viewModel: DashboardViewModel,
    protocol: String,
    hasServers: Boolean,
    connectionState: ConnectionState,
    dashboardToastMessage: String?,
    onShowToast: (String) -> Unit,
    onEdit: (VpnProfile) -> Unit,
    onNavigateBack: () -> Unit,
    onShowDisconnectWarning: (String) -> Unit
) {
    val context = LocalContext.current
    val collectedProfiles by viewModel.filteredProfiles.collectAsStateWithLifecycle()
    val effectiveProfiles = if (collectedProfiles.isEmpty() && hasServers) {
        remember(protocol) { viewModel.currentFilteredProfilesSnapshot() }
    } else {
        collectedProfiles
    }
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val v2rayPingTabs by viewModel.v2rayPingTabs.collectAsStateWithLifecycle()
    val v2rayPingingProfileIds by viewModel.v2rayPingingProfileIds.collectAsStateWithLifecycle()
    val v2rayTabOrder by viewModel.v2rayTabOrder.collectAsStateWithLifecycle()
    val v2raySelectedTab by viewModel.v2raySelectedTab.collectAsStateWithLifecycle()
    val subscriptionHeaderMetas by viewModel.subscriptionHeaderMetas.collectAsStateWithLifecycle()
    val singleLinksPingProgress by viewModel.singleLinksPingProgress.collectAsStateWithLifecycle()
    val singleLinksCleanupDialog by viewModel.singleLinksCleanupDialog.collectAsStateWithLifecycle()
    val isSingleLinksCleanupRunning by viewModel.isSingleLinksCleanupRunning.collectAsStateWithLifecycle()
    val subscriptionUpdateState by viewModel.subscriptionUpdateState.collectAsStateWithLifecycle()

    val onSelect = remember(viewModel, context) { { profileId: Int -> viewModel.selectServer(profileId, context) } }
    val onDelete = remember(viewModel) { { profile: VpnProfile -> viewModel.deleteServer(profile) } }
    val onDeleteSubGroup = remember(viewModel) { { subKey: String -> viewModel.deleteSubscriptionGroup(subKey) } }
    val onSaveSubscriptionEdits = remember(viewModel) {
        { subKey: String, newName: String?, newVisibleOrder: List<String>? ->
            viewModel.saveSubscriptionEdits(subKey, newName, newVisibleOrder)
        }
    }
    val onTestSinglePing = remember(viewModel) { { profile: VpnProfile -> viewModel.testSingleV2rayPing(profile) } }
    val onTestAllV2rayPing = remember(viewModel) { { groupName: String -> viewModel.testV2rayRealDelay(groupName) } }
    val onRetestFailedV2rayPing = remember(viewModel) {
        {
            viewModel.testV2rayRealDelay(
                V2rayTabOrderResolver.SINGLE_LINKS_TAB,
                V2rayPingScope.FAILED_ONLY
            )
        }
    }
    val onRequestDeleteFailedSingleLinks = remember(viewModel) { { viewModel.requestSingleLinksFailedCleanup() } }
    val onConfirmDeleteFailedSingleLinks = remember(viewModel) { { gen: Long -> viewModel.confirmSingleLinksFailedCleanup(gen) } }
    val onDismissDeleteFailedSingleLinks = remember(viewModel) { { viewModel.dismissSingleLinksCleanupDialog() } }
    val onSortV2ray = remember(viewModel) { { groupName: String -> viewModel.sortV2rayByTestResults(groupName) } }
    val onUpdateSub = remember(viewModel) {
        { subKey: String ->
            if (!viewModel.subscriptionUpdateState.value.isLocked) {
                viewModel.updateSubscription(subKey)
            }
        }
    }
    val onStopSingleLinksPing = remember(viewModel) { { viewModel.stopV2rayPing(V2rayTabOrderResolver.SINGLE_LINKS_TAB) } }
    val onSelectV2rayTab = remember(viewModel) { { tabKey: String -> viewModel.selectV2rayTab(tabKey) } }

    ServerListFullScreen(
        protocol = protocol,
        servers = effectiveProfiles,
        activeProfile = activeProfile,
        connectionState = connectionState,
        onSelect = onSelect,
        onDelete = onDelete,
        onDeleteSubGroup = onDeleteSubGroup,
        onSaveSubscriptionEdits = onSaveSubscriptionEdits,
        onUseOriginalSubLink = viewModel::useOriginalSubscriptionEndpoint,
        onTestSinglePing = onTestSinglePing,
        onTestAllV2rayPing = onTestAllV2rayPing,
        onRetestFailedV2rayPing = onRetestFailedV2rayPing,
        singleLinksCleanupDialog = singleLinksCleanupDialog,
        isSingleLinksCleanupRunning = isSingleLinksCleanupRunning,
        onRequestDeleteFailedSingleLinks = onRequestDeleteFailedSingleLinks,
        onConfirmDeleteFailedSingleLinks = onConfirmDeleteFailedSingleLinks,
        onDismissDeleteFailedSingleLinks = onDismissDeleteFailedSingleLinks,
        onSortV2ray = onSortV2ray,
        onUpdateSub = onUpdateSub,
        isSubscriptionUpdating = subscriptionUpdateState.isLocked,
        v2rayPingTabs = v2rayPingTabs,
        v2rayPingingProfileIds = v2rayPingingProfileIds,
        v2rayTabOrder = v2rayTabOrder,
        v2raySelectedTab = v2raySelectedTab,
        subscriptionHeaderMetas = subscriptionHeaderMetas,
        singleLinksPingProgress = singleLinksPingProgress,
        onStopSingleLinksPing = onStopSingleLinksPing,
        onSelectV2rayTab = onSelectV2rayTab,
        onEdit = onEdit,
        onNavigateBack = onNavigateBack,
        toastMessage = dashboardToastMessage,
        onShowToast = onShowToast,
        onShowDisconnectWarning = onShowDisconnectWarning,
        subscriptionToastFlow = viewModel.subscriptionToast
    )
}

@Composable
private fun ServerEditorSheetHost(
    viewModel: DashboardViewModel,
    protocol: VpnProtocolDisplay,
    hasServers: Boolean,
    editingProfile: VpnProfile?,
    onClose: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    val collectedProfiles by viewModel.filteredProfiles.collectAsStateWithLifecycle()
    val effectiveProfiles = if (collectedProfiles.isEmpty() && hasServers) {
        remember(protocol) { viewModel.currentFilteredProfilesSnapshot() }
    } else {
        collectedProfiles
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        AddServerSheetContent(
            protocol = protocol,
            servers = effectiveProfiles,
            editingProfile = editingProfile,
            onAdd = { name, addr, user, pass, proto ->
                viewModel.addServer(name, addr, user, pass, proto)
            },
            onUpdate = { profile -> viewModel.updateServer(profile) },
            onUpdateV2ray = { profile, expectedServerAddress ->
                viewModel.updateServer(profile, expectedServerAddress)
            },
            onDelete = if (editingProfile != null) { profile -> viewModel.deleteServer(profile) } else null,
            onClose = onClose,
            onShowToast = onShowToast,
            onImportWireGuardUri = { uri -> viewModel.importWireGuardFromUri(context, uri) }
        )
    }
}

@Composable
private fun EmptyServerListSheetHost(
    viewModel: DashboardViewModel,
    connectionState: ConnectionState,
    onDismiss: () -> Unit,
    onEdit: (VpnProfile) -> Unit,
    onShowToast: (String) -> Unit,
    onShowDisconnectWarning: (String) -> Unit
) {
    val context = LocalContext.current
    val filteredProfiles by viewModel.filteredProfiles.collectAsStateWithLifecycle()
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val v2rayPingingProfileIds by viewModel.v2rayPingingProfileIds.collectAsStateWithLifecycle()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        ServerListSheetContent(
            profiles = filteredProfiles,
            activeProfile = activeProfile,
            connectionState = connectionState,
            onSelect = { profileId ->
                viewModel.selectServer(profileId, context)
                onDismiss()
            },
            onDelete = { profile -> viewModel.deleteServer(profile) },
            onEdit = onEdit,
            onTestSinglePing = { viewModel.testSingleV2rayPing(it) },
            onShowToast = onShowToast,
            onShowDisconnectWarning = onShowDisconnectWarning,
            v2rayPingingProfileIds = v2rayPingingProfileIds
        )
    }
}

@Composable
private fun SubscriptionUpdateOverlayHost(
    stateFlow: StateFlow<SubscriptionUpdateState>,
    onCancel: () -> Unit
) {
    val subscriptionUpdateState by stateFlow.collectAsStateWithLifecycle()
    SubscriptionUpdateOverlay(
        state = subscriptionUpdateState,
        onCancel = onCancel
    )
}

@Composable
fun DashboardContent(
    fallbackUptimeStartFlow: StateFlow<Long>,
    connectionState: ConnectionState,
    networkInfo: NetworkInfo,
    currentIpv4Observation: RouteScopedIpv4Observation? = null,
    isConnectivityDegraded: Boolean = false,
    isWaitingForNetwork: Boolean = false,
    hasServers: Boolean = false,
    activeProfile: VpnProfile?,
    displayedActiveProfile: VpnProfile? = activeProfile,
    rawSpeedFlow: StateFlow<Pair<Long, Long>> = MutableStateFlow(Pair(0L, 0L)),
    pingResultFlow: StateFlow<String?> = MutableStateFlow(null),
    selectionLockedFlow: StateFlow<Boolean> = MutableStateFlow(false),
    selectedProtocol: String,
    routingSummary: DashboardRoutingSummary = DashboardRoutingSummary(
        profileName = null,
        suffixText = "All apps use VPN",
        fullText = "All apps use VPN"
    ),
    dashboardToastMessage: String? = null,
    dashboardVisible: Boolean = true,
    onProtocolSelected: (String) -> Unit,
    onStartVpn: () -> Unit,
    onStopVpn: () -> Unit,
    onCancelVpn: () -> Unit,
    onTestPing: () -> Unit,
    onOpenSplitTunneling: () -> Unit,
    onOpenServerList: () -> Unit,
    onOpenAddServer: () -> Unit,
    onOpenLiveLog: () -> Unit,
    onOpenDrawer: () -> Unit,
    onRetryIpFetch: () -> Unit,
    onShowDisconnectWarning: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val currentProtocolDisplay = remember(selectedProtocol) {
        VpnProtocolDisplay.entries.find { it.title == selectedProtocol }
            ?: VpnProtocolDisplay.OpenConnect
    }
    val currentActiveProfile =
        if (displayedActiveProfile?.protocol == selectedProtocol) displayedActiveProfile else null
    val canConnect = currentActiveProfile != null
    val isUiUnlocked = connectionState.isTerminal
    val isKillSwitchWaiting = connectionState == ConnectionState.CONNECTED && isWaitingForNetwork
    val killSwitchPulse = rememberHybridTransientPulse(active = isKillSwitchWaiting)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            val activeProtocolName = activeProfile?.protocol ?: selectedProtocol
            val showWireGuardDegradedHint = connectionState == ConnectionState.CONNECTED &&
                isConnectivityDegraded &&
                activeProtocolName == "WireGuard"
            val density = LocalDensity.current
            val layoutMetrics = remember(
                maxWidth,
                maxHeight,
                density.fontScale,
                showWireGuardDegradedHint
            ) {
                DashboardLayoutMetrics.calculate(
                    availableWidthDp = maxWidth.value,
                    availableHeightDp = maxHeight.value,
                    systemFontScale = density.fontScale,
                    hasExtraWarningBanner = showWireGuardDegradedHint
                )
            }
            val dashboardDensity = remember(density.density, layoutMetrics.clampedFontScale) {
                Density(density = density.density, fontScale = layoutMetrics.clampedFontScale)
            }
            val needsScroll = layoutMetrics.enableVerticalScroll
            val itemSpacing = layoutMetrics.sectionGapDp.dp
            val horizontalPadding = layoutMetrics.horizontalPaddingDp.dp
            val gridGap = if (layoutMetrics.horizontalPaddingDp < 14f) 12.dp else 16.dp
            val minHealthyCardHeight = layoutMetrics.networkCardMinHeightDp.dp
            val columnModifier = if (needsScroll) {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = layoutMetrics.topPaddingDp.dp,
                        bottom = layoutMetrics.bottomPaddingDp.dp
                    )
            } else {
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = layoutMetrics.topPaddingDp.dp,
                        bottom = layoutMetrics.bottomPaddingDp.dp
                    )
            }

            CompositionLocalProvider(LocalDensity provides dashboardDensity) {
                Column(
                    modifier = columnModifier,
                    verticalArrangement = Arrangement.spacedBy(itemSpacing)
                ) {
                    // 1. TOP HEADER
                    TopHeader(
                        onStopVpn = onStopVpn,
                        connectionState = connectionState,
                        hasActiveProfile = activeProfile != null,
                        onLiveLogClick = onOpenLiveLog,
                        onOpenDrawer = onOpenDrawer,
                        barHeight = layoutMetrics.topBarHeightDp.dp,
                        topPadding = 0.dp,
                        horizontalGap = gridGap
                    )

                    // 2. Network Info Card
                    NetworkInfoCard(
                        modifier = if (needsScroll) {
                            Modifier.height(minHealthyCardHeight)
                        } else {
                            Modifier
                                .weight(1f)
                                .heightIn(min = minHealthyCardHeight)
                        },
                        networkInfo = networkInfo,
                        ipv4Observation = currentIpv4Observation,
                        connectionState = connectionState,
                        isWaitingForNetwork = isWaitingForNetwork,
                        killSwitchPulse = killSwitchPulse,
                        onMoreClick = {
                            val intent =
                                Intent(Intent.ACTION_VIEW, "https://browserleaks.com/ip".toUri())
                            context.startActivity(intent)
                        },
                        onRetryClick = onRetryIpFetch,
                        isCompact = layoutMetrics.isCompact,
                        dashboardVisible = dashboardVisible
                    )

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showWireGuardDegradedHint,
                        enter = fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = fadeOut() + androidx.compose.animation.shrinkVertically()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFFFFA000).copy(alpha = 0.12f))
                                .border(1.dp, Color(0xFFFFA000).copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Connectivity Degraded",
                                    tint = Color(0xFFFFA000),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Handshake may have failed; check that the server has your public key.",
                                    color = Color(0xFFFFD54F),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    fontFamily = SoraFamily,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 3. Speed Tracker
                    SpeedTrackerRow(
                        rawSpeedFlow = rawSpeedFlow,
                        connectionState = connectionState,
                        rowHeight = layoutMetrics.metricsRowHeightDp.dp,
                        horizontalGap = gridGap
                    )

                    // App Routing / Split Tunneling Button (committed state only, never draft)
                    RoutingSelectorButton(
                        summary = routingSummary,
                        isEnabled = isUiUnlocked,
                        rowHeight = layoutMetrics.splitCardHeightDp.dp,
                        onClick = {
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> onOpenSplitTunneling()
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot modify Split Tunneling while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        }
                    )

                    // 4. Protocol Selector
                    ProtocolSelector(
                        selectedProtocol = currentProtocolDisplay,
                        isEnabled = isUiUnlocked,
                        rowHeight = layoutMetrics.protocolRowHeightDp.dp,
                        onProtocolSelected = {
                            if (it == currentProtocolDisplay) return@ProtocolSelector
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> onProtocolSelected(it.title)
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot switch protocol while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        }
                    )

                    // 5. Server Selector
                    ServerSelectorButton(
                        activeProfile = currentActiveProfile,
                        selectedProtocol = currentProtocolDisplay,
                        hasProfiles = hasServers,
                        isEnabled = isUiUnlocked,
                        rowHeight = layoutMetrics.serverRowHeightDp.dp,
                        onClick = onOpenServerList,
                        onAddClick = {
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> onOpenAddServer()
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot add a server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        }
                    )

                    // 6. Isolated Bottom Control Grid (Status, Ping, Uptime, Power)
                    DashboardControlGrid(
                        layoutMetrics = layoutMetrics,
                        gridGap = gridGap,
                        canConnect = canConnect,
                        connectionState = connectionState,
                        isWaitingForNetwork = isWaitingForNetwork,
                        pingResultFlow = pingResultFlow,
                        fallbackUptimeStartFlow = fallbackUptimeStartFlow,
                        selectionLockedFlow = selectionLockedFlow,
                        killSwitchPulse = killSwitchPulse,
                        onTestPing = onTestPing,
                        onPowerClick = { isConnected, isConnecting, isDisconnecting ->
                            if (isDisconnecting) return@DashboardControlGrid
                            when {
                                isConnected -> onStopVpn()
                                isConnecting -> onCancelVpn()
                                canConnect -> onStartVpn()
                            }
                        }
                    )
                }
            }
        }

        CustomGlassToast(
            message = dashboardToastMessage,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0D0D)
@Composable
fun DashboardPreview() {
    DashboardContent(
        fallbackUptimeStartFlow = remember { MutableStateFlow(0L) },
        connectionState = ConnectionState.DISCONNECTED,
        networkInfo = NetworkInfo("1.2.3.4", "Preview Country", "us", IpConfidence.CONFIRMED, CountryConfidence.CONFIRMED),
        hasServers = false,
        activeProfile = null,
        rawSpeedFlow = remember { MutableStateFlow(Pair(0L, 0L)) },
        pingResultFlow = remember { MutableStateFlow(null) },
        selectionLockedFlow = remember { MutableStateFlow(false) },
        selectedProtocol = "OpenConnect",
        onProtocolSelected = {},
        onStartVpn = {},
        onStopVpn = {},
        onCancelVpn = {},
        onTestPing = {},
        onOpenSplitTunneling = {},
        onOpenServerList = {},
        onOpenAddServer = {},
        onOpenLiveLog = {},
        onOpenDrawer = {},
        onRetryIpFetch = {}
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0D0D)
@Composable
fun ServerItemCardV2RayPreview() {
    dev.rouzbeh.hybridvpn.core.designsystem.OpenNestTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ServerItemCard(
                profile = VpnProfile(
                    name = "🇺🇸 VLESS TCP TLS",
                    protocol = "v2rayNG",
                    serverAddress = "vless://uuid@host:port?type=tcp&security=tls#remark"
                ),
                isSelected = false,
                connectionState = ConnectionState.DISCONNECTED,
                onClick = {}
            )
            ServerItemCard(
                profile = VpnProfile(
                    name = "🇩🇪 Trojan WS",
                    protocol = "v2rayNG",
                    serverAddress = "trojan://password@host:port?type=ws&security=none#remark"
                ),
                isSelected = false,
                connectionState = ConnectionState.DISCONNECTED,
                onClick = {}
            )
            // Note: VMess preview might fail if Base64 decoding or JSON parsing depends on Android runtime
            // but we can try with a simple mock or just check if it compiles.
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0D0D)
@Composable
fun ServerSelectorEmojiPreview() {
    dev.rouzbeh.hybridvpn.core.designsystem.OpenNestTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            ServerSelectorButton(
                activeProfile = VpnProfile(
                    name = "🇺🇸 US Server",
                    protocol = "OpenConnect",
                    serverAddress = "us.server.com"
                ),
                selectedProtocol = VpnProtocolDisplay.OpenConnect,
                hasProfiles = true,
                isEnabled = true,
                onClick = {},
                onAddClick = {}
            )
        }
    }
}

@Composable
fun ServerSelectorButton(
    modifier: Modifier = Modifier,
    activeProfile: VpnProfile?,
    selectedProtocol: VpnProtocolDisplay,
    hasProfiles: Boolean,
    isEnabled: Boolean,
    rowHeight: Dp = 64.dp,
    onClick: () -> Unit,
    onAddClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val serverText = when {
        activeProfile != null && activeProfile.protocol == selectedProtocol.title -> normalizeStyledText(
            activeProfile.name.replace(
                FlagEmojiRegex,
                ""
            ).trim()
        )

        !hasProfiles -> "No ${if (selectedProtocol.title == "OpenConnect") "AnyConnect" else selectedProtocol.title} Server"
        else -> "Select Server"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Server List Box
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceGlass)
                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Server List",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(
                    modifier = Modifier.height(
                        if (rowHeight < 50.dp) 1.dp else if (rowHeight < 56.dp) 2.dp else 4.dp
                    )
                )
                AnimatedContent(
                    targetState = serverText to (activeProfile != null && activeProfile.protocol == selectedProtocol.title),
                    transitionSpec = {
                        fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "ServerSelectorTextTransition"
                ) { (text, isActive) ->
                    val maxNameFontSize = if (rowHeight < 50.dp) 13.sp else 14.sp
                    FitSingleLineText(
                        text = text,
                        color = if (isActive) PrimaryCyan else Color.Gray,
                        maxFontSize = maxNameFontSize,
                        minFontSize = 10.sp,
                        stepSp = 0.5f,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SoraFamily,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Icon(
                imageVector = Icons.Default.Dns,
                contentDescription = "Server",
                tint = PrimaryCyan,
                modifier = Modifier.size(
                    if (rowHeight < 50.dp) 20.dp else if (rowHeight < 56.dp) 22.dp else 24.dp
                )
            )
        }

        // Right: Add (+) Button Box
        Box(
            modifier = Modifier
                .size(rowHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceGlass)
                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onAddClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Add Server",
                tint = PrimaryCyan
            )
        }
    }
}

@Composable
fun ServerListSheetContent(
    profiles: List<VpnProfile>,
    activeProfile: VpnProfile?,
    connectionState: ConnectionState,
    onSelect: (Int) -> Unit,
    onDelete: (VpnProfile) -> Unit,
    onEdit: (VpnProfile) -> Unit,
    onTestSinglePing: (VpnProfile) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onShowDisconnectWarning: (String) -> Unit = {},
    v2rayPingingProfileIds: Set<Int> = emptySet()
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 16.dp, top = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(width = 32.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(TextSecondary)
            )
        }
        Text(
            text = "Saved Servers", color = TextPrimary, fontSize = 20.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp),
            fontFamily = SoraFamily
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (profiles.isEmpty()) {
            Text(
                text = "No servers found. Tap the [+] button to add a new server.",
                color = TextSecondary, modifier = Modifier.padding(horizontal = 24.dp),
                fontFamily = SoraFamily
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isSelected = profile.id == activeProfile?.id
                    ServerItemCard(
                        profile = profile, isSelected = isSelected,
                        connectionState = connectionState,
                        onClick = {
                            val outcome = ConnectionLockGuard.evaluateServerSelectTap(
                                state = connectionState,
                                isSameProtocol = activeProfile?.protocol == profile.protocol,
                                isSameProfile = activeProfile?.id == profile.id
                            )
                            when (outcome) {
                                ServerSelectOutcome.ALLOW_SELECT,
                                ServerSelectOutcome.ALLOW_RECONNECT -> onSelect(profile.id)
                                ServerSelectOutcome.ALREADY_ACTIVE_NOOP -> Unit
                                ServerSelectOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot switch server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                ServerSelectOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        },
                        onEdit = {
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> onEdit(profile)
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot edit server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        },
                        onPingClick = { onTestSinglePing(profile) },
                        onShowToast = onShowToast,
                        onShowDisconnectWarning = onShowDisconnectWarning,
                        isExternalPinging = v2rayPingingProfileIds.contains(profile.id)
                    )
                }
            }
        }
    }
}

// Helpers for subscription-info detection (e.g. 👤...|📊 41.79 GB / 100 GB|📆 11 Day)
// Used to render a custom badge row and hide the raw stats from the name.
data class SubscriptionMeta(
    val usedStr: String,
    val totalStr: String,
    val usedGb: Double?,
    val totalGb: Double?,
    val daysLeft: Int?,
    val daysRaw: String?,
    val daysNum: String?
)

private fun normalizeStyledText(input: String): String {
    // Map mathematical alphanumeric symbols (bold/italic/script) to plain ASCII so app font applies.
    // Covers: Mathematical Bold (1D400), Italic (1D434), Bold Italic (1D468), Sans, etc. — we collapse letters/digits.
    val sb = StringBuilder(input.length)
    var i = 0
    while (i < input.length) {
        val cp = input.codePointAt(i)
        val mapped = when (cp) {
            in 0x1D400..0x1D419 -> 'A'.code + (cp - 0x1D400) // Bold A-Z
            in 0x1D41A..0x1D433 -> 'a'.code + (cp - 0x1D41A) // Bold a-z
            in 0x1D434..0x1D44D -> 'A'.code + (cp - 0x1D434) // Italic A-Z
            in 0x1D44E..0x1D467 -> 'a'.code + (cp - 0x1D44E) // Italic a-z
            in 0x1D468..0x1D481 -> 'A'.code + (cp - 0x1D468) // Bold Italic A-Z
            in 0x1D482..0x1D49B -> 'a'.code + (cp - 0x1D482)
            in 0x1D49C..0x1D4B5 -> 'A'.code + (cp - 0x1D49C) // Script
            in 0x1D4B6..0x1D4CF -> 'a'.code + (cp - 0x1D4B6)
            in 0x1D4D0..0x1D4E9 -> 'A'.code + (cp - 0x1D4D0)
            in 0x1D4EA..0x1D503 -> 'a'.code + (cp - 0x1D4EA)
            in 0x1D504..0x1D51D -> 'A'.code + (cp - 0x1D504) // Fraktur / etc -> fallback to plain
            in 0x1D51E..0x1D537 -> 'a'.code + (cp - 0x1D51E)
            in 0x1D538..0x1D551 -> 'A'.code + (cp - 0x1D538)
            in 0x1D552..0x1D56B -> 'a'.code + (cp - 0x1D552)
            in 0x1D56C..0x1D585 -> 'A'.code + (cp - 0x1D56C)
            in 0x1D586..0x1D59F -> 'a'.code + (cp - 0x1D586)
            in 0x1D5A0..0x1D5B9 -> 'A'.code + (cp - 0x1D5A0)
            in 0x1D5BA..0x1D5D3 -> 'a'.code + (cp - 0x1D5BA)
            in 0x1D5D4..0x1D5ED -> 'A'.code + (cp - 0x1D5D4)
            in 0x1D5EE..0x1D607 -> 'a'.code + (cp - 0x1D5EE)
            in 0x1D608..0x1D621 -> 'A'.code + (cp - 0x1D608)
            in 0x1D622..0x1D63B -> 'a'.code + (cp - 0x1D622)
            in 0x1D63C..0x1D655 -> 'A'.code + (cp - 0x1D63C)
            in 0x1D656..0x1D66F -> 'a'.code + (cp - 0x1D656)
            in 0x1D670..0x1D689 -> 'A'.code + (cp - 0x1D670)
            in 0x1D68A..0x1D6A3 -> 'a'.code + (cp - 0x1D68A)
            in 0x1D7CE..0x1D7D7 -> '0'.code + (cp - 0x1D7CE) // Bold digits
            in 0x1D7D8..0x1D7E1 -> '0'.code + (cp - 0x1D7D8)
            in 0x1D7E2..0x1D7EB -> '0'.code + (cp - 0x1D7E2)
            in 0x1D7EC..0x1D7F5 -> '0'.code + (cp - 0x1D7EC)
            in 0x1D7F6..0x1D7FF -> '0'.code + (cp - 0x1D7F6)
            else -> cp
        }
        sb.appendCodePoint(mapped)
        i += Character.charCount(cp)
    }
    return sb.toString()
}

/**
 * True when a profile name carries subscription volume/time tokens.
 */
internal fun isSubscriptionInfoName(name: String): Boolean {
    return InfoRemarkClassifier.classify(name) != null
}

fun parseSubscriptionMeta(name: String): SubscriptionMeta? {
    return InfoRemarkClassifier.classify(name)?.toSubscriptionMeta()
}

/**
 * Leading info-entry scan: consumes ONLY the contiguous leading run of info
 * entries at the top of a subscription list. Real servers further down are never swallowed.
 */
internal fun leadingSubscriptionInfoNames(names: List<String>): List<String> {
    val (consumed, _) = mergeLeadingInfo(names)
    return names.take(consumed)
}

/**
 * Aggregates subscription volume/time fields across the leading info block of a subscription.
 */
internal fun parseSubscriptionMeta(names: List<String>): SubscriptionMeta? {
    val (_, piece) = mergeLeadingInfo(names)
    return piece?.toSubscriptionMeta()
}

@Composable
fun AutoFitSingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    fontWeight: FontWeight = FontWeight.SemiBold,
    fontFamily: FontFamily = SoraFamily,
    candidateFontSizes: List<TextUnit> = listOf(14.sp, 13.2.sp, 12.4.sp, 11.6.sp),
    @Suppress("UNUSED_PARAMETER") enableMarquee: Boolean = false
) {
    val maxFontSp = candidateFontSizes.maxOfOrNull { it.value } ?: 14f
    val minFontSp = (candidateFontSizes.minOfOrNull { it.value } ?: 11.6f).coerceAtMost(maxFontSp)
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontWeight = fontWeight,
            fontFamily = fontFamily
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(
            minFontSize = minFontSp.sp,
            maxFontSize = maxFontSp.sp,
            stepSize = 0.4.sp
        )
    )
}

@Composable
internal fun FitSingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxFontSize: TextUnit = 13.sp,
    minFontSize: TextUnit = 10.5.sp,
    stepSp: Float = 0.5f,
    fontWeight: FontWeight = FontWeight.SemiBold,
    fontFamily: FontFamily = SoraFamily,
    textAlign: TextAlign = TextAlign.Center
) {
    val resolvedColor = if (color == Color.Unspecified) {
        androidx.compose.material3.LocalContentColor.current
    } else {
        color
    }
    val effectiveMin = if (minFontSize.value <= maxFontSize.value) minFontSize else maxFontSize
    val effectiveStep = stepSp.coerceAtLeast(0.25f).sp
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = resolvedColor,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(
            minFontSize = effectiveMin,
            maxFontSize = maxFontSize,
            stepSize = effectiveStep
        )
    )
}

@Composable
fun ServerItemCard(
    profile: VpnProfile,
    isSelected: Boolean,
    connectionState: ConnectionState,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onPingClick: () -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onShowDisconnectWarning: (String) -> Unit = {},
    isExternalPinging: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val bgColor = if (isSelected) PrimaryCyan.copy(alpha = 0.12f) else Color(0xFF0F172A).copy(alpha = 0.85f)

    val protocolIcon = when (profile.protocol) {
        "v2rayNG" -> R.drawable.ic_v2rayng // Ensure this exists
        "WireGuard" -> R.drawable.ic_wireguard
        else -> R.drawable.ic_openconnect
    }

    val isConnectedOrConnecting =
        connectionState == ConnectionState.CONNECTED || connectionState == ConnectionState.CONNECTING

    val flags = remember(profile.name) { FlagEmojiRegex.findAll(profile.name).map { it.value }.toList() }
    val infoDisplayName = remember(profile.name, profile.protocol, profile.username) {
        if (profile.protocol == "v2rayNG" && profile.username.startsWith("sub:")) {
            InfoRemarkClassifier.formatInfoConfigDisplayName(profile.name)
        } else {
            null
        }
    }
    val rawClean = remember(profile.name) {
        val stripped = profile.name.replace(FlagEmojiRegex, "").trim()
        // Apply font normalization (optional stylized -> plain) but keep emojis
        normalizeStyledText(stripped).trim()
    }
    val displayName = infoDisplayName ?: rawClean

    val countryCodes = remember(flags) {
        flags.mapNotNull { emoji ->
            try {
                val cp1 = emoji.codePointAt(0)
                val cp2 = emoji.codePointAt(emoji.offsetByCodePoints(0, 1))
                val c1 = (cp1 - 0x1F1E6 + 97).toChar()
                val c2 = (cp2 - 0x1F1E6 + 97).toChar()
                BundledFlags.normalizeCode("$c1$c2")
            } catch (e: Exception) {
                null
            }
        }
    }
    val flagBitmaps = rememberBadgeFlagBitmaps(countryCodes)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(
                1.dp,
                if (isSelected) PrimaryCyan.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(18.dp)
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        val hasFlag = flagBitmaps.isNotEmpty()
        val boxModifier = if (hasFlag) {
            Modifier
                .size(width = 44.dp, height = 29.dp)
                .clip(RoundedCornerShape(6.dp))
        } else {
            Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(11.dp))
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = boxModifier.background(
                if (isSelected) PrimaryCyan.copy(alpha = 0.2f) else BackgroundDark.copy(
                    alpha = 0.3f
                )
            )
        ) {
            if (!hasFlag) {
                Icon(
                    painter = painterResource(id = protocolIcon),
                    contentDescription = null,
                    tint = if (isSelected) PrimaryCyan else TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            } else if (flagBitmaps.size == 1) {
                androidx.compose.foundation.Image(
                    bitmap = flagBitmaps[0],
                    contentDescription = "Flag",
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(androidx.compose.foundation.shape.GenericShape { size, _ ->
                                moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(
                                0f,
                                size.height
                            ); close()
                            }), contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.foundation.Image(
                            bitmap = flagBitmaps[1],
                            contentDescription = "Flag 2",
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.Center,
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(androidx.compose.foundation.shape.GenericShape { size, _ ->
                                moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(
                                0f,
                                size.height
                            ); close()
                            }), contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.foundation.Image(
                            bitmap = flagBitmaps[0],
                            contentDescription = "Flag 1",
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.Center,
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = BackgroundDark,
                            start = androidx.compose.ui.geometry.Offset(0f, size.height),
                            end = androidx.compose.ui.geometry.Offset(size.width, 0f),
                            strokeWidth = 5f
                        )
                    }
                }
            }
        }
        val hasPingPill = profile.protocol == "v2rayNG"
        val useInlineEdit = hasPingPill && onEdit != null
        val isControlLocked = ConnectionLockGuard.evaluateControlTap(connectionState) != LockActionOutcome.ALLOW
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (useInlineEdit) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AutoFitSingleLineText(
                        text = displayName,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = SoraFamily,
                        enableMarquee = true,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                    LockActionOutcome.ALLOW -> onEdit?.invoke()
                                    LockActionOutcome.SHOW_LOCK_WARNING -> {
                                        onShowDisconnectWarning("Cannot edit server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                    }
                                    LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit",
                            tint = if (isControlLocked) Color.DarkGray else PrimaryCyan.copy(alpha = 0.85f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            } else {
                AutoFitSingleLineText(
                    text = displayName,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = SoraFamily,
                    enableMarquee = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            val subTitle = remember(profile.serverAddress, profile.protocol) {
                when (profile.protocol) {
                    "v2rayNG" -> ServerCardDisplay.formatV2raySubtitle(profile.serverAddress)
                    "WireGuard" -> ServerCardDisplay.formatWireGuardSubtitle(profile.serverAddress)
                    else -> profile.serverAddress
                }
            }
            Text(
                text = subTitle,
                color = TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                fontFamily = SoraFamily
            )
        }
        Spacer(modifier = Modifier.width(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hasPingPill) {
                val pillShape = RoundedCornerShape(10.dp)
                val pillState = V2rayPingPillStateResolver.resolve(
                    pingMs = profile.ping,
                    isMeasuring = isExternalPinging
                )
                val pillInteractionSource = remember(profile.id) { MutableInteractionSource() }
                val isPillPressed by pillInteractionSource.collectIsPressedAsState()
                var tapAckCounter by remember(profile.id) { mutableIntStateOf(0) }
                var showTapAck by remember(profile.id) { mutableStateOf(false) }
                if (tapAckCounter > 0) {
                    LaunchedEffect(profile.id, tapAckCounter) {
                        showTapAck = true
                        kotlinx.coroutines.delay(180L)
                        showTapAck = false
                    }
                }
                val isHighlighted = isPillPressed || showTapAck
                val targetPillBg = if (isHighlighted) {
                    PrimaryCyan.copy(alpha = 0.16f)
                } else {
                    Color.Black.copy(alpha = 0.30f)
                }
                val targetPillBorder = if (isHighlighted) {
                    PrimaryCyan.copy(alpha = 0.65f)
                } else {
                    BorderGlass.copy(alpha = 0.18f)
                }
                val pillBgColor by animateColorAsState(
                    targetValue = targetPillBg,
                    animationSpec = tween(durationMillis = 120),
                    label = "ping_pill_bg"
                )
                val pillBorderColor by animateColorAsState(
                    targetValue = targetPillBorder,
                    animationSpec = tween(durationMillis = 120),
                    label = "ping_pill_border"
                )

                Box(
                    modifier = Modifier
                        .width(68.dp)
                        .height(32.dp)
                        .clip(pillShape)
                        .background(pillBgColor)
                        .border(1.dp, pillBorderColor, pillShape)
                        .semantics(mergeDescendants = true) {
                            contentDescription = pillState.contentDescription
                        }
                        .clickable(
                            interactionSource = pillInteractionSource,
                            indication = if (pillState.isClickable) LocalIndication.current else null,
                            role = if (pillState.isClickable) Role.Button else null
                        ) {
                            if (!pillState.isClickable) return@clickable
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            tapAckCounter += 1
                            onPingClick()
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = pillState.status == V2rayPingPillStatus.MEASURING,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(durationMillis = 110)) togetherWith
                                    fadeOut(animationSpec = tween(durationMillis = 80))
                        },
                        contentAlignment = Alignment.Center,
                        label = "ping_animation"
                    ) { loading ->
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = PrimaryCyan
                            )
                        } else {
                            val pColor = when (pillState.status) {
                                V2rayPingPillStatus.RETRY -> Color(0xFFFF5252)
                                V2rayPingPillStatus.UNTESTED -> Color(0xFF9E9E9E)
                                V2rayPingPillStatus.MEASURED,
                                V2rayPingPillStatus.MEASURING -> PrimaryCyan
                            }
                            Text(
                                text = pillState.label,
                                color = pColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            if (!useInlineEdit && onEdit != null) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> onEdit()
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot edit server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit",
                        tint = if (isControlLocked) Color.DarkGray else PrimaryCyan.copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SubscriptionBannerCard(meta: SubscriptionBannerMeta) {
    val hasTraffic = meta.usedStr != null || meta.totalStr != null || meta.remainingStr != null || meta.isUnlimitedTraffic
    val hasTime = !meta.timeDisplay.isNullOrBlank()
    val progressFraction = meta.usageFraction
    val progressColor = when {
        progressFraction == null -> PrimaryCyan
        progressFraction > 0.90f -> Color(0xFFFF6B6B)
        progressFraction >= 0.75f -> Color(0xFFFFB74D)
        else -> PrimaryCyan
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0F172A).copy(alpha = 0.85f))
            .border(1.dp, PrimaryCyan.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (hasTraffic && hasTime) Arrangement.SpaceBetween else Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (hasTraffic) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = if (hasTime) Modifier.weight(1f) else Modifier
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DataUsage,
                        contentDescription = null,
                        tint = PrimaryCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    val trafficAnnotated = buildAnnotatedString {
                        when {
                            meta.usedStr != null && meta.totalStr != null -> {
                                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) {
                                    append(meta.usedStr)
                                }
                                withStyle(SpanStyle(color = TextSecondary)) {
                                    append(" / ${meta.totalStr}")
                                }
                            }
                            meta.remainingStr != null -> {
                                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) {
                                    append(meta.remainingStr)
                                }
                                withStyle(SpanStyle(color = PrimaryCyan)) {
                                    append(" Left")
                                }
                            }
                            meta.isUnlimitedTraffic -> {
                                if (meta.usedStr != null) {
                                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) {
                                        append(meta.usedStr)
                                    }
                                    withStyle(SpanStyle(color = TextSecondary)) {
                                        append(" / ")
                                    }
                                }
                                withStyle(SpanStyle(color = PrimaryCyan, fontWeight = FontWeight.SemiBold)) {
                                    append("Unlimited")
                                }
                            }
                            meta.usedStr != null -> {
                                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) {
                                    append(meta.usedStr)
                                }
                            }
                        }
                    }
                    Text(
                        text = trafficAnnotated,
                        fontSize = 13.5.sp,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (hasTraffic && hasTime) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .width(1.dp)
                        .height(16.dp)
                        .background(Color.White.copy(alpha = 0.12f))
                )
            }

            if (hasTime) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = if (meta.isExpired) Color(0xFFFF6B6B) else PrimaryCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = meta.timeDisplay!!,
                        color = if (meta.isExpired) Color(0xFFFF6B6B) else Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (progressFraction != null) {
            Spacer(modifier = Modifier.height(10.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = progressColor,
                trackColor = Color.White.copy(alpha = 0.08f),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
        }
    }
}

@Composable
fun SpeedTrackerRow(
    rawSpeedFlow: StateFlow<Pair<Long, Long>>,
    connectionState: ConnectionState,
    rowHeight: Dp = 56.dp,
    horizontalGap: Dp = 16.dp
) {
    val rawSpeed by rawSpeedFlow.collectAsStateWithLifecycle()
    val isCompactRow = rowHeight < 50.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(horizontalGap)
    ) {
        SpeedItem(
            label = "DownLink",
            rawSpeed = rawSpeed.first,
            icon = Icons.Default.FileDownload,
            color = PrimaryCyan,
            connectionState = connectionState,
            isCompactRow = isCompactRow,
            modifier = Modifier
                .weight(1f)
                .height(rowHeight)
        )
        SpeedItem(
            label = "UpLink",
            rawSpeed = rawSpeed.second,
            icon = Icons.Default.FileUpload,
            color = PrimaryCyan,
            connectionState = connectionState,
            isCompactRow = isCompactRow,
            modifier = Modifier
                .weight(1f)
                .height(rowHeight)
        )
    }
}

@Composable
fun SpeedItem(
    label: String,
    rawSpeed: Long,
    icon: ImageVector,
    color: Color,
    connectionState: ConnectionState,
    isCompactRow: Boolean = false,
    modifier: Modifier
) {
    val rxTxBorderColor =
        if (connectionState == ConnectionState.CONNECTED) PrimaryCyan else BorderGlass

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceGlass)
            .border(1.dp, rxTxBorderColor, RoundedCornerShape(12.dp))
            .padding(
                vertical = if (isCompactRow) 2.dp else 4.dp,
                horizontal = if (isCompactRow) 8.dp else 10.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = if (isCompactRow) 10.sp else 11.sp,
            fontFamily = SoraFamily,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(if (isCompactRow) 1.dp else 3.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(if (isCompactRow) 12.dp else 14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            SpeedText(
                speedBytesLong = rawSpeed,
                tint = TextPrimary,
                fontSize = if (isCompactRow) 11.sp else 12.sp
            )
        }
    }
}

@Composable
fun SpeedText(
    speedBytesLong: Long,
    tint: Color,
    fontSize: TextUnit = 12.sp
) {
    val speedText = remember(speedBytesLong) { formatBytesToSpeed(speedBytesLong) }

    Text(
        text = speedText,
        color = tint,
        fontWeight = FontWeight.Bold,
        fontSize = fontSize,
        fontFamily = SoraFamily,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

private fun formatBytesToSpeed(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
    return String.format(
        java.util.Locale.US,
        "%.1f %s",
        bytes / Math.pow(1024.0, digitGroups.toDouble()),
        units[digitGroups]
    )
}

@Composable
fun ProtocolSelector(
    selectedProtocol: VpnProtocolDisplay,
    isEnabled: Boolean,
    rowHeight: Dp = 74.dp,
    onProtocolSelected: (VpnProtocolDisplay) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val iconSize = when {
        rowHeight < 60.dp -> 18.dp
        rowHeight < 66.dp -> 20.dp
        else -> 24.dp
    }
    val labelGap = when {
        rowHeight < 60.dp -> 3.dp
        rowHeight < 66.dp -> 4.dp
        else -> 6.dp
    }

    Row(
        modifier = Modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        VpnProtocolDisplay.entries.forEach { protocol ->
            val isSelected = protocol == selectedProtocol
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) PrimaryCyan else SurfaceGlass,
                label = "bgColor"
            )
            val iconColor by animateColorAsState(
                targetValue = if (isSelected) BackgroundDark else TextSecondary,
                label = "iconColor"
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) BackgroundDark else TextSecondary,
                label = "textColor"
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(rowHeight)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bgColor)
                    .border(
                        width = 1.dp,
                        color = if (isSelected) PrimaryCyan else BorderGlass,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .semantics { selected = isSelected }
                    .hybridTactileClickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onProtocolSelected(protocol)
                    }
                    .padding(horizontal = 4.dp)
            ) {
                Icon(
                    painter = painterResource(id = protocol.iconResId),
                    contentDescription = protocol.title,
                    tint = iconColor,
                    modifier = Modifier.size(iconSize)
                )
                Spacer(modifier = Modifier.height(labelGap))
                Text(
                    text = if (protocol.title == "OpenConnect") "AnyConnect" else protocol.title,
                    color = textColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddServerSheetContent(
    protocol: VpnProtocolDisplay,
    servers: List<VpnProfile>,
    editingProfile: VpnProfile? = null,
    onAdd: (String, String, String, String, String) -> Unit,
    onUpdate: (VpnProfile) -> Unit,
    onUpdateV2ray: ((VpnProfile, String) -> Unit)? = null,
    onDelete: ((VpnProfile) -> Unit)? = null,
    onClose: () -> Unit,
    onShowToast: (String) -> Unit,
    onImportWireGuardUri: ((android.net.Uri) -> Unit)? = null
) {
    val context = LocalContext.current
    val currentProtocol = editingProfile?.protocol?.let { pName ->
        VpnProtocolDisplay.entries.find { it.title == pName }
    } ?: protocol

    var showDeleteConfirmDialog by remember(editingProfile) { mutableStateOf(false) }

    var name by remember { mutableStateOf(editingProfile?.name ?: "") }
    var serverAddress by remember { mutableStateOf(editingProfile?.serverAddress ?: "") }
    var username by remember { mutableStateOf(editingProfile?.username ?: "") }
    var password by remember { mutableStateOf(editingProfile?.password ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }

    val editingWg = remember(editingProfile) {
        if (editingProfile != null && editingProfile.protocol == "WireGuard") {
            try {
                dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.fromConfig(editingProfile.serverAddress)
            } catch (_: Exception) { null }
        } else null
    }

    var wgName by remember(editingWg) { mutableStateOf(editingProfile?.name ?: editingWg?.remark ?: "") }
    var wgSecretKey by remember(editingWg) { mutableStateOf(editingWg?.secretKey ?: "") }
    val wgInterfacePublicKey = remember(wgSecretKey) { dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardKeyUtils.derivePublicKey(wgSecretKey.trim()) ?: "" }
    var showWgSecretKey by remember(editingWg) { mutableStateOf(false) }
    var wgSecretKeyHistory by remember(editingWg) { mutableStateOf<List<String>>(emptyList()) }
    var showRegenerateWgKeyDialog by remember(editingWg) { mutableStateOf(false) }
    var localSheetToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(localSheetToast) {
        if (localSheetToast != null) {
            kotlinx.coroutines.delay(2200L)
            localSheetToast = null
        }
    }
    var wgLocalAddress by remember(editingWg) { mutableStateOf(editingWg?.localAddresses?.joinToString(", ") ?: "") }
    var wgListenPort by remember(editingWg) { mutableStateOf(editingWg?.listenPort?.toString() ?: "") }
    var wgDns by remember(editingWg) { mutableStateOf(editingWg?.dns ?: "") }
    var wgMtu by remember(editingWg) { mutableStateOf(editingWg?.mtu?.toString() ?: "") }
    var wgPublicKey by remember(editingWg) { mutableStateOf(editingWg?.publicKey ?: "") }
    var wgPresharedKey by remember(editingWg) { mutableStateOf(editingWg?.preSharedKey ?: "") }
    var wgKeepAlive by remember(editingWg) { mutableStateOf(editingWg?.keepAlive?.takeIf { it > 0 }?.toString() ?: "") }
    var wgEndpoint by remember(editingWg) { mutableStateOf(if (editingWg != null) "${editingWg.endpointHost}:${editingWg.endpointPort}" else "") }
    var wgAllowedIps by remember(editingWg) { mutableStateOf(editingWg?.allowedIps?.joinToString(", ") ?: "") }
    var wgReserved by remember(editingWg) { mutableStateOf(editingWg?.reserved?.joinToString(",") ?: "") }
    var showPeerSection by remember(editingProfile) { mutableStateOf(editingProfile != null) }

    fun applyParsedWg(parsed: dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardParsedConfig, nameOverride: String? = null) {
        wgName = nameOverride?.takeIf { it.isNotBlank() } ?: parsed.remark
        wgSecretKey = parsed.secretKey
        wgLocalAddress = parsed.localAddresses.joinToString(", ")
        wgListenPort = parsed.listenPort?.toString() ?: ""
        wgDns = parsed.dns ?: ""
        wgMtu = parsed.mtu.toString()
        wgPublicKey = parsed.publicKey
        wgPresharedKey = parsed.preSharedKey ?: ""
        wgKeepAlive = if (parsed.keepAlive > 0) parsed.keepAlive.toString() else ""
        wgEndpoint = "${parsed.endpointHost}:${parsed.endpointPort}"
        wgAllowedIps = parsed.allowedIps.joinToString(", ")
        wgReserved = parsed.reserved?.joinToString(",") ?: ""
        showPeerSection = true
    }

    val barcodeScanner = remember {
        try {
            com.google.mlkit.vision.barcode.BarcodeScanning.getClient()
        } catch (_: Throwable) {
            null
        }
    }
    val galleryLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            val scanner = barcodeScanner ?: try {
                com.google.mlkit.vision.barcode.BarcodeScanning.getClient()
            } catch (_: Throwable) {
                null
            }
            if (scanner == null) {
                onShowToast("QR scanner is unavailable on this device")
                return@let
            }
            try {
                val image = com.google.mlkit.vision.common.InputImage.fromFilePath(context, it)
                scanner.process(image).addOnSuccessListener { barcodes ->
                    val raw = barcodes.firstOrNull()?.rawValue
                    if (!raw.isNullOrBlank()) {
                        if (currentProtocol == VpnProtocolDisplay.WireGuard) {
                            try {
                                val parsed = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.fromConfig(raw)
                                applyParsedWg(parsed)
                                onShowToast("WireGuard config loaded from QR!")
                            } catch (_: Exception) {
                                onShowToast("QR is not a valid WireGuard configuration")
                            }
                        } else {
                            serverAddress = raw
                        }
                    } else {
                        onShowToast("No QR code found in selected image")
                    }
                }.addOnFailureListener {
                    onShowToast("Failed to scan QR code from image")
                }
            } catch (e: Exception) {
                e.printStackTrace()
                onShowToast("Error reading image file")
            }
        }
    }

    val wgFileLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { fileUri ->
            try {
                var displayName: String? = null
                runCatching {
                    context.contentResolver.query(fileUri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) displayName = cursor.getString(idx)
                        }
                    }
                }
                if (displayName.isNullOrBlank()) {
                    displayName = fileUri.lastPathSegment ?: "wireguard.conf"
                }

                val inputStream = context.contentResolver.openInputStream(fileUri)
                if (inputStream == null) {
                    onShowToast("Unable to open selected file")
                    return@rememberLauncherForActivityResult
                }

                val buffered = java.io.BufferedInputStream(inputStream)
                buffered.mark(4)
                val header = ByteArray(4)
                val bytesRead = buffered.read(header)
                buffered.reset()

                val isZip = (bytesRead == 4 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() && header[2] == 0x03.toByte() && header[3] == 0x04.toByte())
                    || displayName.endsWith(".zip", ignoreCase = true)

                if (isZip) {
                    val zipEntries = mutableListOf<Pair<String, String>>()
                    val zipStream = java.util.zip.ZipInputStream(buffered)
                    var entry = zipStream.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val isDir = entry.isDirectory
                        val isMacMeta = name.contains("__MACOSX") || java.io.File(name).name.startsWith(".")
                        if (!isDir && !isMacMeta && (name.endsWith(".conf", ignoreCase = true) || name.endsWith(".txt", ignoreCase = true))) {
                            val baseName = java.io.File(name).name.substringBeforeLast('.')
                            val baos = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(4096)
                            var len: Int
                            var total = 0
                            while (zipStream.read(buffer).also { len = it } > 0) {
                                baos.write(buffer, 0, len)
                                total += len
                                if (total > 65536) break
                            }
                            val text = baos.toString("UTF-8").trim()
                            if (dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.isWireGuardConfig(text)) {
                                zipEntries.add(Pair(baseName, text))
                            }
                        }
                        zipStream.closeEntry()
                        entry = zipStream.nextEntry
                    }
                    zipStream.close()

                    if (zipEntries.isEmpty()) {
                        onShowToast("No WireGuard configs found in archive")
                    } else if (zipEntries.size == 1) {
                        val (baseName, text) = zipEntries.first()
                        val parsed = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.parseConf(text, defaultRemark = baseName)
                        applyParsedWg(parsed, nameOverride = baseName)
                        onShowToast("Config loaded from file!")
                    } else {
                        onImportWireGuardUri?.invoke(fileUri)
                        onClose()
                    }
                } else {
                    val baseFileName = displayName.substringBeforeLast('.')
                    val text = buffered.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                    if (dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.isWireGuardConfig(text)) {
                        val parsed = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.parse(text, defaultRemark = baseFileName)
                        applyParsedWg(parsed, nameOverride = baseFileName)
                        onShowToast("Config loaded from file!")
                    } else {
                        onShowToast("Selected file is not a valid WireGuard configuration")
                    }
                }
            } catch (e: Exception) {
                onShowToast(e.message ?: "Failed to read configuration file")
            }
        }
    }

    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current

    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Fixed Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 32.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(TextSecondary)
                    )
                }
                val displayTitle = if (currentProtocol.title == "OpenConnect") "AnyConnect" else currentProtocol.title
                Text(
                    text = if (editingProfile == null) "New $displayTitle Profile" else "Edit Profile",
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SoraFamily
                )
            }

            // Scrollable Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp)
            ) {

        when (currentProtocol) {
            VpnProtocolDisplay.OpenConnect -> {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = {
                        Text(
                            "Profile Name",
                            color = TextSecondary,
                            fontFamily = SoraFamily
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrimaryCyan,
                        unfocusedBorderColor = BorderGlass,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = serverAddress, onValueChange = { serverAddress = it },
                    label = {
                        Text(
                            "Server Address",
                            color = TextSecondary,
                            fontFamily = SoraFamily
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrimaryCyan,
                        unfocusedBorderColor = BorderGlass,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = username, onValueChange = { username = EmojiFilter.strip(it).replace(" ", "") },
                    label = {
                        Text(
                            "Username",
                            color = TextSecondary,
                            fontFamily = SoraFamily
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrimaryCyan,
                        unfocusedBorderColor = BorderGlass,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = EmojiFilter.strip(it).replace(" ", "") },
                    label = {
                        Text(
                            "Password",
                            color = TextSecondary,
                            fontFamily = SoraFamily
                        )
                    },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else AsteriskVisualTransformation,
                    trailingIcon = {
                        val image =
                            if (passwordVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = image,
                                contentDescription = null,
                                tint = TextSecondary
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrimaryCyan,
                        unfocusedBorderColor = BorderGlass,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
            }

            VpnProtocolDisplay.WireGuard -> {
                // Top: Import buttons row (matching V2rayNG)
                if (editingProfile == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { wgFileLauncher.launch("*/*") },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceGlass),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Config File",
                                tint = PrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            FitSingleLineText(
                                text = "Config File",
                                color = Color.White,
                                maxFontSize = 13.5.sp,
                                minFontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Button(
                            onClick = { galleryLauncher.launch("image/*") },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceGlass),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCode,
                                contentDescription = "QR Code",
                                tint = PrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            FitSingleLineText(
                                text = "QR Code",
                                color = Color.White,
                                maxFontSize = 13.5.sp,
                                minFontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // Interface Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SurfaceGlass)
                        .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Interface",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = SoraFamily
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = wgName,
                        onValueChange = { wgName = it },
                        label = { Text("Name", color = TextSecondary, fontFamily = SoraFamily) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryCyan,
                            unfocusedBorderColor = BorderGlass,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = wgSecretKey,
                        onValueChange = { wgSecretKey = it.trim() },
                        visualTransformation = if (showWgSecretKey) VisualTransformation.None else PasswordVisualTransformation(),
                        label = { Text("Private key", color = TextSecondary, fontFamily = SoraFamily) },
                        trailingIcon = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                IconButton(
                                    onClick = { showWgSecretKey = !showWgSecretKey }
                                ) {
                                    Icon(
                                        imageVector = if (showWgSecretKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showWgSecretKey) "Hide private key" else "Show private key",
                                        tint = PrimaryCyan
                                    )
                                }
                                IconButton(
                                    onClick = { showRegenerateWgKeyDialog = true }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Regenerate private key",
                                        tint = PrimaryCyan
                                    )
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryCyan,
                            unfocusedBorderColor = BorderGlass,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    if (wgSecretKeyHistory.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFFFA000).copy(alpha = 0.10f))
                                .border(1.dp, Color(0xFFFFA000).copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Key changed — update public key on server",
                                color = Color(0xFFFFD54F),
                                fontSize = 11.sp,
                                fontFamily = SoraFamily,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        val lastKey = wgSecretKeyHistory.last()
                                        wgSecretKeyHistory = wgSecretKeyHistory.dropLast(1)
                                        wgSecretKey = lastKey
                                        localSheetToast = "Previous private key restored"
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo",
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Undo",
                                    color = PrimaryCyan,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = SoraFamily
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = if (wgInterfacePublicKey.isNotEmpty()) wgInterfacePublicKey else "(generated)",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Public key", color = TextSecondary, fontFamily = SoraFamily) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (wgInterfacePublicKey.isNotEmpty()) {
                                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(wgInterfacePublicKey))
                                        localSheetToast = "Public key copied"
                                    }
                                },
                                enabled = wgInterfacePublicKey.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy public key",
                                    tint = if (wgInterfacePublicKey.isNotEmpty()) PrimaryCyan else TextSecondary.copy(alpha = 0.5f)
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryCyan,
                            unfocusedBorderColor = BorderGlass,
                            focusedTextColor = if (wgInterfacePublicKey.isNotEmpty()) TextPrimary else TextSecondary.copy(alpha = 0.7f),
                            unfocusedTextColor = if (wgInterfacePublicKey.isNotEmpty()) TextPrimary else TextSecondary.copy(alpha = 0.7f)
                        ),
                        textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = wgLocalAddress,
                            onValueChange = { wgLocalAddress = it },
                            label = {
                                Text(
                                    "Addresses",
                                    color = TextSecondary,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            placeholder = { Text("10.0.0.2/32", color = Color.Gray, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.weight(0.55f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = wgListenPort,
                            onValueChange = { wgListenPort = it.filter { ch -> ch.isDigit() } },
                            label = {
                                Text(
                                    "Listen port",
                                    color = TextSecondary,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            placeholder = {
                                Text(
                                    "(random)",
                                    color = Color.Gray,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.weight(0.45f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = wgDns,
                            onValueChange = { wgDns = it },
                            label = { Text("DNS servers", color = TextSecondary, fontFamily = SoraFamily) },
                            placeholder = { Text("1.1.1.1", color = Color.Gray, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.weight(0.6f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = wgMtu,
                            onValueChange = { wgMtu = it.filter { ch -> ch.isDigit() } },
                            label = { Text("MTU", color = TextSecondary, fontFamily = SoraFamily) },
                            placeholder = { Text("(auto)", color = Color.Gray, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.weight(0.4f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Middle: Add Peer button / Peer Card
                if (!showPeerSection) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceGlass)
                            .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                            .clickable { showPeerSection = true }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Add peer",
                            color = PrimaryCyan,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = SoraFamily
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(SurfaceGlass)
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Peer",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SoraFamily
                            )
                            IconButton(
                                onClick = {
                                    wgPublicKey = ""
                                    wgPresharedKey = ""
                                    wgKeepAlive = ""
                                    wgEndpoint = ""
                                    wgAllowedIps = ""
                                    showPeerSection = false
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete Peer",
                                    tint = TextSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wgPublicKey,
                            onValueChange = { wgPublicKey = it.trim() },
                            label = { Text("Public key", color = TextSecondary, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wgPresharedKey,
                            onValueChange = { wgPresharedKey = it.trim() },
                            label = { Text("Pre-shared key", color = TextSecondary, fontFamily = SoraFamily) },
                            placeholder = { Text("(optional)", color = Color.Gray, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wgKeepAlive,
                            onValueChange = { wgKeepAlive = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Persistent keepalive", color = TextSecondary, fontFamily = SoraFamily) },
                            placeholder = { Text("(optional, not recommended)", color = Color.Gray, fontFamily = SoraFamily) },
                            suffix = { Text("seconds", color = TextSecondary, fontSize = 12.sp, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wgEndpoint,
                            onValueChange = { wgEndpoint = it.trim() },
                            label = { Text("Endpoint", color = TextSecondary, fontFamily = SoraFamily) },
                            placeholder = { Text("host:51820", color = Color.Gray, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wgAllowedIps,
                            onValueChange = { wgAllowedIps = it },
                            label = { Text("Allowed IPs", color = TextSecondary, fontFamily = SoraFamily) },
                            placeholder = { Text("0.0.0.0/0", color = Color.Gray, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                }
            }

            VpnProtocolDisplay.V2rayNG -> {
                if (editingProfile != null) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Profile Name", color = TextSecondary, fontFamily = SoraFamily) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryCyan,
                            unfocusedBorderColor = BorderGlass,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                } else {
                    OutlinedTextField(
                        value = serverAddress, onValueChange = { serverAddress = it },
                        label = {
                            Text(
                                "Config String or Subscription Link",
                                color = TextSecondary,
                                fontFamily = SoraFamily
                            )
                        },
                        placeholder = {
                            Text(
                                "vmess://, vless://, http://...",
                                color = Color.Gray,
                                fontSize = 12.sp,
                                fontFamily = SoraFamily
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryCyan,
                            unfocusedBorderColor = BorderGlass,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        maxLines = 5
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = {
                                clipboardManager.getText()?.text?.let { serverAddress = it }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceGlass),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                androidx.compose.material.icons.Icons.Default.ContentPaste,
                                contentDescription = "Paste",
                                tint = PrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            FitSingleLineText(
                                text = "Clipboard",
                                color = Color.White,
                                maxFontSize = 13.5.sp,
                                minFontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Button(
                            onClick = { galleryLauncher.launch("image/*") },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceGlass),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                androidx.compose.material.icons.Icons.Default.QrCode,
                                contentDescription = "QR Code",
                                tint = PrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            FitSingleLineText(
                                text = "QR Code",
                                color = Color.White,
                                maxFontSize = 13.5.sp,
                                minFontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
            }
        }

        if (editingProfile != null && onDelete != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { showDeleteConfirmDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFF3B30).copy(alpha = 0.12f)
                ),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFFFF3B30).copy(alpha = 0.40f))
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Delete Server",
                    tint = Color(0xFFFF5252),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Delete Server",
                    color = Color(0xFFFF5252),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = SoraFamily
                )
            }
        }
            }

            // Sticky Footer
            HorizontalDivider(color = BorderGlass, thickness = 1.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMenu)
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                val isFormValid = when (currentProtocol) {
                    VpnProtocolDisplay.V2rayNG -> serverAddress.isNotBlank()
                    VpnProtocolDisplay.WireGuard -> {
                        val ep = wgEndpoint.trim()
                        val hasEndpoint = if (ep.isNotBlank()) {
                            val (h, p) = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.parseHostAndPort(ep) ?: Pair("", -1)
                            h.isNotBlank() && p in 1..65535
                        } else false
                        hasEndpoint && wgSecretKey.isNotBlank() && wgPublicKey.isNotBlank()
                    }
                    VpnProtocolDisplay.OpenConnect -> name.isNotBlank() && serverAddress.isNotBlank() && username.isNotBlank() && password.isNotBlank()
                }
                val hasChanges = editingProfile == null || (
                    if (currentProtocol == VpnProtocolDisplay.WireGuard) {
                        true
                    } else {
                        name != editingProfile.name ||
                        serverAddress != editingProfile.serverAddress ||
                        username != editingProfile.username ||
                        password != editingProfile.password ||
                        currentProtocol.title != editingProfile.protocol
                    }
                )
                val isButtonEnabled = isFormValid && hasChanges

                Button(
                    onClick = {
                        if (isButtonEnabled) {
                            if (currentProtocol == VpnProtocolDisplay.WireGuard) {
                                try {
                                    val (host, port) = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.parseHostAndPort(wgEndpoint.trim())
                                        ?: error("Invalid Endpoint. Expected host:port (e.g. 192.0.2.1:51820)")
                                    val addrs = wgLocalAddress.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("10.0.0.2/32") }
                                    val allowedIpsList = wgAllowedIps.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("0.0.0.0/0") }
                                    val parsed = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardParsedConfig(
                                        remark = wgName.trim().ifEmpty { "WireGuard Server" },
                                        secretKey = wgSecretKey.trim(),
                                        publicKey = wgPublicKey.trim(),
                                        preSharedKey = wgPresharedKey.trim().ifEmpty { null },
                                        endpointHost = host,
                                        endpointPort = port,
                                        localAddresses = addrs,
                                        listenPort = wgListenPort.trim().toIntOrNull(),
                                        dns = wgDns.trim().ifEmpty { null },
                                        mtu = wgMtu.trim().toIntOrNull()?.coerceIn(1280, 1500) ?: 1420,
                                        keepAlive = wgKeepAlive.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                                        allowedIps = allowedIpsList,
                                        reserved = wgReserved.trim().takeIf { it.isNotEmpty() }?.let { dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.parseReserved(it) }
                                    )
                                    parsed.requireValid()
                                    val canonicalUri = parsed.toUri()
                                    if (editingProfile == null) {
                                        val isDuplicate = servers.any { it.protocol == "WireGuard" && it.serverAddress == canonicalUri }
                                        if (isDuplicate) {
                                            onShowToast("This configuration already exists!")
                                            return@Button
                                        }
                                        onAdd(parsed.remark, canonicalUri, "single", "", "WireGuard")
                                    } else {
                                        onUpdate(
                                            editingProfile.copy(
                                                name = parsed.remark,
                                                serverAddress = canonicalUri,
                                                protocol = "WireGuard"
                                            )
                                        )
                                    }
                                    onClose()
                                } catch (e: Exception) {
                                    onShowToast(e.message ?: "Invalid WireGuard configuration")
                                }
                                return@Button
                            }

                            if (editingProfile == null) {
                                val isDuplicate = servers.any {
                                    when (currentProtocol) {
                                        VpnProtocolDisplay.OpenConnect -> it.protocol == "OpenConnect" && it.serverAddress == serverAddress
                                        VpnProtocolDisplay.V2rayNG -> {
                                            val input = serverAddress.trim()
                                            if (validSubscriptionUrl(input) != null) {
                                                it.belongsToSubscriptionGroup("sub:$input")
                                            } else {
                                                it.protocol == "v2rayNG" && it.serverAddress == serverAddress
                                            }
                                        }
                                        VpnProtocolDisplay.WireGuard -> false
                                    }
                                }
                                if (isDuplicate) {
                                    onShowToast("This configuration already exists!")
                                    return@Button
                                }
                                val finalPassword = EmojiFilter.strip(password)
                                onAdd(name, serverAddress, EmojiFilter.strip(username), finalPassword, currentProtocol.title)
                            } else {
                                val updatedProfile = editingProfile.copy(
                                    name = name,
                                    serverAddress = serverAddress,
                                    username = if (currentProtocol == VpnProtocolDisplay.OpenConnect) EmojiFilter.strip(username) else username,
                                    password = if (currentProtocol == VpnProtocolDisplay.OpenConnect) EmojiFilter.strip(password) else password,
                                    protocol = currentProtocol.title
                                )
                                if (currentProtocol == VpnProtocolDisplay.V2rayNG && onUpdateV2ray != null) {
                                    onUpdateV2ray(updatedProfile, editingProfile.serverAddress)
                                } else {
                                    onUpdate(updatedProfile)
                                }
                            }
                            onClose()
                        }
                    },
                    enabled = isButtonEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PrimaryCyan,
                        disabledContainerColor = SurfaceGlass
                    ),
                    shape = RoundedCornerShape(16.dp),
                    // Retain the glass border and dim text when disabled
                    border = if (isButtonEnabled) null else androidx.compose.foundation.BorderStroke(
                        1.dp,
                        BorderGlass
                    )
                ) {
                    Text(
                        text = if (editingProfile == null) "Add" else "Apply",
                        color = if (isButtonEnabled) BackgroundDark else TextSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SoraFamily
                    )
                }
            }
        }

        CustomGlassToast(
            message = localSheetToast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 84.dp)
        )
    }

    if (showRegenerateWgKeyDialog) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showRegenerateWgKeyDialog = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(SurfaceMenu)
                            .border(1.dp, BorderGlass, RoundedCornerShape(24.dp))
                            .padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = "Generate New Private Key?",
                                color = TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Generating a new private key changes your derived public key. You must register the new public key on your WireGuard server, otherwise the VPN connection will not work.",
                                color = TextSecondary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontFamily = SoraFamily
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                Button(
                                    onClick = { showRegenerateWgKeyDialog = false },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, BorderGlass),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = TextSecondary,
                                        fontFamily = SoraFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = {
                                        if (wgSecretKey.isNotBlank()) {
                                            wgSecretKeyHistory = wgSecretKeyHistory + wgSecretKey
                                        }
                                        wgSecretKey = dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardKeyUtils.generatePrivateKey()
                                        showRegenerateWgKeyDialog = false
                                        localSheetToast = "New key generated — copy public key to server"
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryCyan),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        text = "Generate",
                                        color = BackgroundDark,
                                        fontFamily = SoraFamily,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog && editingProfile != null && onDelete != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(SurfaceMenu)
                            .border(1.dp, BorderGlass, RoundedCornerShape(24.dp))
                            .padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = "Delete Server?",
                                color = TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Are you sure you want to delete \"${editingProfile.name.ifBlank { "this server" }}\"? This action cannot be undone.",
                                color = TextSecondary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontFamily = SoraFamily
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                Button(
                                    onClick = { showDeleteConfirmDialog = false },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                    border = BorderStroke(1.dp, BorderGlass),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = TextSecondary,
                                        fontFamily = SoraFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = {
                                        showDeleteConfirmDialog = false
                                        onDelete(editingProfile)
                                        onClose()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        text = "Delete",
                                        color = Color.White,
                                        fontFamily = SoraFamily,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShimmerText(text: String, baseColor: Color, shimmerColor: Color, fontSize: TextUnit = 18.sp) {
    val reducedMotion = rememberReducedMotionEnabled()
    if (reducedMotion) {
        Text(
            text = text,
            color = shimmerColor,
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            fontFamily = SoraFamily,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        return
    }

    // Sweep once on entry, then keep the progress label legible until the state changes.
    val progressState = remember(text) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(progressState) { progressState.animateTo(1f, tween(1250, easing = LinearEasing)) }
    // Non-observable holder avoids triggering recomposition on layout while letting draw phase paint.
    val layoutResultHolder = remember { arrayOfNulls<TextLayoutResult>(1) }

    Text(
        text = text,
        color = baseColor,
        fontSize = fontSize,
        fontWeight = FontWeight.Black,
        fontFamily = SoraFamily,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layoutResultHolder[0] = it },
        modifier = Modifier.drawWithCache {
            val bandWidth = (size.width * 0.65f).coerceAtLeast(120f)
            val gradient = android.graphics.LinearGradient(
                0f,
                0f,
                bandWidth,
                bandWidth * 0.25f,
                intArrayOf(baseColor.toArgb(), shimmerColor.toArgb(), baseColor.toArgb()),
                floatArrayOf(0f, 0.5f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            val matrix = android.graphics.Matrix()
            val shaderBrush = object : ShaderBrush() {
                override fun createShader(size: androidx.compose.ui.geometry.Size): android.graphics.Shader = gradient
            }
            onDrawWithContent {
                val layoutResult = layoutResultHolder[0]
                if (layoutResult != null && progressState.value < 1f) {
                    val progress = progressState.value
                    val travelStart = -bandWidth
                    val travelEnd = size.width + bandWidth * 0.4f
                    val dx = travelStart + (travelEnd - travelStart) * progress
                    matrix.setTranslate(dx, 0f)
                    gradient.setLocalMatrix(matrix)
                    drawIntoCanvas { canvas ->
                        layoutResult.multiParagraph.paint(
                            canvas = canvas,
                            brush = shaderBrush
                        )
                    }
                } else {
                    drawContent()
                }
            }
        }
    )
}

internal fun dashboardFlagCode(networkInfo: NetworkInfo, loading: Boolean, waiting: Boolean): String? {
    if (loading || waiting) return null
    return NetworkInfoFlagResolver.resolveFlagCode(networkInfo).takeUnless { it == "un" }
}

private data class NetworkInfoIpRowState(
    val isConnected: Boolean,
    val ipState: IpPresentationState,
    val ipVisible: Boolean
)

private data class NetworkInfoLocationRowState(
    val isLoading: Boolean,
    val location: String
)

@Composable
private fun NetworkInfoIpRow(
    rowState: NetworkInfoIpRowState,
    textShadow: TextStyle,
    dotAlphas: List<State<Float>>?,
    onToggleVisibility: () -> Unit
) {
    val ipState = rowState.ipState
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (rowState.isConnected) "Virtual IP: " else "Public IP: ",
            color = TextSecondary,
            fontSize = 14.sp,
            maxLines = 1,
            softWrap = false,
            style = textShadow
        )
        if (ipState.kind == IpDisplayKind.DETECTING) {
            DetectingLabel(textStyle = textShadow, alphaStates = dotAlphas)
        } else {
            val displayIp = ipState.displayText
            val ipFontSize = when {
                displayIp.length > 32 -> 10.sp
                displayIp.length > 24 -> 11.sp
                displayIp.length > 18 -> 12.sp
                else -> 14.sp
            }
            Text(
                text = displayIp,
                color = if (ipState.kind == IpDisplayKind.UNCERTAIN) Color(0xFFFBBF24) else Color.White,
                fontSize = ipFontSize,
                fontWeight = FontWeight.Bold,
                style = textShadow.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics {
                        contentDescription = ipState.contentDescription
                    }
            )
            if (ipState.canToggleVisibility) {
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .hybridTactileClickable(onClick = onToggleVisibility),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (rowState.ipVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = if (rowState.ipVisible) "Hide IP address" else "Show IP address",
                        tint = PrimaryCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NetworkInfoLocationRow(
    rowState: NetworkInfoLocationRowState,
    textShadow: TextStyle,
    dotAlphas: List<State<Float>>?,
    onMoreClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Location: ",
            color = TextSecondary,
            fontSize = 14.sp,
            maxLines = 1,
            softWrap = false,
            style = textShadow
        )
        if (rowState.isLoading) {
            DetectingLabel(textStyle = textShadow, alphaStates = dotAlphas)
        } else {
            Text(
                text = rowState.location,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                style = textShadow,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .hybridTactileClickable(onClick = onMoreClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Outlined.Info,
                    contentDescription = "Location information",
                    tint = PrimaryCyan,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
fun NetworkInfoCard(
    modifier: Modifier = Modifier,
    networkInfo: NetworkInfo,
    ipv4Observation: RouteScopedIpv4Observation? = null,
    connectionState: ConnectionState,
    isWaitingForNetwork: Boolean = false,
    killSwitchPulse: State<Float>? = null,
    onMoreClick: () -> Unit,
    onRetryClick: () -> Unit,
    isCompact: Boolean = false,
    dashboardVisible: Boolean = true
) {
    // Reset public visibility with the route. Retain a virtual IP mask across reconnects.
    var publicVisible by remember(connectionState, networkInfo, ipv4Observation?.routeKey) { mutableStateOf(false) }
    var virtualVisible by rememberSaveable { mutableStateOf(true) }
    val ipVisible = if (connectionState == ConnectionState.CONNECTED) virtualVisible else publicVisible

    val isTransitioning = connectionState.isConnectingState || ConnectionLockGuard.isDisconnectingAnimationActive(connectionState)
    val isConnected = connectionState == ConnectionState.CONNECTED
    val isKillSwitchWaiting = isConnected && isWaitingForNetwork
    val motionEnabled = rememberDashboardNetworkMotionEnabled(dashboardVisible)
    val cardBorderColor by animateColorAsState(
        targetValue = if (isKillSwitchWaiting) Color(0xFFFBBF24).copy(alpha = 0.55f) else BorderGlass,
        animationSpec = tween(260),
        label = "networkCardBorder"
    )
    val killSwitchScrimAlphaState = animateFloatAsState(
        targetValue = if (isKillSwitchWaiting) 0.52f else 0f,
        animationSpec = HybridMotion.colorSpec(reducedMotion = !motionEnabled),
        label = "networkCardKillSwitchScrim"
    )
    val isActivelyDetecting = networkInfo.ipConfidence == IpConfidence.DETECTING ||
        networkInfo.ip == "Detecting..." ||
        networkInfo.location == "Detecting..."
    val showLoading = isTransitioning || isActivelyDetecting
    val dotAlphas = rememberDetectingDotAlphas(showLoading && motionEnabled)
    val ipState = remember(networkInfo, ipVisible, showLoading, ipv4Observation) {
        NetworkInfoIpPresentationResolver.resolve(
            networkInfo = networkInfo,
            isIpVisible = ipVisible,
            isLoading = showLoading,
            ipv4Observation = ipv4Observation
        )
    }
    val isUncertainIp = ipState.kind == IpDisplayKind.UNCERTAIN
    val requestedHeroFlagCode = remember(networkInfo, showLoading, isKillSwitchWaiting) {
        dashboardFlagCode(networkInfo, showLoading, isKillSwitchWaiting)
    }
    val loadedHeroFlag = rememberFlagBitmap(
        rawCode = requestedHeroFlagCode,
        tier = FlagRenderTier.HERO
    )
    val displayedHeroFlag = if (
        !showLoading &&
        requestedHeroFlagCode != null &&
        loadedHeroFlag?.normalizedCode == requestedHeroFlagCode
    ) {
        loadedHeroFlag.bitmap
    } else {
        null
    }

    val textShadow = NetworkCardTextShadowStyle
    val heroCardShape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(heroCardShape)
            .background(SurfaceDark)
            .border(1.dp, cardBorderColor, heroCardShape)
    ) {
        if (motionEnabled) {
            AnimatedContent(
                targetState = displayedHeroFlag,
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
                label = "flag_crossfade",
                modifier = Modifier.matchParentSize()
            ) { flagBitmap ->
                if (flagBitmap != null) {
                    Image(
                        bitmap = flagBitmap,
                        contentDescription = "Flag Background",
                        contentScale = ContentScale.Crop,
                        alpha = 0.9f,
                        colorFilter = FlagContrastColorFilter,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.matchParentSize()
                    )
                } else {
                    Box(modifier = Modifier.matchParentSize().background(SurfaceDark))
                }
            }
        } else if (displayedHeroFlag != null) {
            Image(
                bitmap = displayedHeroFlag,
                contentDescription = "Flag Background",
                contentScale = ContentScale.Crop,
                alpha = 0.9f,
                colorFilter = FlagContrastColorFilter,
                filterQuality = FilterQuality.High,
                modifier = Modifier.matchParentSize()
            )
        } else {
            Box(modifier = Modifier.matchParentSize().background(SurfaceDark))
        }

        // Single cached overlay draw pass for readability gradient + conditional Kill-Switch scrim.
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val readabilityBrush = Brush.verticalGradient(
                        0.0f to SurfaceDark.copy(alpha = 0.8f),
                        0.35f to Color.Transparent,
                        0.65f to Color.Transparent,
                        1.0f to SurfaceDark.copy(alpha = 0.9f)
                    )
                    onDrawBehind {
                        drawRect(brush = readabilityBrush)
                        val scrimAlpha = killSwitchScrimAlphaState.value
                        if (scrimAlpha > 0.005f) {
                            drawRect(color = SurfaceDark.copy(alpha = scrimAlpha))
                        }
                    }
                }
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(if (isCompact) 14.dp else 20.dp)
        ) {
            // Retry / spinner at TopEnd — computed first so IP row can reserve space.
            val hasError = networkInfo.ip.equals("Error", ignoreCase = true) ||
                networkInfo.location == "Failed to fetch IP" ||
                networkInfo.location.contains("Error", ignoreCase = true)
            val isExitUnavailable = networkInfo.ip.equals("Unavailable", ignoreCase = true) ||
                networkInfo.ip.equals("Unknown", ignoreCase = true) ||
                networkInfo.ip == "0.0.0.0" ||
                networkInfo.ip == "127.0.0.1" ||
                networkInfo.ip.isBlank() ||
                networkInfo.location.equals("Unavailable", ignoreCase = true) ||
                networkInfo.location == "VPN exit unavailable" ||
                networkInfo.location.contains("VPN exit unavailable", ignoreCase = true)
            val isUnavailableOrError = hasError || isExitUnavailable || isUncertainIp
            val showRetryIcon = isUnavailableOrError && !showLoading
            val showSpinner = showLoading && isActivelyDetecting && !isKillSwitchWaiting && motionEnabled

            // Reserve 44dp at end when 36dp retry button / spinner is visible so IP row never overlaps it.
            val ipRowEndPadding = if (showRetryIcon || showSpinner) 44.dp else 0.dp
            val ipRowState = remember(isConnected, ipState, ipVisible) {
                NetworkInfoIpRowState(
                    isConnected = isConnected,
                    ipState = ipState,
                    ipVisible = ipVisible && ipState.canToggleVisibility
                )
            }
            val locationRowState = remember(showLoading, networkInfo.location) {
                NetworkInfoLocationRowState(
                    isLoading = showLoading,
                    location = if (showLoading) "" else networkInfo.location
                )
            }
            val onToggleIpVisibility = remember(isConnected) {
                {
                    if (isConnected) virtualVisible = !virtualVisible
                    else publicVisible = !publicVisible
                }
            }

            // Replace sensitive text and TalkBack semantics in the same composition.
            val ipRowModifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(end = ipRowEndPadding)
            if (motionEnabled) {
                AnimatedContent(
                    targetState = ipRowState,
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
                    contentAlignment = Alignment.CenterStart,
                    label = "ip_crossfade",
                    modifier = ipRowModifier
                ) { state ->
                    NetworkInfoIpRow(
                        rowState = state,
                        textShadow = textShadow,
                        dotAlphas = dotAlphas,
                        onToggleVisibility = onToggleIpVisibility
                    )
                }
            } else {
                Box(
                    modifier = ipRowModifier,
                    contentAlignment = Alignment.CenterStart
                ) {
                    NetworkInfoIpRow(
                        rowState = ipRowState,
                        textShadow = textShadow,
                        dotAlphas = dotAlphas,
                        onToggleVisibility = onToggleIpVisibility
                    )
                }
            }

            val locationRowModifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
            if (motionEnabled) {
                AnimatedContent(
                    targetState = locationRowState,
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
                    contentAlignment = Alignment.CenterStart,
                    label = "location_crossfade",
                    modifier = locationRowModifier
                ) { state ->
                    NetworkInfoLocationRow(
                        rowState = state,
                        textShadow = textShadow,
                        dotAlphas = dotAlphas,
                        onMoreClick = onMoreClick
                    )
                }
            } else {
                Box(
                    modifier = locationRowModifier,
                    contentAlignment = Alignment.CenterStart
                ) {
                    NetworkInfoLocationRow(
                        rowState = locationRowState,
                        textShadow = textShadow,
                        dotAlphas = dotAlphas,
                        onMoreClick = onMoreClick
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isKillSwitchWaiting,
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                val pillShape = RoundedCornerShape(999.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(pillShape)
                        .background(Color(0xFF1F1606).copy(alpha = 0.88f))
                        .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.45f), pillShape)
                        .padding(
                            horizontal = if (isCompact) 10.dp else 12.dp,
                            vertical = if (isCompact) 5.dp else 7.dp
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .then(
                                if (killSwitchPulse != null) {
                                    Modifier.graphicsLayer { alpha = 0.35f + 0.65f * killSwitchPulse.value }
                                } else {
                                    Modifier
                                }
                            )
                            .clip(CircleShape)
                            .background(Color(0xFFFBBF24))
                    )
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isCompact) "Kill-Switch • Waiting for network" else "Kill-Switch Active • Waiting for network",
                        color = Color(0xFFFDE68A),
                        fontSize = if (isCompact) 11.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = SoraFamily,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Top Right: Retry / Spinner
            if (showRetryIcon) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(1.dp, PrimaryCyan.copy(alpha = 0.35f), CircleShape)
                            .bounceClick { onRetryClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Retry Fetch IP",
                            tint = PrimaryCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
            } else if (showSpinner) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = PrimaryCyan,
                        strokeWidth = 2.dp
                    )
                }
            }
        }
    }
}

@Composable
fun RoutingSelectorButton(
    modifier: Modifier = Modifier,
    summary: DashboardRoutingSummary = DashboardRoutingSummary(
        profileName = null,
        suffixText = "All apps use VPN",
        fullText = "All apps use VPN"
    ),
    isEnabled: Boolean,
    rowHeight: Dp = 64.dp,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(16.dp)
    val fontSize = when {
        rowHeight < 50.dp -> if (summary.fullText.length > 26) 11.5.sp else 13.sp
        summary.fullText.length > 26 -> 12.5.sp
        else -> 14.sp
    }
    TactileSurface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight)
            .semantics {
                contentDescription = "Split Tunneling: ${summary.fullText}"
            },
        shape = shape,
        color = SurfaceGlass,
        border = BorderStroke(1.dp, BorderGlass)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Split Tunneling",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(
                    modifier = Modifier.height(
                        if (rowHeight < 50.dp) 1.dp else if (rowHeight < 56.dp) 2.dp else 4.dp
                    )
                )
                val profileName = summary.profileName
                val suffixText = summary.suffixText
                if (!profileName.isNullOrEmpty() && !suffixText.isNullOrEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = profileName,
                            color = PrimaryCyan,
                            fontSize = fontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontFamily = SoraFamily,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = suffixText,
                            color = PrimaryCyan,
                            fontSize = fontSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontFamily = SoraFamily
                        )
                    }
                } else {
                    Text(
                        text = summary.fullText,
                        color = PrimaryCyan,
                        fontSize = fontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = SoraFamily
                    )
                }
            }
            Icon(
                imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.AltRoute,
                contentDescription = null,
                tint = PrimaryCyan,
                modifier = Modifier.size(
                    if (rowHeight < 50.dp) 20.dp else if (rowHeight < 56.dp) 22.dp else 24.dp
                )
            )
        }
    }
}

@Composable
fun TopHeader(
    onStopVpn: () -> Unit,
    connectionState: ConnectionState,
    hasActiveProfile: Boolean,
    onLiveLogClick: () -> Unit,
    onOpenDrawer: () -> Unit,
    barHeight: Dp = 64.dp,
    topPadding: Dp = 8.dp,
    horizontalGap: Dp = 16.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding),
        horizontalArrangement = Arrangement.spacedBy(horizontalGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Hamburger Menu Box
        TactileSurface(
            onClick = onOpenDrawer,
            shape = RoundedCornerShape(16.dp),
            color = SurfaceGlass,
            border = BorderStroke(1.dp, BorderGlass),
            modifier = Modifier.size(barHeight)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Default.Menu,
                    contentDescription = "Menu",
                    tint = PrimaryCyan,
                    modifier = Modifier.size(
                        when {
                            barHeight < 48.dp -> 22.dp
                            barHeight < 54.dp -> 26.dp
                            else -> 30.dp
                        }
                    )
                )
            }
        }

        // Live Log Box
        Row(
            modifier = Modifier
                .weight(1f)
                .height(barHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceGlass)
                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                .clickable { onLiveLogClick() }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Live Log",
                    color = PrimaryCyan,
                    fontSize = if (barHeight < 50.dp) 14.5.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            LiveLogStatusDot(connectionState = connectionState)
        }
    }
}

@Composable
private fun LiveLogStatusDot(connectionState: ConnectionState) {
    val dotColor = when (connectionState) {
        ConnectionState.CONNECTING, ConnectionState.RECONNECTING, ConnectionState.CONNECTED -> PrimaryCyan
        ConnectionState.DISCONNECTING, ConnectionState.ERROR, ConnectionState.CANCELING -> Color(0xFFFF5252)
        else -> Color.White
    }
    val isConnecting =
        connectionState == ConnectionState.CONNECTING || connectionState == ConnectionState.RECONNECTING
    val isTransient = isConnecting ||
        connectionState == ConnectionState.DISCONNECTING ||
        connectionState == ConnectionState.CANCELING

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(24.dp)) {
        if (isTransient) {
            val infiniteTransition = rememberInfiniteTransition(label = "pulse")
            val pulseAlpha = infiniteTransition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(if (isConnecting) 600 else 1000),
                    RepeatMode.Reverse
                ),
                label = "pulse_alpha"
            )
            if (isConnecting) {
                val haloScale = infiniteTransition.animateFloat(
                    initialValue = 1f,
                    targetValue = 3f,
                    animationSpec = infiniteRepeatable(tween(800), RepeatMode.Restart),
                    label = "halo_scale"
                )
                val haloAlpha = infiniteTransition.animateFloat(
                    initialValue = 0.6f,
                    targetValue = 0f,
                    animationSpec = infiniteRepeatable(tween(800), RepeatMode.Restart),
                    label = "halo_alpha"
                )
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .graphicsLayer {
                            val s = haloScale.value
                            scaleX = s
                            scaleY = s
                            alpha = haloAlpha.value
                        }
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer { alpha = pulseAlpha.value }
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(1.dp, dotColor.copy(alpha = 0.5f), CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(1.dp, dotColor.copy(alpha = 0.5f), CircleShape)
            )
        }
    }
}

@Composable
fun CustomGlassToast(message: String?, modifier: Modifier = Modifier) {
    androidx.compose.animation.AnimatedVisibility(
        visible = message != null,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically(
            initialOffsetY = { it }),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically(
            targetOffsetY = { it }),
        modifier = modifier
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 32.dp, start = 24.dp, end = 24.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF020B14).copy(alpha = 0.95f))
                .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = message ?: "",
                color = Color.White,
                fontSize = 13.sp,
                fontFamily = SoraFamily,
                lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ServerListFullScreen(
    protocol: String,
    servers: List<VpnProfile>,
    activeProfile: VpnProfile?,
    connectionState: ConnectionState,
    onSelect: (Int) -> Unit,
    onDelete: (VpnProfile) -> Unit,
    onDeleteSubGroup: (String) -> Unit,
    onSaveSubscriptionEdits: (String, String?, List<String>?) -> Unit,
    onUseOriginalSubLink: (String) -> Unit = {},
    onTestSinglePing: (VpnProfile) -> Unit,
    onTestAllV2rayPing: (String) -> Unit,
    onRetestFailedV2rayPing: () -> Unit = {},
    singleLinksCleanupDialog: SingleLinksCleanupDialogState? = null,
    isSingleLinksCleanupRunning: Boolean = false,
    onRequestDeleteFailedSingleLinks: () -> Unit = {},
    onConfirmDeleteFailedSingleLinks: (Long) -> Unit = {},
    onDismissDeleteFailedSingleLinks: () -> Unit = {},
    onSortV2ray: (String) -> Unit,
    onUpdateSub: (String) -> Unit,
    isSubscriptionUpdating: Boolean = false,
    v2rayPingTabs: Set<String> = emptySet(),
    v2rayPingingProfileIds: Set<Int> = emptySet(),
    v2rayTabOrder: List<String> = emptyList(),
    v2raySelectedTab: String = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
    subscriptionHeaderMetas: Map<String, SubscriptionHeaderMeta> = emptyMap(),
    singleLinksPingProgress: PingProgress? = null,
    onStopSingleLinksPing: () -> Unit = {},
    onSelectV2rayTab: (String) -> Unit = {},
    onEdit: (VpnProfile) -> Unit,
    onNavigateBack: () -> Unit,
    toastMessage: String? = null,
    onShowToast: (String) -> Unit = {},
    onShowDisconnectWarning: (String) -> Unit = {},
    subscriptionToastFlow: kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.emptyFlow()
) {
    // Local toast scoped to THIS server-list screen. Subscription-update and
    // other messages surface here and self-clear, instead of relying on the
    // shared dashboardToastMessage which leaks into other methods' lists.
    var localToast by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(localToast) {
        if (localToast != null) {
            kotlinx.coroutines.delay(4000)
            localToast = null
        }
    }

    // Subscription-update results arrive on their own flow so they only render
    // here — never in the shared toast that other methods' lists also show.
    androidx.compose.runtime.LaunchedEffect(subscriptionToastFlow) {
        subscriptionToastFlow.collect {
            localToast = it
        }
    }

    val v2rayServers = androidx.compose.runtime.remember(servers) { servers.filter { it.protocol == "v2rayNG" } }
    val singleLinks = androidx.compose.runtime.remember(v2rayServers) { v2rayServers.filter { !it.username.startsWith("sub:") } }
    val subGroups = androidx.compose.runtime.remember(v2rayServers) { v2rayServers.filter { it.username.startsWith("sub:") }.groupBy { it.username } }
    val subKeys = androidx.compose.runtime.remember(subGroups) { subGroups.keys.toList() }

    val tabOrder = androidx.compose.runtime.remember(v2rayTabOrder, subKeys) {
        V2rayTabOrderResolver.resolveOrderedTabs(v2rayTabOrder, subKeys)
    }
    val sortedTabs = tabOrder

    var editingSubscription by remember { mutableStateOf<SubscriptionManagementTarget?>(null) }

    val selectedTab = androidx.compose.runtime.remember(v2raySelectedTab, tabOrder) {
        V2rayTabOrderResolver.resolveEffectiveSelectedTab(v2raySelectedTab, tabOrder)
    }
    val controlLockOutcome = ConnectionLockGuard.evaluateControlTap(connectionState)
    val isControlLocked = controlLockOutcome != LockActionOutcome.ALLOW

    val isDeleteFailedBlocked = androidx.compose.runtime.remember(
        isSingleLinksCleanupRunning,
        connectionState,
        v2rayServers,
        v2rayPingingProfileIds
    ) {
        isSingleLinksCleanupRunning ||
            ConnectionLockGuard.evaluateControlTap(connectionState) != LockActionOutcome.ALLOW ||
            v2rayServers.any { V2rayPingTargetPolicy.isSingleLinksProfile(it) && it.id in v2rayPingingProfileIds }
    }

    val menuState = androidx.compose.runtime.remember(selectedTab, v2rayPingTabs, isDeleteFailedBlocked) {
        V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = selectedTab,
            activePingTabs = v2rayPingTabs,
            isDeleteFailedBlocked = isDeleteFailedBlocked
        )
    }

    val displayServers = if (protocol == "v2rayNG") {
        if (selectedTab == "SingleLinks") singleLinks else subGroups[selectedTab] ?: emptyList()
    } else {
        servers
    }

    val visibleServers = displayServers
    val activeSubBannerMeta = androidx.compose.runtime.remember(
        protocol,
        selectedTab,
        displayServers,
        subGroups,
        subscriptionHeaderMetas
    ) {
        if (protocol == "v2rayNG" && selectedTab != V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
            val subUrlKey = resolveSubscriptionEndpoint(selectedTab, subGroups[selectedTab].orEmpty()).verified?.metadataKey
            InfoRemarkClassifier.resolveSubscriptionBannerMeta(
                headerMeta = subUrlKey?.let(subscriptionHeaderMetas::get),
                profileNames = displayServers.map { it.name }
            )
        } else {
            null
        }
    }

    val accentColor = PrimaryCyan
    val onShowLocalToast = remember { { msg: String -> localToast = msg } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundDark)
    ) {
        // Subtle ambient top radial glow matching SettingsFullScreenScaffold
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp)
                .align(Alignment.TopCenter)
                .drawWithCache {
                    val center = Offset(size.width / 2f, 0f)
                    val radius = size.width * 0.85f
                    val brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.09f),
                            accentColor.copy(alpha = 0.03f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = radius
                    )
                    onDrawBehind {
                        drawCircle(
                            brush = brush,
                            radius = radius,
                            center = center
                        )
                    }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            // Modern Glass Top Header Bar
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Circular glass back button (40dp)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                            .clickable(onClick = onNavigateBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    val titleText = when (protocol) {
                        "v2rayNG" -> "v2rayNG Servers"
                        "WireGuard" -> "WireGuard Servers"
                        else -> "AnyConnect Servers"
                    }
                    val subtitleText = when (protocol) {
                        "v2rayNG" -> {
                            val activeTabName = if (selectedTab == "SingleLinks") "SingleLinks"
                                else subGroups[selectedTab]?.firstOrNull()?.subName?.takeIf { it.isNotBlank() } ?: "SubLink ${subKeys.indexOf(selectedTab).coerceAtLeast(0) + 1}"
                            val serverCount = displayServers.size
                            val s = if (serverCount == 1) "server" else "servers"
                            "$serverCount $s in $activeTabName"
                        }
                        else -> {
                            val serverCount = servers.size
                            val s = if (serverCount == 1) "server" else "servers"
                            "$serverCount $s available"
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = titleText,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SoraFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitleText,
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontFamily = SoraFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (protocol == "v2rayNG") {
                        Spacer(modifier = Modifier.width(8.dp))
                        var showV2rayMenu by androidx.compose.runtime.remember { mutableStateOf(false) }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (menuState.showStopPingAction) {
                                Box(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFFFF4D6D).copy(alpha = 0.15f))
                                        .border(1.dp, Color(0xFFFF4D6D).copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                        .clickable { onStopSingleLinksPing() }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = androidx.compose.material.icons.Icons.Default.Stop,
                                            contentDescription = "Stop",
                                            tint = Color(0xFFFF4D6D),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Stop",
                                            color = Color(0xFFFF4D6D),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = SoraFamily
                                        )
                                    }
                                }
                            }

                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                                        .clickable { showV2rayMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = androidx.compose.material.icons.Icons.Default.MoreVert,
                                        contentDescription = "Options",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                androidx.compose.material3.DropdownMenu(
                                    expanded = showV2rayMenu,
                                    onDismissRequest = { showV2rayMenu = false },
                                    shape = RoundedCornerShape(12.dp),
                                    containerColor = Color(0xFF0F172A),
                                    tonalElevation = 0.dp,
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
                                ) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        // Every action captures the currently-selected tab at tap time
                                        // so a mid-operation tab switch can't redirect it elsewhere.
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("Sorting by test results", color = Color.White, fontFamily = SoraFamily) },
                                            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Sort, contentDescription = null, tint = Color.White) },
                                            onClick = { val tab = selectedTab; showV2rayMenu = false; onSortV2ray(tab) }
                                        )
                                        if (menuState.showStopPingAction) {
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Stop ping test", color = Color(0xFFFF6B6B), fontFamily = SoraFamily) },
                                                leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Stop, contentDescription = null, tint = Color(0xFFFF6B6B)) },
                                                onClick = { showV2rayMenu = false; onStopSingleLinksPing() }
                                            )
                                        } else {
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Test Real delay config", color = Color.White, fontFamily = SoraFamily) },
                                                leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Speed, contentDescription = null, tint = Color.White) },
                                                onClick = { val tab = selectedTab; showV2rayMenu = false; onTestAllV2rayPing(tab) }
                                            )
                                            if (menuState.showRetestFailedAction) {
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("Retest failed configs", color = Color(0xFFFFB74D), fontFamily = SoraFamily) },
                                                    leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Refresh, contentDescription = null, tint = Color(0xFFFFB74D)) },
                                                    onClick = { showV2rayMenu = false; onRetestFailedV2rayPing() }
                                                )
                                            }
                                            if (menuState.showDeleteFailedAction) {
                                                androidx.compose.material3.DropdownMenuItem(
                                                    text = { Text("Delete failed configs", color = Color(0xFFFF6B6B), fontFamily = SoraFamily) },
                                                    leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Delete, contentDescription = null, tint = Color(0xFFFF6B6B)) },
                                                    onClick = { showV2rayMenu = false; onRequestDeleteFailedSingleLinks() }
                                                )
                                            }
                                        }
                                        if (menuState.showUpdateSubscription) {
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Update subscription", color = Color.White, fontFamily = SoraFamily) },
                                                leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Sync, contentDescription = null, tint = Color.White) },
                                                onClick = {
                                                    val tab = selectedTab
                                                    showV2rayMenu = false
                                                    if (tab != "SingleLinks" && !isSubscriptionUpdating) {
                                                        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                            LockActionOutcome.ALLOW -> onUpdateSub(tab)
                                                            LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                                onShowDisconnectWarning("Cannot update subscription while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                            }
                                                            LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Thin hairline bottom divider matching SettingsTopHeaderBar
                HorizontalDivider(
                    thickness = 1.dp,
                    color = Color.White.copy(alpha = 0.07f)
                )
            }

        if (protocol == "v2rayNG") {
            val motionEnabled = !rememberReducedMotionEnabled()
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // CRITICAL FIX: key = { it } prevents the visual state inversion bug
                items(sortedTabs, key = { it }) { tabKey ->
                    val customName = if (tabKey == "SingleLinks") "SingleLinks"
                        else subGroups[tabKey]?.firstOrNull()?.subName?.takeIf { it.isNotBlank() } ?: "SubLink ${subKeys.indexOf(tabKey) + 1}"
                    val isTabPinging = v2rayPingTabs.contains(tabKey)
                    val isSelected = selectedTab == tabKey
                    val showEditAffordance = tabKey != V2rayTabOrderResolver.SINGLE_LINKS_TAB && isSelected
                    val labelEndPadding by animateDpAsState(
                        targetValue = if (showEditAffordance) 8.dp else 14.dp,
                        animationSpec = if (motionEnabled) tween(180, easing = FastOutSlowInEasing) else snap(),
                        label = "tab_label_end_padding"
                    )
                    val capsuleBg by animateColorAsState(
                        targetValue = if (isSelected) accentColor.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f),
                        label = "tab_capsule_bg"
                    )
                    val capsuleBorderColor by animateColorAsState(
                        targetValue = if (isSelected) accentColor.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.12f),
                        label = "tab_capsule_border"
                    )
                    val textColor = if (isSelected) Color.White else Color(0xFF94A3B8)
                    val textWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = capsuleBg,
                        border = BorderStroke(1.dp, capsuleBorderColor)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { selected = isSelected }
                                    .hybridTactileClickable { onSelectV2rayTab(tabKey) }
                                    .padding(start = 14.dp, end = labelEndPadding),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isTabPinging) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        strokeWidth = 1.5.dp,
                                        color = accentColor
                                    )
                                }
                                Text(
                                    text = customName,
                                    color = textColor,
                                    fontWeight = textWeight,
                                    fontSize = 13.sp,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 136.dp)
                                )
                            }
                            if (tabKey != V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
                                AnimatedVisibility(
                                    visible = isSelected,
                                    enter = if (motionEnabled) {
                                        fadeIn(tween(180)) + expandHorizontally(
                                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                                            expandFrom = Alignment.Start
                                        )
                                    } else {
                                        EnterTransition.None
                                    },
                                    exit = if (motionEnabled) {
                                        fadeOut(tween(140)) + shrinkHorizontally(
                                            animationSpec = tween(180, easing = FastOutSlowInEasing),
                                            shrinkTowards = Alignment.Start
                                        )
                                    } else {
                                        ExitTransition.None
                                    }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(end = 7.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .height(16.dp)
                                                .background(if (isControlLocked) BorderGlass else PrimaryCyan.copy(alpha = 0.24f))
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(
                                                    if (isControlLocked) Color.White.copy(alpha = 0.04f)
                                                    else PrimaryCyan.copy(alpha = 0.12f)
                                                )
                                                .border(
                                                    width = 0.75.dp,
                                                    color = if (isControlLocked) BorderGlass else PrimaryCyan.copy(alpha = 0.30f),
                                                    shape = RoundedCornerShape(9.dp)
                                                )
                                                .hybridTactileClickable(
                                                    enabled = !isSubscriptionUpdating,
                                                    pressScale = 0.94f
                                                ) {
                                                    when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                        LockActionOutcome.ALLOW -> {
                                                            editingSubscription = SubscriptionManagementTarget.open(tabKey, customName, subKeys)
                                                        }
                                                        LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                            onShowDisconnectWarning("Cannot edit subscription while VPN is active. Disconnect first.")
                                                        }
                                                        LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = "Edit subscription $customName",
                                                tint = if (isControlLocked) Color.DarkGray else PrimaryCyan,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = protocol == "v2rayNG" && menuState.showStopPingBanner,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0F172A).copy(alpha = 0.90f))
                    .border(1.dp, PrimaryCyan.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = PrimaryCyan
                            )
                            Text(
                                text = "Pinging SingleLinks",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SoraFamily
                            )
                        }

                        val badgeText = if (singleLinksPingProgress != null) {
                            "${singleLinksPingProgress.safeCompleted} / ${singleLinksPingProgress.safeTotal}"
                        } else {
                            "Preparing..."
                        }
                        Text(
                            text = badgeText,
                            color = PrimaryCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = SoraFamily,
                            modifier = Modifier
                                .background(PrimaryCyan.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    if (singleLinksPingProgress != null && singleLinksPingProgress.safeTotal > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { singleLinksPingProgress.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = PrimaryCyan,
                            trackColor = Color.White.copy(alpha = 0.08f),
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp,
                            drawStopIndicator = {}
                        )
                    }
                }
            }
        }

        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = if (protocol == "v2rayNG") 4.dp else 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (activeSubBannerMeta != null) {
                item(key = "sub_banner_$selectedTab") {
                    SubscriptionBannerCard(meta = activeSubBannerMeta)
                }
            }

            if (visibleServers.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0F172A).copy(alpha = 0.60f))
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No servers found in this group",
                            color = Color(0xFF94A3B8),
                            fontSize = 14.sp,
                            fontFamily = SoraFamily,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }

            items(visibleServers, key = { it.id }) { profile ->
                val isSelected = profile.id == activeProfile?.id
                val isSub = profile.username.startsWith("sub:")
                ServerItemCard(
                    profile = profile,
                    isSelected = isSelected,
                    connectionState = connectionState,
                    onClick = {
                        val outcome = ConnectionLockGuard.evaluateServerSelectTap(
                            state = connectionState,
                            isSameProtocol = activeProfile?.protocol == profile.protocol,
                            isSameProfile = activeProfile?.id == profile.id
                        )
                        when (outcome) {
                            ServerSelectOutcome.ALLOW_SELECT,
                            ServerSelectOutcome.ALLOW_RECONNECT -> {
                                onSelect(profile.id)
                                onNavigateBack()
                            }
                            ServerSelectOutcome.ALREADY_ACTIVE_NOOP -> {
                                onNavigateBack()
                            }
                            ServerSelectOutcome.SHOW_LOCK_WARNING -> {
                                onShowDisconnectWarning("Cannot switch server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                            }
                            ServerSelectOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                        }
                    },
                    onEdit = if (isSub) null else {
                        {
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> onEdit(profile)
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    onShowDisconnectWarning("Cannot edit server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        }
                    },
                    onPingClick = { onTestSinglePing(profile) },
                    onShowToast = onShowLocalToast,
                    onShowDisconnectWarning = onShowDisconnectWarning,
                    isExternalPinging = v2rayPingingProfileIds.contains(profile.id)
                )
            }
        }
    }

    val target = editingSubscription
    if (target != null) {
        val available = protocol == "v2rayNG" && target.groupKey in subGroups && !isSubscriptionUpdating && !isControlLocked
        if (available) {
            androidx.compose.runtime.key(target.groupKey) {
                SubscriptionManagementDialog(
                    target = target,
                    tabOrder = tabOrder,
                    endpoint = target.endpoint(subGroups[target.groupKey].orEmpty()),
                    onUseOriginal = {
                        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                            LockActionOutcome.ALLOW -> onUseOriginalSubLink(target.groupKey)
                            LockActionOutcome.SHOW_LOCK_WARNING -> {
                                editingSubscription = null
                                onShowDisconnectWarning("Cannot edit subscription while VPN is active. Disconnect first.")
                            }
                            LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                        }
                    },
                    onDismiss = { editingSubscription = null },
                    onSave = { commit ->
                        val validName = commit.newName?.let { target.renameValue(it, subKeys) }
                        val validOrder = commit.newTabOrder?.takeIf {
                            it != tabOrder &&
                                it.size == tabOrder.size &&
                                it.toSet() == tabOrder.toSet() &&
                                target.groupKey in it
                        }
                        if (validName != null || validOrder != null) {
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> {
                                    onSaveSubscriptionEdits(target.groupKey, validName, validOrder)
                                    editingSubscription = null
                                }
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    editingSubscription = null
                                    onShowDisconnectWarning("Cannot edit subscription while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        }
                    },
                    onConfirmDelete = {
                        if (target.groupKey in subGroups) {
                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                LockActionOutcome.ALLOW -> {
                                    onDeleteSubGroup(target.groupKey)
                                    editingSubscription = null
                                }
                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                    editingSubscription = null
                                    onShowDisconnectWarning("Cannot delete subscription while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                }
                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                            }
                        }
                    }
                )
            }
        } else {
            LaunchedEffect(target, isControlLocked) { editingSubscription = null }
        }
    }

    if (singleLinksCleanupDialog != null) {
        SingleLinksFailedCleanupDialog(
            state = singleLinksCleanupDialog,
            onDismiss = onDismissDeleteFailedSingleLinks,
            onConfirm = { onConfirmDeleteFailedSingleLinks(singleLinksCleanupDialog.generation) }
        )
    }

    // NEW: Render the custom toast over the server list. Uses the screen-local
    // toast so messages don't bleed into other protocol server lists.
    CustomGlassToast(
        message = localToast ?: toastMessage,
        modifier = Modifier.align(Alignment.BottomCenter)
    )
}
}

@Composable
private fun SingleLinksFailedCleanupDialog(
    state: SingleLinksCleanupDialogState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (!state.isExecuting) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(SurfaceMenu)
                        .border(1.dp, BorderGlass, RoundedCornerShape(24.dp))
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = SingleLinksCleanupPolicy.dialogTitle(state.eligibleCount),
                            color = TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SoraFamily
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "These configs failed their last ping test.\nSome may still work if network conditions change.",
                            color = TextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            fontFamily = SoraFamily
                        )

                        if (state.allMeasuredFailed) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFFFB74D).copy(alpha = 0.12f))
                                    .border(
                                        1.dp,
                                        Color(0xFFFFB74D).copy(alpha = 0.40f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Warning",
                                    tint = Color(0xFFFFB74D),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "All tested configs failed. Check your internet connection before deleting.",
                                    color = Color(0xFFFFB74D),
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    fontFamily = SoraFamily,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.24f))
                                .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CleanupSummaryCountRow("Successful", state.successfulCount, PrimaryCyan)
                            CleanupSummaryCountRow("Failed", state.eligibleCount, Color(0xFFFF6B6B))
                            CleanupSummaryCountRow("Untested", state.untestedCount, TextSecondary)
                            if (state.protectedCount > 0) {
                                CleanupSummaryCountRow("Protected", state.protectedCount, Color(0xFFFFB74D))
                            }
                            if (state.otherExcludedCount > 0) {
                                CleanupSummaryCountRow("Excluded", state.otherExcludedCount, TextSecondary)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "This action cannot be undone.",
                            color = TextSecondary,
                            fontSize = 12.5.sp,
                            fontFamily = SoraFamily
                        )
                        Spacer(modifier = Modifier.height(22.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                        ) {
                            Button(
                                onClick = { if (!state.isExecuting) onDismiss() },
                                enabled = !state.isExecuting,
                                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                border = BorderStroke(1.dp, BorderGlass),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "Cancel",
                                    color = TextSecondary,
                                    fontFamily = SoraFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { if (!state.isExecuting) onConfirm() },
                                enabled = !state.isExecuting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF3B30),
                                    disabledContainerColor = Color(0xFFFF3B30).copy(alpha = 0.50f)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                            ) {
                                if (state.isExecuting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Text(
                                        text = SingleLinksCleanupPolicy.confirmButtonLabel(state.eligibleCount),
                                        color = Color.White,
                                        fontFamily = SoraFamily,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanupSummaryCountRow(
    label: String,
    count: Int,
    valueColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 13.sp,
            fontFamily = SoraFamily
        )
        Text(
            text = SingleLinksCleanupPolicy.formatCount(count),
            color = valueColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = SoraFamily
        )
    }
}

@Composable
fun LiveLogFullScreen(
    logsFlow: StateFlow<List<String>>,
    protocol: String,
    onClear: () -> Unit,
    onNavigateBack: () -> Unit,
    onCaptureLogs: suspend (String) -> Unit = {}
) {
    val logs by logsFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, protocol) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            onCaptureLogs(protocol)
        }
    }
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    var copyToastMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(copyToastMessage) {
        if (copyToastMessage != null) {
            kotlinx.coroutines.delay(2000L)
            copyToastMessage = null
        }
    }

    val displayProtocol = if (protocol == "OpenConnect") "AnyConnect" else protocol

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BackHandler(enabled = true) { onNavigateBack() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BackgroundDark)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) { /* Consume touches to prevent dashboard pass-through */ }
        ) {
            // Ambient top radial glow matching ServerListFullScreen / SettingsFullScreenScaffold
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .align(Alignment.TopCenter)
            ) {
                val center = Offset(size.width / 2f, 0f)
                val radius = size.width * 0.85f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            PrimaryCyan.copy(alpha = 0.09f),
                            PrimaryCyan.copy(alpha = 0.03f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .navigationBarsPadding()
            ) {
                // Dark-Glass Top Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                            .clickable { onNavigateBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$displayProtocol Logs",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SoraFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val entryWord = if (logs.size == 1) "entry" else "entries"
                        Text(
                            text = "${logs.size} $entryWord • Live Redacted Stream",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp,
                            fontFamily = SoraFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Copy Logs circular dark-glass button
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(PrimaryCyan.copy(alpha = 0.10f))
                            .border(1.dp, PrimaryCyan.copy(alpha = 0.28f), CircleShape)
                            .bounceClick {
                                if (logs.isNotEmpty()) {
                                    clipboardManager.setText(
                                        androidx.compose.ui.text.AnnotatedString(logs.joinToString("\n"))
                                    )
                                    copyToastMessage = "Logs copied to clipboard"
                                } else {
                                    copyToastMessage = "No logs to copy"
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.ContentCopy,
                            contentDescription = "Copy Logs",
                            tint = PrimaryCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Clear Logs circular dark-glass button
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF5252).copy(alpha = 0.10f))
                            .border(1.dp, Color(0xFFFF5252).copy(alpha = 0.30f), CircleShape)
                            .bounceClick { onClear() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Outlined.Delete,
                            contentDescription = "Clear Logs",
                            tint = Color(0xFFFF6B6B),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = Color.White.copy(alpha = 0.07f)
                )

                // Framed Dark-Glass Terminal Container
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF070E17))
                        .border(1.dp, PrimaryCyan.copy(alpha = 0.18f), RoundedCornerShape(18.dp))
                ) {
                    if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(PrimaryCyan.copy(alpha = 0.08f))
                                        .border(1.dp, PrimaryCyan.copy(alpha = 0.22f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Description,
                                        contentDescription = null,
                                        tint = PrimaryCyan,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Text(
                                    text = "No Live Logs Yet",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = SoraFamily
                                )
                                Text(
                                    text = "Connect to $displayProtocol or trigger a probe to inspect redacted core events.",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    fontFamily = SoraFamily,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            reverseLayout = true
                        ) {
                            items(logs.asReversed()) { log ->
                                val parsed = remember(log) { LiveLogStyling.parse(log) }
                                val severityColor = remember(parsed.severity) {
                                    when (parsed.severity) {
                                        LogSeverity.ERROR -> Color(0xFFF87171)
                                        LogSeverity.WARNING -> Color(0xFFFBBF24)
                                        LogSeverity.SUCCESS -> Color(0xFF34D399)
                                        LogSeverity.ROUTING_DNS -> Color(0xFF38BDF8)
                                        LogSeverity.LIFECYCLE -> Color(0xFFA78BFA)
                                        LogSeverity.INFO -> Color(0xFFE2E8F0)
                                    }
                                }
                                val rowTint = remember(parsed.severity) {
                                    when (parsed.severity) {
                                        LogSeverity.ERROR -> Color(0xFFF87171).copy(alpha = 0.06f)
                                        LogSeverity.WARNING -> Color(0xFFFBBF24).copy(alpha = 0.05f)
                                        else -> Color.Transparent
                                    }
                                }
                                val annotatedLog = remember(parsed, severityColor) {
                                    buildAnnotatedString {
                                        if (parsed.timestamp != null) {
                                            withStyle(SpanStyle(color = Color(0xFF64748B))) {
                                                append("[${parsed.timestamp}] ")
                                            }
                                        }
                                        if (parsed.sessionTag != null) {
                                            withStyle(SpanStyle(color = Color(0xFF818CF8))) {
                                                append("[${parsed.sessionTag}] ")
                                            }
                                        }
                                        withStyle(SpanStyle(color = severityColor)) {
                                            append(parsed.message)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(rowTint)
                                        .padding(horizontal = 4.dp, vertical = 3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.5.dp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(severityColor.copy(alpha = 0.85f))
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = annotatedLog,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        style = TextStyle(textDirection = TextDirection.Ltr),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            CustomGlassToast(
                message = copyToastMessage,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
