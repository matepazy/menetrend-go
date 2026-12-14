package hu.matepazy.menetrendgo

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The Több grid, pinning a destination to the bar, and the extras that remain switches. */
class ExtraFeaturesTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as Application
    private val prefs get() = app.getSharedPreferences("menetrendgo", 0)
    private val store = ViewModelStore()
    private lateinit var original: Map<String, Any?>
    private val keys = listOf("nav_pinned", "saved_enabled", "passes_enabled", "journey_tracking_beta_enabled", "shake_to_report")

    @Before fun prepare() {
        original = keys.associateWith { prefs.all[it] }
        prefs.edit().also { edit -> keys.forEach(edit::remove) }.putString("nav_pinned", NavPin.None.name).commit()
    }

    @After fun restore() {
        store.clear()
        prefs.edit().also { edit -> original.forEach { (key, value) ->
            when (value) {
                null -> edit.remove(key)
                is Boolean -> edit.putBoolean(key, value)
                is String -> edit.putString(key, value)
            }
        } }.commit()
    }

    @Test fun moreGridOpensDestinationsAndPins() {
        val vm = AppState(app).also { store.put("more", it) }
        var theme by mutableStateOf("light")
        var scale by mutableFloatStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                MenetrendTheme(theme) { MenetrendApp(vm, null) }
            }
        }
        compose.onNodeWithText("Bérletek").assertDoesNotExist()
        compose.onNodeWithText("Több").performClick()
        listOf("Bérletek", "Mentett", "Beállítások", "Az appról", "Hibabejelentés").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        screenshot("more-light")
        compose.onNodeWithText("Bérletek").performClick()
        compose.onNodeWithText("Mikor jár le a bérleted?").assertIsDisplayed()
        compose.onNode(hasText("Több") and isSelectable()).assertIsSelected()
        compose.onNodeWithContentDescription("Vissza").performClick()
        compose.onNodeWithContentDescription("Mentett kitűzése a navigációs sávra").performClick().assertIsOn()
        compose.onNode(hasText("Mentett") and isSelectable()).assertIsDisplayed()
        assertEquals(NavPin.Saved, AppState(app).also { store.put("restored", it) }.navPinned)
        compose.onNodeWithText("Beállítások").performClick()
        compose.onNodeWithText("Kiegészítő funkciók").performClick()
        compose.onNode(hasText("Bérletek") and isToggleable()).assertDoesNotExist()
        compose.onNodeWithText("Leszállási jelzés (béta)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Vissza").performClick()
        compose.onNodeWithContentDescription("Vissza").performClick()
        compose.runOnIdle { theme = "dark"; scale = 1.3f }
        compose.onNodeWithText("Az appról").assertIsDisplayed()
        screenshot("more-dark-large")
        compose.onNodeWithContentDescription("Mentett levétele a navigációs sávról").performClick().assertIsOff()
        compose.onNode(hasText("Mentett") and isSelectable()).assertDoesNotExist()
    }

    @Test fun existingInstallationsKeepTheirTab() {
        prefs.edit().remove("nav_pinned").putBoolean("saved_enabled", false).putBoolean("passes_enabled", true).commit()
        assertEquals(NavPin.Passes, AppState(app).also { store.put("passes", it) }.navPinned)
        prefs.edit().remove("nav_pinned").remove("saved_enabled").commit()
        assertEquals(NavPin.Saved, AppState(app).also { store.put("saved", it) }.navPinned)
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        Thread.sleep(300)
        File(app.getExternalFilesDir(null), "$name.png").outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
