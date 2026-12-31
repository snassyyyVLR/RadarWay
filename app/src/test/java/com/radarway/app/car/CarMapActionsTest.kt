package com.radarway.app.car

import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.constraints.ActionsConstraints
import androidx.car.app.navigation.model.NavigationTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The Car App Library rejects titled actions in the map action strip: 0.26-hotfix-4 put "Zoom
 * in" / "Zoom out" / "Recenter" titles on the strip, `setMapActionStrip` threw
 * ("Action list exceeded max number of 0 actions with custom titles") and the head unit showed
 * "RadarWay has encountered an unexpected error".
 */
class CarMapActionsTest {

    private fun navTemplate(strip: androidx.car.app.model.ActionStrip): NavigationTemplate =
        NavigationTemplate.Builder()
            .setNavigationInfo(
                androidx.car.app.navigation.model.MessageInfo.Builder("RadarWay").setText("Idle").build()
            )
            .setActionStrip(
                androidx.car.app.model.ActionStrip.Builder()
                    .addAction(Action.Builder().setTitle("Stop").build())
                    .build()
            )
            .setMapActionStrip(strip)
            .build()

    @Test
    fun titledActionInTheMapStripIsRejectedByTheLibrary() {
        val titled = Action.Builder().setTitle("Zoom in").build()
        val strip = androidx.car.app.model.ActionStrip.Builder()
            .addAction(Action.PAN)
            .addAction(titled)
            .build()
        assertThrows(IllegalArgumentException::class.java) {
            navTemplate(strip)
        }
    }

    @Test
    fun theMapStripHasNoTitlesAndIsAccepted() {
        val strip = CarMapActions.strip(
            listOf(
                CarMapActions.iconAction(CarIcon.APP_ICON) {},
                CarMapActions.iconAction(CarIcon.APP_ICON) {},
                CarMapActions.iconAction(CarIcon.APP_ICON) {}
            )
        )
        assertEquals(4, strip.actions.size)
        assertEquals(Action.PAN, strip.actions[0])
        for (action in strip.actions.drop(1)) assertNull(action.title)
        val template = navTemplate(strip)
        assertEquals(strip, template.mapActionStrip)
    }

    @Test
    fun theStripIsCappedAtFourActionsIncludingPan() {
        val action = CarMapActions.iconAction(CarIcon.APP_ICON) {}
        val strip = CarMapActions.strip(listOf(action, action, action, action))
        assertEquals(4, strip.actions.size)
    }

    /**
     * 0.26-hotfix-7 dropped setActionStrip altogether to get the host's titled pills off the
     * HUD corner; NavigationTemplate.Builder.build() then threw "Action strip for this template
     * must be set" and the head unit showed the "Navigation unavailable" fallback.
     */
    @Test
    fun navigationTemplateWithoutAMainActionStripIsRejectedByTheLibrary() {
        assertThrows(IllegalStateException::class.java) {
            NavigationTemplate.Builder()
                .setNavigationInfo(
                    androidx.car.app.navigation.model.MessageInfo.Builder("RadarWay").setText("Idle").build()
                )
                .build()
        }
    }

    @Test
    fun anIconOnlyMainActionStripIsAcceptedByTheNavigationTemplate() {
        val search = CarMapActions.iconAction(CarIcon.APP_ICON) {}
        val stop = CarMapActions.iconAction(CarIcon.APP_ICON) {}
        val main = CarMapActions.mainStrip(listOf(search, stop))
        assertEquals(2, main.actions.size)
        for (a in main.actions) assertNull(a.title)
        val map = CarMapActions.strip(
            listOf(CarMapActions.iconAction(CarIcon.APP_ICON) {}, CarMapActions.iconAction(CarIcon.APP_ICON) {})
        )
        val template = NavigationTemplate.Builder()
            .setNavigationInfo(
                androidx.car.app.navigation.model.MessageInfo.Builder("RadarWay").setText("Idle").build()
            )
            .setActionStrip(main)
            .setMapActionStrip(map)
            .build()
        assertEquals(main, template.actionStrip)
        assertEquals(map, template.mapActionStrip)
    }

    @Test
    fun titledMainActionsUsedByTheScreenAreAccepted() {
        for (titles in listOf(
            listOf("Search", "Options"),
            listOf("Stop", "Options"),
            listOf("Rechercher", "Options"),
            listOf("Arrêter", "Options")
        )) {
            val actions = titles.map { title ->
                Action.Builder().setTitle(title).setOnClickListener { }.build()
            }
            val main = CarMapActions.mainStrip(actions)
            val template = NavigationTemplate.Builder()
                .setNavigationInfo(
                    androidx.car.app.navigation.model.MessageInfo.Builder("RadarWay").setText("Idle").build()
                )
                .setActionStrip(main)
                .build()
            assertEquals(actions, template.actionStrip!!.actions)
        }
    }
}
