package dev.rouzbeh.hybridvpn.feature.dashboard

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.VpnService
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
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
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceDark
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceGlass
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceMenu
import dev.rouzbeh.hybridvpn.core.designsystem.TextPrimary
import dev.rouzbeh.hybridvpn.core.designsystem.TextSecondary
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import dev.rouzbeh.hybridvpn.service.VpnProtocol
import dev.rouzbeh.hybridvpn.service.VpnStateManager
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

val TelegramReorderIcon: androidx.compose.ui.graphics.vector.ImageVector
    get() = androidx.compose.ui.graphics.vector.ImageVector.Builder(
        name = "Reorder",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round
        ) {
            // Box 1
            moveTo(5.5f, 15f); lineTo(7.5f, 15f); arcTo(
            1.5f,
            1.5f,
            0f,
            false,
            true,
            9f,
            16.5f
        ); lineTo(9f, 18.5f); arcTo(1.5f, 1.5f, 0f, false, true, 7.5f, 20f); lineTo(
            5.5f,
            20f
        ); arcTo(1.5f, 1.5f, 0f, false, true, 4f, 18.5f); lineTo(4f, 16.5f); arcTo(
            1.5f,
            1.5f,
            0f,
            false,
            true,
            5.5f,
            15f
        ); close()
            // Box 2
            moveTo(12.5f, 15f); lineTo(14.5f, 15f); arcTo(
            1.5f,
            1.5f,
            0f,
            false,
            true,
            16f,
            16.5f
        ); lineTo(16f, 18.5f); arcTo(1.5f, 1.5f, 0f, false, true, 14.5f, 20f); lineTo(
            12.5f,
            20f
        ); arcTo(1.5f, 1.5f, 0f, false, true, 11f, 18.5f); lineTo(11f, 16.5f); arcTo(
            1.5f,
            1.5f,
            0f,
            false,
            true,
            12.5f,
            15f
        ); close()
            // Box 3
            moveTo(19.5f, 15f); lineTo(21.5f, 15f); arcTo(
            1.5f,
            1.5f,
            0f,
            false,
            true,
            23f,
            16.5f
        ); lineTo(23f, 18.5f); arcTo(1.5f, 1.5f, 0f, false, true, 21.5f, 20f); lineTo(
            19.5f,
            20f
        ); arcTo(1.5f, 1.5f, 0f, false, true, 18f, 18.5f); lineTo(18f, 16.5f); arcTo(
            1.5f,
            1.5f,
            0f,
            false,
            true,
            19.5f,
            15f
        ); close()

            // Arrow pointing from first box up, right, and down to third box
            moveTo(6.5f, 13f)
            lineTo(6.5f, 7f)
            arcTo(3f, 3f, 0f, false, true, 9.5f, 4f)
            lineTo(17.5f, 4f)
            arcTo(3f, 3f, 0f, false, true, 20.5f, 7f)
            lineTo(20.5f, 12f)

            // Arrow head
            moveTo(17.5f, 10f)
            lineTo(20.5f, 13f)
            lineTo(23.5f, 10f)
        }
    }.build()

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

val SoraFamily = FontFamily(
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_thin, FontWeight.Thin),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_extralight, FontWeight.ExtraLight),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_light, FontWeight.Light),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_regular, FontWeight.Normal),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_medium, FontWeight.Medium),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_semibold, FontWeight.SemiBold),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_bold, FontWeight.Bold),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_extrabold, FontWeight.ExtraBold),
    androidx.compose.ui.text.font.Font(dev.rouzbeh.hybridvpn.R.font.sora_extrabold, FontWeight.Black),
)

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

@Composable
fun Modifier.bounceClick(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(targetValue = if (isPressed) 0.85f else 1f, label = "bounce")

    return this
        .scale(scale)
        .pointerInput(Unit) {
            coroutineScope {
                detectTapGestures(
                    onLongPress = { onLongClick?.invoke() },
                    onTap = { onClick() },
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interactionSource.emit(press)
                        tryAwaitRelease()
                        interactionSource.emit(PressInteraction.Release(press))
                    }
                )
            }
        }
}

