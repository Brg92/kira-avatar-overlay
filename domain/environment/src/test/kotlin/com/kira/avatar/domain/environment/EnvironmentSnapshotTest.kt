package com.kira.avatar.domain.environment

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EnvironmentSnapshotTest {

    @Test
    fun shouldSuspendLoop_isTrueWhenScreenOffOrPowerSaveEnabled() {
        assertThat(EnvironmentSnapshot(isScreenOn = true, isPowerSaveMode = false).shouldSuspendLoop).isFalse()
        assertThat(EnvironmentSnapshot(isScreenOn = false, isPowerSaveMode = false).shouldSuspendLoop).isTrue()
        assertThat(EnvironmentSnapshot(isScreenOn = true, isPowerSaveMode = true).shouldSuspendLoop).isTrue()
    }
}
