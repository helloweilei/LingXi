package com.lingxi.ai;

import com.lingxi.chapter.Chapter;
import com.lingxi.chapter.ChapterRepository;
import com.lingxi.chapter.ChapterService;
import com.lingxi.character.CharacterRepository;
import com.lingxi.config.AiProperties;
import com.lingxi.memory.ChapterOutlineRepository;
import com.lingxi.memory.ForeshadowingRepository;
import com.lingxi.memory.StoryMemoryRepository;
import com.lingxi.novel.Novel;
import com.lingxi.novel.NovelService;
import com.lingxi.world.WorldSettingRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 生效总章数口径（历史事故回归）：几十万字写不完的根因是总章数随规划行数漂移——
 * 边写边加规划行时 AI 永远认为「还剩很多章」，收线指令与终章判定永不触发。
 * 口径：显式传入 > 作品「计划完结章数」> 规划行数 > 已有章节数。
 */
class AiServiceEffectiveTotalChaptersTest {

    private final ChapterRepository chapterRepository = mock(ChapterRepository.class);

    private final AiService aiService = new AiService(
            mock(LlmClientProvider.class),
            mock(NovelService.class),
            chapterRepository,
            mock(ChapterService.class),
            mock(CharacterRepository.class),
            mock(WorldSettingRepository.class),
            mock(ChapterOutlineRepository.class),
            mock(StoryMemoryRepository.class),
            mock(VideoPromptRepository.class),
            mock(ForeshadowingRepository.class),
            new ContextBuilder(new AiProperties()));

    private static Novel novel(Integer plannedChapters) {
        Novel n = new Novel();
        n.setTitle("测试");
        n.setPlannedChapters(plannedChapters);
        return n;
    }

    @Test
    void explicitParamWinsOverEverything() {
        // 自动创作流水线任务显式传入章节数：即使设定了计划完结章数也以任务参数为准
        assertEquals(30, aiService.effectiveTotalChapters(novel(120), 30, 200));
        assertEquals(30, aiService.effectiveTotalChapters(novel(null), 30, 200));
    }

    @Test
    void plannedChaptersLocksTheTotalAgainstDrift() {
        // 核心：规划行数已经涨到 200，但计划完结章数是 80——总章数必须锁定为 80，
        // 这样第 78 章就会触发收线指令、第 80 章就是终章
        assertEquals(80, aiService.effectiveTotalChapters(novel(80), null, 200));
        assertEquals(80, aiService.effectiveTotalChapters(novel(80), null, 0));
    }

    @Test
    void fallsBackToPlannedRowsThenChapterCount() {
        // 未设定计划完结章数：退回旧行为（规划行数 → 已有章节数）
        assertEquals(60, aiService.effectiveTotalChapters(novel(null), null, 60));
        // Novel 无 setId（历史坑）：测试实体 id 为 null，用 isNull() 匹配仓库调用
        when(chapterRepository.countByNovelIdAndDeletedFalse(org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(12L);
        Novel n = novel(null);
        assertEquals(12, aiService.effectiveTotalChapters(n, null, 0));
        // 显式传入 0/负数视为无效，不采纳
        assertEquals(60, aiService.effectiveTotalChapters(novel(null), 0, 60));
        assertEquals(60, aiService.effectiveTotalChapters(novel(null), -5, 60));
    }
}
