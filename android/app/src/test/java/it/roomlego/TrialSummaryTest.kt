package it.roomlego

import org.junit.Assert.assertEquals
import org.junit.Test

class TrialSummaryTest {
    private fun row(ms: Double?, target: Target = Target.EDGE, status: String = "200") =
        Measurement("test", "trial", 1, target, true, totalMs = ms, status = status)

    @Test fun comparesSuccessfulTrialsByDestinationOnly() {
        val samples = listOf(row(40.0), row(500.0, status = "503"), row(null), row(Double.NaN),
            row(30.0), row(60.0), row(18.0, Target.CLOUD_RESIZED), row(10.0, Target.CLOUD_RESIZED))
        assertEquals(mapOf(Target.EDGE to 40.0, Target.CLOUD_RESIZED to 14.0), samples.trialMedians())
    }

    @Test fun noZeroLatencyForMissingTrials() {
        assertEquals(emptyMap<Target, Double>(), listOf(row(null, status = "timeout")).trialMedians())
    }
}
