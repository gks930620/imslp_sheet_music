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
import java.util.LinkedHashSet;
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

    /** 최근 본 곡 상한 (02 §3-9) — 브라우저가 담는 개수와 같다(03 §23). */
    private static final int RECENT_MAX = 10;

    private final WorkRepository workRepository;
    private final ComposerRepository composerRepository;
    private final EditionRepository editionRepository;
    private final WorkFavoriteRepository workFavoriteRepository;
    private final WorkDtoAssembler workDtoAssembler;
    private final EditionDtoAssembler editionDtoAssembler;

    // ===== §3-1 검색 =====

    /**
     * @param searchIn 검색 기준 {@code in} — 알 수 없는 값은 오류가 아니라 ALL 이다(02 §3-1 관용 규칙)
     * @param section  악기 구분 — 생략 시 PIANO, 정의되지 않은 값은 400 (02 §0-7). 곡 목록·총계·작곡가 카드 전부 그 구분 안이다
     */
    public WorkSearchResponseDTO search(String q, String searchIn, String section, String level, String pages,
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
        SearchIn scope = SearchIn.from(searchIn);
        Section sectionScope = Section.from(section);

        WorkSearchCondition condition = WorkSearchCondition.builder()
                .terms(terms)
                .wholeTerm(SearchNormalizer.normalize(q))
                .searchIn(scope)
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
        // 0건 화면 [B] 재료 — 기준이 ALL 이면 질문 자체가 성립하지 않으므로 null 이고 쿼리도 더 돌리지 않는다(02 §3-1).
        Long totalInAll = scope == SearchIn.ALL ? null : workRepository.count(condition.allScopeWithoutFilters());

        // 곡명 기준은 "작곡가를 찾지 않기로 한 약속" 이라 작곡가 카드를 내리지 않는다(02 §3-1, 인수 조건 8-D 5).
        List<ComposerEntity> matched = List.of();
        List<ComposerCardDTO> cards = new ArrayList<>();
        if (scope.searchesComposerFields()) {
            // 작곡가별 공개 곡 수는 한 번만 집계해 카드 조립·정렬에 함께 쓴다(요청당 1회).
            Map<Long, Long> counts = publicWorkCounts(sectionScope);
            matched = matchingComposersWithPublicWorks(terms, counts);
            for (ComposerEntity composer : matched.stream().limit(COMPOSER_CARD_LIMIT).toList()) {
                cards.add(ComposerCardDTO.from(composer, counts.getOrDefault(composer.getId(), 0L)));
            }
        }

        return WorkSearchResponseDTO.builder()
                .q(q)
                .in(scope.name())
                .composers(cards)
                .composerMatchCount(matched.size())
                .unfilteredTotal(unfilteredTotal)
                .totalInAll(totalInAll)
                .works(toPageResponse(page,
                        workDtoAssembler.toSummaries(page.getContent(), terms, condition.getWholeTerm(), scope)))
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

    // ===== §3-9 최근 본 곡 =====

    /**
     * 브라우저가 저장한 곡 id 목록의 <b>지금 요약</b> (02 §3-9). 로그인과 무관한 공개 API 다.
     *
     * <p>지켜야 할 것이 둘이다. <b>요청한 순서가 곧 응답 순서</b>(브라우저가 든 "최근에 본 순" 을 서버가 다시 정하지 않는다)이고,
     * <b>내려간 곡은 조용히 빠진다</b>(없는 곡·숨김 곡·다른 구분 — 눌러서 404 를 만나지 않게). 그래서 응답이 요청보다 짧을 수 있다.
     * 브라우저 저장은 오염될 수 있으므로 숫자가 아닌 토큰·빈 토큰·중복은 오류가 아니라 무시이고,
     * 10개를 넘으면 앞 10개만 쓴다({@code limit}·{@code size} 상한과 같은 관용).
     */
    public List<WorkSummaryDTO> recent(String ids, String section) {
        Section scope = Section.from(section);
        List<Long> requested = parseRecentIds(ids);
        if (requested.isEmpty()) {
            return List.of();
        }
        Map<Long, WorkEntity> found = new HashMap<>();
        for (WorkEntity work : workRepository.findAllById(requested)) {
            if (!work.isHidden() && work.getSection() == scope) {
                found.put(work.getId(), work);
            }
        }
        List<WorkEntity> ordered = new ArrayList<>();
        for (Long id : requested) {
            WorkEntity work = found.get(id);
            if (work != null) {
                ordered.add(work);
            }
        }
        return workDtoAssembler.toSummaries(ordered);
    }

    /** 쉼표로 이은 id — 중복은 첫 번째만, 숫자가 아니면 버리고, 상한을 넘으면 앞에서 자른다. */
    private List<Long> parseRecentIds(String ids) {
        LinkedHashSet<Long> parsed = new LinkedHashSet<>();
        if (ids == null) {
            return List.of();
        }
        for (String token : ids.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                parsed.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                // 브라우저 저장이 오염된 것뿐이다 — 화면 규칙이 "조용히 숨김" 이라 오류를 만들지 않는다.
            }
            if (parsed.size() >= RECENT_MAX) {
                break;
            }
        }
        return new ArrayList<>(parsed);
    }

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
