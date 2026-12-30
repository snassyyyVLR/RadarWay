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
 *
 * Since 0.26-hotfix-7 the strip is also the app's only host action strip (the titled main strip
 * put big "Stop | Search | Mute" pills over the top-right corner of the HUD): [Action.PAN] is
 * always first — the host only forwards surface gestures with it — followed by at most three
 * icon actions (Search, Recenter, Stop).
 */
internal object CarMapActions {

    /** Pan + the given icon actions (at most three, to stay within the 4-action limit). */
    fun strip(actions: List<Action>): ActionStrip {
        val builder = ActionStrip.Builder().addAction(Action.PAN)
        for (action in actions.take(3)) builder.addAction(action)
        return builder.build()
    }

    /**
     * Main action strip of [androidx.car.app.navigation.model.NavigationTemplate]. The template
     * **requires** one (`build()` throws "Action strip for this template must be set" without
     * it — 0.26-hotfix-7 shipped without it and the head unit showed the "Navigation
     * unavailable" fallback). `ACTIONS_CONSTRAINTS_NAVIGATION` allows up to 4 actions and
     * accepts icon-only actions, so the strip is kept to small icon buttons instead of the
     * host's big titled pills that used to cover the HUD's top-right corner.
     */
    fun mainStrip(actions: List<Action>): ActionStrip {
        val builder = ActionStrip.Builder()
        for (action in actions.take(4)) builder.addAction(action)
        return builder.build()
    }

    /** Icon-only custom action: the map strip has no room for titles. */
    fun iconAction(icon: CarIcon, onClick: () -> Unit): Action =
        Action.Builder()
            .setIcon(icon)
            .setOnClickListener { onClick() }
            .build()
}
