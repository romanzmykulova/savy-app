package im.savy.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import im.savy.app.account.Found
import im.savy.app.ui.AddCompany
import im.savy.app.ui.Czech
import im.savy.app.ui.English
import im.savy.app.ui.LocalWords
import im.savy.app.ui.SavyTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures for whoever builds, `build/pictures`; they judge nothing. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi", application = android.app.Application::class)
class FirstScreenShotTest {
    @get:Rule val rule = createComposeRule()

    private fun draw(name: String, dark: Boolean, czech: Boolean, letters: Float = 1f) {
        rule.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(LocalWords provides if (czech) Czech else English, androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, letters)) {
                SavyTheme(isDark = dark) { Surface { AddCompany({ Found.NotForApp }, { true }) } }
            }
        }
        rule.onNodeWithTag("address").performTextInput("crm.example.com")
        rule.onNodeWithTag("continue").performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/pictures/$name.png")
    }

    @Test fun light() = draw("first-light-en", dark = false, czech = false)
    @Test fun darkCzechLargeLetters() = draw("first-dark-cs-large", dark = true, czech = true, letters = 1.6f)
}
