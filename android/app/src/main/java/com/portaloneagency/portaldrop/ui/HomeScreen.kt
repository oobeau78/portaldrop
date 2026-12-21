package com.portaloneagency.portaldrop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.portaloneagency.portaldrop.core.ActivityEntry
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.TargetMode
import com.portaloneagency.portaldrop.core.TransportChannel
import com.portaloneagency.portaldrop.ui.theme.StudioColors

@Composable
fun HomeScreen(
    macs: List<PairedMac>,
    localHashes: Set<String>,
    targetMode: TargetMode,
    selectedPairId: String?,
    isProUnlocked: Boolean,
    proPriceLabel: String,
    autoScreenshots: Boolean,
    auto2fa: Boolean,
    has2faPermission: Boolean,
    recent: List<ActivityEntry>,
    snackbarHostState: SnackbarHostState,
    onSelectAuto: () -> Unit,
    onSelectMac: (PairedMac) -> Unit,
    onRequestUnpairMac: (PairedMac) -> Unit,
    onPairMac: () -> Unit,
    onQuickSnap: () -> Unit,
    onSendClipboard: () -> Unit,
    onSendPhotos: () -> Unit,
    onToggleScreenshots: (Boolean) -> Unit,
    onToggle2fa: (Boolean) -> Unit,
    onOpenProUpgrade: (String?) -> Unit
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
        ) {
            // Obsidian Top Header Rail (Studio Light-Table signature)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioColors.ObsidianRail)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PortalDrop",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )
                        if (isProUnlocked) {
                            Text(
                                text = "PRO",
                                color = StudioColors.LocalEmeraldBright,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .background(
                                        StudioColors.LocalEmerald.copy(alpha = 0.22f),
                                        RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        } else {
                            Surface(
                                color = StudioColors.ObsidianCard,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, StudioColors.StudioTeal.copy(alpha = 0.6f)),
                                modifier = Modifier.clickable { onOpenProUpgrade(null) }
                            ) {
                                Text(
                                    text = "Unlock Pro · $proPriceLabel",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    ChannelTelemetryBar(hasLocal = localHashes.isNotEmpty())
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Multi-Computer Target Strip (Home Mac / Work PC / + Pair)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (macs.size > 1) {
                        MacPill(
                            label = "Auto (Local)",
                            isSelected = targetMode == TargetMode.AUTO_LOCAL,
                            dotColor = if (localHashes.isNotEmpty()) StudioColors.LocalEmeraldBright else StudioColors.RelayAmberBright,
                            onClick = onSelectAuto
                        )
                    }
                    macs.forEach { mac ->
                        val isLocal = localHashes.contains(mac.pairHash) || !mac.localHost.isNullOrBlank()
                        val selected = (targetMode == TargetMode.SPECIFIC && selectedPairId == mac.pairId) ||
                            (macs.size == 1 && targetMode == TargetMode.AUTO_LOCAL)
                        MacPill(
                            label = if (localHashes.contains(mac.pairHash)) "${mac.macName} · Wi-Fi" else mac.macName,
                            isSelected = selected,
                            dotColor = if (isLocal) StudioColors.LocalEmeraldBright else StudioColors.RelayAmberBright,
                            onClick = { onSelectMac(mac) },
                            onUnpairClick = { onRequestUnpairMac(mac) }
                        )
                    }
                    Surface(
                        color = StudioColors.ObsidianCard,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .clickable(onClick = onPairMac)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Pair Computer", tint = Color.White, modifier = Modifier.size(16.dp))
                            Text("Pair Computer", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Calibrated Neutral Mat Body
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Primary Two-Column Actions (48dp+ touch targets)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = StudioColors.StudioTeal,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .clickable(onClick = onQuickSnap)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Quick-Snap Photo", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Direct to desktop clipboard", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onSendClipboard)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = StudioColors.StudioTeal, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Send Clipboard", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Links & text", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        }
                    }
                }

                // Multi-photo Gallery Picker Action
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onSendPhotos)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(StudioColors.StudioTeal.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                tint = StudioColors.StudioTeal,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Send Photos from Gallery",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Pick 1–15 photos to send at once",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send photos",
                            tint = StudioColors.StudioTeal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // OS-Native Automation Toggles Card
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column {
                        AutomationToggleRow(
                            title = "Auto-Send Screenshots",
                            subtitle = if (isProUnlocked) "Zero-tap via Android OS MediaStore" else "Pro · Zero-tap screenshots to clipboard",
                            checked = isProUnlocked && autoScreenshots,
                            isProLocked = !isProUnlocked,
                            onCheckedChange = onToggleScreenshots
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        AutomationToggleRow(
                            title = "Auto-Send 2FA Codes",
                            subtitle = when {
                                !isProUnlocked -> "Pro · Zero-tap OTP codes to clipboard"
                                has2faPermission -> "Extracts OTP digits only"
                                else -> "Tap to grant Notification Access"
                            },
                            checked = isProUnlocked && auto2fa && has2faPermission,
                            isProLocked = !isProUnlocked,
                            onCheckedChange = onToggle2fa
                        )
                    }
                }

                // Section header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "RECENT HANDOFFS",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (macs.isEmpty()) "No computer paired" else "${macs.size} paired",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Uniform 2-Column Whole-Cell Activity Grid
                if (recent.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (macs.isEmpty()) "Pair your Mac or PC to start" else "Ready for your next screenshot",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (macs.isEmpty())
                                    "Tap + Pair Computer above and scan the QR code on your Mac or Windows PC."
                                else
                                    "Take a screenshot anywhere on your phone—it lands straight on Cmd+V / Ctrl+V.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(recent, key = { it.id }) { entry ->
                            ActivityTile(entry)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelTelemetryBar(hasLocal: Boolean) {
    Row(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.08f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(StudioColors.StudioTeal))
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (hasLocal) StudioColors.LocalEmeraldBright else StudioColors.LocalEmerald.copy(alpha = 0.35f)))
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (!hasLocal) StudioColors.RelayAmberBright else StudioColors.RelayAmber.copy(alpha = 0.45f)))
        Box(Modifier.size(7.dp).clip(CircleShape).background(StudioColors.SlateOnDark))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MacPill(
    label: String,
    isSelected: Boolean,
    dotColor: Color,
    onClick: () -> Unit,
    onUnpairClick: (() -> Unit)? = null
) {
    Surface(
        color = if (isSelected) StudioColors.StudioTeal else StudioColors.ObsidianCard,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .height(38.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onUnpairClick
            )
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = if (onUnpairClick != null && isSelected) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Text(
                text = label,
                color = if (isSelected) Color.White else StudioColors.SlateOnDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (onUnpairClick != null && isSelected) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable(onClick = onUnpairClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Unpair $label",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AutomationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    isProLocked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = isProLocked) { onCheckedChange(true) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (isProLocked) {
                    Text(
                        text = "PRO",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = StudioColors.TagTealText,
                        modifier = Modifier
                            .background(StudioColors.TagTealBg, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = StudioColors.StudioTeal
            )
        )
    }
}

@Composable
private fun ActivityTile(entry: ActivityEntry) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (entry.kind == HandoffKind.OTP) StudioColors.ObsidianRail else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (entry.kind == HandoffKind.OTP) {
                    Text(
                        text = entry.title,
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = 2.sp
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = when (entry.kind) {
                                HandoffKind.LINK -> Icons.Default.Share
                                HandoffKind.OTP -> Icons.Default.Lock
                                else -> Icons.Default.Star
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = entry.title,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isLocal = entry.channel == TransportChannel.LOCAL_WIFI
                Text(
                    text = entry.channel.label,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (isLocal) StudioColors.TagTealText else StudioColors.TagAmberText,
                    modifier = Modifier
                        .background(if (isLocal) StudioColors.TagTealBg else StudioColors.TagAmberBg, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(
                    text = entry.macName,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
