package com.test.test.sheetmusic.work;

import com.test.test.common.dto.PageResponse;
import com.test.test.common.exception.BusinessRuleException;
import com.test.test.common.exception.EntityNotFoundException;
import com.test.test.common.exception.FieldValidationException;
import com.test.test.file.entity.FileEntity;
import com.test.test.sheetmusic.common.SearchNormalizer;
import com.test.test.sheetmusic.composer.ComposerEntity;
import com.test.test.sheetmusic.composer.dto.ComposerCardDTO;
import com.test.test.sheetmusic.composer.repository.ComposerRepository;
import com.test.test.sheetmusic.edition.EditionDtoAssembler;
import com.test.test.sheetmusic.edition.EditionEntity;
import com.test.test.sheetmusic.edition.dto.EditionDTO;
import com.test.test.sheetmusic.edition.repository.EditionRepository;
import com.test.test.sheetmusic.member.repository.WorkFavoriteRepository;
import com.test.test.sheetmusic.work.dto.ComposerRefDTO;
import com.test.test.sheetmusic.work.dto.ComposerWorksResponseDTO;
import com.test.test.sheetmusic.work.dto.WorkDetailDTO;
import com.test.test.sheetmusic.work.dto.WorkSearchResponseDTO;
import com.test.test.sheetmusic.work.dto.WorkSummaryDTO;
import com.test.test.sheetmusic.work.repository.ComposerWorkCount;
import com.test.test.sheetmusic.work.repository.WorkRepository;
import com.test.test.sheetmusic.work.repository.WorkSearchCondition;
import com.test.test.sheetmusic.work.repository.WorkSortOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 공개 곡 API (02 §3-1 ~ §3-3, §3-8). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkQueryService {

    private static final int MAX_QUERY_LENGTH = 100;
    private static final int COMPOSER_CARD_LIMIT = 3;
    private static final int SAME_COMPOSER_LIMIT = 5;
    private static final int POPULAR_MAX_LIMIT = 20;

    private final WorkRepository workRepository;
    private final ComposerRepository composerRepository;
    private final EditionRepository editionRepository;
    private final WorkFavoriteRepository workFavoriteRepository;
    private final WorkDtoAssembler workDtoAssembler;
    private final EditionDtoAssembler editionDtoAssembler;

    // ===== §3-1 검색 =====

    /**
     * 통합 검색 — 검색어 하나로 곡 칸과 작곡가 칸을 함께 찾는다 (02 §3-1).
     *
     * <p><b>검색 기준 {@code in} 은 2026-11-27 철회됐다</b>(기획 04 §0-5·§4-A). 좁히기가 없으니 분기도 없고,
     * 응답의 {@code in}·{@code totalInAll} 도 사라졌다 — 그릴 기준이 없는데 값을 남기면 다음 사람이 기준을 다시 묻는다(03 §34-3).
     *
     * <p><b>정렬은 작곡가가 걸렸는가로 두 갈래다</b>(2026-12-07, 02 §3-1 4-a·4-b). 걸린 작곡가가 있으면
     * 그 작곡가의 곡이 전부 앞에 서고(다운로드 → 난이도 → 가나다), 제목에 그 이름이 든 남의 곡이 뒤에 선다
     * (일치도 → 다운로드). 걸린 작곡가가 없으면 옛 정렬과 한 글자도 다르지 않다.
     *
     * @param section 악기 구분 — 생략 시 PIANO, 정의되지 않은 값은 400 (02 §0-7). 곡 목록·총계·작곡가 카드 전부 그 구분 안이다
     */
    public WorkSearchResponseDTO search(String q, String section, String level, String pages,
                                        Boolean downloadable, Pageable pageable) {
        if (q == null || q.isBlank()) {
            throw FieldValidationException.of("q", "검색어를 입력해 주세요", q);
        }
        if (q.length() > MAX_QUERY_LENGTH) {
            throw FieldValidationException.of("q", "검색어는 100자까지 입력할 수 있어요", q);
        }
        List<String> terms = SearchNormalizer.normalizeWords(q);
        if (terms.isEmpty()) {
            throw FieldValidationException.of("q", "검색어를 입력해 주세요", q);
        }
        Section sectionScope = Section.from(section);

        // 🚨 걸린 작곡가를 **먼저** 구한다 — 그 id 목록이 목록 정렬(4-b)과 matchedAlias(6-0)를 함께 판정하는
        // 유일한 기준이기 때문이다(03 §38-1 결정 ④). 뒤에 계산하면 "어떤 곡이 (가)인가" 를 묻는 곳이 둘이 되고,
        // 둘이 어긋나는 순간 카드 아래 목록과 별칭 줄이 서로 다른 말을 한다. 쿼리 수는 그대로다(집계 1회).
        //
        // 작곡가 카드는 규칙 5 하나로만 정해진다 — 기준이 없어졌으니 "곡명이면 카드 없음" 분기도 없다(02 §3-1).
        // 작곡가별 공개 곡 수는 한 번만 집계해 카드 조립·정렬에 함께 쓴다(요청당 1회).
        Map<Long, Long> counts = publicWorkCounts(sectionScope);
        List<ComposerEntity> matched = matchingComposersWithPublicWorks(terms, counts);
        List<ComposerCardDTO> cards = new ArrayList<>();
        for (ComposerEntity composer : matched.stream().limit(COMPOSER_CARD_LIMIT).toList()) {
            cards.add(ComposerCardDTO.from(composer, counts.getOrDefault(composer.getId(), 0L)));
        }
        // 카드는 최대 3명이지만 묶음 판정은 **걸린 작곡가 전원**이다(02 §3-1 4-b, 03 §38-1 결정 ②).
        List<Long> matchedComposerIds = matched.stream().map(ComposerEntity::getId).toList();

        WorkSearchCondition condition = WorkSearchCondition.builder()
                .terms(terms)
                .wholeTerm(SearchNormalizer.normalize(q))
                .matchedComposerIds(matchedComposerIds)
                .section(sectionScope)
                .levels(Level.parseCsv(level))
                .pages(PagesFilter.from(pages))
                .downloadableOnly(Boolean.TRUE.equals(downloadable))
                .sortOrder(WorkSortOrder.RELEVANCE)
                .build();

        Page<WorkEntity> page = workRepository.search(condition, pageable);
        long unfilteredTotal = condition.hasFilters()
                ? workRepository.count(condition.withoutFilters())
                : page.getTotalElements();

        return WorkSearchResponseDTO.builder()
                .q(q)
                .composers(cards)
                .composerMatchCount(matched.size())
                .unfilteredTotal(unfilteredTotal)
                .works(toPageResponse(page, workDtoAssembler.toSummaries(
                        page.getContent(), terms, condition.getWholeTerm(), matchedComposerIds)))
                .build();
    }

    // ===== §3-2 인기곡 =====

    public List<WorkSummaryDTO> popular(String section, int limit) {
        if (limit < 1) {
            throw new BusinessRuleException("limit 값이 올바르지 않아요: " + limit);
        }
        int capped = Math.min(limit, POPULAR_MAX_LIMIT);
        return workDtoAssembler.toSummaries(workRepository.findPopular(Section.from(section), capped));
    }

    // 최근 본 곡(§3-9)은 2026-11-27 폐기됐다 — 쓰는 화면이 없는 공개 API 를 남기지 않는다(02 §3-9).

    // ===== §3-3 곡 상세 =====

    /** @param userId 이 요청의 로그인 주체(비로그인이면 null) — {@code favorited} 하나에만 쓴다(02 §3-3) */
    public WorkDetailDTO detail(Long id, Long userId) {
        WorkEntity work = workRepository.findById(id)
                .filter(w -> !w.isHidden())
                .orElseThrow(() -> EntityNotFoundException.of("곡", id));

        List<EditionEntity> editions = editionRepository.findByWorkIdOrderByIdAsc(id);
        Map<Long, FileEntity> files = editionDtoAssembler.loadFiles(editions);
        Long recommendedId = work.getRecommendedEdition() == null ? null : work.getRecommendedEdition().getId();

        EditionDTO recommended = null;
        List<EditionDTO> others = new ArrayList<>();
        List<EditionEntity> otherEntities = new ArrayList<>();
        for (EditionEntity edition : editions) {
            if (edition.getId().equals(recommendedId)) {
                recommended = editionDtoAssembler.toDto(edition, files);
            } else {
                if (edition.isNonSolo()) {
                    continue;   // 혼자 칠 수 없는 판본은 사용자 화면 어디에도 나오지 않는다 (02 §13-4)
                }
                otherEntities.add(edition);
            }
        }
        otherEntities.sort(EditionDtoAssembler.BY_IMSLP_DOWNLOADS);

        // 줄이 되는 것은 파일 있는 판본뿐이고(편성 무관), 파일 없는 판본은 숫자 하나로 간다 (02 §3-3, 2026-09-08).
        // 파일 없는 5칸은 "누를 수 없는 줄" 이라 접이식 헤더의 "(N개)" 가 받을 수 있는 판본 수가 아니게 된다.
        int imslpOnlyCount = 0;
        int downloadableOtherCount = 0;
        for (EditionEntity edition : otherEntities) {
            if (!edition.hasFile()) {
                imslpOnlyCount++;
                continue;
            }
            EditionDTO dto = editionDtoAssembler.toDto(edition, files);
            others.add(dto);
            if (dto.isDownloadable()) {
                downloadableOtherCount++;
            }
        }

        // 추천이 없는 곡만 IMSLP 파일 페이지 후보를 내보낸다 (02 §3-3-2) — 추천이 있으면 링크 자리는 추천 카드 하나다.
        EditionEntity imslpCandidate = recommendedId != null
                ? null : EditionDtoAssembler.imslpCandidateOf(otherEntities);

        // 같은 작곡가의 다른 곡도 그 곡의 구분 안에서만 고른다(02 §0-7, 기획 04 §5).
        List<WorkEntity> sameComposer = workRepository.findSameComposerWorks(
                work.getComposer().getId(), work.getId(), work.getSection(), PageRequest.of(0, SAME_COMPOSER_LIMIT));

        return WorkDetailDTO.builder()
                .id(work.getId())
                .titleKo(work.getTitleKo())
                .titleOriginal(work.getTitleOriginal())
                .composer(ComposerRefDTO.from(work.getComposer()))
                .catalogNumbers(work.getCatalogNumbers().stream()
                        .map(WorkCatalogNumberEntity::getCatalogValue).toList())
                .level(work.getLevel())
                .status(work.status())
                .section(work.getSection())
                .aliases(work.getAliases().stream().map(WorkAliasEntity::getAlias).toList())
                .compositionYear(work.getCompositionYear())
                .musicalKey(work.getMusicalKey())
                .movements(work.getMovements())
                .movementPageGuide(work.getMovementPageGuide())
                .description(work.getDescription())
                .collectionGuide(work.getCollectionGuide())
                .imslpUrl(work.getImslpUrl())
                .composerImslpUrl(work.getComposer().getImslpUrl())
                .recommendedEdition(recommended)
                .otherEditions(others)
                .imslpOnlyCount(imslpOnlyCount)
                .imslpCandidateEdition(imslpCandidate == null
                        ? null : editionDtoAssembler.toDto(imslpCandidate, files))
                .downloadableOtherCount(downloadableOtherCount)
                .sameComposerWorks(workDtoAssembler.toSummaries(sameComposer))
                // 비로그인은 묻지 않는다 — 언제나 false 다(02 §3-3).
                .favorited(userId != null && workFavoriteRepository.existsByUserIdAndWorkId(userId, work.getId()))
                .build();
    }

    // ===== §3-8 작곡가의 곡 =====

    /** 404 조건은 작곡가 존재 여부뿐이다 — 그 구분에 곡이 0개여도 200 + 빈 목록(02 §0-7). */
    public ComposerWorksResponseDTO composerWorks(Long composerId, String section, String sort, String level,
                                                  String pages, Boolean downloadable, Pageable pageable) {
        if (!composerRepository.existsById(composerId)) {
            throw EntityNotFoundException.of("작곡가", composerId);
        }
        WorkSearchCondition condition = WorkSearchCondition.builder()
                .terms(List.of())
                .section(Section.from(section))
                .composerId(composerId)
                .levels(Level.parseCsv(level))
                .pages(PagesFilter.from(pages))
                .downloadableOnly(Boolean.TRUE.equals(downloadable))
                .sortOrder(WorkSortOrder.fromComposerWorksSort(sort))
                .build();

        Page<WorkEntity> page = workRepository.search(condition, pageable);
        long unfilteredTotal = condition.hasFilters()
                ? workRepository.count(condition.withoutFilters())
                : page.getTotalElements();

        return ComposerWorksResponseDTO.builder()
                .unfilteredTotal(unfilteredTotal)
                .works(toPageResponse(page, workDtoAssembler.toSummaries(page.getContent())))
                .build();
    }

    // ===== 내부 =====

    /** 그 구분에 공개 곡이 1개 이상인 작곡가 id → 곡 수. 카드의 {@code workCount} 도 이 값이라 구분 기준이다(02 §0-7). */
    private Map<Long, Long> publicWorkCounts(Section section) {
        Map<Long, Long> counts = new HashMap<>();
        for (ComposerWorkCount row : workRepository.countPublicWorksGroupedByComposer(section)) {
            counts.put(row.getComposerId(), row.getWorkCount());
        }
        return counts;
    }

    /** 집계 맵은 호출자가 한 번 계산해 넘긴다 — 검색 1회에 같은 집계를 두 번 돌리지 않기 위해서다. */
    private List<ComposerEntity> matchingComposersWithPublicWorks(List<String> terms, Map<Long, Long> counts) {
        List<Long> ids = composerRepository.findMatchingIds(terms);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<ComposerEntity> composers = new ArrayList<>();
        for (ComposerEntity composer : composerRepository.findAllById(ids)) {
            if (counts.getOrDefault(composer.getId(), 0L) > 0) {
                composers.add(composer);
            }
        }
        composers.sort(Comparator
                .comparingLong((ComposerEntity c) -> counts.getOrDefault(c.getId(), 0L)).reversed()
                .thenComparing(ComposerEntity::getNameKo, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ComposerEntity::getId));
        return composers;
    }

    private PageResponse<WorkSummaryDTO> toPageResponse(Page<WorkEntity> page, List<WorkSummaryDTO> content) {
        return PageResponse.<WorkSummaryDTO>builder()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .first(page.isFirst())
                .last(page.isLast())
                .build();
    }
}
