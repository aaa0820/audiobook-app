package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.stripChapterBookPrefix
import org.junit.Assert.assertEquals
import org.junit.Test

/** 播放器第二行章节名剥书名前缀：第一行已是书名，只留集名 */
class ChapterTitleTest {

    @Test
    fun bookPrefixStripped() {
        assertEquals(
            "第1集 牢狱之灾",
            stripChapterBookPrefix("大奉打更人", "大奉打更人 第1集 牢狱之灾"),
        )
        assertEquals(
            "第012集 身后的脚步",
            stripChapterBookPrefix("神秘复苏", "神秘复苏-第012集 身后的脚步"),
        )
        assertEquals(
            "第3集",
            stripChapterBookPrefix("三体", "《三体》第3集"),
        )
        assertEquals(
            "第5集 夜话",
            stripChapterBookPrefix("诡秘之主", "诡秘之主：诡秘之主 第5集 夜话"),
        )
    }

    @Test
    fun genuineChapterTitleKept() {
        assertEquals("第1集 牢狱之灾", stripChapterBookPrefix("大奉打更人", "第1集 牢狱之灾"))
        assertEquals("大奉打更人", stripChapterBookPrefix("大奉打更人", "大奉打更人"))
        assertEquals("", stripChapterBookPrefix("大奉打更人", ""))
        assertEquals("第1集", stripChapterBookPrefix("", "第1集"))
    }
}
