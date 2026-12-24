package dev.rouzbeh.hybridvpn.feature.dashboard

import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import dev.rouzbeh.hybridvpn.core.designsystem.hybridTactileClickable
import dev.rouzbeh.hybridvpn.core.designsystem.rememberReducedMotionEnabled
import dev.rouzbeh.hybridvpn.core.designsystem.TactileSurface
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.platform.LocalDensity
import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.rouzbeh.hybridvpn.core.designsystem.BackgroundDark
import dev.rouzbeh.hybridvpn.core.designsystem.BorderGlass
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceGlass
import dev.rouzbeh.hybridvpn.core.designsystem.PrimaryCyan
import dev.rouzbeh.hybridvpn.core.designsystem.SoraFamily
import dev.rouzbeh.hybridvpn.core.designsystem.TextSecondary
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelDraft
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelError
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelingValidator
import dev.rouzbeh.hybridvpn.data.model.AppInfo
import dev.rouzbeh.hybridvpn.service.ConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private object AppIconBitmapCache : LruCache<String, ImageBitmap>(160)

@Composable
private fun AppIconThumbnail(
    packageName: String,
    appName: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val iconPx = remember(density) {
        with(density) { 44.dp.roundToPx().coerceIn(64, 192) }
    }
    val cacheKey = "$packageName@$iconPx"
    val cachedBitmap = remember(cacheKey) { AppIconBitmapCache.get(cacheKey) }

    val imageBitmapState = produceState<ImageBitmap?>(
        initialValue = cachedBitmap,
        key1 = cacheKey
    ) {
        if (cachedBitmap != null) {
            value = cachedBitmap
            return@produceState
        }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val safeDrawable = drawable.constantState?.newDrawable()?.mutate() ?: drawable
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SplitTunnelingScreen(
    apps: List<AppInfo>,
    installedPackageNames: Set<String>?,
    appsLoaded: Boolean,
    isRefreshingApps: Boolean,
    splitTunnelState: SplitTunnelState,
    splitTunnelDraft: SplitTunnelDraft?,
    editorContext: SplitTunnelEditorContext = SplitTunnelEditorContext(),
    isBusy: Boolean,
    isSaving: Boolean = false,
    isPending: Boolean,
    exitWarning: SplitTunnelEmptyPromptState?,
    dialogState: SplitTunnelDialogState?,
    onDismissExitWarning: () -> Unit,
    onDiscardDraft: () -> Unit,
    onUseGlobalMode: () -> Unit,
    onSelectGlobalMode: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onOpenCreateProfileDialog: (RoutingPolicy.Mode) -> Unit,
    onOpenRenameProfileDialog: (String?) -> Unit,
    onOpenDeleteProfileDialog: (String) -> Unit,
    onDismissDialog: () -> Unit,
    onSubmitCreateProfile: (String, RoutingPolicy.Mode) -> SplitTunnelError?,
    onSubmitRenameProfile: (String, String, Boolean, (SplitTunnelError) -> Unit) -> Unit,
    onConfirmDeleteProfile: (String) -> Unit,
    onSaveProfile: () -> Unit = {},
    onReconnect: () -> Unit,
    onBypassModeChange: (Boolean) -> Unit,
    onToggleApp: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onSelectAllVisibleApps: (Collection<String>) -> Unit,
    onDeselectAllApps: () -> Unit,
    connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    onShowDisconnectWarning: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val ownPackageName = context.packageName
    var showSystemApps by remember { mutableStateOf(false) }
    val appListState = remember(editorContext.transitionId) { LazyListState(0, 0) }
    var searchQuery by remember(editorContext.transitionId) { mutableStateOf("") }
    var selectedFilter by remember(editorContext.transitionId) { mutableStateOf(editorContext.initialFilter) }
    var showMenu by remember(editorContext.transitionId) { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var renameDialogError by remember(dialogState) { mutableStateOf<SplitTunnelError?>(null) }

    val effectiveDraft = splitTunnelDraft ?: SplitTunnelDraft(
        isEnabled = splitTunnelState.isEnabled,
        profileId = splitTunnelState.activeProfileId,
        profileName = splitTunnelState.activeProfile?.name ?: "",
        mode = splitTunnelState.toEffectiveRoutingTuple().mode,
        selectedPackages = splitTunnelState.toEffectiveRoutingTuple().packages,
        isDirty = false
    )
    val isPerAppEnabled = effectiveDraft.isEnabled
    val isBypassMode = effectiveDraft.mode == RoutingPolicy.Mode.BYPASS
    val selectedPackages = effectiveDraft.selectedPackages
    val activeProfileId = effectiveDraft.profileId
    val isUnsavedNewDraft = isPerAppEnabled && activeProfileId == null

    val saveButtonState = remember(
        effectiveDraft,
        splitTunnelState,
        installedPackageNames,
        appsLoaded,
        isSaving,
        ownPackageName
    ) {
        resolveSplitSaveButtonState(
            draft = effectiveDraft,
            committedState = splitTunnelState,
            installedPackages = installedPackageNames,
            appsLoaded = appsLoaded,
            isSaving = isSaving,
            ownPackageName = ownPackageName
        )
    }

    val saveAcknowledgement = splitSaveAcknowledgement(saveButtonState, editorContext, activeProfileId)
    var showSaved by remember(editorContext.transitionId, saveAcknowledgement) {
        mutableStateOf(saveAcknowledgement != null)
    }
    LaunchedEffect(saveAcknowledgement) {
        if (saveAcknowledgement != null) {
            delay(1000L)
            showSaved = false
        }
    }
    val reducedMotion = rememberReducedMotionEnabled()

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(3500L)
            toastMessage = null
        }
    }

    val effectiveInstalledCount = remember(selectedPackages, installedPackageNames, appsLoaded, ownPackageName) {
        if (appsLoaded && installedPackageNames != null) {
            SplitTunnelingValidator.effectiveInstalledPackages(
                selectedPackages = selectedPackages,
                installedPackages = installedPackageNames,
                ownPackageName = ownPackageName
            ).size
        } else {
            SplitTunnelingValidator.sanitizePackages(selectedPackages, ownPackageName).size
        }
    }

    val uninstalledSelectedCount = remember(selectedPackages, installedPackageNames, appsLoaded, ownPackageName) {
        if (appsLoaded && installedPackageNames != null) {
            countUninstalledSelectedPackages(selectedPackages, installedPackageNames, ownPackageName)
        } else {
            0
        }
    }

    val visibleAllCount = remember(apps, showSystemApps, selectedPackages) {
        countVisibleApps(
            items = apps,
            showSystemApps = showSystemApps,
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { selectedPackages.contains(it.packageName) }
        )
    }

    val filteredApps = remember(apps, showSystemApps, searchQuery, selectedFilter, selectedPackages) {
        filterApps(
            items = apps,
            query = searchQuery,
            filter = selectedFilter,
            showSystemApps = showSystemApps,
            nameOf = { it.appName },
            packageOf = { it.packageName },
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { selectedPackages.contains(it.packageName) }
        )
    }

    val guardTap: (() -> Unit) -> Unit = { action ->
        when (ConnectionLockGuard.evaluateControlTap(connectionState)) {
            LockActionOutcome.ALLOW -> action()
            LockActionOutcome.SHOW_LOCK_WARNING -> {
                onShowDisconnectWarning(
                    "Cannot modify Split Tunneling while VPN is active. Please disconnect first and try again.\n\nWould you like to disconnect now?"
                )
            }
            LockActionOutcome.IGNORE_WHILE_DISCONNECTING -> Unit
        }
    }

    val profileRowState = rememberLazyListState()
    val profileKeysInOrder = remember(splitTunnelState.profiles, isUnsavedNewDraft) {
        buildList {
            add("__global__")
            splitTunnelState.profiles.forEach { add(it.id) }
            if (isUnsavedNewDraft) add("__unsaved_draft__")
            add("__new__")
        }
    }
    val selectedPillKey = when {
        !isPerAppEnabled -> "__global__"
        activeProfileId != null -> activeProfileId
        else -> "__unsaved_draft__"
    }
    LaunchedEffect(selectedPillKey, profileKeysInOrder) {
        val idx = profileKeysInOrder.indexOf(selectedPillKey)
        if (idx >= 0) {
            profileRowState.animateScrollToItem(idx)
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
                                PrimaryCyan.copy(alpha = 0.10f),
                                PrimaryCyan.copy(alpha = 0.03f),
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

            SplitEditorLayout(editorContext.transitionId) { resultsModifier, compact, viewportWidth ->
                val showSaveIcon = viewportWidth >= 380.dp && LocalDensity.current.fontScale <= 1.2f
                // Header Bar
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                                .clickable(role = Role.Button) { onNavigateBack() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Text(
                            text = "Split Tunneling",
                            color = Color.White,
                            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 18.sp, stepSize = 0.5.sp),
                            lineHeight = 1.22.em,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SoraFamily,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        if (isPerAppEnabled) {
                            Spacer(modifier = Modifier.width(8.dp))
                            if (saveButtonState.isVisible) {
                                SplitSaveActionButton(
                                    state = saveButtonState,
                                    enabled = saveButtonState.isEnabled && !isBusy,
                                    showSaveIcon = showSaveIcon,
                                    onClick = { guardTap { onSaveProfile() } }
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            } else if (saveAcknowledgement != null) {
                                val visibility = remember(saveAcknowledgement) { MutableTransitionState(false) }
                                visibility.targetState = showSaved
                                AnimatedVisibility(
                                    visibleState = visibility,
                                    enter = fadeIn(tween(if (reducedMotion) 0 else 120)),
                                    exit = fadeOut(tween(if (reducedMotion) 0 else 160))
                                ) {
                                    Row {
                                        SplitSaveActionButton(
                                            SplitSaveButtonState.SAVED,
                                            enabled = false,
                                            showSaveIcon = showSaveIcon,
                                            onClick = {}
                                        )
                                        Spacer(Modifier.width(10.dp))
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
                                        .hybridTactileClickable { showMenu = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Profile options",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false },
                                    shape = RoundedCornerShape(12.dp),
                                    containerColor = Color(0xFF0F172A),
                                    tonalElevation = 0.dp,
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
                                ) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (showSystemApps) "Hide System Apps" else "Show System Apps",
                                                    color = Color.White,
                                                    fontFamily = SoraFamily
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (showSystemApps) {
                                                        Icons.Outlined.VisibilityOff
                                                    } else {
                                                        Icons.Outlined.Visibility
                                                    },
                                                    contentDescription = null,
                                                    tint = if (showSystemApps) PrimaryCyan else Color.White
                                                )
                                            },
                                            onClick = {
                                                showMenu = false
                                                showSystemApps = !showSystemApps
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text("Select All Visible", color = Color.White, fontFamily = SoraFamily)
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Default.DoneAll, contentDescription = null, tint = Color.White)
                                            },
                                            onClick = {
                                                showMenu = false
                                                guardTap {
                                                    onSelectAllVisibleApps(filteredApps.map { it.packageName })
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text("Deselect All", color = Color.White, fontFamily = SoraFamily)
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Default.Deselect, contentDescription = null, tint = Color.White)
                                            },
                                            onClick = {
                                                showMenu = false
                                                guardTap { onDeselectAllApps() }
                                            }
                                        )

                                        HorizontalDivider(
                                            color = Color.White.copy(alpha = 0.08f),
                                            modifier = Modifier.padding(vertical = 4.dp)
                                        )

                                        DropdownMenuItem(
                                            text = { Text("Rename Profile", color = Color.White, fontFamily = SoraFamily) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White)
                                            },
                                            onClick = {
                                                showMenu = false
                                                guardTap { onOpenRenameProfileDialog(activeProfileId) }
                                            }
                                        )
                                        if (activeProfileId != null) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "Delete Profile",
                                                        color = Color(0xFFFF6B6B),
                                                        fontFamily = SoraFamily
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Outlined.Delete,
                                                        contentDescription = null,
                                                        tint = Color(0xFFFF6B6B)
                                                    )
                                                },
                                                onClick = {
                                                    showMenu = false
                                                    guardTap { onOpenDeleteProfileDialog(activeProfileId) }
                                                }
                                            )
                                        }
                                    }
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
                AnimatedVisibility(
                    visible = isPending,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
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
                        TactileSurface(
                            onClick = onReconnect,
                            shape = RoundedCornerShape(8.dp),
                            color = PrimaryCyan.copy(alpha = 0.20f),
                            border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.50f))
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

                // Compact Horizontally Scrollable Profile Selector
                LazyRow(
                    state = profileRowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "__global__") {
                        val isGlobalSelected = !isPerAppEnabled
                        ProfileSelectorPill(
                            label = "Global",
                            isSelected = isGlobalSelected,
                            leadingIcon = Icons.Default.Public,
                            onClick = {
                                if (!isGlobalSelected) {
                                    guardTap { onSelectGlobalMode() }
                                }
                            }
                        )
                    }

                    items(splitTunnelState.profiles, key = { it.id }) { profile ->
                        val isSelected = isPerAppEnabled && activeProfileId == profile.id
                        ProfileSelectorPill(
                            label = profile.name,
                            badge = if (profile.mode == RoutingPolicy.Mode.BYPASS) "Bypass" else "Allow",
                            isSelected = isSelected,
                            onClick = {
                                if (!isSelected) guardTap { onSelectProfile(profile.id) }
                            }
                        )
                    }

                    if (isUnsavedNewDraft) {
                        item(key = "__unsaved_draft__") {
                            ProfileSelectorPill(
                                label = effectiveDraft.profileName.ifBlank { "New Profile" },
                                badge = "Draft",
                                isSelected = true
                            )
                        }
                    }

                    item(key = "__new__") {
                        TactileSurface(
                            onClick = { guardTap { onOpenCreateProfileDialog(RoutingPolicy.Mode.BYPASS) } },
                            shape = RoundedCornerShape(12.dp),
                            color = PrimaryCyan.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "New",
                                    color = PrimaryCyan,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                if (!isPerAppEnabled) {
                    GlobalModePanel(
                        onCreateProfile = { mode -> guardTap { onOpenCreateProfileDialog(mode) } },
                        modifier = if (compact) Modifier else resultsModifier.verticalScroll(rememberScrollState())
                    )
                } else {
                    // Compact Mode Selector Card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF0F172A).copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isAllowSelected = !isBypassMode
                                val allowBg by animateColorAsState(
                                    targetValue = if (isAllowSelected) PrimaryCyan.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f),
                                    animationSpec = tween(160),
                                    label = "allow_mode_bg"
                                )
                                val allowBorder by animateColorAsState(
                                    targetValue = if (isAllowSelected) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
                                    animationSpec = tween(160),
                                    label = "allow_mode_border"
                                )

                                TactileSurface(
                                    onClick = {
                                        if (isBypassMode) {
                                            guardTap { onBypassModeChange(false) }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = allowBg,
                                    border = BorderStroke(1.dp, allowBorder),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        FitSingleLineText(
                                            text = formatRoutingModeLabel(RoutingPolicy.Mode.ALLOW),
                                            color = if (isAllowSelected) Color.White else Color(0xFF94A3B8),
                                            maxFontSize = 13.sp,
                                            minFontSize = 10.5.sp,
                                            fontWeight = if (isAllowSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }

                                val isBypassSelected = isBypassMode
                                val bypassBg by animateColorAsState(
                                    targetValue = if (isBypassSelected) PrimaryCyan.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f),
                                    animationSpec = tween(160),
                                    label = "bypass_mode_bg"
                                )
                                val bypassBorder by animateColorAsState(
                                    targetValue = if (isBypassSelected) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
                                    animationSpec = tween(160),
                                    label = "bypass_mode_border"
                                )

                                TactileSurface(
                                    onClick = {
                                        if (!isBypassMode) {
                                            guardTap { onBypassModeChange(true) }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = bypassBg,
                                    border = BorderStroke(1.dp, bypassBorder),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        FitSingleLineText(
                                            text = formatRoutingModeLabel(RoutingPolicy.Mode.BYPASS),
                                            color = if (isBypassSelected) Color.White else Color(0xFF94A3B8),
                                            maxFontSize = 13.sp,
                                            minFontSize = 10.5.sp,
                                            fontWeight = if (isBypassSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = formatRoutingModeDescription(effectiveDraft.mode),
                                color = Color(0xFF94A3B8),
                                fontSize = 11.5.sp,
                                fontFamily = SoraFamily
                            )

                            if (appsLoaded && effectiveInstalledCount == 0) {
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
                                        text = "Select at least one app to use ${formatRoutingModeLabel(effectiveDraft.mode)}.",
                                        color = Color(0xFFFFD700),
                                        fontSize = 11.sp,
                                        fontFamily = SoraFamily
                                    )
                                }
                            }

                            if (appsLoaded && uninstalledSelectedCount > 0) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (uninstalledSelectedCount == 1) {
                                        "1 selected app is not installed (retained if reinstalled)."
                                    } else {
                                        "$uninstalledSelectedCount selected apps are not installed (retained if reinstalled)."
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    fontFamily = SoraFamily
                                )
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
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 14.sp,
                                fontFamily = SoraFamily,
                                textDirection = TextDirection.Ltr
                            ),
                            cursorBrush = SolidColor(PrimaryCyan),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { innerTextField ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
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
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .clickable(role = Role.Button) { searchQuery = "" },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Clear search",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }

                    // Filter Chips Row + Explicit Save Action (System visibility lives in overflow menu)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val isAllSelected = selectedFilter == SplitAppFilter.ALL
                            TactileSurface(
                                onClick = { selectedFilter = SplitAppFilter.ALL },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isAllSelected) PrimaryCyan.copy(alpha = 0.18f) else Color(0xFF0F172A).copy(alpha = 0.80f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isAllSelected) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)
                                )
                            ) {
                                Text(
                                    text = "All ($visibleAllCount)",
                                    color = if (isAllSelected) PrimaryCyan else Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    fontWeight = if (isAllSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }

                            val isSelectedTab = selectedFilter == SplitAppFilter.SELECTED
                            TactileSurface(
                                onClick = { selectedFilter = SplitAppFilter.SELECTED },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelectedTab) PrimaryCyan.copy(alpha = 0.18f) else Color(0xFF0F172A).copy(alpha = 0.80f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelectedTab) PrimaryCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)
                                )
                            ) {
                                Text(
                                    text = "Selected ($effectiveInstalledCount)",
                                    color = if (isSelectedTab) PrimaryCyan else Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelectedTab) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }

                            if (isRefreshingApps && apps.isNotEmpty()) {
                                CircularProgressIndicator(
                                    color = PrimaryCyan,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .size(16.dp)
                                )
                            }
                        }

                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // App List or Empty/Loading State
                    if (!appsLoaded && apps.isEmpty()) {
                        Box(
                            modifier = resultsModifier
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
                            modifier = resultsModifier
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
                                    val isEmptySelectedTab = selectedFilter == SplitAppFilter.SELECTED &&
                                        searchQuery.isBlank()
                                    Text(
                                        text = if (isEmptySelectedTab) {
                                            "No installed apps selected"
                                        } else {
                                            "No apps match your filter"
                                        },
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = SoraFamily
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = if (isEmptySelectedTab) {
                                            "Switch to All to select apps for this profile."
                                        } else {
                                            "Try adjusting your search query or filter selection."
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 12.sp,
                                        fontFamily = SoraFamily,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    TactileSurface(
                                        onClick = {
                                            searchQuery = ""
                                            selectedFilter = SplitAppFilter.ALL
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = PrimaryCyan.copy(alpha = 0.18f),
                                        border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.50f))
                                    ) {
                                        Text(
                                            text = if (isEmptySelectedTab) "Show All Apps" else "Reset Filters",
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
                        LazyColumn(
                            state = appListState,
                            modifier = resultsModifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filteredApps,
                                key = { it.packageName },
                                contentType = { "split_app_row" }
                            ) { app ->
                                val isSelected = selectedPackages.contains(app.packageName)
                                SplitAppRow(
                                    app = app,
                                    isSelected = isSelected,
                                    onToggle = { guardTap { onToggleApp(app.packageName) } }
                                )
                            }
                        }
                    }
                }
            }

            CustomGlassToast(message = toastMessage, modifier = Modifier.align(Alignment.BottomCenter))
        }

        if (exitWarning != null) {
            SplitTunnelingEmptySelectionDialog(
                prompt = exitWarning,
                onSelectApps = onDismissExitWarning,
                onDiscardChanges = onDiscardDraft,
                onUseGlobalMode = onUseGlobalMode
            )
        }

        when (dialogState) {
            is SplitTunnelDialogState.CreateProfile -> {
                SplitProfileNameDialog(
                    title = "New Profile",
                    initialName = "",
                    confirmLabel = "Create",
                    showModeSelector = true,
                    initialMode = dialogState.initialMode,
                    isBusy = isBusy,
                    externalError = renameDialogError,
                    onDismiss = {
                        renameDialogError = null
                        onDismissDialog()
                    },
                    onConfirm = { name, mode ->
                        val err = onSubmitCreateProfile(name, mode)
                        if (err != null) {
                            renameDialogError = err
                        } else {
                            renameDialogError = null
                        }
                    }
                )
            }
            is SplitTunnelDialogState.RenameProfile -> {
                SplitProfileNameDialog(
                    title = "Rename Profile",
                    initialName = dialogState.currentName,
                    confirmLabel = "Save",
                    showModeSelector = false,
                    isBusy = isBusy,
                    externalError = renameDialogError,
                    onDismiss = {
                        renameDialogError = null
                        onDismissDialog()
                    },
                    onConfirm = { newName, _ ->
                        onSubmitRenameProfile(
                            dialogState.profileId,
                            newName,
                            dialogState.isUnsavedDraft
                        ) { err ->
                            renameDialogError = err
                        }
                    }
                )
            }
            is SplitTunnelDialogState.DeleteProfile -> {
                SplitProfileDeleteDialog(
                    profile = dialogState.profile,
                    isCurrentlyActive = dialogState.isCurrentlyActive,
                    isBusy = isBusy,
                    onDismiss = onDismissDialog,
                    onConfirmDelete = { onConfirmDeleteProfile(dialogState.profile.id) }
                )
            }
            null -> Unit
        }
    }
}

/** Keep the list bounded when the keyboard or large type leaves too little room for fixed controls. */
@Composable
private fun SplitEditorLayout(
    transitionId: Long,
    content: @Composable ColumnScope.(Modifier, Boolean, Dp) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        val compact = maxHeight < 520.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val scroll = remember(transitionId) { ScrollState(0) }
        val viewport = maxHeight
        val viewportWidth = maxWidth
        Column(
            modifier = Modifier.fillMaxSize().then(if (compact) Modifier.verticalScroll(scroll) else Modifier)
        ) {
            val results = if (compact) Modifier.height((viewport * 0.62f).coerceAtLeast(180.dp)) else Modifier.weight(1f)
            content(results, compact, viewportWidth)
        }
    }
}

