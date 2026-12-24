package dev.rouzbeh.hybridvpn.feature.dashboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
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
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceDark
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceGlass
import dev.rouzbeh.hybridvpn.core.designsystem.SurfaceMenu
import dev.rouzbeh.hybridvpn.core.designsystem.TextPrimary
import dev.rouzbeh.hybridvpn.core.designsystem.TextSecondary
import dev.rouzbeh.hybridvpn.core.designsystem.TactileSurface
import dev.rouzbeh.hybridvpn.core.designsystem.hybridTactileClickable
import dev.rouzbeh.hybridvpn.data.local.VpnProfile

private val SubscriptionFieldShape = RoundedCornerShape(12.dp)
private val DeleteColor = Color(0xFFFF6B6B)

internal fun VpnProfile.renamedSubscriptionGroup(key: String, name: String): VpnProfile? =
    takeIf { belongsToSubscriptionGroup(key) && name.isNotBlank() && subName != name }?.copy(subName = name)

internal data class SubscriptionEditCommit(
    val newName: String?,
    val newTabOrder: List<String>?
)

internal class SubscriptionManagementTarget private constructor(
    val groupKey: String,
    val originalName: String
) {
    fun endpoint(rows: List<VpnProfile>): SubscriptionEndpoint = resolveSubscriptionEndpoint(groupKey, rows)

    fun renameValue(draftName: String, availableGroupKeys: Collection<String>): String? =
        draftName.takeIf { groupKey in availableGroupKeys && it.isNotBlank() && it != originalName }

    fun buildSaveCommit(
        draftName: String,
        draftOrder: List<String>,
        originalOrder: List<String>,
        availableGroupKeys: Collection<String>
    ): SubscriptionEditCommit? {
        if (groupKey !in availableGroupKeys || draftName.isBlank()) return null
        val renamed = renameValue(draftName, availableGroupKeys)
        val reordered = draftOrder.takeIf {
            it != originalOrder &&
                it.size == originalOrder.size &&
                it.toSet() == originalOrder.toSet() &&
                groupKey in it
        }
        return if (renamed != null || reordered != null) {
            SubscriptionEditCommit(newName = renamed, newTabOrder = reordered)
        } else {
            null
        }
    }

    fun moveTarget(tabOrder: List<String>, delta: Int): String? {
        val index = tabOrder.indexOf(groupKey)
        return groupKey.takeIf { index >= 0 && (delta == -1 || delta == 1) && index + delta in tabOrder.indices }
    }

    fun deleteTarget(confirmed: Boolean, availableGroupKeys: Collection<String>): String? =
        groupKey.takeIf { confirmed && it in availableGroupKeys }

    companion object {
        fun open(groupKey: String, displayName: String, availableGroupKeys: Collection<String>): SubscriptionManagementTarget? =
            if (isSubscriptionGroupKey(groupKey) && groupKey in availableGroupKeys) {
                SubscriptionManagementTarget(groupKey, displayName)
            } else {
                null
            }
    }
}

