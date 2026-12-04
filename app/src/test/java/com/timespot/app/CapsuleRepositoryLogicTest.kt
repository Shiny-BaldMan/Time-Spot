package com.timespot.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CapsuleRepositoryLogicTest {
    @Test fun rollbackTargets_excludesFailedAndLater() =
        assertEquals(listOf("a", "b"), CapsuleRepository.rollbackTargets(listOf("a", "b", "c"), 2))

    @Test fun rollbackTargets_firstFailureCleansNothing() =
        assertEquals(emptyList<String>(), CapsuleRepository.rollbackTargets(listOf("a"), 0))
}