@Composable
private fun GlobalModePanel(
    onCreateProfile: (RoutingPolicy.Mode) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RoutingModeCard(
            title = "Global Mode",
            description = "All eligible apps use the VPN when it’s connected.",
            icon = Icons.Default.Public,
            mode = null,
            onCreateProfile = onCreateProfile
        )
        RoutingModeCard(
            title = "Allow Mode",
            description = "Only selected apps use the VPN.",
            icon = Icons.Outlined.VerifiedUser,
            mode = RoutingPolicy.Mode.ALLOW,
            onCreateProfile = onCreateProfile
        )
        RoutingModeCard(
            title = "Bypass Mode",
            description = "Selected apps bypass the VPN.",
            icon = Icons.AutoMirrored.Filled.AltRoute,
            mode = RoutingPolicy.Mode.BYPASS,
            onCreateProfile = onCreateProfile
        )
    }
}

@Composable
private fun RoutingModeCard(
    title: String,
    description: String,
    icon: ImageVector,
    mode: RoutingPolicy.Mode?,
    onCreateProfile: (RoutingPolicy.Mode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0F172A),
        border = BorderStroke(1.dp, if (mode == null) PrimaryCyan.copy(alpha = 0.30f) else BorderGlass),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, null, tint = PrimaryCyan, modifier = Modifier.size(22.dp))
                Text(title, color = Color.White, fontFamily = SoraFamily, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Text(description, color = TextSecondary, fontFamily = SoraFamily, fontSize = 13.sp, lineHeight = 18.sp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundDark, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (mode == null) {
                    RoutingDiagramRow(source = "All Apps", throughVpn = true)
                } else {
                    RoutingDiagramRow(source = "Selected Apps", throughVpn = mode == RoutingPolicy.Mode.ALLOW)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 5.dp), color = BorderGlass)
                    RoutingDiagramRow(source = "Other Apps", throughVpn = mode == RoutingPolicy.Mode.BYPASS)
                }
            }

            if (mode != null) {
                val label = if (mode == RoutingPolicy.Mode.ALLOW) "New Allow Profile" else "New Bypass Profile"
                TactileSurface(
                    onClick = { onCreateProfile(mode) },
                    shape = RoundedCornerShape(12.dp),
                    color = PrimaryCyan.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.32f))
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Add, null, tint = PrimaryCyan, modifier = Modifier.size(16.dp))
                        Text(
                            label, color = PrimaryCyan, fontFamily = SoraFamily, fontSize = 13.sp,
                            lineHeight = 17.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutingDiagramRow(source: String, throughVpn: Boolean) {
    val route = if (throughVpn) "VPN" else "Direct"
    val arrow = Icons.AutoMirrored.Filled.ArrowForward
    Row(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = if (throughVpn) {
                "$source connect through the VPN to the internet"
            } else {
                "$source connect directly to the internet"
            }
        },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            source, color = Color.White, fontFamily = SoraFamily, fontSize = 12.sp, lineHeight = 16.sp,
            maxLines = 2,
            modifier = Modifier.weight(1.25f)
        )
        Icon(arrow, null, tint = TextSecondary, modifier = Modifier.size(12.dp))
        BasicText(
            text = route,
            style = TextStyle(
                color = if (throughVpn) PrimaryCyan else TextSecondary,
                fontFamily = SoraFamily,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
            modifier = Modifier.weight(0.95f)
        )
        Icon(arrow, null, tint = TextSecondary, modifier = Modifier.size(12.dp))
        BasicText(
            text = "Internet",
            style = TextStyle(
                color = Color.White,
                fontFamily = SoraFamily,
                textAlign = TextAlign.End
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
            modifier = Modifier.weight(1.15f)
        )
    }
}

@Composable
private fun SplitSaveActionButton(
    state: SplitSaveButtonState,
    enabled: Boolean,
    showSaveIcon: Boolean,
    onClick: () -> Unit
) {
    val bgColor = when (state) {
        SplitSaveButtonState.SAVE_ENABLED -> if (enabled) PrimaryCyan else SurfaceGlass
        SplitSaveButtonState.SAVING -> PrimaryCyan.copy(alpha = 0.16f)
        SplitSaveButtonState.SAVED -> Color(0xFF0F172A).copy(alpha = 0.72f)
        SplitSaveButtonState.INVALID_EMPTY,
        SplitSaveButtonState.LOADING -> Color.White.copy(alpha = 0.05f)
        SplitSaveButtonState.HIDDEN -> Color.Transparent
    }
    val borderColor = when (state) {
        SplitSaveButtonState.SAVE_ENABLED -> if (enabled) PrimaryCyan else BorderGlass
        SplitSaveButtonState.SAVING -> PrimaryCyan.copy(alpha = 0.40f)
        SplitSaveButtonState.SAVED -> Color.White.copy(alpha = 0.10f)
        SplitSaveButtonState.INVALID_EMPTY,
        SplitSaveButtonState.LOADING -> Color.White.copy(alpha = 0.08f)
        SplitSaveButtonState.HIDDEN -> Color.Transparent
    }
    val textColor = when (state) {
        SplitSaveButtonState.SAVE_ENABLED -> if (enabled) BackgroundDark else TextSecondary
        SplitSaveButtonState.SAVING -> PrimaryCyan
        SplitSaveButtonState.SAVED -> Color(0xFF94A3B8)
        SplitSaveButtonState.INVALID_EMPTY,
        SplitSaveButtonState.LOADING -> TextSecondary
        SplitSaveButtonState.HIDDEN -> Color.Transparent
    }

    TactileSurface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .defaultMinSize(minWidth = 76.dp)
            .semantics {
                if (state == SplitSaveButtonState.SAVED) liveRegion = LiveRegionMode.Polite
                contentDescription = when (state) {
                    SplitSaveButtonState.SAVE_ENABLED -> "Save profile changes"
                    SplitSaveButtonState.SAVING -> "Saving profile changes"
                    SplitSaveButtonState.SAVED -> "Profile changes saved"
                    SplitSaveButtonState.INVALID_EMPTY -> "Save disabled until at least one app is selected"
                    SplitSaveButtonState.LOADING -> "Save disabled while loading apps"
                    SplitSaveButtonState.HIDDEN -> ""
                }
            }
    ) {
        Box(
            modifier = Modifier.heightIn(min = 38.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val labelStyle = TextStyle(fontFamily = SoraFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            // Measure the widest labels at the current font scale to keep the action slot stable.
            Box(Modifier.alpha(0f).clearAndSetSemantics {}) {
                Text(
                    SplitSaveButtonState.SAVING.label, style = labelStyle, maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(start = if (showSaveIcon) 19.dp else 0.dp)
                )
                Text("Saved", style = labelStyle, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 19.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                when {
                    state == SplitSaveButtonState.SAVED -> {
                        Icon(Icons.Default.Check, null, tint = PrimaryCyan, modifier = Modifier.size(14.dp))
                    }
                    state == SplitSaveButtonState.SAVING && showSaveIcon && !rememberReducedMotionEnabled() -> {
                        CircularProgressIndicator(color = PrimaryCyan, strokeWidth = 1.8.dp, modifier = Modifier.size(14.dp))
                    }
                    state != SplitSaveButtonState.SAVING && showSaveIcon -> {
                        Icon(Icons.Outlined.Save, null, tint = textColor, modifier = Modifier.size(14.dp))
                    }
                }
                Text(state.label, color = textColor, style = labelStyle, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ProfileSelectorPill(
    label: String,
    isSelected: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    badge: String? = null,
    onClick: (() -> Unit)? = null
) {
    val bg by animateColorAsState(
        targetValue = if (isSelected) PrimaryCyan.copy(alpha = 0.18f) else Color(0xFF0F172A).copy(alpha = 0.85f),
        animationSpec = tween(180),
        label = "selector_pill_bg"
    )
    val border by animateColorAsState(
        targetValue = if (isSelected) PrimaryCyan.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(180),
        label = "selector_pill_border"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.minimumInteractiveComponentSize().semantics { selected = isSelected }
    ) {
        Row(
            modifier = Modifier
                .then(if (onClick != null) Modifier.hybridTactileClickable(onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (isSelected) PrimaryCyan else Color(0xFF94A3B8),
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                color = if (isSelected) Color.White else Color(0xFFCBD5E1),
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                fontFamily = SoraFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp)
            )
            if (badge != null) {
                Text(
                    text = badge,
                    color = PrimaryCyan,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = SoraFamily,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun SplitAppRow(
    app: AppInfo,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSelected) PrimaryCyan.copy(alpha = 0.12f) else Color(0xFF0F172A).copy(alpha = 0.78f))
            .border(1.dp, if (isSelected) PrimaryCyan.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIconThumbnail(
            packageName = app.packageName,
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

        Checkbox(
            checked = isSelected,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = PrimaryCyan,
                checkmarkColor = BackgroundDark,
                uncheckedColor = TextSecondary
            )
        )
    }
}