enum class VpnProtocolDisplay(val title: String, val iconResId: Int) {
    OpenConnect("OpenConnect", R.drawable.ic_openconnect),
    WireGuard("WireGuard", R.drawable.ic_wireguard),
    V2rayNG("v2rayNG", R.drawable.ic_v2rayng)
}

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = viewModel()
) {
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val networkInfo by viewModel.networkInfo.collectAsStateWithLifecycle()
    val filteredProfiles by viewModel.filteredProfiles.collectAsStateWithLifecycle()
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val displayedActiveProfile by viewModel.displayedActiveProfile.collectAsStateWithLifecycle()
    val pingResult by viewModel.pingResult.collectAsStateWithLifecycle()
    val selectedProtocol by viewModel.selectedProtocol.collectAsStateWithLifecycle()
    val isConnectivityDegraded by viewModel.connectivityDegraded.collectAsStateWithLifecycle()
    val isWaitingForNetwork by viewModel.isWaitingForNetwork.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isPerAppEnabled by viewModel.isPerAppEnabled.collectAsStateWithLifecycle()
    val isBypassMode by viewModel.isBypassMode.collectAsStateWithLifecycle()
    val isRoutingPending by viewModel.isRoutingPending.collectAsStateWithLifecycle()
    val v2rayPingTabs by viewModel.v2rayPingTabs.collectAsStateWithLifecycle()
    val v2rayPingingProfileIds by viewModel.v2rayPingingProfileIds.collectAsStateWithLifecycle()
    val v2rayTabOrder by viewModel.v2rayTabOrder.collectAsStateWithLifecycle()
    val v2raySelectedTab by viewModel.v2raySelectedTab.collectAsStateWithLifecycle()
    val subscriptionHeaderMetas by viewModel.subscriptionHeaderMetas.collectAsStateWithLifecycle()
    val singleLinksPingProgress by viewModel.singleLinksPingProgress.collectAsStateWithLifecycle()
    val subscriptionUpdateState by viewModel.subscriptionUpdateState.collectAsStateWithLifecycle()

    val drawerState =
        androidx.compose.material3.rememberDrawerState(initialValue = androidx.compose.material3.DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var activeDrawerModal by remember { mutableStateOf(DrawerModalType.NONE) }
    var openSplitSheetTrigger by remember { mutableStateOf(0) }
    var disconnectWarningMessage by remember { mutableStateOf<String?>(null) }

    val onShowDisconnectWarning = { msg: String ->
        if (ConnectionLockGuard.isLocked(connectionState) && disconnectWarningMessage == null) {
            disconnectWarningMessage = msg
        }
    }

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
            DashboardContent(
                uptimeFlow = viewModel.uptime,
                connectionState = connectionState,
                networkInfo = networkInfo,
                isConnectivityDegraded = isConnectivityDegraded,
                isWaitingForNetwork = isWaitingForNetwork,
                filteredProfiles = filteredProfiles,
                activeProfile = activeProfile,
                displayedActiveProfile = displayedActiveProfile,
                rawSpeedFlow = VpnStateManager.rawSpeed,
                pingResult = pingResult,
                selectedProtocol = selectedProtocol,
                installedApps = installedApps,
                isPerAppEnabled = isPerAppEnabled,
                isBypassMode = isBypassMode,
                isRoutingPending = isRoutingPending,
                logsFlow = viewModel.currentLogs,
                onStartLogViewer = { viewModel.onLogViewerOpened(it) },
                onStopLogViewer = { viewModel.onLogViewerClosed() },
                onClearLogs = { viewModel.clearLogs(selectedProtocol) },
                onProtocolSelected = { viewModel.setProtocol(it) },
                onStartVpn = { context -> viewModel.startVpn(context) },
                onStopVpn = { context -> viewModel.initiateDisconnect(context) { /* handled in VM */ } },
                onCancelVpn = { context -> viewModel.cancelConnection(context) },
                onResetState = { viewModel.resetState() },
                onSelectServer = { profileId, context -> viewModel.selectServer(profileId, context) },
                onDeleteServer = { profile -> viewModel.deleteServer(profile) },
                onAddServer = { name, addr, user, pass, proto ->
                    viewModel.addServer(
                        name,
                        addr,
                        user,
                        pass,
                        proto
                    )
                },
                onUpdateServer = { profile -> viewModel.updateServer(profile) },
                onDeleteSubGroup = { subKey -> viewModel.deleteSubscriptionGroup(subKey) },
                onRenameSubGroup = { subKey, newName -> viewModel.renameSubscriptionGroup(subKey, newName) },
                onTestSinglePing = { viewModel.testSingleV2rayPing(it) },
                onTestAllV2rayPing = { groupName -> viewModel.testV2rayRealDelay(groupName) },
                onSortV2ray = { groupName -> viewModel.sortV2rayByTestResults(groupName) },
                onDeleteInvalidV2ray = { groupName -> viewModel.deleteInvalidV2rayConfigs(groupName) },
                onUpdateSub = { subKey -> if (!subscriptionUpdateState.isLocked) viewModel.updateSubscription(subKey) },
                onCancelSubscriptionUpdate = { viewModel.cancelSubscriptionUpdate() },
                subscriptionUpdateState = subscriptionUpdateState,
                v2rayPingTabs = v2rayPingTabs,
                v2rayPingingProfileIds = v2rayPingingProfileIds,
                v2rayTabOrder = v2rayTabOrder,
                v2raySelectedTab = v2raySelectedTab,
                subscriptionHeaderMetas = subscriptionHeaderMetas,
                singleLinksPingProgress = singleLinksPingProgress,
                onStopSingleLinksPing = { viewModel.stopV2rayPing(V2rayTabOrderResolver.SINGLE_LINKS_TAB) },
                onSelectV2rayTab = { viewModel.selectV2rayTab(it) },
                onMoveV2rayTab = { visibleTabs, tabKey, delta -> viewModel.moveV2rayTab(visibleTabs, tabKey, delta) },
                onTestPing = { viewModel.testPing() },
                onToggleAppSelection = { viewModel.toggleAppSelection(it) },
                onSetPerAppEnabled = { viewModel.setPerAppEnabled(it) },
                onSetBypassMode = { viewModel.setBypassMode(it) },
                onSelectAllApps = { viewModel.selectAllApps() },
                onDeselectAllApps = { viewModel.deselectAllApps() },
                onReconnectWithLatestPolicy = { context -> viewModel.reconnectWithLatestPolicy(context) },
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onRetryIpFetch = { viewModel.retryFetchIp() },
                onImportWireGuardUri = { uri -> viewModel.importWireGuardFromUri(context, uri) },
                openSplitSheetTrigger = openSplitSheetTrigger,
                toastFlow = viewModel.toastMessage,
                subscriptionToastFlow = viewModel.subscriptionToast,
                onShowDisconnectWarning = onShowDisconnectWarning,
                isWarningDialogVisible = disconnectWarningMessage != null
            )
        }

        DrawerModalHost(
            activeModal = activeDrawerModal,
            onDismiss = { activeDrawerModal = DrawerModalType.NONE },
            viewModel = viewModel,
            onOpenPerAppRouting = {
                activeDrawerModal = DrawerModalType.NONE
                openSplitSheetTrigger++
            },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardContent(
    uptimeFlow: StateFlow<Long>,
    connectionState: ConnectionState,
    networkInfo: NetworkInfo,
    isConnectivityDegraded: Boolean = false,
    isWaitingForNetwork: Boolean = false,
    filteredProfiles: List<VpnProfile>,
    activeProfile: VpnProfile?,
    displayedActiveProfile: VpnProfile? = activeProfile,
    rawSpeedFlow: StateFlow<Pair<Long, Long>> = MutableStateFlow(Pair(0L, 0L)),
    pingResult: String?,
    selectedProtocol: String,
    installedApps: List<dev.rouzbeh.hybridvpn.data.model.AppInfo>,
    isPerAppEnabled: Boolean,
    isBypassMode: Boolean,
    isRoutingPending: Boolean,
    logsFlow: StateFlow<List<String>> = MutableStateFlow(emptyList()),
    onStartLogViewer: (String) -> Unit = {},
    onStopLogViewer: () -> Unit = {},
    onClearLogs: () -> Unit,
    onProtocolSelected: (String) -> Unit,
    onStartVpn: (android.content.Context) -> Unit,
    onStopVpn: (android.content.Context) -> Unit,
    onCancelVpn: (android.content.Context) -> Unit,
    onResetState: () -> Unit,
    onSelectServer: (Int, android.content.Context) -> Unit,
    onDeleteServer: (VpnProfile) -> Unit,
    onDeleteSubGroup: (String) -> Unit,
    onRenameSubGroup: (String, String) -> Unit,
    onTestSinglePing: (VpnProfile) -> Unit,
    onTestAllV2rayPing: (String) -> Unit,
    onSortV2ray: (String) -> Unit,
    onDeleteInvalidV2ray: (String) -> Unit,
    onUpdateSub: (String) -> Unit,
    onCancelSubscriptionUpdate: () -> Unit = {},
    subscriptionUpdateState: SubscriptionUpdateState = SubscriptionUpdateState(),
    v2rayPingTabs: Set<String>,
    v2rayPingingProfileIds: Set<Int> = emptySet(),
    v2rayTabOrder: List<String> = emptyList(),
    v2raySelectedTab: String = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
    subscriptionHeaderMetas: Map<String, SubscriptionHeaderMeta> = emptyMap(),
    singleLinksPingProgress: PingProgress? = null,
    onStopSingleLinksPing: () -> Unit = {},
    onSelectV2rayTab: (String) -> Unit = {},
    onMoveV2rayTab: (List<String>, String, Int) -> Unit = { _, _, _ -> },
    onAddServer: (String, String, String, String, String) -> Unit,
    onUpdateServer: (VpnProfile) -> Unit,
    onTestPing: () -> Unit,
    onToggleAppSelection: (String) -> Unit,
    onSetPerAppEnabled: (Boolean) -> Unit,
    onSetBypassMode: (Boolean) -> Unit,
    onSelectAllApps: () -> Unit,
    onDeselectAllApps: () -> Unit,
    onReconnectWithLatestPolicy: (android.content.Context) -> Unit,
    onOpenDrawer: () -> Unit,
    onRetryIpFetch: () -> Unit,
    onImportWireGuardUri: ((android.net.Uri) -> Unit)? = null,
    openSplitSheetTrigger: Int = 0,
    toastFlow: kotlinx.coroutines.flow.Flow<String>,
    subscriptionToastFlow: kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.emptyFlow(),
    onShowDisconnectWarning: (String) -> Unit = {},
    isWarningDialogVisible: Boolean = false
) {
    var showAddServerSheet by remember { mutableStateOf(false) }
    var showServerListSheet by remember { mutableStateOf(false) }
    var showSplitSheet by remember { mutableStateOf(false) }
    var showAppRoutingScreen by remember { mutableStateOf(false) }
    var showLiveLogScreen by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var dashboardToastMessage by remember { mutableStateOf<String?>(null) }

    val onShowToast = { msg: String ->
        dashboardToastMessage = msg
    }

    LaunchedEffect(openSplitSheetTrigger) {
        if (openSplitSheetTrigger > 0) {
            showSplitSheet = true
        }
    }

    val currentProtocolDisplay = VpnProtocolDisplay.entries.find { it.title == selectedProtocol }
        ?: VpnProtocolDisplay.OpenConnect

    androidx.activity.compose.BackHandler(enabled = showAppRoutingScreen) {
        showAppRoutingScreen = false
    }
    androidx.activity.compose.BackHandler(enabled = showServerListSheet && filteredProfiles.isNotEmpty()) {
        showServerListSheet = false
    }
    androidx.activity.compose.BackHandler(enabled = showLiveLogScreen) {
        showLiveLogScreen = false
    }

    LaunchedEffect(dashboardToastMessage) {
        if (dashboardToastMessage != null) {
            delay(2500L)
            dashboardToastMessage = null
        }
    }

    LaunchedEffect(Unit) {
        toastFlow.collect { message ->
            dashboardToastMessage = message
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val splitSheetState =
        androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    val currentActiveProfile =
        if (displayedActiveProfile?.protocol == selectedProtocol) displayedActiveProfile else null

    val canConnect = currentActiveProfile != null

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onStartVpn(context)
        } else {
            onResetState()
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

    val isUiUnlocked = connectionState.isTerminal
    val hasServers = filteredProfiles.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        androidx.compose.animation.AnimatedVisibility(
        visible = showAppRoutingScreen,
        enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + androidx.compose.animation.fadeOut()
    ) {
        AppRoutingScreen(
            apps = installedApps,
            isPerAppEnabled = isPerAppEnabled,
            isBypassMode = isBypassMode,
            isPending = isRoutingPending,
            onReconnect = { onReconnectWithLatestPolicy(context) },
            onBypassModeChange = onSetBypassMode,
            onToggleApp = onToggleAppSelection,
            onNavigateBack = { showAppRoutingScreen = false },
            onDisablePerApp = {
                onSetPerAppEnabled(false)
                showAppRoutingScreen = false
            },
            onSelectAllApps = onSelectAllApps,
            onDeselectAllApps = onDeselectAllApps,
            connectionState = connectionState,
            onShowDisconnectWarning = onShowDisconnectWarning
        )
    }

    androidx.compose.animation.AnimatedVisibility(
        visible = showServerListSheet && hasServers,
        enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + androidx.compose.animation.fadeOut()
    ) {
        ServerListFullScreen(
            protocol = selectedProtocol,
            servers = filteredProfiles,
            activeProfile = activeProfile,
            connectionState = connectionState,
            onSelect = { profileId -> onSelectServer(profileId, context) },
            onDelete = onDeleteServer,
            onDeleteSubGroup = onDeleteSubGroup,
            onRenameSubGroup = onRenameSubGroup,
            onTestSinglePing = onTestSinglePing,
            onTestAllV2rayPing = onTestAllV2rayPing,
            onSortV2ray = onSortV2ray,
            onDeleteInvalidV2ray = onDeleteInvalidV2ray,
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
            onMoveV2rayTab = onMoveV2rayTab,
            onEdit = { profile -> editingProfile = profile },
            onNavigateBack = { showServerListSheet = false },
            toastMessage = dashboardToastMessage,
            onShowToast = onShowToast,
            onShowDisconnectWarning = onShowDisconnectWarning,
            subscriptionToastFlow = subscriptionToastFlow
        )
    }

    androidx.compose.animation.AnimatedVisibility(
        visible = showLiveLogScreen,
        enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + androidx.compose.animation.fadeOut()
    ) {
        LiveLogFullScreen(
            logsFlow = logsFlow,
            protocol = selectedProtocol,
            onClear = onClearLogs,
            onNavigateBack = { showLiveLogScreen = false },
            onStartLogViewer = onStartLogViewer,
            onStopLogViewer = onStopLogViewer
        )
    }

    if (!showAppRoutingScreen && !(showServerListSheet && hasServers) && !showLiveLogScreen) {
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
                        onStopVpn = { onStopVpn(context) },
                        connectionState = connectionState,
                        hasActiveProfile = activeProfile != null,
                        onLiveLogClick = { showLiveLogScreen = true },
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
                        connectionState = connectionState,
                        isWaitingForNetwork = isWaitingForNetwork,
                        onMoreClick = {
                            val intent =
                                Intent(Intent.ACTION_VIEW, "https://browserleaks.com/ip".toUri())
                            context.startActivity(intent)
                        },
                        onRetryClick = onRetryIpFetch,
                        isCompact = layoutMetrics.isCompact
                    )

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showWireGuardDegradedHint,
                        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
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

                // 3. Speed Tracker (Only ONE instance, remove duplicates)
                SpeedTrackerRow(
                    rawSpeedFlow = rawSpeedFlow,
                    connectionState = connectionState,
                    rowHeight = layoutMetrics.metricsRowHeightDp.dp,
                    horizontalGap = gridGap
                )

                // NEW: App Routing / Split Tunneling Button.
                val currentMode = when {
                    !isPerAppEnabled -> "All apps use VPN"
                    isBypassMode -> "All apps except those selected use VPN"
                    else -> "Only selected apps use VPN"
                }
                RoutingSelectorButton(
                    currentMode = currentMode,
                    isEnabled = isUiUnlocked,
                    rowHeight = layoutMetrics.splitCardHeightDp.dp,
                    onClick = {
                        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                            LockActionOutcome.ALLOW -> {
                                if (isPerAppEnabled) showAppRoutingScreen = true else showSplitSheet = true
                            }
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
                            LockActionOutcome.ALLOW -> {
                                onProtocolSelected(it.title)
                            }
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
                    hasProfiles = filteredProfiles.isNotEmpty(),
                    isEnabled = isUiUnlocked,
                    rowHeight = layoutMetrics.serverRowHeightDp.dp,
                    onClick = { showServerListSheet = true },
                    onAddClick = {
                        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                            LockActionOutcome.ALLOW -> {
                                showAddServerSheet = true
                            }
                            LockActionOutcome.SHOW_LOCK_WARNING -> {
                                onShowDisconnectWarning("Cannot add a server while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                            }
                            LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                        }
                    }
                )

                // 6. Bottom Grid (4 boxes: Status, Ping, Uptime, Power)
                val statusFontSize = when {
                    layoutMetrics.bottomGridHeightDp < 126f -> 13.5.sp
                    layoutMetrics.bottomGridHeightDp < 138f -> 15.sp
                    else -> 17.sp
                }
                val subTileFontSize = when {
                    layoutMetrics.bottomGridHeightDp < 126f -> 12.5.sp
                    layoutMetrics.bottomGridHeightDp < 138f -> 14.sp
                    else -> 16.sp
                }
                val bottomTileGap = when {
                    layoutMetrics.bottomGridHeightDp < 126f -> 5.dp
                    layoutMetrics.isCompact -> 6.dp
                    else -> 8.dp
                }
                val powerIconSize = when {
                    layoutMetrics.bottomGridHeightDp < 126f -> 46.dp
                    layoutMetrics.bottomGridHeightDp < 138f -> 52.dp
                    else -> 60.dp
                }

                val killSwitchAmber = Color(0xFFFBBF24)
                val isConnected = connectionState == ConnectionState.CONNECTED
                val isConnecting =
                    connectionState == ConnectionState.CONNECTING || connectionState == ConnectionState.RECONNECTING
                val isDisconnecting = ConnectionLockGuard.isDisconnectingAnimationActive(connectionState)
                val isKillSwitchWaiting = isConnected && isWaitingForNetwork

                val statusBoxBorderColor by animateColorAsState(
                    targetValue = when {
                        isKillSwitchWaiting -> killSwitchAmber.copy(alpha = 0.65f)
                        connectionState == ConnectionState.CONNECTING -> PrimaryCyan.copy(alpha = 0.35f)
                        connectionState == ConnectionState.RECONNECTING -> Color(0xFFFFD700).copy(alpha = 0.45f)
                        connectionState == ConnectionState.DISCONNECTING -> Color(0xFFFF5252).copy(alpha = 0.45f)
                        connectionState == ConnectionState.CANCELING || connectionState == ConnectionState.CANCELLED -> Color.White.copy(alpha = 0.35f)
                        connectionState == ConnectionState.ERROR || connectionState == ConnectionState.FAILED -> Color(0xFFFF5252).copy(alpha = 0.55f)
                        else -> BorderGlass
                    },
                    animationSpec = tween(260),
                    label = "statusBoxBorder"
                )
                val statusBoxBgColor by animateColorAsState(
                    targetValue = when {
                        isKillSwitchWaiting -> killSwitchAmber.copy(alpha = 0.12f)
                        connectionState == ConnectionState.CONNECTING -> PrimaryCyan.copy(alpha = 0.06f)
                        connectionState == ConnectionState.RECONNECTING -> Color(0xFFFFD700).copy(alpha = 0.08f)
                        connectionState == ConnectionState.DISCONNECTING -> Color(0xFFFF5252).copy(alpha = 0.08f)
                        connectionState == ConnectionState.CANCELING || connectionState == ConnectionState.CANCELLED -> Color.White.copy(alpha = 0.06f)
                        connectionState == ConnectionState.ERROR || connectionState == ConnectionState.FAILED -> Color(0xFFFF5252).copy(alpha = 0.10f)
                        else -> SurfaceGlass
                    },
                    animationSpec = tween(260),
                    label = "statusBoxBg"
                )
                val subTileBgColor by animateColorAsState(
                    targetValue = if (isKillSwitchWaiting) killSwitchAmber.copy(alpha = 0.12f) else SurfaceGlass,
                    animationSpec = tween(260),
                    label = "subTileBg"
                )
                val subTileBorderColor by animateColorAsState(
                    targetValue = if (isKillSwitchWaiting) killSwitchAmber.copy(alpha = 0.65f) else BorderGlass,
                    animationSpec = tween(260),
                    label = "subTileBorder"
                )
                val pingTextColor by animateColorAsState(
                    targetValue = if (isKillSwitchWaiting) killSwitchAmber else Color(0xFF00D8E6),
                    animationSpec = tween(260),
                    label = "pingTextColor"
                )
                val uptimeActiveColor by animateColorAsState(
                    targetValue = if (isKillSwitchWaiting) killSwitchAmber else Color(0xFF00D8E6),
                    animationSpec = tween(260),
                    label = "uptimeActiveColor"
                )
                val uptimeBaseColor by animateColorAsState(
                    targetValue = if (isKillSwitchWaiting) killSwitchAmber.copy(alpha = 0.72f) else Color.White,
                    animationSpec = tween(260),
                    label = "uptimeBaseColor"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(layoutMetrics.bottomGridHeightDp.dp),
                    horizontalArrangement = Arrangement.spacedBy(gridGap)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(bottomTileGap)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(statusBoxBgColor)
                                .border(1.dp, statusBoxBorderColor, RoundedCornerShape(16.dp))
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = Triple(canConnect, connectionState, isKillSwitchWaiting),
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
                                },
                                contentAlignment = Alignment.Center,
                                label = "StatusCardTransition"
                            ) { (targetCanConnect, targetConnectionState, targetKillSwitchWaiting) ->
                                if (!targetCanConnect) {
                                    Text(
                                        text = "Select Server",
                                        color = Color.Gray,
                                        fontSize = subTileFontSize,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = SoraFamily,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (targetKillSwitchWaiting) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        KillSwitchWaitingDot(color = killSwitchAmber)
                                        Text(
                                            text = "Waiting...",
                                            color = killSwitchAmber,
                                            fontSize = statusFontSize,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = SoraFamily,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    when (targetConnectionState) {
                                        ConnectionState.CONNECTED -> Text(
                                            text = "Connected",
                                            color = Color(0xFF00D8E6),
                                            fontSize = statusFontSize,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = SoraFamily,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        ConnectionState.CONNECTING -> ShimmerText(
                                            "Connecting",
                                            Color.Gray.copy(alpha = 0.5f),
                                            PrimaryCyan,
                                            fontSize = statusFontSize
                                        )

                                        ConnectionState.RECONNECTING -> ShimmerText(
                                            "Reconnecting",
                                            Color.Gray.copy(alpha = 0.5f),
                                            Color(0xFFFFD700),
                                            fontSize = statusFontSize
                                        )

                                        ConnectionState.DISCONNECTING -> ShimmerText(
                                            "Disconnecting",
                                            Color.Gray.copy(alpha = 0.5f),
                                            Color(0xFFFF5252),
                                            fontSize = statusFontSize
                                        )

                                        ConnectionState.CANCELING -> ShimmerText(
                                            "Canceling",
                                            Color.Gray.copy(alpha = 0.5f),
                                            Color.White,
                                            fontSize = statusFontSize
                                        )

                                        ConnectionState.CANCELLED -> Text(
                                            text = "Canceling",
                                            color = Color.White,
                                            fontSize = statusFontSize,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = SoraFamily,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        ConnectionState.ERROR, ConnectionState.FAILED -> Text(
                                            text = "Failed",
                                            color = Color(0xFFFF5252),
                                            fontSize = statusFontSize,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = SoraFamily,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        else -> {
                                            Text(
                                                text = "Ready",
                                                color = Color.White,
                                                fontSize = statusFontSize,
                                                fontWeight = FontWeight.Black,
                                                fontFamily = SoraFamily,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val pingTileState = remember(isConnected, isKillSwitchWaiting, pingResult) {
                            PingTileStateResolver.resolve(
                                isConnected = isConnected,
                                isKillSwitchWaiting = isKillSwitchWaiting,
                                pingResult = pingResult
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(subTileBgColor)
                                .border(1.dp, subTileBorderColor, RoundedCornerShape(16.dp))
                                .clickable(enabled = isConnected && !isKillSwitchWaiting) { onTestPing() }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when (pingTileState.status) {
                                PingTileStatus.TESTING -> {
                                    ShimmerText(
                                        pingTileState.label,
                                        Color.Gray.copy(alpha = 0.5f),
                                        PrimaryCyan,
                                        subTileFontSize
                                    )
                                }
                                PingTileStatus.RETRY -> {
                                    Text(
                                        text = pingTileState.label,
                                        color = Color(0xFFFFB74D),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = subTileFontSize,
                                        fontFamily = SoraFamily,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                PingTileStatus.IDLE, PingTileStatus.MEASURED -> {
                                    Text(
                                        text = pingTileState.label,
                                        color = pingTextColor,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = subTileFontSize,
                                        fontFamily = SoraFamily,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        UptimeStatusTile(
                            uptimeFlow = uptimeFlow,
                            connectionState = connectionState,
                            subTileBgColor = subTileBgColor,
                            subTileBorderColor = subTileBorderColor,
                            uptimeActiveColor = uptimeActiveColor,
                            uptimeBaseColor = uptimeBaseColor,
                            subTileFontSize = subTileFontSize,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }

                    val selectionLocked by VpnStateManager.selectionLocked.collectAsStateWithLifecycle()
                    val isConnectEnabled =
                        (canConnect && !isConnecting && !isDisconnecting && !selectionLocked) || isConnected || isConnecting || isDisconnecting

                    PowerControlButton(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        connectionState = connectionState,
                        isConnected = isConnected,
                        isConnecting = isConnecting,
                        isDisconnecting = isDisconnecting,
                        isKillSwitchWaiting = isKillSwitchWaiting,
                        isConnectEnabled = isConnectEnabled,
                        powerIconSize = powerIconSize,
                        killSwitchAmber = killSwitchAmber,
                        onClick = {
                            if (isDisconnecting) {
                                return@PowerControlButton
                            }
                            if (isConnected) {
                                onStopVpn(context)
                            } else if (isConnecting) {
                                onCancelVpn(context)
                            } else {
                                if (!canConnect) return@PowerControlButton
                                val intent = VpnService.prepare(context)
                                if (intent != null) vpnPermissionLauncher.launch(intent) else onStartVpn(
                                    context
                                )
                            }
                        }
                    )
                }
                }
                }

                if (showAddServerSheet) {
                    ModalBottomSheet(
                        onDismissRequest = { showAddServerSheet = false },
                        sheetState = sheetState,
                        containerColor = SurfaceMenu,
                        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
                        dragHandle = null
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            AddServerSheetContent(
                                protocol = currentProtocolDisplay,
                                servers = filteredProfiles,
                                onAdd = onAddServer,
                                onUpdate = onUpdateServer,
                                onClose = { showAddServerSheet = false },
                                onShowToast = onShowToast,
                                onImportWireGuardUri = onImportWireGuardUri
                            )
                        }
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
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            ServerListSheetContent(
                                profiles = filteredProfiles,
                                activeProfile = activeProfile,
                                connectionState = connectionState,
                                onSelect = { profileId ->
                                    onSelectServer(profileId, context)
                                    showServerListSheet = false
                                },
                                onDelete = { profile -> onDeleteServer(profile) },
                                onEdit = { profile ->
                                    editingProfile = profile
                                    showServerListSheet = false
                                },
                                onTestSinglePing = onTestSinglePing,
                                onShowToast = onShowToast,
                                onShowDisconnectWarning = onShowDisconnectWarning,
                                v2rayPingingProfileIds = v2rayPingingProfileIds
                            )
                        }
                    }
                }

                if (showSplitSheet) {
                    androidx.compose.material3.ModalBottomSheet(
                        onDismissRequest = { showSplitSheet = false },
                        sheetState = splitSheetState,
                        containerColor = SurfaceMenu,
                        contentWindowInsets = {
                            androidx.compose.foundation.layout.WindowInsets(
                                0,
                                0,
                                0,
                                0
                            )
                        }, // Kills the extra navigation bar gap
                        dragHandle = null
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                SplitTunnelingSheetContent(
                                    isPerAppEnabled = isPerAppEnabled,
                                    onEnable = {
                                        onSetPerAppEnabled(true)
                                        showSplitSheet = false
                                        showAppRoutingScreen = true
                                    },
                                    connectionState = connectionState,
                                    onShowDisconnectWarning = onShowDisconnectWarning
                                )
                                // Custom Toast Overlay inside the sheet
                                CustomGlassToast(
                                    message = dashboardToastMessage,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }
                        }
                    }
                }
            }
            CustomGlassToast(
                message = dashboardToastMessage,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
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
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                AddServerSheetContent(
                    protocol = currentProtocolDisplay,
                    servers = filteredProfiles,
                    editingProfile = editingProfile,
                    onAdd = onAddServer,
                    onUpdate = onUpdateServer,
                    onDelete = onDeleteServer,
                    onClose = { editingProfile = null },
                    onShowToast = onShowToast,
                    onImportWireGuardUri = onImportWireGuardUri
                )
            }
        }
    }

    SubscriptionUpdateOverlay(
        state = subscriptionUpdateState,
        onCancel = onCancelSubscriptionUpdate
    )
}
}

@Composable
private fun KillSwitchWaitingDot(color: Color) {
    val pulse = rememberInfiniteTransition(label = "ks_status_dot_pulse")
        .animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "ks_status_dot_alpha"
        )
    Box(
        modifier = Modifier
            .size(7.dp)
            .graphicsLayer { alpha = pulse.value }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun UptimeStatusTile(
    uptimeFlow: StateFlow<Long>,
    connectionState: ConnectionState,
    subTileBgColor: Color,
    subTileBorderColor: Color,
    uptimeActiveColor: Color,
    uptimeBaseColor: Color,
    subTileFontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val frozenUptimeMs by VpnStateManager.frozenUptimeMs.collectAsStateWithLifecycle()
    val connectionStartTimeMs by VpnStateManager.connectionStartTimeFlow.collectAsStateWithLifecycle()
    val fallbackUptimeSecs = if (
        connectionState == ConnectionState.CONNECTED &&
        frozenUptimeMs == null &&
        connectionStartTimeMs <= 0L
    ) {
        uptimeFlow.collectAsStateWithLifecycle().value
    } else {
        0L
    }
    var tickCounter by remember { mutableStateOf(0L) }
    LaunchedEffect(lifecycleOwner, connectionState, frozenUptimeMs, connectionStartTimeMs) {
        if (frozenUptimeMs == null &&
            connectionState == ConnectionState.CONNECTED &&
            connectionStartTimeMs > 0L
        ) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                tickCounter++
                while (true) {
                    val elapsedMs = (System.currentTimeMillis() - connectionStartTimeMs).coerceAtLeast(0L)
                    val delayMs = (1000L - (elapsedMs % 1000L)).coerceIn(50L, 1000L)
                    delay(delayMs)
                    tickCounter++
                }
            }
        }
    }
    val showActiveUptime = connectionState == ConnectionState.CONNECTED || frozenUptimeMs != null
    val effectiveUptimeSecs = remember(tickCounter, connectionState, frozenUptimeMs, connectionStartTimeMs, fallbackUptimeSecs) {
        val frozen = frozenUptimeMs
        when {
            frozen != null -> (frozen / 1000L).coerceAtLeast(0L)
            connectionState == ConnectionState.CONNECTED && connectionStartTimeMs > 0L ->
                ((System.currentTimeMillis() - connectionStartTimeMs) / 1000L).coerceAtLeast(0L)
            connectionState == ConnectionState.CONNECTED -> fallbackUptimeSecs
            else -> 0L
        }
    }
    val formattedTime = remember(effectiveUptimeSecs, showActiveUptime, uptimeActiveColor, uptimeBaseColor) {
        if (!showActiveUptime) {
            buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White)) { append("00:00:00") }
            }
        } else if (effectiveUptimeSecs == -1L) {
            buildAnnotatedString { append("Syncing") }
        } else {
            val h = effectiveUptimeSecs / 3600
            val m = (effectiveUptimeSecs % 3600) / 60
            val s = effectiveUptimeSecs % 60

            fun androidx.compose.ui.text.AnnotatedString.Builder.appendTimeUnit(
                value: Long,
                forceColorAll: Boolean
            ) {
                val str = String.format(java.util.Locale.US, "%02d", value)
                if (forceColorAll) {
                    withStyle(SpanStyle(color = uptimeActiveColor)) { append(str) }
                } else if (value == 0L) {
                    withStyle(SpanStyle(color = uptimeBaseColor)) { append(str) }
                } else if (value < 10L) {
                    withStyle(SpanStyle(color = uptimeBaseColor)) { append(str[0].toString()) }
                    withStyle(SpanStyle(color = uptimeActiveColor)) { append(str[1].toString()) }
                } else {
                    withStyle(SpanStyle(color = uptimeActiveColor)) { append(str) }
                }
            }

            buildAnnotatedString {
                appendTimeUnit(h, forceColorAll = false)
                withStyle(SpanStyle(color = uptimeBaseColor)) { append(":") }
                appendTimeUnit(m, forceColorAll = effectiveUptimeSecs >= 3600)
                withStyle(SpanStyle(color = uptimeBaseColor)) { append(":") }
                appendTimeUnit(s, forceColorAll = effectiveUptimeSecs >= 60)
            }
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(subTileBgColor)
            .border(1.dp, subTileBorderColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (showActiveUptime && effectiveUptimeSecs == -1L) {
            ShimmerText(
                "Syncing",
                Color.Gray.copy(alpha = 0.5f),
                PrimaryCyan,
                subTileFontSize
            )
        } else {
            Text(
                text = formattedTime,
                fontSize = subTileFontSize,
                fontWeight = FontWeight.Bold,
                fontFamily = SoraFamily,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PowerControlButton(
    modifier: Modifier = Modifier,
    connectionState: ConnectionState,
    isConnected: Boolean,
    isConnecting: Boolean,
    isDisconnecting: Boolean,
    isKillSwitchWaiting: Boolean,
    isConnectEnabled: Boolean,
    powerIconSize: Dp,
    killSwitchAmber: Color,
    onClick: () -> Unit
) {
    val targetBtnAccent = when {
        isKillSwitchWaiting -> killSwitchAmber
        connectionState == ConnectionState.DISCONNECTING -> Color(0xFFFF5252)
        connectionState == ConnectionState.CANCELING -> Color.White
        else -> PrimaryCyan
    }

    val animatedBtnBgColor by animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> killSwitchAmber.copy(alpha = 0.16f)
            isConnected || isDisconnecting -> targetBtnAccent.copy(alpha = 0.15f)
            else -> SurfaceGlass
        },
        animationSpec = tween(durationMillis = 260),
        label = "btnBgColor"
    )
    val animatedBorderColor by animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> killSwitchAmber
            isConnected || isDisconnecting -> targetBtnAccent
            else -> BorderGlass
        },
        animationSpec = tween(durationMillis = 260),
        label = "borderColor"
    )
    val animatedIconColor by animateColorAsState(
        targetValue = when {
            isKillSwitchWaiting -> killSwitchAmber
            isConnected || isDisconnecting || isConnecting -> targetBtnAccent
            else -> Color.White
        },
        animationSpec = tween(durationMillis = 260),
        label = "iconColor"
    )

    val shouldPulse = isConnecting || isDisconnecting || isKillSwitchWaiting
    val pulseState = if (shouldPulse) {
        rememberInfiniteTransition(label = "btn_pulse").animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "pulse"
        )
    } else {
        null
    }
    val killSwitchGlowBrush = remember(killSwitchAmber) {
        Brush.radialGradient(
            colors = listOf(
                killSwitchAmber,
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(animatedBtnBgColor)
            .then(
                if (isKillSwitchWaiting) {
                    Modifier
                } else {
                    Modifier.border(
                        width = 1.dp,
                        color = animatedBorderColor,
                        shape = RoundedCornerShape(24.dp)
                    )
                }
            )
            .clickable(enabled = isConnectEnabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isKillSwitchWaiting && pulseState != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRect(
                            brush = killSwitchGlowBrush,
                            alpha = 0.16f + 0.14f * pulseState.value
                        )
                    }
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = 0.45f + 0.55f * pulseState.value }
                    .border(
                        width = 1.5.dp,
                        color = animatedBorderColor,
                        shape = RoundedCornerShape(24.dp)
                    )
            )
        }
        Icon(
            imageVector = Icons.Default.PowerSettingsNew,
            contentDescription = "Power",
            tint = animatedIconColor,
            modifier = Modifier
                .size(powerIconSize)
                .then(
                    if (pulseState != null) {
                        Modifier.graphicsLayer {
                            alpha = if (isKillSwitchWaiting) {
                                0.55f + 0.45f * pulseState.value
                            } else {
                                pulseState.value
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0D0D)
@Composable
fun DashboardPreview() {
        DashboardContent(
            uptimeFlow = MutableStateFlow(0L),
            connectionState = ConnectionState.DISCONNECTED,
            networkInfo = NetworkInfo("1.2.3.4", "Preview Country", "us"),
            filteredProfiles = emptyList(),
            activeProfile = null,
            rawSpeedFlow = remember { MutableStateFlow(Pair(0L, 0L)) },
            pingResult = null,
            selectedProtocol = "OpenConnect",
            onProtocolSelected = {},
            onStartVpn = {},
            onStopVpn = {},
            onResetState = {},
            onSelectServer = { _, _ -> },
            onDeleteServer = {},
            onDeleteSubGroup = {},
            onRenameSubGroup = { _, _ -> },
            onTestSinglePing = {},
            onTestAllV2rayPing = { _ -> },
            onSortV2ray = { _ -> },
            onDeleteInvalidV2ray = { _ -> },
            onUpdateSub = {},
            v2rayPingTabs = emptySet(),
            onAddServer = { _, _, _, _, _ -> },
            onUpdateServer = {},
            onTestPing = {},
            onRetryIpFetch = {},
            onCancelVpn = {},
            installedApps = emptyList(),
            onToggleAppSelection = {},
            isPerAppEnabled = false,
            isBypassMode = false,
            isRoutingPending = false,
            logsFlow = remember { MutableStateFlow(emptyList()) },
            onClearLogs = {},
            onSetPerAppEnabled = {},
            onSetBypassMode = {},
            onSelectAllApps = {},
            onDeselectAllApps = {},
            onReconnectWithLatestPolicy = {},
            onOpenDrawer = {},
            toastFlow = kotlinx.coroutines.flow.emptyFlow()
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
fun SplitTunnelingPreview() {
    dev.rouzbeh.hybridvpn.core.designsystem.OpenNestTheme {
        SplitTunnelingSheetContent(isPerAppEnabled = true, onEnable = {})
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
    val flagRegex = remember { Regex("[\\uD83C\\uDDE6-\\uD83C\\uDDFF]{2}") }
    val serverText = when {
        activeProfile != null && activeProfile.protocol == selectedProtocol.title -> normalizeStyledText(
            activeProfile.name.replace(
                flagRegex,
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
                    val initialNameFontSize = if (rowHeight < 50.dp) 13.sp else 14.sp
                    var nameFontSize by remember(text, initialNameFontSize) { mutableStateOf(initialNameFontSize) }
                    Text(
                        text = text,
                        color = if (isActive) PrimaryCyan else Color.Gray,
                        fontSize = nameFontSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { result ->
                            val minFontSize = 10.sp
                            if (result.hasVisualOverflow && nameFontSize.value > minFontSize.value) {
                                nameFontSize = (nameFontSize.value - 1f).coerceAtLeast(minFontSize.value).sp
                            }
                        },
                        fontFamily = SoraFamily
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
                items(profiles) { profile ->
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AutoFitSingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    fontWeight: FontWeight = FontWeight.SemiBold,
    fontFamily: FontFamily = SoraFamily,
    candidateFontSizes: List<TextUnit> = listOf(14.sp, 13.2.sp, 12.4.sp, 11.6.sp),
    enableMarquee: Boolean = false
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseStyle = remember(color, fontWeight, fontFamily) {
        TextStyle(
            color = color,
            fontWeight = fontWeight,
            fontFamily = fontFamily
        )
    }

    BoxWithConstraints(modifier = modifier) {
        val maxWidthPx = constraints.maxWidth
        val (resolvedFontSize, needsMarquee) = remember(
            text,
            maxWidthPx,
            baseStyle,
            candidateFontSizes,
            enableMarquee,
            density.density,
            density.fontScale
        ) {
            if (maxWidthPx <= 0 || maxWidthPx == Constraints.Infinity) {
                (candidateFontSizes.firstOrNull() ?: 14.sp) to false
            } else {
                var chosen: TextUnit? = null
                for (candidate in candidateFontSizes) {
                    val result = textMeasurer.measure(
                        text = text,
                        style = baseStyle.copy(fontSize = candidate),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                    if (result.size.width <= maxWidthPx) {
                        chosen = candidate
                        break
                    }
                }
                if (chosen != null) {
                    chosen to false
                } else {
                    (candidateFontSizes.lastOrNull() ?: 11.6.sp) to enableMarquee
                }
            }
        }

        Text(
            text = text,
            style = baseStyle.copy(fontSize = resolvedFontSize),
            maxLines = 1,
            softWrap = false,
            overflow = if (needsMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = if (needsMarquee) {
                Modifier.basicMarquee(
                    iterations = Int.MAX_VALUE,
                    initialDelayMillis = 1600,
                    repeatDelayMillis = 2400,
                    velocity = 28.dp
                )
            } else {
                Modifier
            }
        )
    }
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
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseStyle = remember(resolvedColor, fontWeight, fontFamily) {
        TextStyle(
            color = resolvedColor,
            fontWeight = fontWeight,
            fontFamily = fontFamily
        )
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = when (textAlign) {
            TextAlign.Start, TextAlign.Left -> Alignment.CenterStart
            TextAlign.End, TextAlign.Right -> Alignment.CenterEnd
            else -> Alignment.Center
        }
    ) {
        val maxWidthPx = constraints.maxWidth
        val resolvedFontSize = remember(
            text,
            maxWidthPx,
            baseStyle,
            maxFontSize,
            minFontSize,
            stepSp,
            density.density,
            density.fontScale
        ) {
            if (maxWidthPx <= 0 || maxWidthPx == Constraints.Infinity || maxFontSize.value <= minFontSize.value) {
                maxFontSize
            } else {
                val safeStep = stepSp.coerceAtLeast(0.25f)
                var chosen = minFontSize
                var currentSp = maxFontSize.value
                while (currentSp >= minFontSize.value - 0.001f) {
                    val candidate = currentSp.coerceAtLeast(minFontSize.value).sp
                    val result = textMeasurer.measure(
                        text = text,
                        style = baseStyle.copy(fontSize = candidate),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                    if (result.size.width <= maxWidthPx) {
                        chosen = candidate
                        break
                    }
                    if (currentSp <= minFontSize.value + 0.001f) break
                    currentSp = (currentSp - safeStep).coerceAtLeast(minFontSize.value)
                }
                chosen
            }
        }

        Text(
            text = text,
            style = baseStyle.copy(fontSize = resolvedFontSize),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign
        )
    }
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

    val flagRegex = remember { Regex("[\\uD83C\\uDDE6-\\uD83C\\uDDFF]{2}") }
    val flags = remember(profile.name) { flagRegex.findAll(profile.name).map { it.value }.toList() }
    val infoDisplayName = remember(profile.name, profile.protocol, profile.username) {
        if (profile.protocol == "v2rayNG" && profile.username.startsWith("sub:")) {
            InfoRemarkClassifier.formatInfoConfigDisplayName(profile.name)
        } else {
            null
        }
    }
    val rawClean = remember(profile.name) {
        val stripped = profile.name.replace(flagRegex, "").trim()
        // Apply font normalization (optional stylized -> plain) but keep emojis
        normalizeStyledText(stripped).trim()
    }
    val displayName = infoDisplayName ?: rawClean

    val context = LocalContext.current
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
    val flagBitmaps = remember(context, countryCodes) {
        countryCodes.take(2).mapNotNull { code -> BundledFlags.getFlagBitmap(context, code) }
    }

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
            .then(
                // Servers that failed their ping (-1) can't be selected for connecting.
                if (profile.ping == -1L) {
                    Modifier.clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onShowToast("This server is unreachable right now\nPick another server or retest its ping.")
                    }
                } else {
                    Modifier.clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                }
            )
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        var isPinging by remember { mutableStateOf(false) }
        LaunchedEffect(profile.ping) {
            isPinging = false
        }
        val effectiveIsPinging = isPinging || isExternalPinging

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
                Box(
                    modifier = Modifier
                        .width(68.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.30f))
                        .border(1.dp, BorderGlass.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                        .clickable {
                            if (effectiveIsPinging) return@clickable
                            if (profile.protocol != "v2rayNG") {
                                isPinging = true
                            }
                            onPingClick()
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = effectiveIsPinging,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(220, delayMillis = 90)) togetherWith
                                    fadeOut(animationSpec = tween(90))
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
                            val isFailed = profile.ping == -1L
                            val isUntested = profile.ping == 0L
                            val pText = when {
                                isFailed -> "-1"
                                isUntested -> "Test"
                                else -> "${profile.ping} ms"
                            }
                            val pColor = when {
                                isFailed -> Color(0xFFFF5252)
                                isUntested -> Color(0xFF9E9E9E)
                                else -> PrimaryCyan
                            }
                            Text(
                                text = pText,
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
                    .clickable {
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
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp, top = 8.dp)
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
        val displayTitle = if (currentProtocol.title == "OpenConnect") "AnyConnect" else currentProtocol.title
        Text(
            text = if (editingProfile == null) "New $displayTitle Profile" else "Edit Profile",
            color = TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = SoraFamily
        )
        Spacer(modifier = Modifier.height(24.dp))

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
                // Top: Interface Card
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

                // Bottom: Import buttons row (matching V2rayNG)
                if (editingProfile == null) {
                    Spacer(modifier = Modifier.height(16.dp))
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

        Spacer(modifier = Modifier.height(24.dp))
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
                                    if (input.startsWith("http://") || input.startsWith("https://")) {
                                        it.username == "sub:$input"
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
                        val finalPassword = if (currentProtocol == VpnProtocolDisplay.V2rayNG && (serverAddress.startsWith("http://") || serverAddress.startsWith("https://"))) serverAddress else EmojiFilter.strip(password)
                        onAdd(name, serverAddress, EmojiFilter.strip(username), finalPassword, currentProtocol.title)
                    } else {
                        onUpdate(
                            editingProfile.copy(
                                name = name,
                                serverAddress = serverAddress,
                                username = if (currentProtocol == VpnProtocolDisplay.OpenConnect) EmojiFilter.strip(username) else username,
                                password = if (currentProtocol == VpnProtocolDisplay.OpenConnect) EmojiFilter.strip(password) else password,
                                protocol = currentProtocol.title
                            )
                        )
                    }
                    onClose()
                }
            },
            enabled = isButtonEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PrimaryCyan,
                disabledContainerColor = SurfaceGlass
            ),
            shape = RoundedCornerShape(16.dp),
            // NEW: Retain the glass border and dim text when disabled
            border = if (isButtonEnabled) null else androidx.compose.foundation.BorderStroke(
                1.dp,
                BorderGlass
            )
        ) {
            Text(
                text = if (editingProfile == null) "Add" else "Apply",
                color = if (isButtonEnabled) BackgroundDark else TextSecondary, // TextSecondary is gray
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = SoraFamily
            )
        }

        if (editingProfile != null && onDelete != null) {
            Spacer(modifier = Modifier.height(12.dp))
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

        CustomGlassToast(
            message = localSheetToast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 24.dp)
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
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateAnim by transition.animateFloat(
        initialValue = 0f, targetValue = 1000f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer_anim"
    )

    val brush = Brush.linearGradient(
        colors = listOf(baseColor, shimmerColor, baseColor),
        start = Offset(translateAnim - 200f, translateAnim - 200f),
        end = Offset(translateAnim, translateAnim)
    )

    Text(
        text = text,
        fontSize = fontSize,
        fontWeight = FontWeight.Black,
        fontFamily = SoraFamily,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(brush = brush)
    )
}

@Composable
fun SmoothTypingDots(textStyle: androidx.compose.ui.text.TextStyle) {
    val infiniteTransition =
        androidx.compose.animation.core.rememberInfiniteTransition(label = "dots")
    val alpha1 = infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(
                500,
                delayMillis = 0
            ), androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "d1"
    )
    val alpha2 = infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(
                500,
                delayMillis = 150
            ), androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "d2"
    )
    val alpha3 = infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(
                500,
                delayMillis = 300
            ), androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "d3"
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            ".",
            color = Color.White,
            fontSize = 14.sp,
            style = textStyle,
            modifier = Modifier.graphicsLayer { alpha = alpha1.value }
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            ".",
            color = Color.White,
            fontSize = 14.sp,
            style = textStyle,
            modifier = Modifier.graphicsLayer { alpha = alpha2.value }
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            ".",
            color = Color.White,
            fontSize = 14.sp,
            style = textStyle,
            modifier = Modifier.graphicsLayer { alpha = alpha3.value }
        )
    }
}

@Composable
fun NetworkInfoCard(
    modifier: Modifier = Modifier,
    networkInfo: NetworkInfo,
    connectionState: ConnectionState,
    isWaitingForNetwork: Boolean = false,
    onMoreClick: () -> Unit,
    onRetryClick: () -> Unit,
    isCompact: Boolean = false
) {
    val contrastMatrix = remember {
        ColorMatrix().apply {
            setToScale(1.15f, 1.15f, 1.15f, 1f)
        }
    }

    var ipVisible by remember(connectionState) { mutableStateOf(connectionState == ConnectionState.CONNECTED) }

    val isTransitioning =
        connectionState == ConnectionState.CONNECTING || connectionState == ConnectionState.RECONNECTING || connectionState == ConnectionState.DISCONNECTING || connectionState == ConnectionState.CANCELING
    val isConnected = connectionState == ConnectionState.CONNECTED
    val isKillSwitchWaiting = isConnected && isWaitingForNetwork
    val cardBorderColor by animateColorAsState(
        targetValue = if (isKillSwitchWaiting) Color(0xFFFBBF24).copy(alpha = 0.55f) else BorderGlass,
        animationSpec = tween(260),
        label = "networkCardBorder"
    )
    val killSwitchScrimAlpha by animateFloatAsState(
        targetValue = if (isKillSwitchWaiting) 0.52f else 0f,
        animationSpec = tween(260),
        label = "networkCardKillSwitchScrim"
    )
    // Animate ("...") only during active transitions or explicit "Detecting..." state;
    // static unresolved states ("Unknown", "0.0.0.0", "127.0.0.1") must not spin forever.
    val isActivelyDetecting = networkInfo.ip == "Detecting..." || networkInfo.location == "Detecting..."
    val showLoading = isTransitioning || isActivelyDetecting
    // Coarse "which flag" key: drive AnimatedContent so the new VPN flag
    // cross-fades together with the IP and location text in one atomic step.
    val context = LocalContext.current
    val effectiveFlagCode = remember(networkInfo.flagCode, networkInfo.location) {
        val normalized = BundledFlags.normalizeCode(networkInfo.flagCode)
        if (normalized != null) {
            normalized
        } else if (networkInfo.location.isNotBlank() && networkInfo.location != "Unknown" && networkInfo.location != "Detecting..." && !networkInfo.location.contains("Unavailable")) {
            val locName = networkInfo.location
            val resolved = java.util.Locale.getISOCountries().firstOrNull { iso ->
                val loc = java.util.Locale("", iso)
                loc.displayCountry.equals(locName, ignoreCase = true) ||
                loc.getDisplayCountry(java.util.Locale.ENGLISH).equals(locName, ignoreCase = true)
            }?.lowercase()
            BundledFlags.normalizeCode(resolved) ?: "un"
        } else {
            "un"
        }
    }
    val flagKey = remember(effectiveFlagCode, showLoading) {
        if (showLoading) "__loading__" else effectiveFlagCode
    }

    val customFont = SoraFamily
    val textShadow = TextStyle(
        fontFamily = customFont,
        shadow = Shadow(color = Color.Black, offset = Offset(2f, 3f), blurRadius = 4f)
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(SurfaceGlass)
            .border(1.dp, cardBorderColor, RoundedCornerShape(24.dp))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = flagKey,
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
                label = "flag_crossfade",
                modifier = Modifier.matchParentSize()
            ) { key ->
                val flagBitmap = remember(context, key) {
                    if (key != "un" && key != "__loading__" && key.isNotBlank()) {
                        BundledFlags.getFlagBitmap(context, key)
                    } else {
                        null
                    }
                }
                if (flagBitmap != null) {
                    Box(modifier = Modifier.matchParentSize()) {
                        Box(Modifier.matchParentSize().background(SurfaceDark))
                        androidx.compose.foundation.Image(
                            bitmap = flagBitmap,
                            contentDescription = "Flag Background",
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(contrastMatrix),
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                            modifier = Modifier
                                .matchParentSize()
                                .alpha(0.9f)
                        )
                    }
                } else {
                    // No flag (loading / un / unmapped) — keep a muted placeholder so the
                    // gradient animation doesn't flash a missing image.
                    Box(Modifier.matchParentSize().background(SurfaceDark))
                }
            }

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to SurfaceDark.copy(alpha = 0.8f),
                            0.35f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to SurfaceDark.copy(alpha = 0.9f)
                        )
                    )
            )

            if (killSwitchScrimAlpha > 0.005f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(SurfaceDark.copy(alpha = killSwitchScrimAlpha))
                )
            }

            Box(modifier = Modifier
                .matchParentSize()
                .padding(if (isCompact) 14.dp else 20.dp)) {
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
                val isUnavailableOrError = hasError || isExitUnavailable
                val showRetryIcon = isUnavailableOrError && !showLoading
                val showSpinner = showLoading && isActivelyDetecting

                // Reserve 44dp at end when 36dp retry button / spinner is visible so IP row never overlaps it.
                val ipRowEndPadding = if (showRetryIcon || showSpinner) 44.dp else 0.dp

                // Top: IP Address
                // Always keep targetState a Pair<String, Boolean> so AnimatedContent
                // never has to reconcile two different state types during the
                // loading<->resolved crossfade (that mismatch caused a
                // ClassCastException crash). A sentinel first value marks loading.
                AnimatedContent(
                    targetState = if (showLoading) ("__loading__" to false) else (networkInfo.ip to ipVisible),
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
                    label = "ip_crossfade",
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(end = ipRowEndPadding)
                ) { ipState ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (isConnected) "Virtual IP: " else "Public IP: ",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            softWrap = false,
                            style = textShadow
                        )
                        if (ipState.first == "__loading__") {
                            SmoothTypingDots(textStyle = textShadow)
                        } else {
                            val rawIp = ipState.first
                            val isDetecting = rawIp == "Detecting..." || (networkInfo.location == "Detecting..." && (rawIp == "Unknown" || rawIp == "0.0.0.0" || rawIp.isBlank()))
                            val isUnavailable = !isDetecting && (rawIp == "Unavailable" || rawIp == "Unknown" || rawIp == "0.0.0.0" || rawIp.isBlank())
                            val ip = when {
                                isDetecting -> "Detecting..."
                                isUnavailable -> "Unavailable"
                                else -> rawIp
                            }
                            val visible = ipState.second
                            val displayIp = if (visible || isDetecting || isUnavailable) ip else ip.replace(
                                Regex("[A-Za-z0-9]"),
                                "*"
                            )
                            val ipFontSize = when {
                                ip.length > 32 -> 10.sp
                                ip.length > 24 -> 11.sp
                                ip.length > 18 -> 12.sp
                                else -> 14.sp
                            }
                            Text(
                                text = displayIp,
                                color = Color.White,
                                fontSize = ipFontSize,
                                fontWeight = FontWeight.Bold,
                                style = textShadow,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (!isDetecting && !isUnavailable) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = "Toggle IP",
                                    tint = PrimaryCyan,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .bounceClick { ipVisible = !ipVisible }
                                )
                            }
                        }
                    }
                }

                // Bottom: Location — same fix as the IP row: a stable
                // Pair<String, Boolean> targetState (second = loading flag) so the
                // content lambda never receives a bare String mid-crossfade.
                AnimatedContent(
                    targetState = if (showLoading) ("__loading__" to true) else (networkInfo.location to false),
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
                    label = "location_crossfade",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                ) { locState ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Location: ",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            softWrap = false,
                            style = textShadow
                        )
                        if (locState.second) {
                            SmoothTypingDots(textStyle = textShadow)
                        } else {
                            Text(
                                text = locState.first,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = textShadow,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Outlined.Info,
                                contentDescription = "Info",
                                tint = PrimaryCyan,
                                modifier = Modifier
                                    .size(20.dp)
                                    .bounceClick { onMoreClick() }
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = isKillSwitchWaiting,
                    enter = fadeIn(tween(240)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    val amberPulse = rememberInfiniteTransition(label = "ks_card_pulse")
                        .animateFloat(
                            initialValue = 0.35f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
                            label = "ks_dot"
                        )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF1F1606).copy(alpha = 0.88f))
                            .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(
                                horizontal = if (isCompact) 10.dp else 12.dp,
                                vertical = if (isCompact) 5.dp else 7.dp
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .graphicsLayer { alpha = amberPulse.value }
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
                            text = "Kill-Switch Active • Waiting for network",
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
}

@Composable
fun RoutingSelectorButton(
    modifier: Modifier = Modifier,
    currentMode: String = "Global - All Apps",
    isEnabled: Boolean,
    rowHeight: Dp = 64.dp,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight)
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
            Text(
                text = currentMode,
                color = PrimaryCyan,
                fontSize = when {
                    rowHeight < 50.dp -> if (currentMode.contains("except")) 11.5.sp else 13.sp
                    currentMode.contains("except") -> 12.5.sp
                    else -> 14.sp
                },
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                fontFamily = SoraFamily
            )
        }
        Icon(
            imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.AltRoute,
            contentDescription = "Split Tunneling",
            tint = PrimaryCyan,
            modifier = Modifier.size(
                if (rowHeight < 50.dp) 20.dp else if (rowHeight < 56.dp) 22.dp else 24.dp
            )
        )
    }
}

private object AppIconBitmapCache : LruCache<String, ImageBitmap>(160)

@Composable
private fun AppIconThumbnail(
    packageName: String,
    iconDrawable: Drawable?,
    appName: String,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val iconPx = remember(density) {
        with(density) { 44.dp.roundToPx().coerceIn(64, 192) }
    }
    val cacheKey = "$packageName@$iconPx"
    val cachedBitmap = remember(cacheKey) { AppIconBitmapCache.get(cacheKey) }

    val imageBitmapState = produceState<ImageBitmap?>(
        initialValue = cachedBitmap,
        key1 = cacheKey,
        key2 = iconDrawable
    ) {
        if (cachedBitmap != null) {
            value = cachedBitmap
            return@produceState
        }
        if (iconDrawable == null) {
            value = null
            return@produceState
        }
        val bitmap = withContext(Dispatchers.Default) {
            runCatching {
                val safeDrawable = iconDrawable.constantState?.newDrawable()?.mutate() ?: iconDrawable
                val bmp = safeDrawable.toBitmap(
                    width = iconPx,
                    height = iconPx,
                    config = Bitmap.Config.ARGB_8888
                )
                val imgBitmap = bmp.asImageBitmap()
                AppIconBitmapCache.put(cacheKey, imgBitmap)
                imgBitmap
            }.getOrNull()
        }
        value = bitmap
    }

    val currentBitmap = imageBitmapState.value

    Box(
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (currentBitmap != null) {
            Image(
                bitmap = currentBitmap,
                contentDescription = appName,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .clip(RoundedCornerShape(9.dp)),
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High
            )
        } else {
            Icon(
                imageVector = Icons.Default.Android,
                contentDescription = appName,
                tint = PrimaryCyan.copy(alpha = 0.45f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun SplitTunnelingSheetContent(
    isPerAppEnabled: Boolean,
    onEnable: () -> Unit,
    connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    onShowToast: (String) -> Unit = {},
    onShowDisconnectWarning: (String) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 24.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.20f))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PrimaryCyan.copy(alpha = 0.12f))
                    .border(1.dp, PrimaryCyan.copy(alpha = 0.30f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.AltRoute,
                    contentDescription = null,
                    tint = PrimaryCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Split Tunneling Settings",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SoraFamily
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Per-app traffic routing rules",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    fontFamily = SoraFamily
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF0F172A).copy(alpha = 0.85f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Per-App Routing",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = SoraFamily
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Route selected apps through VPN or allow them to bypass it directly.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontFamily = SoraFamily
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                androidx.compose.material3.Switch(
                    checked = isPerAppEnabled,
                    onCheckedChange = {
                        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                            LockActionOutcome.ALLOW -> if (it) onEnable()
                            LockActionOutcome.SHOW_LOCK_WARNING -> {
                                onShowDisconnectWarning("Cannot modify Split Tunneling while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                            }
                            LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                        }
                    },
                    colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = PrimaryCyan,
                        checkedTrackColor = PrimaryCyan.copy(alpha = 0.5f),
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = SurfaceDark
                    )
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun AppRoutingScreen(
    apps: List<dev.rouzbeh.hybridvpn.data.model.AppInfo>,
    isPerAppEnabled: Boolean,
    isBypassMode: Boolean,
    isPending: Boolean,
    onReconnect: () -> Unit,
    onBypassModeChange: (Boolean) -> Unit,
    onToggleApp: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onDisablePerApp: () -> Unit,
    onSelectAllApps: () -> Unit,
    onDeselectAllApps: () -> Unit,
    connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    onShowDisconnectWarning: (String) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showSystemApps by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(SplitAppFilter.ALL) }
    var showMenu by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            kotlinx.coroutines.delay(4000)
            toastMessage = null
        }
    }

    val selectedCount = remember(apps) { countSelectedApps(apps) { it.isSelected } }
    val visibleAllCount = remember(apps, showSystemApps) {
        countVisibleApps(
            items = apps,
            showSystemApps = showSystemApps,
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { it.isSelected }
        )
    }

    val filteredApps = remember(apps, showSystemApps, searchQuery, selectedFilter) {
        filterApps(
            items = apps,
            query = searchQuery,
            filter = selectedFilter,
            showSystemApps = showSystemApps,
            nameOf = { it.appName },
            packageOf = { it.packageName },
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { it.isSelected }
        )
    }

    val subtitleText = remember(isPerAppEnabled, isBypassMode, selectedCount, apps.size) {
        formatRoutingSubtitle(
            isPerAppEnabled = isPerAppEnabled,
            isBypassMode = isBypassMode,
            selectedCount = selectedCount,
            totalLoadedCount = apps.size
        )
    }

    val handleAppToggle: (String) -> Unit = { pkg ->
        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
            LockActionOutcome.ALLOW -> onToggleApp(pkg)
            LockActionOutcome.SHOW_LOCK_WARNING -> {
                onShowDisconnectWarning("Cannot modify app routing while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
            }
            LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BackHandler(enabled = true) { onNavigateBack() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BackgroundDark)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) { /* Consume touches to prevent pass-through */ }
        ) {
            // Ambient radial glow matching SettingsFullScreenScaffold
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .align(Alignment.TopCenter)
            ) {
                val center = Offset(size.width / 2f, 0f)
                val radius = size.width * 0.85f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            PrimaryCyan.copy(alpha = 0.10f),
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
                    .imePadding()
            ) {
                // Glass Top Header Bar
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 40dp circular glass back button
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                                .clickable { onNavigateBack() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Split Tunneling",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitleText,
                                color = PrimaryCyan.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontFamily = SoraFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // Trailing 40dp circular glass overflow menu button
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                                    .clickable { showMenu = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Options",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            androidx.compose.material3.DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                modifier = Modifier
                                    .background(Color(0xFF0F172A))
                                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("Select All", color = Color.White, fontFamily = SoraFamily) },
                                        onClick = {
                                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                LockActionOutcome.ALLOW -> {
                                                    onSelectAllApps()
                                                    showMenu = false
                                                }
                                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                    showMenu = false
                                                    onShowDisconnectWarning("Cannot modify app routing while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                }
                                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> {
                                                    showMenu = false
                                                }
                                            }
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("Deselect All", color = Color.White, fontFamily = SoraFamily) },
                                        onClick = {
                                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                LockActionOutcome.ALLOW -> {
                                                    onDeselectAllApps()
                                                    showMenu = false
                                                }
                                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                    showMenu = false
                                                    onShowDisconnectWarning("Cannot modify app routing while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                }
                                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> {
                                                    showMenu = false
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = Color.White.copy(alpha = 0.07f)
                    )
                }

                // Pending Reconnect Banner
                androidx.compose.animation.AnimatedVisibility(
                    visible = isPending,
                    enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                    exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFFFD700).copy(alpha = 0.12f))
                            .border(1.dp, Color(0xFFFFD700).copy(alpha = 0.40f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFFFD700),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Routing changes apply after reconnect",
                            color = Color(0xFFFFD700),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = SoraFamily,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = PrimaryCyan.copy(alpha = 0.20f),
                            border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.50f)),
                            modifier = Modifier.clickable { onReconnect() }
                        ) {
                            Text(
                                text = "RECONNECT",
                                color = PrimaryCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Compact Glass Routing Control Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF0F172A).copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        // Row 1: Per-App VPN Master Switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Per-App Routing",
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = SoraFamily
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = "Info",
                                        tint = TextSecondary,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable {
                                                toastMessage = "Disable this option to have all apps use the VPN."
                                            }
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (isPerAppEnabled) "Selective application tunneling active" else "All apps route through VPN",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    fontFamily = SoraFamily
                                )
                            }
                            androidx.compose.material3.Switch(
                                checked = isPerAppEnabled,
                                onCheckedChange = {
                                    when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                        LockActionOutcome.ALLOW -> if (!it) onDisablePerApp()
                                        LockActionOutcome.SHOW_LOCK_WARNING -> {
                                            onShowDisconnectWarning("Cannot modify Split Tunneling while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                        }
                                        LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                    }
                                },
                                colors = androidx.compose.material3.SwitchDefaults.colors(
                                    checkedThumbColor = PrimaryCyan,
                                    checkedTrackColor = PrimaryCyan.copy(alpha = 0.5f),
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = SurfaceDark
                                )
                            )
                        }

                        HorizontalDivider(
                            color = Color.White.copy(alpha = 0.07f),
                            modifier = Modifier.padding(vertical = 12.dp)
                        )

                        // Row 2: Segmented Routing Mode Selector (Two Glass Pills)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isAllowSelected = !isBypassMode
                            val allowPillBg = if (isAllowSelected) PrimaryCyan.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f)
                            val allowPillBorder = if (isAllowSelected) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)
                            val allowPillText = if (isAllowSelected) Color.White else Color(0xFF94A3B8)

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = allowPillBg,
                                border = BorderStroke(1.dp, allowPillBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (isBypassMode) {
                                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                LockActionOutcome.ALLOW -> onBypassModeChange(false)
                                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                    onShowDisconnectWarning("Cannot modify Split Tunneling while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                }
                                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                            }
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    FitSingleLineText(
                                        text = "Allow Only",
                                        color = allowPillText,
                                        maxFontSize = 13.sp,
                                        minFontSize = 10.5.sp,
                                        fontWeight = if (isAllowSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }

                            val isBypassSelected = isBypassMode
                            val bypassPillBg = if (isBypassSelected) PrimaryCyan.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f)
                            val bypassPillBorder = if (isBypassSelected) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)
                            val bypassPillText = if (isBypassSelected) Color.White else Color(0xFF94A3B8)

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = bypassPillBg,
                                border = BorderStroke(1.dp, bypassPillBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (!isBypassMode) {
                                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                LockActionOutcome.ALLOW -> onBypassModeChange(true)
                                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                    onShowDisconnectWarning("Cannot modify Split Tunneling while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                }
                                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                            }
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    FitSingleLineText(
                                        text = "Bypass Selected",
                                        color = bypassPillText,
                                        maxFontSize = 13.sp,
                                        minFontSize = 10.5.sp,
                                        fontWeight = if (isBypassSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Concise 1-line helper caption underneath explaining the active mode cleanly
                        Text(
                            text = if (isBypassMode) {
                                "Selected apps will bypass the VPN directly."
                            } else {
                                "Only selected apps will route through the VPN."
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontFamily = SoraFamily
                        )

                        // Subtle amber inline hint for fail-closed ALLOW mode when 0 apps selected
                        if (isPerAppEnabled && !isBypassMode && selectedCount == 0) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFFFD700).copy(alpha = 0.10f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFFFD700),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Select at least one app before connecting in Allow mode.",
                                    color = Color(0xFFFFD700),
                                    fontSize = 11.sp,
                                    fontFamily = SoraFamily
                                )
                            }
                        }
                    }
                }

                // Glass Search Bar
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0F172A).copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 14.sp,
                            fontFamily = SoraFamily,
                            textDirection = TextDirection.Ltr
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(PrimaryCyan),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { innerTextField ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Search",
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search apps or package name...",
                                            color = TextSecondary,
                                            fontSize = 14.sp,
                                            fontFamily = SoraFamily
                                        )
                                    }
                                    innerTextField()
                                }
                                if (searchQuery.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear",
                                        tint = TextSecondary,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clickable { searchQuery = "" }
                                    )
                                }
                            }
                        }
                    )
                }

                // Compact horizontal row of glass filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1. All chip
                    val isAllSelected = selectedFilter == SplitAppFilter.ALL
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isAllSelected) PrimaryCyan.copy(alpha = 0.18f) else Color(0xFF0F172A).copy(alpha = 0.80f),
                        border = BorderStroke(1.dp, if (isAllSelected) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.clickable { selectedFilter = SplitAppFilter.ALL }
                    ) {
                        Text(
                            text = "All ($visibleAllCount)",
                            color = if (isAllSelected) PrimaryCyan else Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = if (isAllSelected) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = SoraFamily,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }

                    // 2. Selected chip
                    val isSelectedTab = selectedFilter == SplitAppFilter.SELECTED
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelectedTab) PrimaryCyan.copy(alpha = 0.18f) else Color(0xFF0F172A).copy(alpha = 0.80f),
                        border = BorderStroke(1.dp, if (isSelectedTab) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.clickable { selectedFilter = SplitAppFilter.SELECTED }
                    ) {
                        Text(
                            text = "Selected ($selectedCount)",
                            color = if (isSelectedTab) PrimaryCyan else Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = if (isSelectedTab) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = SoraFamily,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }

                    // 3. System toggle chip
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (showSystemApps) PrimaryCyan.copy(alpha = 0.18f) else Color(0xFF0F172A).copy(alpha = 0.80f),
                        border = BorderStroke(1.dp, if (showSystemApps) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.clickable { showSystemApps = !showSystemApps }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            if (showSystemApps) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = "System",
                                color = if (showSystemApps) PrimaryCyan else Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontWeight = if (showSystemApps) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = SoraFamily,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // App List or Empty/Loading State
                if (apps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color(0xFF0F172A).copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    color = PrimaryCyan,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Loading installed apps...",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = SoraFamily
                                )
                            }
                        }
                    }
                } else if (filteredApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color(0xFF0F172A).copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "No apps match your filter",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = SoraFamily
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Try adjusting your search query or filter selection.",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    fontFamily = SoraFamily,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = PrimaryCyan.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.50f)),
                                    modifier = Modifier.clickable {
                                        searchQuery = ""
                                        selectedFilter = SplitAppFilter.ALL
                                    }
                                ) {
                                    Text(
                                        text = "Reset Filters",
                                        color = PrimaryCyan,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = SoraFamily,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            val cardBg = if (app.isSelected) PrimaryCyan.copy(alpha = 0.12f) else Color(0xFF0F172A).copy(alpha = 0.78f)
                            val cardBorder = if (app.isSelected) PrimaryCyan.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f)

                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cardBg,
                                border = BorderStroke(1.dp, cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { handleAppToggle(app.packageName) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppIconThumbnail(
                                        packageName = app.packageName,
                                        iconDrawable = app.icon,
                                        appName = app.appName
                                    )

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = app.appName,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = SoraFamily,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (app.isSystemApp) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = Color.White.copy(alpha = 0.08f),
                                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
                                                ) {
                                                    Text(
                                                        text = "System",
                                                        color = Color(0xFF94A3B8),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        fontFamily = SoraFamily,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = app.packageName,
                                            color = Color(0xFF94A3B8),
                                            fontSize = 11.sp,
                                            fontFamily = SoraFamily,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))

                                    androidx.compose.material3.Checkbox(
                                        checked = app.isSelected,
                                        onCheckedChange = { handleAppToggle(app.packageName) },
                                        colors = androidx.compose.material3.CheckboxDefaults.colors(
                                            checkedColor = PrimaryCyan,
                                            checkmarkColor = BackgroundDark,
                                            uncheckedColor = TextSecondary
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            CustomGlassToast(message = toastMessage, modifier = Modifier.align(Alignment.BottomCenter))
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
        Box(
            modifier = Modifier
                .size(barHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceGlass)
                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onOpenDrawer() },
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
    onRenameSubGroup: (String, String) -> Unit,
    onTestSinglePing: (VpnProfile) -> Unit,
    onTestAllV2rayPing: (String) -> Unit,
    onSortV2ray: (String) -> Unit,
    onDeleteInvalidV2ray: (String) -> Unit,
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
    onMoveV2rayTab: (List<String>, String, Int) -> Unit = { _, _, _ -> },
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

    var isReorderMode by androidx.compose.runtime.remember { mutableStateOf(false) }
    var expandedTabMenu by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    var renamingSubKey by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }

    val selectedTab = androidx.compose.runtime.remember(v2raySelectedTab, tabOrder) {
        V2rayTabOrderResolver.resolveEffectiveSelectedTab(v2raySelectedTab, tabOrder)
    }

    val menuState = androidx.compose.runtime.remember(selectedTab, v2rayPingTabs) {
        V2rayTabMenuPolicy.resolveMenuState(selectedTab, v2rayPingTabs)
    }

    androidx.compose.runtime.LaunchedEffect(isReorderMode, tabOrder.size) {
        if (isReorderMode && tabOrder.size <= 1) {
            isReorderMode = false
        }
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
        subscriptionHeaderMetas
    ) {
        if (protocol == "v2rayNG" && selectedTab != V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
            val subUrlKey = selectedTab.removePrefix("sub:").trim()
            InfoRemarkClassifier.resolveSubscriptionBannerMeta(
                headerMeta = subscriptionHeaderMetas[subUrlKey],
                profileNames = displayServers.map { it.name }
            )
        } else {
            null
        }
    }

    val accentColor = PrimaryCyan

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundDark)
    ) {
        // Subtle ambient top radial glow matching SettingsFullScreenScaffold
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp)
                .align(Alignment.TopCenter)
        ) {
            val center = Offset(size.width / 2f, 0f)
            val radius = size.width * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.09f),
                        accentColor.copy(alpha = 0.03f),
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
                            .clickable {
                                if (isReorderMode) isReorderMode = false else onNavigateBack()
                            },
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

                    if (!isReorderMode) {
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
                                        modifier = Modifier
                                            .background(Color(0xFF0F172A))
                                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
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
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Delete invalid config", color = Color(0xFFE53935), fontFamily = SoraFamily) },
                                                leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Delete, contentDescription = null, tint = Color(0xFFE53935)) },
                                                onClick = {
                                                    val tab = selectedTab
                                                    showV2rayMenu = false
                                                    when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                        LockActionOutcome.ALLOW -> onDeleteInvalidV2ray(tab)
                                                        LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                            onShowDisconnectWarning("Cannot delete servers while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                        }
                                                        LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // Reorder mode
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Reorder Tabs",
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Move selected tab left or right",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontFamily = SoraFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val currentIndex = tabOrder.indexOf(selectedTab)

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (currentIndex > 0) 0.08f else 0.03f))
                                    .border(1.dp, Color.White.copy(alpha = if (currentIndex > 0) 0.15f else 0.06f), CircleShape)
                                    .clickable(enabled = currentIndex > 0) {
                                        onMoveV2rayTab(tabOrder, selectedTab, -1)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Move Left",
                                    tint = if (currentIndex > 0) accentColor else Color.Gray,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (currentIndex in 0 until tabOrder.size - 1) 0.08f else 0.03f))
                                    .border(1.dp, Color.White.copy(alpha = if (currentIndex in 0 until tabOrder.size - 1) 0.15f else 0.06f), CircleShape)
                                    .clickable(enabled = currentIndex in 0 until tabOrder.size - 1) {
                                        onMoveV2rayTab(tabOrder, selectedTab, +1)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Move Right",
                                    tint = if (currentIndex in 0 until tabOrder.size - 1) accentColor else Color.Gray,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(accentColor.copy(alpha = 0.15f))
                                    .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .clickable { isReorderMode = false }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Done",
                                    color = accentColor,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = SoraFamily
                                )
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
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // CRITICAL FIX: key = { it } prevents the visual state inversion bug
                items(sortedTabs, key = { it }) { tabKey ->
                    val count = if (tabKey == "SingleLinks") {
                        singleLinks.size
                    } else {
                        subGroups[tabKey]?.size ?: 0
                    }
                    val customName = if (tabKey == "SingleLinks") "SingleLinks"
                        else subGroups[tabKey]?.firstOrNull()?.subName?.takeIf { it.isNotBlank() } ?: "SubLink ${subKeys.indexOf(tabKey) + 1}"
                    val isTabPinging = v2rayPingTabs.contains(tabKey)
                    val isSelected = selectedTab == tabKey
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

                    Box {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = capsuleBg,
                            border = BorderStroke(1.dp, capsuleBorderColor)
                        ) {
                            Row(
                                modifier = Modifier
                                    .combinedClickable(
                                        onClick = { onSelectV2rayTab(tabKey) },
                                        onLongClick = {
                                            onSelectV2rayTab(tabKey)
                                            expandedTabMenu = tabKey
                                        }
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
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
                                    text = "$customName ($count)",
                                    color = textColor,
                                    fontWeight = textWeight,
                                    fontSize = 13.sp,
                                    fontFamily = SoraFamily,
                                    maxLines = 1
                                )
                            }
                        }

                        androidx.compose.material3.DropdownMenu(
                            expanded = expandedTabMenu == tabKey,
                            onDismissRequest = { expandedTabMenu = null },
                            modifier = Modifier
                                .background(Color(0xFF0F172A))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Reorder", color = Color.White, fontFamily = SoraFamily) },
                                    leadingIcon = { Icon(TelegramReorderIcon, contentDescription = null, tint = Color.White) },
                                    onClick = { expandedTabMenu = null; isReorderMode = true }
                                )
                                if (tabKey != "SingleLinks") {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("Rename", color = Color.White, fontFamily = SoraFamily) },
                                        leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Edit, contentDescription = null, tint = Color.White) },
                                        onClick = {
                                            expandedTabMenu = null
                                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                LockActionOutcome.ALLOW -> renamingSubKey = tabKey
                                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                    onShowDisconnectWarning("Cannot rename subscription while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                }
                                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
                                            }
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("Delete Sub", color = Color(0xFFE53935), fontFamily = SoraFamily) },
                                        leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Delete, contentDescription = null, tint = Color(0xFFE53935)) },
                                        onClick = {
                                            expandedTabMenu = null
                                            when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                                LockActionOutcome.ALLOW -> {
                                                    onDeleteSubGroup(tabKey)
                                                    if (selectedTab == tabKey) onSelectV2rayTab(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
                                                }
                                                LockActionOutcome.SHOW_LOCK_WARNING -> {
                                                    onShowDisconnectWarning("Cannot delete subscription while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                                }
                                                LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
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
                    onShowToast = { msg -> localToast = msg },
                    onShowDisconnectWarning = onShowDisconnectWarning,
                    isExternalPinging = v2rayPingingProfileIds.contains(profile.id)
                )
            }
        }
    }

    if (renamingSubKey != null) {
        val originalName = subGroups[renamingSubKey]?.firstOrNull()?.subName?.takeIf { it.isNotBlank() } ?: "SubLink ${subKeys.indexOf(renamingSubKey) + 1}"
        var customName by androidx.compose.runtime.remember(renamingSubKey) { mutableStateOf(originalName) }
        
        // FIX: Only enable button if text is not blank and is actually changed
        val isButtonEnabled = customName.isNotBlank() && customName != originalName

        androidx.compose.ui.window.Dialog(
            onDismissRequest = { renamingSubKey = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .padding(horizontal = 24.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF0F172A))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text("Rename Subscription", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = SoraFamily)
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = customName,
                            onValueChange = { customName = it },
                            label = { Text("Subscription Name", color = TextSecondary, fontFamily = SoraFamily) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            textStyle = TextStyle(fontFamily = SoraFamily, textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Button(
                            onClick = {
                                if (isButtonEnabled) {
                                    when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
                                        LockActionOutcome.ALLOW -> {
                                            onRenameSubGroup(renamingSubKey!!, customName)
                                            renamingSubKey = null
                                        }
                                        LockActionOutcome.SHOW_LOCK_WARNING -> {
                                            renamingSubKey = null
                                            onShowDisconnectWarning("Cannot rename subscription while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?")
                                        }
                                        LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> {
                                            renamingSubKey = null
                                        }
                                    }
                                } else {
                                    renamingSubKey = null
                                }
                            },
                            enabled = isButtonEnabled,
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PrimaryCyan,
                                disabledContainerColor = SurfaceGlass
                            ),
                            shape = RoundedCornerShape(16.dp),
                            border = if (isButtonEnabled) null else androidx.compose.foundation.BorderStroke(1.dp, BorderGlass)
                        ) {
                            Text(
                                "Apply", 
                                color = if (isButtonEnabled) BackgroundDark else TextSecondary, 
                                fontSize = 16.sp, 
                                fontWeight = FontWeight.Bold, 
                                fontFamily = SoraFamily
                            )
                        }
                    }
                }
            }
        }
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
fun LiveLogFullScreen(
    logsFlow: StateFlow<List<String>>,
    protocol: String,
    onClear: () -> Unit,
    onNavigateBack: () -> Unit,
    onStartLogViewer: (String) -> Unit = {},
    onStopLogViewer: () -> Unit = {}
) {
    val logs by logsFlow.collectAsStateWithLifecycle()
    DisposableEffect(protocol) {
        onStartLogViewer(protocol)
        onDispose {
            onStopLogViewer()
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
