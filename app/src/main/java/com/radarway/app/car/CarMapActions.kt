package com.radarway.app.car

import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon

/**
 * The map action strip of [androidx.car.app.navigation.model.NavigationTemplate].
 *
 * The Car App Library validates this strip against `ActionsConstraints.ACTIONS_CONSTRAINTS_MAP`:
 * at most four actions, at most one primary action — and **no custom titles at all**
 * (`maxCustomTitles = 0`). [ActionStrip.Builder.addAction] accepts a titled action, so the
 * failure only shows up when `NavigationTemplate.Builder.setMapActionStrip` validates the strip:
 * `IllegalArgumentException("Action list exceeded max number of 0 actions with custom titles")`.
 * Out of `onGetTemplate` that reaches the host as a failure response, and the head unit shows
 * "RadarWay has encountered an unexpected error" (0.26-hotfix-4 shipped exactly that). Every
 * action here is therefore icon-only.
 */
internal object CarMapActions {

    /** Pan (the host only forwards surface gestures with it), zoom in / out and recenter. */
    fun strip(
        zoomIn: CarIcon,
        zoomOut: CarIcon,
        recenter: CarIcon,
        onZoomIn: () -> Unit = {},
        onZoomOut: () -> Unit = {},
        onRecenter: () -> Unit = {}
    ): ActionStrip = ActionStrip.Builder()
        .addAction(Action.PAN)
        .addAction(iconAction(zoomIn, onZoomIn))
        .addAction(iconAction(zoomOut, onZoomOut))
        .addAction(iconAction(recenter, onRecenter))
        .build()

    /** Icon-only custom action: the map strip has no room for titles. */
    fun iconAction(icon: CarIcon, onClick: () -> Unit): Action =
        Action.Builder()
            .setIcon(icon)
            .setOnClickListener { onClick() }
            .build()
}
