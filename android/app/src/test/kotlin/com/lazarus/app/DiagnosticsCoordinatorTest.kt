package com.lazarus.app

import com.lazarus.app.data.EnrollmentProgress
import com.lazarus.app.data.EnrollmentSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticsCoordinatorTest {
    @Test
    fun enrollmentReportsProgressAndPreventsDuplicateRuns() = runTest {
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        // Fake disk enroller: suspend after reporting progress.
        val coordinator = DiagnosticsCoordinator(
            scope = this,
            enroller = { progress ->
                calls++
                progress(EnrollmentProgress(1, 2, 1, 0, "water", 10))
                finish.await()
                EnrollmentSummary(2, 0, mapOf("water" to 2), 20)
            },
            benchmark = { error("unused fake benchmark") },
            onEngineModeSelected = {}, onVocabPresetSelected = {},
            onRecalibrateGaze = {}, onClearSentence = {},
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        coordinator.enrollRecordedClips()
        coordinator.enrollRecordedClips()
        assertTrue(coordinator.state.value.isEnrolling)
        runCurrent()
        assertEquals(1, calls)
        assertEquals("Enrolling 1/2 clips; 0 skipped", coordinator.state.value.enrollProgressText)
        finish.complete(Unit)
        runCurrent()
        assertFalse(coordinator.state.value.isEnrolling)
        assertEquals("Enrolled 2 clips; 0 skipped", coordinator.state.value.enrollProgressText)
    }

    @Test
    fun benchmarkFailureSurfacesMessageWithoutMetrics() = runTest {
        val coordinator = DiagnosticsCoordinator(
            scope = this,
            enroller = { error("unused fake enroller") },
            benchmark = { error("model missing") }, // Fake benchmark failure.
            onEngineModeSelected = {}, onVocabPresetSelected = {},
            onRecalibrateGaze = {}, onClearSentence = {},
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        coordinator.runOnnxBenchmark()
        assertTrue(coordinator.state.value.isBenchmarking)
        runCurrent()
        assertFalse(coordinator.state.value.isBenchmarking)
        assertEquals("Benchmark failed: model missing", coordinator.state.value.lastBenchmarkSummary)
    }
}
