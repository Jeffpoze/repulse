package app.repulse.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyAreaTest {
    @Test fun exercisesCanBelongToSeveralAreas() {
        assertEquals(
            setOf(BodyArea.CHEST, BodyArea.ARMS, BodyArea.SHOULDERS),
            Muscles.areasOf(Seed.Ids.CHEST_PRESS),
        )
        assertEquals(setOf(BodyArea.BACK, BodyArea.ARMS), Muscles.areasOf(Seed.Ids.LAT_PULLDOWN))
        assertEquals(setOf(BodyArea.LEGS), Muscles.areasOf(Seed.Ids.LEG_EXTENSION))
    }

    @Test fun everyMuscleGroupButCardioHasAnArea() {
        for (g in MuscleGroup.entries) {
            if (g == MuscleGroup.CARDIO) assertEquals(null, BodyArea.of(g)) else assertTrue("$g", BodyArea.of(g) != null)
        }
    }

    @Test fun everyAreaHasPr3000Exercises() {
        for (area in BodyArea.entries) {
            assertTrue("$area", Seed.pr3000Exercises.any { area in Muscles.areasOf(it.id) })
        }
    }
}
