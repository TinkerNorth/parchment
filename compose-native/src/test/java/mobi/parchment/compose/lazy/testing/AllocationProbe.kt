// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.testing

import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.engine.ExtentSumEngine
import java.lang.reflect.Method

/** JVM allocation counter resolved without a compile-time dependency on JDK management classes. */
internal object AllocationProbe {
    private val bean: Any
    private val read: Method
    val readCost: Long

    init {
        assertNoJacocoInstrumentation()
        val factory = Class.forName("java.lang.management.ManagementFactory")
        bean = checkNotNull(factory.getMethod("getThreadMXBean").invoke(null))
        val type = Class.forName("com.sun.management.ThreadMXBean")
        check(type.getMethod("isThreadAllocatedMemorySupported").invoke(bean) == true)
        if (type.getMethod("isThreadAllocatedMemoryEnabled").invoke(bean) != true) {
            type.getMethod("setThreadAllocatedMemoryEnabled", Boolean::class.javaPrimitiveType).invoke(bean, true)
        }
        read = type.getMethod("getCurrentThreadAllocatedBytes")
        repeat(512) { check(bytes() >= 0L) }
        var least = Long.MAX_VALUE
        repeat(128) {
            val before = bytes()
            least = minOf(least, bytes() - before)
        }
        readCost = least
    }

    private fun assertNoJacocoInstrumentation() {
        for (target in listOf(ExtentSumEngine::class.java, ParchmentState::class.java)) {
            check(target.declaredFields.none { it.name == "\$jacocoData" }) {
                "${target.name} carries \$jacocoData; allocation laws must run via " +
                    "testDebugAllocationLaws without JaCoCo instrumentation"
            }
        }
        val agentActive =
            try {
                Class.forName("org.jacoco.agent.rt.RT")
                true
            } catch (_: ClassNotFoundException) {
                false
            }
        check(!agentActive) {
            "JaCoCo runtime agent (org.jacoco.agent.rt.RT) is active; allocation laws must run " +
                "via testDebugAllocationLaws without JaCoCo instrumentation"
        }
    }

    fun bytes(): Long = read.invoke(bean) as Long
}

/** Measures a full warmed batch with escape analysis disabled by AndroidTestConventions. */
internal inline fun minimumAllocatedBytes(
    iterations: Int,
    operation: (Int) -> Unit,
): Long {
    require(iterations > 0)
    val probe = AllocationProbe
    var minimum = Long.MAX_VALUE
    repeat(8) { trial ->
        val before = probe.bytes()
        repeat(iterations, operation)
        val allocated = probe.bytes() - before - probe.readCost
        if (trial >= 5) {
            val start = probe.bytes()
            val readCost = probe.bytes() - start
            check(allocated >= 0L && readCost >= probe.readCost)
            if (readCost == probe.readCost) minimum = minOf(minimum, allocated)
        }
    }
    check(minimum != Long.MAX_VALUE) { "Unstable thread allocation counter" }
    return minimum
}
