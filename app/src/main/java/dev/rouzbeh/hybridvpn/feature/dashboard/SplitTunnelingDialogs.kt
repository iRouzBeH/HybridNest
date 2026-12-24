package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.designsystem.TactileSurface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.rouzbeh.hybridvpn.core.designsystem.BackgroundDark
import dev.rouzbeh.hybridvpn.core.designsystem.BorderGlass
import dev.rouzbeh.hybridvpn.core.designsystem.PrimaryCyan
import dev.rouzbeh.hybridvpn.core.designsystem.SoraFamily
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceMenu
import dev.rouzbeh.hybridvpn.core.designsystem.TextPrimary
import dev.rouzbeh.hybridvpn.core.designsystem.TextSecondary
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelError
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelExitDecision
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfileOperations
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState

sealed class SplitTunnelPendingAction {
    object ExitScreen : SplitTunnelPendingAction()
    object SwitchToGlobal : SplitTunnelPendingAction()
    data class SwitchToProfile(val profileId: String) : SplitTunnelPendingAction()
    data class OpenCreateDialog(val initialMode: RoutingPolicy.Mode) : SplitTunnelPendingAction()
    data class OpenRenameDialog(val profileId: String) : SplitTunnelPendingAction()
    data class OpenDeleteDialog(val profileId: String) : SplitTunnelPendingAction()
}

data class SplitTunnelEmptyPromptState(
    val decision: SplitTunnelExitDecision.PromptInvalidEmptySelection,
    val isUnsavedNewDraft: Boolean,
    val isSwitchingAway: Boolean
)

sealed class SplitTunnelDialogState {
    data class CreateProfile(val initialMode: RoutingPolicy.Mode) : SplitTunnelDialogState()
    data class RenameProfile(
        val profileId: String,
        val currentName: String,
        val isUnsavedDraft: Boolean
    ) : SplitTunnelDialogState()

    data class DeleteProfile(
        val profile: SplitTunnelProfile,
        val isCurrentlyActive: Boolean
    ) : SplitTunnelDialogState()
}

