package dev.expenselogger.email.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Worst cases: a small phone with the system font at 130%, and a phone in landscape. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ResponsiveScreenshotTest {
    private val pad = PaddingValues()

    private fun shot(name: String, content: @Composable ColumnScope.() -> Unit) =
        captureRoboImage("build/screenshots/$name.png") {
            AppTheme(dark = false) {
                Box(Modifier.fillMaxSize().background(C.background)) {
                    Column(Modifier.align(Alignment.TopCenter).widthIn(max = MAX_CONTENT_WIDTH).fillMaxSize()) { content() }
                }
            }
        }

    @Composable
    private fun ColumnScope.Tabbed(tab: Tab, content: @Composable () -> Unit) {
        Box(Modifier.weight(1f)) { content() }
        BottomBar(tab) {}
    }

    // A big amount so the hero number has to shrink.
    private fun bigState() = SampleData.state(budget = 3_00_000.0)

    @Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
    @Test fun smallToday() = shot("resp-small-today") { Tabbed(Tab.TODAY) { TodayContent(bigState(), pad, TodayActions()) } }

    @Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
    @Test fun smallMonth() = shot("resp-small-month") { Tabbed(Tab.INSIGHTS) { MonthContent(bigState(), pad, MonthActions()) } }

    @Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
    @Test fun smallReview() = shot("resp-small-review") { ReviewContent(SampleData.state(), pad, ReviewActions()) }

    @Config(sdk = [36], qualifiers = "w891dp-h411dp-xxhdpi")
    @Test fun landscapeToday() = shot("resp-landscape-today") { Tabbed(Tab.TODAY) { TodayContent(SampleData.state(), pad, TodayActions()) } }
}
