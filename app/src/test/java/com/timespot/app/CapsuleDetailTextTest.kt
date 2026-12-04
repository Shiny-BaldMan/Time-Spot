package com.timespot.app

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class CapsuleDetailTextTest {
    private lateinit var savedZone: TimeZone

    @Before fun seoul() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
    }

    @After fun restore() = TimeZone.setDefault(savedZone)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply { clear(); set(year, month - 1, day, hour, minute) }.timeInMillis

    private fun detail(opensAt: Long, photos: List<String>, isOwn: Boolean = true) = CapsuleDetail(
        title = "t", sharedBy = null, place = "p", content = "c",
        opensAtMillis = opensAt, createdAtMillis = null, photoRefs = photos, isOwn = isOwn
    )

    @Test fun metaLine_withBuriedDate() = assertEquals(
        "2026.12.04 묻음 · 2026.12.05 18:44 열림",
        CapsuleDetailText.metaLine(at(2026, 12, 4, 11, 24), at(2026, 12, 5, 18, 44))
    )

    @Test fun metaLine_withoutBuriedDate() =
        assertEquals("2026.12.05 18:44 열림", CapsuleDetailText.metaLine(null, at(2026, 12, 5, 18, 44)))

    @Test fun sharedChip_namesFriend() =
        assertEquals("user1234님이 공유한 캡슐", CapsuleDetailText.sharedChip("user1234"))

    @Test fun lockedPhotoHint_ownWithPhotos() =
        assertEquals("사진 3장이 함께 잠겨 있어요", CapsuleDetailText.lockedPhotoHint(3, isOwn = true))

    @Test fun lockedPhotoHint_hiddenWhenNoneOrFriends() {
        assertNull(CapsuleDetailText.lockedPhotoHint(0, isOwn = true))
        assertNull(CapsuleDetailText.lockedPhotoHint(3, isOwn = false))
    }

    @Test fun pageLabel_isOneBased() = assertEquals("2/5", CapsuleDetailText.pageLabel(1, 5))

    @Test fun photosToLoad_lockedLoadsNothing() {
        val now = at(2026, 12, 5, 12, 0)
        assertEquals(emptyList<String>(), CapsuleDetailText.photosToLoad(detail(now + 60_000, listOf("p0")), now))
    }

    @Test fun photosToLoad_openLoadsAll() {
        val now = at(2026, 12, 5, 12, 0)
        assertEquals(listOf("p0", "p1"), CapsuleDetailText.photosToLoad(detail(now, listOf("p0", "p1")), now))
    }
}
