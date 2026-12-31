package com.radarway.app.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.radarway.app.core.AppSettings
import com.radarway.app.drive.DriveEngine
import com.radarway.app.ui.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick in-car options, pushed from the "Menu" action: which parts of the announcer/alert
 * stack are on (sounds, alert voice, guidance voice, vibration) and what the router avoids
 * (tolls, road closures, lowest-risk route). Every toggle writes straight to the same
 * [AppSettings] as the phone Settings screen through [DriveEngine.updateSettings].
 */
class CarOptionsScreen(
    carContext: CarContext,
    private val engine: DriveEngine?
) : Screen(carContext) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        val eng = engine
        if (eng != null) {
            scope.launch { eng.settings.collect { invalidate() } }
        }
        lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_DESTROY) scope.cancel()
            }
        })
    }

    override fun onGetTemplate(): Template = try {
        buildTemplate()
    } catch (t: Throwable) {
        android.util.Log.e(TAG, "options template failed", t)
        MessageTemplate.Builder(UiText.t("Options unavailable", "Options indisponibles"))
            .setHeader(Header.Builder().setTitle(UiText.t("Options", "Options")).build())
            .addAction(Action.BACK)
            .build()
    }

    private fun buildTemplate(): Template {
        val eng = engine
        if (eng == null) {
            return ListTemplate.Builder()
                .setHeader(Header.Builder().setTitle(UiText.t("Options", "Options")).build())
                .setSingleList(
                    ItemList.Builder()
                        .setNoItemsMessage(UiText.t("Unavailable", "Indisponible"))
                        .build()
                )
                .build()
        }
        val s = eng.settings.value
        val list = ItemList.Builder()

        fun toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            list.addItem(
                Row.Builder()
                    .setTitle(title)
                    .setToggle(
                        Toggle.Builder { checkedNow ->
                            onChange(checkedNow)
                            invalidate()
                        }
                            .setChecked(checked)
                            .build()
                    )
                    .build()
            )
        }

        toggle(UiText.t("Alert sounds", "Bips d'alerte"), s.beepEnabled) {
            update(eng, s.copy(beepEnabled = it))
        }
        toggle(UiText.t("Alert voice", "Voix des alertes"), s.alertVoiceEnabled) {
            update(eng, s.copy(alertVoiceEnabled = it))
        }
        toggle(UiText.t("Guidance voice", "Voix de guidage"), s.voiceGuidanceEnabled) {
            update(eng, s.copy(voiceGuidanceEnabled = it))
        }
        toggle(UiText.t("Vibration", "Vibration"), s.vibrationEnabled) {
            update(eng, s.copy(vibrationEnabled = it))
        }
        toggle(UiText.t("Avoid tolls", "Éviter les péages"), s.avoidTolls) {
            update(eng, s.copy(avoidTolls = it))
        }
        toggle(UiText.t("Avoid road closures", "Éviter les routes fermées"), s.avoidRoadClosures) {
            update(eng, s.copy(avoidRoadClosures = it))
        }
        toggle(UiText.t("Lowest-risk route", "Itinéraire le moins risqué"), s.showRiskRoute) {
            update(eng, s.copy(showRiskRoute = it))
        }

        return ListTemplate.Builder()
            .setHeader(
                Header.Builder()
                    .setTitle(UiText.t("Options", "Options"))
                    .setStartHeaderAction(Action.BACK)
                    .build()
            )
            .setSingleList(list.build())
            .build()
    }

    private fun update(eng: DriveEngine, settings: AppSettings) {
        eng.updateSettings(settings)
    }

    private companion object {
        const val TAG = "RadarWayCar"
    }
}
