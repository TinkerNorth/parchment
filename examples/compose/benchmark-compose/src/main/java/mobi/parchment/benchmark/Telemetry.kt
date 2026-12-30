// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark

import android.app.Activity
import android.app.ActivityManager
import android.content.res.Configuration
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import mobi.parchment.benchmark.compose.TrialDriver
import mobi.parchment.benchmark.compose.TrialRequest
import org.json.JSONObject
import kotlin.coroutines.resume

private const val SCHEMA = 2
private const val REPORT_DELAY_MS = 180L
private const val TAG = "ParchmentBench"

internal fun isTvRateAllowed(
    vote: Float,
    panelHz: Float,
): Boolean = BenchmarkTelemetry.isTvRateAllowed(vote, panelHz)

internal fun telemetry(
    trial: TrialRequest,
    collector: Phase14FrameCollector,
    window: LongRange,
    allocated: Long?,
    failure: String?,
): JSONObject {
    val json = JSONObject()
    json.put("schemaVersion", SCHEMA)
    json.put("scenario", trial.workload.id)
    json.put("arm", trial.arm)
    json.put("engine", "compose-native")
    json.put("trialId", trial.trialId)
    json.put("artifactTrack", "candidate")
    json.put("block", trial.block)
    json.put("orderIndex", trial.orderIndex)
    json.put("warmup", trial.warmup)
    collector.writeWindowMetrics(json, window.first, window.last)
    val frames = json.getInt("frameCount")
    val perFrame = if (frames > 0 && allocated != null) allocated.toDouble() / frames else null
    json.put("allocatedBytes", allocated ?: JSONObject.NULL)
    json.put("allocatedBytesPerFrame", perFrame ?: JSONObject.NULL)
    val issue =
        when {
            failure != null -> failure
            frames == 0 -> "No measured frames"
            json.getInt("invalidFrameReports") > 0 -> "Invalid frame reports"
            json.getInt("droppedFrames") > 0 -> "Dropped frame reports"
            else -> null
        }
    json.put("scenarioValid", issue == null)
    json.put("validationDetail", issue ?: "ok")
    return json
}

internal class Telemetry(
    private val activity: Activity,
    private val trial: TrialRequest,
) {
    private val environment = BenchmarkTelemetry.detectEnvironment()
    private val startingPss = BenchmarkTelemetry.pssKb(environment)
    private val beforeThermal = BenchmarkTelemetry.thermalStatus(environment, activity)
    private val collector = Phase14FrameCollector()
    private var start = 0L
    private var allocatedBefore: Long? = null

    fun attach() {
        if (environment != BenchmarkTelemetry.ENV_HOST_JVM) collector.attach(activity.window)
    }

    fun detach() {
        collector.detach()
    }

    fun start(
        timestamp: Long,
        driver: TrialDriver,
    ) {
        driver.scene.counts.start()
        driver.scene.viewabilityEvents = 0
        Log.i(TAG, "BENCH32_ACTIVE ${trial.trialId}")
        start = timestamp
        allocatedBefore = BenchmarkTelemetry.currentAllocatedBytes(environment)
    }

    suspend fun finish(
        end: Long,
        driver: TrialDriver,
    ) {
        val after = BenchmarkTelemetry.currentAllocatedBytes(environment)
        val before = allocatedBefore
        val allocated = if (before != null && after != null && after >= before) after - before else null
        // FrameMetrics can arrive late. Keep subsequent layouts and dwell events out of the result.
        driver.captureMeasurements()
        val drained =
            suspendCancellableCoroutine<Boolean> { continuation ->
                collector.drainAfter(REPORT_DELAY_MS) { continuation.resume(it) }
            }
        if (!drained) {
            TrialLog.failed(trial.trialId, TrialLog.Stage.REPORT)
            return
        }
        val result = telemetry(trial, collector, start..end, allocated, driver.failure)
        appendEnvironment(result)
        for (window in driver.windows) {
            collector.writeIntervalMetrics(result, window.name, window.starts, window.ends, window.count)
        }
        driver.report(result)
        Log.i(TAG, "BENCH32_RESULT ${trial.trialId} $result")
    }

    private fun appendEnvironment(json: JSONObject) {
        val decor = activity.window.decorView
        val config = activity.resources.configuration
        val tv = config.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
        val lowRam = activity.getSystemService(ActivityManager::class.java).isLowRamDevice
        json.put("environment", environment)
        json.put("sdkInt", BenchmarkTelemetry.sdkInt())
        json.put("targetSdk", BenchmarkTelemetry.targetSdk(activity))
        json.put("deviceModel", BenchmarkTelemetry.deviceModel())
        json.put("inputMode", if (decor.isInTouchMode) "touch" else "dpad")
        json.put("lowRamTv", tv && lowRam)
        json.put("densityDpi", config.densityDpi)
        json.put("viewportWidthPx", decor.width)
        json.put("viewportHeightPx", decor.height)
        json.put("refreshRateHz", BenchmarkTelemetry.refreshRateHz(environment, decor) ?: JSONObject.NULL)
        json.put("animationScale", BenchmarkTelemetry.animationScale(environment, activity) ?: JSONObject.NULL)
        json.put("thermalStatusBefore", beforeThermal ?: JSONObject.NULL)
        json.put("thermalStatusAfter", BenchmarkTelemetry.thermalStatus(environment, activity) ?: JSONObject.NULL)
        val pss = BenchmarkTelemetry.pssKb(environment)
        val delta = if (pss != null && startingPss != null) pss - startingPss else null
        json.put("pssKb", pss ?: JSONObject.NULL)
        json.put("coldPssKb", startingPss ?: JSONObject.NULL)
        json.put("pssDeltaKb", delta ?: JSONObject.NULL)
    }
}

internal fun durationMs(
    times: LongArray,
    count: Int,
    percentile: Double,
): Any = if (count == 0) JSONObject.NULL else BenchmarkTelemetry.percentileMs(times, count, percentile)
