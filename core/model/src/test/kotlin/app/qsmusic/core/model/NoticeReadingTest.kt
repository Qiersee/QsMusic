package app.qsmusic.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class NoticeReadingTest {
    @Test fun eachVisibleStageHasItsOwnThreeSecondMinimum() {
        assertEquals(3000L, PhoneNotices.readingMs("已保存", 0))
        assertEquals(3000L, PhoneNotices.readingMs("查看更新", 0))
        assertEquals(6000L, PhoneNotices.readingMs("更新", 0) + PhoneNotices.readingMs("点击更新", 0))
        assertEquals(3000L, PhoneNotices.readingMs("过长", 100))
    }

    @Test fun overflowGetsOneFullPassAndTwoExtraSeconds() {
        val travel = PhoneNotices.travelMs(1030.25f)
        assertEquals(20605L, travel)
        assertEquals(22605L, PhoneNotices.readingMs("W".repeat(90), travel))
        assertEquals(3500L, PhoneNotices.readingMs("查看操作", 1500))
        assertEquals(0L, PhoneNotices.travelMs(-1f))
    }
}
