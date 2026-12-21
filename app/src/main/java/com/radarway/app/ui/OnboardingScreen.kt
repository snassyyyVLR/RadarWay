package com.radarway.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * First-run onboarding screen: explains the three permissions RadarWay relies on and lets the
 * user grant each one from here, then continues into the app.
 *
 * Pure presentation: every permission state comes in as a parameter and every action is a
 * callback. The screen never requests a permission and never persists anything itself — the
 * caller marks onboarding as done when [onDone] is invoked. [onDone] is always reachable
 * ("Continue anyway" / "Skip") so a user who refuses a permission is never trapped.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    appVersion: String,
    locationGranted: Boolean,
    preciseLocation: Boolean,
    notificationsGranted: Boolean,
    batteryOptimizationIgnored: Boolean,
    onRequestLocation: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onDone: () -> Unit
) {
    val allDone = preciseLocation && notificationsGranted && batteryOptimizationIgnored

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
        ) {
            Spacer(Modifier.height(16.dp))

            // --- Header ----------------------------------------------------------------------
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AppGlyph(
                    name = "NAVIGATE",
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Welcome to RadarWay",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "A co-pilot that watches out for speed cameras and hazards while you drive.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            RWChip(text = "v$appVersion")

            // --- Permission checklist --------------------------------------------------------
            Spacer(Modifier.height(20.dp))
            RWSectionLabel(text = "BEFORE YOU DRIVE")
            Spacer(Modifier.height(8.dp))

            PermissionCard(
                ok = preciseLocation,
                glyph = "RECENTER",
                title = "Precise location",
                body = "RadarWay needs your position to show the map, watch for cameras and track " +
                    "your route. Choose 'Precise location' so speed and heading work.",
                warning = if (locationGranted && !preciseLocation) {
                    "Approximate only — tap to grant precise location"
                } else {
                    null
                },
                actionLabel = when {
                    preciseLocation -> null
                    locationGranted -> "Allow precise location"
                    else -> "Allow location"
                },
                onAction = onRequestLocation
            )
            Spacer(Modifier.height(10.dp))
            PermissionCard(
                ok = notificationsGranted,
                glyph = "BELL",
                title = "Notifications",
                body = "Shows the current instruction and speed in a persistent notification and " +
                    "keeps navigation running while you use another app.",
                actionLabel = if (notificationsGranted) null else "Allow notifications",
                onAction = onRequestNotifications
            )
            Spacer(Modifier.height(10.dp))
            PermissionCard(
                ok = batteryOptimizationIgnored,
                glyph = "GAUGE",
                title = "Battery optimisation",
                body = "Prevents Android from stopping navigation and alerts when the screen is " +
                    "off. Choose 'No restrictions' / 'Unrestricted' for RadarWay.",
                actionLabel = if (batteryOptimizationIgnored) null else "Open battery settings",
                onAction = onOpenBatterySettings
            )

            // --- What you get ----------------------------------------------------------------
            Spacer(Modifier.height(20.dp))
            RWSectionLabel(text = "WHAT YOU GET")
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RWChip(text = "SABRE alerts", glyph = "SIREN")
                RWChip(text = "OSM speed limits", glyph = "GAUGE")
                RWChip(text = "Valhalla routing", glyph = "ROUTE")
            }

            // --- Footer ----------------------------------------------------------------------
            Spacer(Modifier.height(22.dp))
            RWPrimaryButton(
                text = if (allDone) "Start driving" else "Continue anyway",
                onClick = onDone,
                glyph = "NAVIGATE"
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "You can change permissions later in Android Settings.",
                modifier = Modifier.fillMaxWidth(),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            TextButton(
                onClick = onDone,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(
                    text = "Skip",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * One checklist card: 40 dp status badge on the left, title + explanation on the right, an
 * optional warning line (approximate-only location) and a compact action button when the
 * requirement is not satisfied yet.
 */
@Composable
private fun PermissionCard(
    ok: Boolean,
    glyph: String,
    title: String,
    body: String,
    actionLabel: String?,
    onAction: () -> Unit,
    warning: String? = null
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        if (ok) MaterialTheme.colorScheme.primaryContainer else RW.warningContainer,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (ok) {
                    AppGlyph(
                        name = "CHECK",
                        modifier = Modifier.size(20.dp),
                        tint = LevelColors.GREEN
                    )
                } else {
                    AppGlyph(
                        name = glyph,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = body,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (warning != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppGlyph(
                            name = "INFO",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = warning,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                if (actionLabel != null) {
                    Spacer(Modifier.height(10.dp))
                    CardActionButton(
                        label = actionLabel,
                        onClick = onAction,
                        outlined = !ok && warning != null
                    )
                }
            }
        }
    }
}

/** Compact rounded action button used inside the checklist cards. */
@Composable
private fun CardActionButton(
    label: String,
    onClick: () -> Unit,
    outlined: Boolean = false
) {
    val shape = RoundedCornerShape(12.dp)
    val padding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    if (outlined) {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.height(38.dp),
            shape = shape,
            contentPadding = padding
        ) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    } else {
        Button(
            onClick = onClick,
            modifier = Modifier.height(38.dp),
            shape = shape,
            contentPadding = padding
        ) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