@Composable
internal fun SubscriptionManagementDialog(
    target: SubscriptionManagementTarget,
    tabOrder: List<String>,
    endpoint: SubscriptionEndpoint,
    onUseOriginal: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (SubscriptionEditCommit) -> Unit,
    onConfirmDelete: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(target.originalName) }
    var draftOrder by remember(tabOrder) { mutableStateOf(tabOrder) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var confirmingOriginal by remember { mutableStateOf(false) }
    var verifiedInput by remember { mutableStateOf("") }
    var urlCopied by remember(endpoint.verified?.url) { mutableStateOf(false) }
    val pendingCommit = target.buildSaveCommit(
        draftName = name,
        draftOrder = draftOrder,
        originalOrder = tabOrder,
        availableGroupKeys = tabOrder
    )
    if (confirmingOriginal) {
        AlertDialog(
            onDismissRequest = { confirmingOriginal = false },
            containerColor = SurfaceMenu,
            title = { Text("Use original subscription link?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Paste the original link from your provider. This repairs the group without refreshing it.")
                    OutlinedTextField(
                        value = verifiedInput,
                        onValueChange = { verifiedInput = it },
                        label = { Text("Verified provider link") },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                    )
                }
            },
            dismissButton = { TextButton(onClick = { confirmingOriginal = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(
                    enabled = verifiedInput.trim().takeIf(String::isNotEmpty) == resolveOriginalSubscriptionUrl(target.groupKey),
                    onClick = {
                        confirmingOriginal = false
                        verifiedInput = ""
                        onUseOriginal()
                    }
                ) { Text("Use original link") }
            }
        )
    } else if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            containerColor = SurfaceMenu,
            title = { Text("Delete Subscription", color = Color.White, fontFamily = SoraFamily, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Delete “${target.originalName}” and its servers?",
                        color = TextSecondary,
                        fontFamily = SoraFamily
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text("Cancel", color = TextSecondary, fontFamily = SoraFamily)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (target.deleteTarget(confirmed = confirmingDelete, availableGroupKeys = tabOrder) != null) {
                        onConfirmDelete()
                    }
                }) {
                    Text("Delete", color = DeleteColor, fontFamily = SoraFamily, fontWeight = FontWeight.Bold)
                }
            }
        )
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .imePadding()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = SurfaceMenu,
                        border = BorderStroke(1.dp, BorderGlass)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Header with framed icon badge matching SplitProfileNameDialog
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(SubscriptionFieldShape)
                                        .background(PrimaryCyan.copy(alpha = 0.14f))
                                        .border(
                                            width = 1.dp,
                                            color = PrimaryCyan.copy(alpha = 0.35f),
                                            shape = SubscriptionFieldShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = null,
                                        tint = PrimaryCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Edit Subscription",
                                    color = TextPrimary,
                                    fontFamily = SoraFamily,
                                    fontSize = 18.sp,
                                    lineHeight = 23.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Section 1 — Subscription Name (external label + clean dark inset input)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Subscription Name",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = SoraFamily
                                )
                                val nameInteraction = remember { MutableInteractionSource() }
                                val nameFocused by nameInteraction.collectIsFocusedAsState()
                                BasicTextField(
                                    value = name,
                                    onValueChange = { name = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { contentDescription = "Subscription Name" },
                                    textStyle = TextStyle(
                                        color = TextPrimary,
                                        fontFamily = SoraFamily,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        fontWeight = FontWeight.Medium,
                                        textDirection = TextDirection.Ltr
                                    ),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        imeAction = ImeAction.Done
                                    ),
                                    cursorBrush = SolidColor(PrimaryCyan),
                                    interactionSource = nameInteraction,
                                    decorationBox = { input ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .clip(SubscriptionFieldShape)
                                                .background(Color.Black.copy(alpha = 0.26f))
                                                .border(
                                                    width = 1.dp,
                                                    color = if (nameFocused) PrimaryCyan else BorderGlass,
                                                    shape = SubscriptionFieldShape
                                                )
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            input()
                                        }
                                    }
                                )
                            }

                            // Section 2 — Subscription URL (external label + compact read-only strip)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Subscription URL",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = SoraFamily
                                )
                                val url = endpoint.verified?.url
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(SubscriptionFieldShape)
                                        .background(Color.Black.copy(alpha = 0.24f))
                                        .border(1.dp, BorderGlass, SubscriptionFieldShape)
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Link,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = url ?: endpoint.recoveryMessage,
                                        color = if (url != null) TextPrimary.copy(alpha = 0.90f) else TextSecondary,
                                        style = TextStyle(
                                            fontFamily = SoraFamily,
                                            fontSize = if (url != null) 12.5.sp else 12.sp,
                                            lineHeight = 17.sp,
                                            textDirection = TextDirection.Ltr
                                        ),
                                        maxLines = if (url == null) Int.MAX_VALUE else 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    SubscriptionCompactIcon(
                                        icon = Icons.Outlined.ContentCopy,
                                        label = "Copy subscription URL",
                                        enabled = url != null,
                                        onClick = {
                                            if (url != null && copySubscriptionUrl(context, url)) {
                                                urlCopied = true
                                            }
                                        }
                                    )
                                }
                                if (urlCopied) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = PrimaryCyan,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Subscription URL copied",
                                            color = PrimaryCyan,
                                            fontFamily = SoraFamily,
                                            fontSize = 12.sp,
                                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                        )
                                    }
                                }
                                if (endpoint is SubscriptionEndpoint.Conflict && endpoint.canUseOriginal) {
                                    TactileSurface(
                                        onClick = { verifiedInput = ""; confirmingOriginal = true },
                                        shape = RoundedCornerShape(10.dp),
                                        color = PrimaryCyan.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.30f))
                                    ) {
                                        Text(
                                            text = "Use original link",
                                            color = PrimaryCyan,
                                            fontFamily = SoraFamily,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }

                            // Section 3 — Reorder grouped glass row with position indicator
                            val tabIndex = draftOrder.indexOf(target.groupKey)
                            val canMoveLeft = target.moveTarget(draftOrder, -1) != null
                            val canMoveRight = target.moveTarget(draftOrder, 1) != null
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SubscriptionFieldShape)
                                    .background(Color.White.copy(alpha = 0.04f))
                                    .border(1.dp, BorderGlass, SubscriptionFieldShape)
                                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Reorder",
                                        color = TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = SoraFamily
                                    )
                                    if (tabIndex >= 0 && draftOrder.isNotEmpty()) {
                                        Text(
                                            text = "Position ${tabIndex + 1} of ${draftOrder.size}",
                                            color = TextSecondary,
                                            fontSize = 11.5.sp,
                                            fontFamily = SoraFamily
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SubscriptionCompactIcon(
                                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                        label = "Move subscription left",
                                        enabled = canMoveLeft,
                                        onClick = {
                                            draftOrder = V2rayTabOrderResolver.moveTab(draftOrder, target.groupKey, -1)
                                        }
                                    )
                                    SubscriptionCompactIcon(
                                        icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                        label = "Move subscription right",
                                        enabled = canMoveRight,
                                        onClick = {
                                            draftOrder = V2rayTabOrderResolver.moveTab(draftOrder, target.groupKey, 1)
                                        }
                                    )
                                }
                            }

                            HorizontalDivider(color = BorderGlass, thickness = 1.dp)

                            // Approved bottom section preserved intact
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SubscriptionEditorAction(
                                    label = "Delete Subscription",
                                    onClick = { confirmingDelete = true },
                                    container = DeleteColor.copy(alpha = 0.08f),
                                    foreground = DeleteColor,
                                    border = DeleteColor.copy(alpha = 0.26f),
                                    modifier = Modifier.fillMaxWidth(),
                                    icon = Icons.Outlined.Delete
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SubscriptionEditorAction(
                                        label = "Cancel",
                                        onClick = onDismiss,
                                        container = SurfaceDark.copy(alpha = 0.55f),
                                        foreground = Color.White,
                                        border = BorderGlass,
                                        modifier = Modifier.weight(1f)
                                    )
                                    SubscriptionEditorAction(
                                        label = "Save",
                                        onClick = { pendingCommit?.let(onSave) },
                                        enabled = pendingCommit != null,
                                        container = if (pendingCommit != null) PrimaryCyan else SurfaceGlass,
                                        foreground = if (pendingCommit != null) BackgroundDark else TextSecondary,
                                        border = if (pendingCommit != null) PrimaryCyan else BorderGlass,
                                        modifier = Modifier.weight(1f)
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
private fun SubscriptionEditorAction(
    label: String,
    onClick: () -> Unit,
    container: Color,
    foreground: Color,
    border: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    TactileSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = SubscriptionFieldShape,
        color = container,
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) Icon(icon, null, tint = foreground, modifier = Modifier.size(18.dp))
            Text(
                label, color = foreground, fontFamily = SoraFamily, fontSize = 13.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SubscriptionCompactIcon(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(shape)
            .background(if (enabled) PrimaryCyan.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.03f))
            .border(
                width = 0.75.dp,
                color = if (enabled) PrimaryCyan.copy(alpha = 0.30f) else BorderGlass,
                shape = shape
            )
            .hybridTactileClickable(enabled = enabled, pressScale = 0.94f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) PrimaryCyan else TextSecondary.copy(alpha = 0.45f),
            modifier = Modifier.size(16.dp)
        )
    }
}

private fun copySubscriptionUrl(context: Context, url: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText("Subscription URL", url)
    clip.markSensitive()
    clipboard.setPrimaryClip(clip)
    return true
}
