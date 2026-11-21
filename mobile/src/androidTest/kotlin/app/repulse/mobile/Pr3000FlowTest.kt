package app.repulse.mobile

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Acceptance flow: upper station → lat pulldown → 50 + 30 on both sides → record → change one
 * side → record → both sets keep their own rods after the activity is recreated.
 */
@RunWith(AndroidJUnit4::class)
class Pr3000FlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(description: String) = rule.onNodeWithContentDescription(description).performScrollTo().performClick()

    private fun waitForText(text: String) = rule.waitUntil(10_000) {
        rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun latPulldownTwoSetsSurviveRecreate() {
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Bowflex PR3000").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Choose an exercise on the machine") or hasText("Open PR3000 controls")).performScrollTo().performClick()

        rule.onNodeWithText("Upper pulleys").performScrollTo().performClick()
        waitForText("Lat pulldown")
        rule.onAllNodesWithText("Lat pulldown").onFirst().performScrollTo().performClick()

        tap("Left 50 lb rod"); tap("Left 30 lb rod"); tap("Right 50 lb rod"); tap("Right 30 lb rod")
        rule.onNodeWithText("Left side: 80 lb nominal").assertExists()
        rule.onNodeWithText("Right side: 80 lb nominal").assertExists()
        repeat(10) { tap("Increase Reps") }
        rule.onNodeWithText("Record set").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitForText("10 reps · L 80 (50+30) · R 80 (50+30) lb nominal")

        tap("Right 30 lb rod"); tap("Right 10 lb #1 rod")
        rule.onNodeWithText("Right side: 60 lb nominal").assertExists()
        rule.onNodeWithText("Record set").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitForText("10 reps · L 80 (50+30) · R 60 (50+10) lb nominal")

        rule.activityRule.scenario.recreate()
        waitForText("10 reps · L 80 (50+30) · R 80 (50+30) lb nominal")
        waitForText("10 reps · L 80 (50+30) · R 60 (50+10) lb nominal")
    }

    @Test fun switchingStationsRequiresAnExerciseBeforeLogging() {
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Bowflex PR3000").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Choose an exercise on the machine") or hasText("Open PR3000 controls")).performScrollTo().performClick()

        rule.onNodeWithText("Upper pulleys").performScrollTo().performClick()
        rule.onAllNodesWithText("Lat pulldown").onFirst().performScrollTo().performClick()
        rule.onNodeWithText("Record set").assertExists()
        rule.onNodeWithText("Leg attachment").performScrollTo().performClick()
        waitForText("Choose an exercise to record a set.")
        rule.onNodeWithText("Record set").assertDoesNotExist()
    }

    @Test fun exerciseListOffersTheSameExercises() {
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Bowflex PR3000").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Choose an exercise on the machine") or hasText("Open PR3000 controls")).performScrollTo().performClick()
        rule.onNodeWithText("Exercise list").performClick()
        for (name in listOf("Chest press", "Seated row", "Lat pulldown", "Leg extension", "Wall push-ups", "Push-ups")) {
            waitForText(name)
        }
        rule.onAllNodesWithText("Wall push-ups").onFirst().performScrollTo().performClick()
        waitForText("Bodyweight")
        rule.onNodeWithText("Power Rods").assertDoesNotExist()
        rule.onNodeWithText("Push-ups").performScrollTo().performClick()
        rule.onNodeWithText("Power Rods").assertDoesNotExist()

        rule.onNodeWithText("Search exercises").performScrollTo().performTextInput("floor row")
        rule.onNodeWithText("Seated row (on the floor)").performScrollTo().performClick()
        rule.onNodeWithText("Position: seated on the floor").assertExists()
        rule.onNodeWithText("Power Rods").assertExists()
    }
}
