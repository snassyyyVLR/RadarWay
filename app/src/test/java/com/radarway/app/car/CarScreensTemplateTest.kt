package com.radarway.app.car

import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Toggle
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Regression tests for the templates the AA screens hand to the host. 0.26-hotfix-9 crashed
 * when searching a destination: CarSearchScreen set `setLoading(true)` together with
 * `setItemList(...)` and `SearchTemplate.Builder.build()` rejects that combination
 * ("Template is in a loading state but a list is set").
 */
class CarScreensTemplateTest {

    private val callback = object : SearchTemplate.SearchCallback {
        override fun onSearchTextChanged(searchText: String) = Unit
        override fun onSearchSubmitted(searchText: String) = Unit
    }

    @Test
    fun searchTemplate_rejectsLoadingWithAnItemList() {
        val list = ItemList.Builder().setNoItemsMessage("Searching…").build()
        assertThrows(IllegalArgumentException::class.java) {
            SearchTemplate.Builder(callback)
                .setSearchHint("Search address or place")
                .setLoading(true)
                .setHeaderAction(Action.BACK)
                .setItemList(list)
                .build()
        }
    }

    @Test
    fun searchTemplate_acceptsLoadingAloneAndListAlone() {
        val loading = SearchTemplate.Builder(callback)
            .setSearchHint("Search address or place")
            .setLoading(true)
            .setHeaderAction(Action.BACK)
            .build()
        assertNotNull(loading)

        val list = ItemList.Builder()
            .addItem(Row.Builder().setTitle("Paris").setOnClickListener { }.build())
            .build()
        val withList = SearchTemplate.Builder(callback)
            .setSearchHint("Search address or place")
            .setHeaderAction(Action.BACK)
            .setItemList(list)
            .build()
        assertNotNull(withList)
    }

    @Test
    fun fuelScreenTemplate_buildsWithHeaderAndStartRows() {
        val list = ItemList.Builder()
            .addItem(Row.Builder().setTitle("Start navigation").addText("Évry").setOnClickListener { }.build())
            .addItem(
                Row.Builder()
                    .setTitle("12 rue de Paris, Évry")
                    .addText("Sur le trajet · 12 km")
                    .addText("Gazole 1.879 · SP95 1.799")
                    .setOnClickListener { }
                    .build()
            )
            .addItem(Row.Builder().setTitle("Loading fuel prices…").build())
            .build()
        val header = Header.Builder()
            .setTitle("Prix des carburants")
            .setStartHeaderAction(Action.BACK)
            .build()
        val template = ListTemplate.Builder().setHeader(header).setSingleList(list).build()
        assertNotNull(template)
    }

    @Test
    fun optionsScreenTemplate_buildsToggleRows() {
        val list = ItemList.Builder()
            .addItem(
                Row.Builder()
                    .setTitle("Alert sounds")
                    .setToggle(Toggle.Builder { }.setChecked(true).build())
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("Avoid tolls")
                    .setToggle(Toggle.Builder { }.setChecked(false).build())
                    .build()
            )
            .build()
        val template = ListTemplate.Builder()
            .setHeader(Header.Builder().setTitle("Options").setStartHeaderAction(Action.BACK).build())
            .setSingleList(list)
            .build()
        assertNotNull(template)
    }

    @Test
    fun navTemplateWithTitledMainStripAndMapStripBuilds() {
        val main = CarMapActions.mainStrip(
            listOf(
                Action.Builder().setTitle("Stop").setOnClickListener { }.build(),
                Action.Builder().setTitle("Options").setOnClickListener { }.build()
            )
        )
        val map = CarMapActions.strip(
            listOf(CarMapActions.iconAction(androidx.car.app.model.CarIcon.APP_ICON) { })
        )
        val template = NavigationTemplate.Builder()
            .setNavigationInfo(MessageInfo.Builder("RadarWay").setText("Idle").build())
            .setActionStrip(main)
            .setMapActionStrip(map)
            .build()
        assertEquals(2, template.actionStrip!!.actions.size)
        assertEquals(2, template.mapActionStrip!!.actions.size)
    }
}