@Composable
fun SplitTunnelingEmptySelectionDialog(
    prompt: SplitTunnelEmptyPromptState,
    onSelectApps: () -> Unit,
    onDiscardChanges: () -> Unit,
    onUseGlobalMode: () -> Unit
) {
    val warning = prompt.decision
    val showDiscard = warning.canDiscardToValidCommitted &&
        (warning.committedWasEnabled || prompt.isUnsavedNewDraft || prompt.isSwitchingAway)

    Dialog(
        onDismissRequest = onSelectApps,
        properties = DialogProperties(usePlatformDefaultWidth = false)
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFFFB74D).copy(alpha = 0.14f))
                                    .border(
                                        1.dp,
                                        Color(0xFFFFB74D).copy(alpha = 0.35f),
                                        RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Warning",
                                    tint = Color(0xFFFFB74D),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = "No Apps Selected",
                                color = TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = "Select at least one app to use this routing mode.",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            fontFamily = SoraFamily,
                            lineHeight = 20.sp
                        )

                        if (warning.uninstalledSelectedCount > 0) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Previously selected apps are currently uninstalled.",
                                color = Color(0xFFFFB74D),
                                fontSize = 12.5.sp,
                                fontFamily = SoraFamily,
                                lineHeight = 18.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onSelectApps,
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryCyan),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                            ) {
                                FitSingleLineText(
                                    text = "Select Apps",
                                    color = BackgroundDark,
                                    maxFontSize = 13.5.sp,
                                    minFontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (showDiscard) {
                                OutlinedButton(
                                    onClick = onDiscardChanges,
                                    border = BorderStroke(1.dp, BorderGlass),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    FitSingleLineText(
                                        text = "Discard Changes",
                                        color = TextPrimary,
                                        maxFontSize = 13.5.sp,
                                        minFontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Button(
                                onClick = onUseGlobalMode,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White.copy(alpha = 0.07f),
                                    contentColor = TextPrimary
                                ),
                                border = BorderStroke(1.dp, BorderGlass),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                            ) {
                                FitSingleLineText(
                                    text = "Use Global Mode",
                                    color = TextPrimary,
                                    maxFontSize = 13.5.sp,
                                    minFontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SplitProfileNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    showModeSelector: Boolean,
    initialMode: RoutingPolicy.Mode = RoutingPolicy.Mode.BYPASS,
    isBusy: Boolean = false,
    externalError: SplitTunnelError? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, mode: RoutingPolicy.Mode) -> Unit
) {
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    var selectedMode by remember(initialMode) { mutableStateOf(initialMode) }
    var localError by remember(externalError) { mutableStateOf(externalError) }

    val normalizedLength = SplitTunnelProfileOperations.normalizeName(nameInput).length
    val displayedErrorText = when (localError) {
        SplitTunnelError.NAME_BLANK -> "Profile name cannot be empty."
        SplitTunnelError.NAME_TOO_LONG -> "Maximum ${SplitTunnelState.MAX_NAME_LENGTH} characters allowed."
        SplitTunnelError.NAME_DUPLICATE -> "A profile with this name already exists."
        SplitTunnelError.PERSISTENCE_FAILED -> "Unable to save profile right now."
        else -> null
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PrimaryCyan.copy(alpha = 0.14f))
                                    .border(
                                        1.dp,
                                        PrimaryCyan.copy(alpha = 0.35f),
                                        RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = title,
                                color = TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = SoraFamily
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { updated ->
                                nameInput = updated
                                localError = null
                            },
                            enabled = !isBusy,
                            isError = displayedErrorText != null,
                            singleLine = true,
                            label = {
                                Text(
                                    text = "Profile Name",
                                    fontFamily = SoraFamily,
                                    fontSize = 12.sp
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "e.g. Iranian Apps, Gaming, Work",
                                    color = TextSecondary.copy(alpha = 0.65f),
                                    fontFamily = SoraFamily,
                                    fontSize = 13.sp
                                )
                            },
                            supportingText = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = displayedErrorText ?: "Unique name, up to ${SplitTunnelState.MAX_NAME_LENGTH} characters",
                                        color = if (displayedErrorText != null) Color(0xFFFF6B6B) else TextSecondary,
                                        fontSize = 11.sp,
                                        fontFamily = SoraFamily,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "$normalizedLength/${SplitTunnelState.MAX_NAME_LENGTH}",
                                        color = if (normalizedLength > SplitTunnelState.MAX_NAME_LENGTH) {
                                            Color(0xFFFF6B6B)
                                        } else {
                                            TextSecondary
                                        },
                                        fontSize = 11.sp,
                                        fontFamily = SoraFamily
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PrimaryCyan,
                                unfocusedBorderColor = BorderGlass,
                                errorBorderColor = Color(0xFFFF6B6B),
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = PrimaryCyan,
                                focusedLabelColor = PrimaryCyan,
                                unfocusedLabelColor = TextSecondary
                            ),
                            textStyle = TextStyle(
                                fontFamily = SoraFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                textDirection = TextDirection.Ltr
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (showModeSelector) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Routing Mode",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SoraFamily
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(RoutingPolicy.Mode.ALLOW, RoutingPolicy.Mode.BYPASS).forEach { mode ->
                                    val modeSelected = selectedMode == mode
                                    TactileSurface(
                                        onClick = { if (!isBusy) selectedMode = mode },
                                        enabled = !isBusy,
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (modeSelected) {
                                            PrimaryCyan.copy(alpha = 0.18f)
                                        } else {
                                            Color.White.copy(alpha = 0.04f)
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (modeSelected) {
                                                PrimaryCyan.copy(alpha = 0.55f)
                                            } else {
                                                Color.White.copy(alpha = 0.08f)
                                            }
                                        ),
                                        modifier = Modifier.weight(1f).semantics { selected = modeSelected }
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            FitSingleLineText(
                                                text = formatRoutingModeLabel(mode),
                                                color = if (modeSelected) Color.White else Color(0xFF94A3B8),
                                                maxFontSize = 13.sp,
                                                minFontSize = 10.5.sp,
                                                fontWeight = if (modeSelected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = formatRoutingModeDescription(selectedMode),
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                fontFamily = SoraFamily
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { if (!isBusy) onDismiss() },
                                enabled = !isBusy,
                                border = BorderStroke(1.dp, BorderGlass),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                FitSingleLineText(
                                    text = "Cancel",
                                    color = TextSecondary,
                                    maxFontSize = 13.sp,
                                    minFontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Button(
                                onClick = {
                                    val normalized = SplitTunnelProfileOperations.normalizeName(nameInput)
                                    when {
                                        normalized.isEmpty() -> localError = SplitTunnelError.NAME_BLANK
                                        normalized.length > SplitTunnelState.MAX_NAME_LENGTH ->
                                            localError = SplitTunnelError.NAME_TOO_LONG
                                        else -> onConfirm(normalized, selectedMode)
                                    }
                                },
                                enabled = !isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryCyan),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                FitSingleLineText(
                                    text = confirmLabel,
                                    color = BackgroundDark,
                                    maxFontSize = 13.sp,
                                    minFontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SplitProfileDeleteDialog(
    profile: SplitTunnelProfile,
    isCurrentlyActive: Boolean,
    isBusy: Boolean = false,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val modeLabel = formatRoutingModeLabel(profile.mode)
    val countLabel = if (profile.packages.size == 1) "1 app" else "${profile.packages.size} apps"

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFFF3B30).copy(alpha = 0.14f))
                                    .border(
                                        1.dp,
                                        Color(0xFFFF3B30).copy(alpha = 0.35f),
                                        RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = null,
                                    tint = Color(0xFFFF6B6B),
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Delete Profile",
                                    color = TextPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = SoraFamily
                                )
                                Text(
                                    text = "${profile.name} · $modeLabel · $countLabel",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = SoraFamily,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        if (isCurrentlyActive) {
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
                                    text = "This profile is currently active. Deleting it will switch Split Tunneling to Global Mode (all apps use VPN).",
                                    color = Color(0xFFFFD54F),
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    fontFamily = SoraFamily,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            Text(
                                text = "Delete \"${profile.name}\"? Your current active routing setting will remain unchanged.",
                                color = TextSecondary,
                                fontSize = 14.sp,
                                fontFamily = SoraFamily,
                                lineHeight = 20.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { if (!isBusy) onDismiss() },
                                enabled = !isBusy,
                                border = BorderStroke(1.dp, BorderGlass),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                FitSingleLineText(
                                    text = "Cancel",
                                    color = TextSecondary,
                                    maxFontSize = 13.sp,
                                    minFontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Button(
                                onClick = { if (!isBusy) onConfirmDelete() },
                                enabled = !isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF3B30),
                                    disabledContainerColor = Color(0xFFFF3B30).copy(alpha = 0.45f)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                FitSingleLineText(
                                    text = "Delete",
                                    color = Color.White,
                                    maxFontSize = 13.sp,
                                    minFontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
