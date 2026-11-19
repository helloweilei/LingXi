package com.lingxi.novel;

import com.lingxi.chapter.ChapterRepository;
import com.lingxi.chapter.ChapterVersionRepository;
import com.lingxi.character.CharacterRelationRepository;
import com.lingxi.character.CharacterRepository;
import com.lingxi.common.BizException;
import com.lingxi.memory.ChapterOutlineRepository;
import com.lingxi.memory.ForeshadowingRepository;
import com.lingxi.memory.StoryMemoryRepository;
import com.lingxi.novel.dto.NovelDtos.CreateReq;
import com.lingxi.novel.dto.NovelDtos.DetailVO;
import com.lingxi.novel.dto.NovelDtos.UpdateReq;
import com.lingxi.novel.dto.NovelDtos.VO;
import com.lingxi.user.User;
import com.lingxi.world.WorldSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class NovelService {

    private static final String[] COVER_PALETTE = {
            "#6a5acd", "#e8734a", "#2f9e8f", "#d4557f", "#4a7fd4", "#8a6dd6", "#c29240", "#3f9c5f"
    };

    private final NovelRepository novelRepository;
    private final ChapterRepository chapterRepository;
    private final ChapterVersionRepository chapterVersionRepository;
    private final CharacterRepository characterRepository;
    private final CharacterRelationRepository characterRelationRepository;
    private final WorldSettingRepository worldSettingRepository;
    private final ChapterOutlineRepository chapterOutlineRepository;
    private final StoryMemoryRepository storyMemoryRepository;
    private final ForeshadowingRepository foreshadowingRepository;

    public NovelService(NovelRepository novelRepository, ChapterRepository chapterRepository,
            ChapterVersionRepository chapterVersionRepository,
            CharacterRepository characterRepository, CharacterRelationRepository characterRelationRepository,
            WorldSettingRepository worldSettingRepository,
            ChapterOutlineRepository chapterOutlineRepository, StoryMemoryRepository storyMemoryRepository,
            ForeshadowingRepository foreshadowingRepository) {
        this.novelRepository = novelRepository;
        this.chapterRepository = chapterRepository;
        this.chapterVersionRepository = chapterVersionRepository;
        this.characterRepository = characterRepository;
        this.characterRelationRepository = characterRelationRepository;
        this.worldSettingRepository = worldSettingRepository;
        this.chapterOutlineRepository = chapterOutlineRepository;
        this.storyMemoryRepository = storyMemoryRepository;
        this.foreshadowingRepository = foreshadowingRepository;
    }

    public List<VO> list(User user) {
        List<Novel> novels = novelRepository.findByUserIdOrderByUpdatedAtDesc(user.getId());
        Map<Long, Long> counts = chapterCounts(novels);
        return novels.stream().map(n -> toVO(n, counts.getOrDefault(n.getId(), 0L))).toList();
    }

    public VO create(User user, CreateReq req) {
        Novel novel = new Novel();
        novel.setUserId(user.getId());
        novel.setTitle(req.title());
        novel.setDescription(orDefault(req.description(), ""));
        novel.setGenre(orDefault(req.genre(), "其他"));
        novel.setStatus("草稿");
        novel.setTargetWords(req.targetWords());
        novel.setPlannedChapters(normalizePlanned(req.plannedChapters()));
        novel.setOutline("");
        novel.setCoverColor(pickCover(req.coverColor()));
        novel.setLanguageStyle(req.languageStyle());
        novelRepository.save(novel);
        return toVO(novel, 0L);
    }

    public DetailVO detail(Long novelId, User user) {
        Novel novel = loadOwned(novelId, user);
        return toDetailVO(novel, chapterRepository.countByNovelIdAndDeletedFalse(novelId));
    }

    @Transactional
    public DetailVO update(Long novelId, User user, UpdateReq req) {
        Novel novel = loadOwned(novelId, user);
        if (req.title() != null && !req.title().isBlank()) {
            novel.setTitle(req.title());
        }
        if (req.description() != null) {
            novel.setDescription(req.description());
        }
        if (req.genre() != null) {
            novel.setGenre(req.genre());
        }
        if (req.status() != null) {
            novel.setStatus(req.status());
        }
        if (req.targetWords() != null) {
            novel.setTargetWords(req.targetWords());
        }
        if (req.plannedChapters() != null) {
            // 计划完结章数：传 0/负数视为清除设定（回到「按规划行数推断」的旧行为）
            novel.setPlannedChapters(normalizePlanned(req.plannedChapters()));
        }
        if (req.coverColor() != null) {
            novel.setCoverColor(req.coverColor());
        }
        if (req.coverUrl() != null) {
            novel.setCoverUrl(req.coverUrl());
        }
        if (req.coverPrompt() != null) {
            novel.setCoverPrompt(req.coverPrompt());
        }
        if (req.authorName() != null) {
            novel.setAuthorName(req.authorName());
        }
        if (req.outline() != null) {
            novel.setOutline(req.outline());
        }
        if (req.languageStyle() != null) {
            novel.setLanguageStyle(req.languageStyle());
        }
        return toDetailVO(novel, chapterRepository.countByNovelIdAndDeletedFalse(novelId));
    }

    @SuppressWarnings("null")
    @Transactional
    public void delete(Long novelId, User user) {
        Novel novel = loadOwned(novelId, user);
        List<Long> chapterIds = chapterRepository.findIdsByNovelId(novelId);
        chapterRepository.deleteByNovelId(novelId);
        if (!chapterIds.isEmpty()) {
            chapterVersionRepository.deleteByChapterIdIn(chapterIds);
        }
        characterRelationRepository.deleteByNovelId(novelId);
        characterRepository.deleteByNovelId(novelId);
        worldSettingRepository.deleteByNovelId(novelId);
        chapterOutlineRepository.deleteByNovelId(novelId);
        storyMemoryRepository.deleteByNovelId(novelId);
        foreshadowingRepository.deleteByNovelId(novelId);
        novelRepository.delete(novel);
    }

    /** 校验属主后返回实体，供章节/设定/AI 模块复用 */
    public Novel loadOwned(Long novelId, User user) {
        return novelRepository.findByIdAndUserId(novelId, user.getId())
                .orElseThrow(() -> new BizException(404, "作品不存在", 404));
    }

    @SuppressWarnings("null")
    private Map<Long, Long> chapterCounts(List<Novel> novels) {
        Map<Long, Long> counts = new HashMap<>();
        if (novels.isEmpty()) {
            return counts;
        }
        for (Object[] row : chapterRepository.countGroupedByNovelId(novels.stream().map(Novel::getId).toList())) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return counts;
    }

    private String pickCover(String requested) {
        if (requested != null && !requested.isBlank()) {
            return requested;
        }
        int idx = (int) (System.nanoTime() % COVER_PALETTE.length);
        return COVER_PALETTE[idx];
    }

    private static String orDefault(String value, String fallback) {
        return value == null ? fallback : value;
    }

    /** 计划完结章数规范化：null 或 ≤0 视为未设定（null），避免出现 0 或负数的脏数据 */
    private static Integer normalizePlanned(Integer v) {
        return v == null || v <= 0 ? null : v;
    }

    private static VO toVO(Novel n, Long chapterCount) {
        return new VO(n.getId(), n.getTitle(), n.getDescription(), n.getGenre(), n.getStatus(),
                n.getTargetWords(), n.getPlannedChapters(), n.getWordCount(), n.getCoverColor(), n.getCoverUrl(),
                n.getLanguageStyle(), chapterCount, n.getCreatedAt(), n.getUpdatedAt());
    }

    private static DetailVO toDetailVO(Novel n, Long chapterCount) {
        return new DetailVO(n.getId(), n.getTitle(), n.getDescription(), n.getGenre(), n.getStatus(),
                n.getTargetWords(), n.getPlannedChapters(), n.getWordCount(), n.getCoverColor(), n.getCoverUrl(),
                n.getOutline(), n.getLanguageStyle(), n.getCoverPrompt(), n.getAuthorName(),
                chapterCount, n.getCreatedAt(), n.getUpdatedAt());
    }
}
