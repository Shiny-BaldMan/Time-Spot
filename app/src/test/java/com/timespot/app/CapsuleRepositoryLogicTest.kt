package com.timespot.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CapsuleRepositoryLogicTest {
    // The failed upload is included: its response may have been lost after the server stored it.
    @Test fun rollbackTargets_includesFailedExcludesLater() =
        assertEquals(listOf("a", "b", "c"), CapsuleRepository.rollbackTargets(listOf("a", "b", "c", "d"), 2))

    @Test fun rollbackTargets_firstFailureCleansItself() =
        assertEquals(listOf("a"), CapsuleRepository.rollbackTargets(listOf("a", "b"), 0))
}
