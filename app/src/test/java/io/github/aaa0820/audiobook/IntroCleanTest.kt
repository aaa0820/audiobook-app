package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.cleanBookIntro
import org.junit.Assert.assertEquals
import org.junit.Test

/** 简介剥统计前缀：播放量只详情页结构化显示、简介里不重复，集数/完结/付费已有结构化字段 */
class IntroCleanTest {

    @Test
    fun screenshotStatsPrefixStripped() {
        assertEquals(
            "【冒泡有奖】听说杨千幻那厮要与我一较高下，我许七安要开始装叉了！快进入…",
            cleanBookIntro(
                "播放 114.2亿 · 1754集 · 完结 · 付费 " +
                    "【冒泡有奖】听说杨千幻那厮要与我一较高下，我许七安要开始装叉了！快进入…",
            ),
        )
    }

    @Test
    fun variantsStripped() {
        assertEquals("少年佩剑出山门。", cleanBookIntro("播放量：1.2亿 | 共530集 | 连载中 | VIP 少年佩剑出山门。"))
        assertEquals("一间小饭馆。", cleanBookIntro("更新至412集 · 免费 一间小饭馆。"))
        assertEquals("雾起桥头。", cleanBookIntro("【完结】【付费】雾起桥头。"))
        assertEquals("", cleanBookIntro("播放 3亿 · 100集 · 完结 · 付费"))
    }

    @Test
    fun genuineIntroNotStripped() {
        assertEquals("完结撒花，江湖再见。", cleanBookIntro("完结撒花，江湖再见。"))
        assertEquals("1754集的故事从这里开始。", cleanBookIntro("1754集的故事从这里开始。"))
        assertEquals("播放量破亿的现象级作品。", cleanBookIntro("播放量破亿的现象级作品。"))
        assertEquals("雾起桥头，旧案重开。", cleanBookIntro("雾起桥头，旧案重开。"))
    }
}
