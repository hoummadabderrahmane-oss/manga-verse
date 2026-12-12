package com.mangaverse.app

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The build variants are the only difference between the real app and the owner's test build.
 *
 * This test runs in the standard variant, where the marker must be off. The gate-test variant is
 * built with MV_GATE_TEST = true, and its version name and application id say so.
 */
class BuildVariantTest {
    @Test
    fun theStandardBuildIsNotTheTestBuild() {
        assertFalse("the standard build must never be labelled as the gate-test build",
            BuildConfig.MV_GATE_TEST)
    }

    @Test
    fun theStandardBuildDoesNotCarryTheTestVersionSuffix() {
        assertFalse(BuildConfig.VERSION_NAME.contains("GATETEST"))
    }
}
