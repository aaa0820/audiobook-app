package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.cleanChapterTitle
import io.github.aaa0820.audiobook.data.cleanPersonName
import io.github.aaa0820.audiobook.data.mediaNotificationText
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
    fun narratorSuffixStrippedFromBookTitle() {
        // 真机截图例：第一行带演播后缀、第二行带纯书名前缀
        assertEquals("第九特区", cleanBookTitle("第九特区 | 头陀渊演播"))
        assertEquals(
            "七宗罪1",
            stripChapterBookPrefix(
                "第九特区 | 头陀渊演播",
                "第九特区 七宗罪1（请订阅，转发，五星好评哦～）",
            ),
        )
        assertEquals("大奉打更人", cleanBookTitle("大奉打更人 | 头陀渊领衔多人有声剧|畅听全集"))
        assertEquals("神秘复苏", cleanBookTitle("神秘复苏|3D音效|紫襟领衔演播|悬疑惊悚"))
        assertEquals("三体", cleanBookTitle("三体（刘慈欣著）"))
        assertEquals("诡秘之主", cleanBookTitle("诡秘之主 - 爱潜水的乌贼著"))
        // 真机截图例：「|」后任意后缀都剥，不靠标记表
        assertEquals("我的治愈系游戏", cleanBookTitle("我的治愈系游戏|紫襟多人剧"))
        assertEquals("某书", cleanBookTitle("某书|随便什么后缀"))
        // 2026-12-25 真机截图：分隔符是汉字竖笔「丨」不是半角竖线，
        // 第一行没净化干净、第二行书名前缀也连带剥不掉
        assertEquals("第九特区", cleanBookTitle("第九特区 丨 头陀渊演播 丨 搞笑热血"))
        assertEquals(
            "七宗罪1",
            stripChapterBookPrefix(
                "第九特区 丨 头陀渊演播 丨 搞笑热血",
                "第九特区 七宗罪1",
            ),
        )
        assertEquals(
            "第九特区" to "七宗罪1",
            mediaNotificationText("第九特区 丨 头陀渊演播 丨 搞笑", "第九特区 七宗罪1"),
        )
        // 同类格式：主播/播讲/括号演播/全角竖线/制表符竖线
        assertEquals("某书", cleanBookTitle("某书 丨 张三主播 丨 都市"))
        assertEquals("某书", cleanBookTitle("某书｜李四播讲｜悬疑"))
        assertEquals("某书", cleanBookTitle("某书│王五演播│热血"))
        assertEquals("第九特区", cleanBookTitle("第九特区（头陀渊演播）"))
        assertEquals("第九特区", cleanBookTitle("第九特区【头陀渊主播】"))
        assertEquals("第九特区", cleanBookTitle("第九特区 - 头陀渊演播"))
        assertEquals(
            "第01集 玩游戏吗？ 玩之前先开颅",
            stripChapterBookPrefix(
                "我的治愈系游戏|紫襟多人剧",
                "我的治愈系游戏-第01集 玩游戏吗？ 玩之前先开颅",
            ),
        )
    }

    @Test
    fun personNameSuffixStripped() {
        // 作者/演播字段自带后缀，显示层剥掉再拼「XX 著 · YY 演播」
        assertEquals("头陀渊", cleanPersonName("头陀渊演播"))
        assertEquals("头陀渊", cleanPersonName("演播：头陀渊"))
        assertEquals("头陀渊", cleanPersonName("头陀渊领衔"))
        assertEquals("刘慈欣", cleanPersonName("刘慈欣著"))
        assertEquals("紫襟", cleanPersonName("紫襟主播"))
        assertEquals("头陀渊", cleanPersonName("头陀渊演播 丨 都市"))
        assertEquals("", cleanPersonName(""))
    }

    @Test
    fun parentheticalRemovedFromChapterTitle() {
        assertEquals("七宗罪1", cleanChapterTitle("七宗罪1（请订阅，转发，五星好评哦～）"))
        assertEquals("第1集 牢狱之灾", cleanChapterTitle("第1集【冒泡有奖】牢狱之灾（付费）"))
        assertEquals("第2集", cleanChapterTitle("第2集 (试听)"))
        assertEquals("（付费）", cleanChapterTitle("（付费）"))
    }

    @Test
    fun notificationTextSplitsBookAndChapter() {
        // 2026-12-27 用户通知栏图：标题纯书名、副标题章节名分行，不挤一行
        assertEquals(
            "第九特区" to "七宗罪1",
            mediaNotificationText(
                "第九特区 | 头陀渊演播",
                "第九特区 七宗罪1（请订阅，转发，五星好评哦～）",
            ),
        )
        assertEquals(
            "大奉打更人" to "第1集 牢狱之灾",
            mediaNotificationText("大奉打更人 | 头陀渊领衔多人有声剧", "大奉打更人 第1集 牢狱之灾"),
        )
        assertEquals("三体" to "", mediaNotificationText("三体（刘慈欣著）", "三体"))
        assertEquals("第1集" to "", mediaNotificationText("", "第1集（试听）"))
    }

    @Test
    fun genuineBookTitleKept() {
        assertEquals("我在精神病院学斩神", cleanBookTitle("我在精神病院学斩神"))
        assertEquals("作者的书", cleanBookTitle("作者的书"))
        assertEquals("", cleanBookTitle(""))
    }

    @Test
    fun genuineChapterTitleKept() {
        assertEquals("第1集 牢狱之灾", stripChapterBookPrefix("大奉打更人", "第1集 牢狱之灾"))
        assertEquals("大奉打更人", stripChapterBookPrefix("大奉打更人", "大奉打更人"))
        assertEquals("", stripChapterBookPrefix("大奉打更人", ""))
        assertEquals("第1集", stripChapterBookPrefix("", "第1集"))
    }

    @Test
    fun tagAndStatSuffixCleaned() {
        assertEquals("诡秘之主", cleanBookTitle("【完结】诡秘之主"))
        assertEquals("三体", cleanBookTitle("[付费]三体（完结）"))
        assertEquals("三体", cleanBookTitle("三体【刘慈欣著】"))
        assertEquals("斗破苍穹", cleanBookTitle("斗破苍穹 - 已完结"))
        assertEquals("【三体】", cleanBookTitle("【三体】"))
    }
}
