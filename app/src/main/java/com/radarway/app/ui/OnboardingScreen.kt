package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import com.radarway.app.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val allDone = preciseLocation && notificationsGranted && batteryOptimizationIgnored

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = scheme.background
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
            SignShadowBox(shape = RW.cardCorner) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = RW.cardCorner,
                    color = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                    border = RW.plateBorder,
                    shadowElevation = 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AppGlyph(
                            name = "NAVIGATE",
                            modifier = Modifier.size(30.dp),
                            tint = scheme.onPrimaryContainer
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = s.t("Welcome to RadarWay", "Bienvenue sur RadarWay"),
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = -0.2.sp,
                color = scheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = s.t("A co-pilot that watches out for speed cameras and hazards while you drive.", "Un copilote qui surveille les radars et les dangers pendant que vous conduisez."),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            RWChip(text = "v$appVersion")

            // --- Permission checklist --------------------------------------------------------
            Spacer(Modifier.height(20.dp))
            RWSectionLabel(text = s.t("BEFORE YOU DRIVE", "AVANT DE CONDUIRE"))
            Spacer(Modifier.height(8.dp))

            PermissionCard(
                ok = preciseLocation,
                glyph = "RECENTER",
                title = s.t("Precise location", "Localisation précise"),
                body = s.t(
                    "${stringResource(R.string.app_name)} needs your position to show the map, watch for cameras and track your route. Choose 'Precise location' so speed and heading work.",
                    "${stringResource(R.string.app_name)} a besoin de votre position pour afficher la carte, surveiller les radars et suivre votre itinéraire. Choisissez « Localisation précise » pour que la vitesse et le cap fonctionnent."
                ),
                warning = if (locationGranted && !preciseLocation) {
                    s.t("Approximate only — tap to grant precise location", "Approximative uniquement — touchez pour accorder la localisation précise")
                } else {
                    null
                },
                actionLabel = when {
                    preciseLocation -> null
                    locationGranted -> s.t("Allow precise location", "Autoriser la localisation précise")
                    else -> s.t("Allow location", "Autoriser la localisation")
                },
                onAction = onRequestLocation
            )
            Spacer(Modifier.height(12.dp))
            PermissionCard(
                ok = notificationsGranted,
                glyph = "BELL",
                title = s.t("Notifications", "Notifications"),
                body = s.t(
                    "Shows the current instruction and speed in a persistent notification and keeps navigation running while you use another app.",
                    "Affiche l'instruction en cours et la vitesse dans une notification persistante et maintient la navigation active lorsque vous utilisez une autre application."
                ),
                actionLabel = if (notificationsGranted) null else s.t("Allow notifications", "Autoriser les notifications"),
                onAction = onRequestNotifications
            )
            Spacer(Modifier.height(12.dp))
            PermissionCard(
                ok = batteryOptimizationIgnored,
                glyph = "GAUGE",
                title = s.t("Battery optimisation", "Optimisation de la batterie"),
                body = s.t(
                    "Prevents Android from stopping navigation and alerts when the screen is off. Choose 'No restrictions' / 'Unrestricted' for RadarWay.",
                    "Empêche Android d'arrêter la navigation et les alertes lorsque l'écran est éteint. Choisissez « Aucune restriction » / « Sans restriction » pour RadarWay."
                ),
                actionLabel = if (batteryOptimizationIgnored) null else s.t("Open battery settings", "Ouvrir les paramètres de batterie"),
                onAction = onOpenBatterySettings
            )

            // --- What you get ----------------------------------------------------------------
            Spacer(Modifier.height(20.dp))
            RWSectionLabel(text = s.t("WHAT YOU GET", "CE QUE VOUS OBTENEZ"))
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RWChip(text = s.t("SABRE alerts", "Alertes SABRE"), glyph = "SIREN")
                RWChip(text = s.t("OSM speed limits", "Limites de vitesse OSM"), glyph = "GAUGE")
                RWChip(text = s.t("Valhalla routing", "Itinéraires Valhalla"), glyph = "ROUTE")
            }

            // --- Footer ----------------------------------------------------------------------
            Spacer(Modifier.height(22.dp))
            RWPrimaryButton(
                text = if (allDone) s.t("Start driving", "Démarrer la conduite") else s.t("Continue anyway", "Continuer quand même"),
                onClick = onDone,
                glyph = "NAVIGATE"
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = s.t("You can change permissions later in Android Settings.", "Vous pourrez modifier les autorisations plus tard dans les paramètres Android."),
                modifier = Modifier.fillMaxWidth(),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            SkipPlate(
                onClick = onDone,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * One checklist plate: 40 dp status icon tile on the left, title + explanation on the right, an
 * optional warning tag (approximate-only location) and a compact action plate when the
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
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.outline
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            SignShadowBox(shape = RW.chipCorner, offset = 2.dp) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = RW.chipCorner,
                    color = if (ok) scheme.primaryContainer else RW.warningContainer,
                    contentColor = if (ok) scheme.onPrimaryContainer else RW.warningContent,
                    border = BorderStroke(1.5.dp, ink),
                    shadowElevation = 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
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
                                tint = RW.warningContent
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = scheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = body,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = scheme.onSurfaceVariant
                )
                if (warning != null) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RW.chipCorner,
                        color = RW.warningContainer,
                        contentColor = RW.warningContent,
                        border = BorderStroke(1.5.dp, ink)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppGlyph(
                                name = "INFO",
                                modifier = Modifier.size(13.dp),
                                tint = RW.warningContent
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = warning,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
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

/** Compact action plate used inside the checklist cards (blue primary or white outline). */
@Composable
private fun CardActionButton(
    label: String,
    onClick: () -> Unit,
    outlined: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RW.panelCorner
    val ink = scheme.outline
    val fill = if (outlined) scheme.surface else scheme.primary
    val content = if (outlined) scheme.onSurface else scheme.onPrimary
    Box(modifier = Modifier.height(42.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .height(42.dp)
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = content,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label.uppercase(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Small white outline plate for the secondary "Skip" action. */
@Composable
private fun SkipPlate(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val shape = RW.panelCorner
    val ink = scheme.outline
    Box(modifier = modifier.height(42.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .height(42.dp)
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = scheme.surface,
            contentColor = scheme.onSurface,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.t("Skip", "Passer").uppercase(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                    maxLines = 1
                )
            }
        }
    }
}
