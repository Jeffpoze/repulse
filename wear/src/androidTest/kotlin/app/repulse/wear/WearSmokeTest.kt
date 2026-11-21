package app.repulse.wear

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<WearActivity>()

    private fun waitFor(text: String) = rule.waitUntil(10_000) {
        rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun startsRoutineOffline() {
        waitFor("REPULSE")
        rule.onNode(hasText("Bowflex PR3000") or hasText("Resume")).performClick()
        waitFor("sets")
        waitFor("Chest press")
    }
}
