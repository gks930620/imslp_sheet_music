package com.test.test.sheetmusic.work.repository;

import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.core.types.dsl.StringExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.test.test.common.exception.BusinessRuleException;
import com.test.test.sheetmusic.composer.QComposerAliasEntity;
import com.test.test.sheetmusic.composer.QComposerEntity;
import com.test.test.sheetmusic.edition.KoreaCopyright;
import com.test.test.sheetmusic.edition.QEditionEntity;
import com.test.test.sheetmusic.work.Level;
import com.test.test.sheetmusic.work.QWorkAliasEntity;
import com.test.test.sheetmusic.work.QWorkCatalogNumberEntity;
import com.test.test.sheetmusic.work.QWorkEntity;
import com.test.test.sheetmusic.work.Section;
import com.test.test.sheetmusic.work.WorkEntity;
import com.test.test.sheetmusic.work.WorkNeedsWork;
import com.test.test.sheetmusic.work.WorkRecommendationReview;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

/** 곡 동적 조회 구현 (03 §7). 검색·작곡가의 곡·관리 목록이 조건만 바꿔 같은 쿼리를 쓴다. */
@Repository
@RequiredArgsConstructor
public class WorkRepositoryImpl implements WorkRepositoryCustom {

    private static final QWorkEntity WORK = QWorkEntity.workEntity;
    private static final QComposerEntity COMPOSER = QComposerEntity.composerEntity;
    private static final QEditionEntity RECOMMENDED = new QEditionEntity("recommendedEdition");
    private static final QWorkCatalogNumberEntity PRIMARY_CATALOG = new QWorkCatalogNumberEntity("primaryCatalog");
    private static final QWorkAliasEntity SUB_ALIAS = new QWorkAliasEntity("subAlias");
    private static final QWorkCatalogNumberEntity SUB_CATALOG = new QWorkCatalogNumberEntity("subCatalog");
    private static final QComposerAliasEntity SUB_COMPOSER_ALIAS = new QComposerAliasEntity("subComposerAlias");

    private final JPAQueryFactory queryFactory;

    @Override
    public Page<WorkEntity> search(WorkSearchCondition condition, Pageable pageable) {
        BooleanBuilder where = where(condition);

        // 둘 다 to-one 이라 fetchJoin 을 걸어도 페이징(offset/limit)이 안전하다 — 목록 20건마다 붙던
        // 작곡가·추천 판본 지연 로딩을 없앤다(03 §7 3번 N+1).
        JPAQuery<WorkEntity> query = queryFactory.selectFrom(WORK)
                .join(WORK.composer, COMPOSER).fetchJoin()
                .leftJoin(WORK.recommendedEdition, RECOMMENDED).fetchJoin();
        if (condition.getSortOrder() == WorkSortOrder.OPUS) {
            query.leftJoin(PRIMARY_CATALOG)
                    .on(PRIMARY_CATALOG.work.eq(WORK), PRIMARY_CATALOG.sortOrder.eq(0));
        }

        List<WorkEntity> content = query.where(where)
                .orderBy(orderSpecifiers(condition))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        return new PageImpl<>(content, pageable, count(condition));
    }

    @Override
    public long count(WorkSearchCondition condition) {
        Long total = queryFactory.select(WORK.count())
                .from(WORK)
                .join(WORK.composer, COMPOSER)
                .leftJoin(WORK.recommendedEdition, RECOMMENDED)
                .where(where(condition))
                .fetchOne();
        return total == null ? 0L : total;
    }

    /**
     * 02 §3-2 — 자격 곡(READY + 한국어 제목)을 먼저 채우고, 모자란 칸만 준비 중 곡으로 채운다.
     * <b>자격 곡이 0개면 폴백하지 않는다</b>(화면이 영역 자체를 감춘다). RESTRICTED·UNKNOWN 은 폴백에도 쓰지 않는다.
     * 자격·폴백 모두 그 구분 안에서만 고른다(02 §0-7).
     */
    @Override
    public List<WorkEntity> findPopular(Section section, int limit) {
        List<WorkEntity> eligible = popularQuery(section, readyPredicate(), limit);
        if (eligible.isEmpty() || eligible.size() >= limit) {
            return eligible;
        }
        List<WorkEntity> result = new ArrayList<>(eligible);
        result.addAll(popularQuery(section, preparingPredicate(), limit - eligible.size()));
        return result;
    }

    @Override
    public long countNeedsWork() {
        Long total = queryFactory.select(WORK.count())
                .from(WORK)
                .leftJoin(WORK.recommendedEdition, RECOMMENDED)
                .where(WorkNeedsWork.predicate(WORK, RECOMMENDED))
                .fetchOne();
        return total == null ? 0L : total;
    }

    @Override
    public long countNeedsRecommendationReview() {
        Long total = queryFactory.select(WORK.count())
                .from(WORK)
                .where(WorkRecommendationReview.predicate(WORK))
                .fetchOne();
        return total == null ? 0L : total;
    }

    /** 자격·폴백이 같은 정렬을 쓴다 — 다른 것은 상태 조건 하나뿐이다(02 §3-2 3번). */
    private List<WorkEntity> popularQuery(Section section, BooleanExpression statusPredicate, int limit) {
        return queryFactory.selectFrom(WORK)
                .join(WORK.composer, COMPOSER).fetchJoin()
                .leftJoin(WORK.recommendedEdition, RECOMMENDED).fetchJoin()
                .where(WORK.hidden.isFalse(), WORK.section.eq(section), hasKoreanTitle(), statusPredicate)
                .orderBy(WORK.downloadCount.desc(), levelOrder().asc(), WORK.titleKo.asc(), WORK.id.asc())
                .limit(limit)
                .fetch();
    }

    private BooleanExpression hasKoreanTitle() {
        return WORK.titleKo.isNotNull().and(WORK.titleKo.trim().ne(""));
    }

    /**
     * 난이도 오름차순은 <b>enum 선언 순서(ordinal)가 아니라 명시적 순서</b>다 — 값은 문자열로 저장되므로
     * DB 정렬은 알파벳순(ADVANCED 가 1등)이 되고, enum 에 값을 하나 끼워 넣으면 ordinal 정렬도 조용히 바뀐다.
     * NULL(미정)은 맨 뒤다.
     */
    private NumberExpression<Integer> levelOrder() {
        return new CaseBuilder()
                .when(WORK.level.eq(Level.BEGINNER)).then(0)
                .when(WORK.level.eq(Level.ELEMENTARY)).then(1)
                .when(WORK.level.eq(Level.INTERMEDIATE)).then(2)
                .when(WORK.level.eq(Level.ADVANCED)).then(3)
                .otherwise(4);
    }

    // ===== where =====

    private BooleanBuilder where(WorkSearchCondition condition) {
        BooleanBuilder where = new BooleanBuilder();
        if (!condition.isIncludeHidden()) {
            where.and(WORK.hidden.isFalse());
        }
        // 구분이 null 이면 걸지 않는다 — 관리 목록(§4-6)은 모든 구분을 한 화면에서 본다(기획 04 §3-6).
        if (condition.getSection() != null) {
            where.and(WORK.section.eq(condition.getSection()));
        }
        if (condition.getComposerId() != null) {
            where.and(WORK.composer.id.eq(condition.getComposerId()));
        }
        if (condition.getTerms() != null) {
            for (String term : condition.getTerms()) {
                where.and(termMatches(term));
            }
        }
        if (condition.isLevelNone()) {
            where.and(WORK.level.isNull());
        } else if (condition.getLevels() != null && !condition.getLevels().isEmpty()) {
            where.and(WORK.level.in(condition.getLevels()));
        }
        if (condition.getPages() != null) {
            where.and(RECOMMENDED.pageCount.isNotNull());
            if (condition.getPages().getMin() != null) {
                where.and(RECOMMENDED.pageCount.goe(condition.getPages().getMin()));
            }
            if (condition.getPages().getMax() != null) {
                where.and(RECOMMENDED.pageCount.loe(condition.getPages().getMax()));
            }
        }
        if (condition.isDownloadableOnly()) {
            where.and(readyPredicate());
        }
        if (condition.getStatusFilter() != null && !condition.getStatusFilter().isBlank()) {
            where.and(statusPredicate(condition.getStatusFilter()));
        }
        return where;
    }

    /**
     * 02 §3-1 2번: 단어가 어느 칸에 부분 일치해야 하는가 — <b>곡 칸 + 작곡가 칸을 함께</b> 본다.
     *
     * <p>검색 기준 {@code in} 으로 이 OR 묶음을 좁히던 분기는 2026-11-27 철회됐다(기획 04 §4-A, 03 §34-3) —
     * 옛 {@code ALL} 과 한 글자도 다르지 않은 묶음이고 정규화·AND·정렬도 그대로다.
     */
    private BooleanExpression termMatches(String term) {
        return titleFieldsContain(term).or(composerFieldsContain(term));
    }

    /** 곡 칸 — 한국어 제목·원어 제목·곡 별칭·작품번호. 작품번호는 곡을 부르는 이름이라 여기다(02 §3-1 표). */
    private BooleanExpression titleFieldsContain(String term) {
        return WORK.titleKoNormalized.contains(term)
                .or(WORK.titleOriginalNormalized.contains(term))
                .or(aliasContains(term))
                .or(catalogContains(term));
    }

    /** 작곡가 칸 — 한글·원어 표기·작곡가 별칭. */
    private BooleanExpression composerFieldsContain(String term) {
        return COMPOSER.nameKoNormalized.contains(term)
                .or(COMPOSER.nameOriginalNormalized.contains(term))
                .or(composerAliasContains(term));
    }

    private BooleanExpression aliasContains(String term) {
        return JPAExpressions.selectOne().from(SUB_ALIAS)
                .where(SUB_ALIAS.work.eq(WORK), SUB_ALIAS.aliasNormalized.contains(term))
                .exists();
    }

    private BooleanExpression catalogContains(String term) {
        return JPAExpressions.selectOne().from(SUB_CATALOG)
                .where(SUB_CATALOG.work.eq(WORK), SUB_CATALOG.catalogValueNormalized.contains(term))
                .exists();
    }

    private BooleanExpression composerAliasContains(String term) {
        return JPAExpressions.selectOne().from(SUB_COMPOSER_ALIAS)
                .where(SUB_COMPOSER_ALIAS.composer.eq(COMPOSER), SUB_COMPOSER_ALIAS.aliasNormalized.contains(term))
                .exists();
    }

    private BooleanExpression readyPredicate() {
        return RECOMMENDED.pdfFileId.isNotNull().and(RECOMMENDED.koreaCopyright.eq(KoreaCopyright.FREE));
    }

    private BooleanExpression preparingPredicate() {
        return WORK.recommendedEdition.isNull().or(RECOMMENDED.pdfFileId.isNull());
    }

    private BooleanExpression statusPredicate(String statusFilter) {
        return switch (statusFilter) {
            case "READY" -> readyPredicate();
            case "PREPARING" -> preparingPredicate();
            case "RESTRICTED" -> RECOMMENDED.pdfFileId.isNotNull()
                    .and(RECOMMENDED.koreaCopyright.eq(KoreaCopyright.RESTRICTED));
            case "UNKNOWN" -> RECOMMENDED.pdfFileId.isNotNull()
                    .and(RECOMMENDED.koreaCopyright.eq(KoreaCopyright.UNKNOWN));
            case "HIDDEN" -> WORK.hidden.isTrue();
            case "NEEDS_WORK" -> WorkNeedsWork.predicate(WORK, RECOMMENDED);
            case "NEEDS_RECOMMENDATION_REVIEW" -> WorkRecommendationReview.predicate(WORK);
            default -> throw new BusinessRuleException("상태 값이 올바르지 않아요: " + statusFilter);
        };
    }

    // ===== order by =====

    private OrderSpecifier<?>[] orderSpecifiers(WorkSearchCondition condition) {
        List<OrderSpecifier<?>> orders = new ArrayList<>();
        WorkSortOrder sortOrder = condition.getSortOrder() == null ? WorkSortOrder.RELEVANCE : condition.getSortOrder();
        switch (sortOrder) {
            case RELEVANCE -> {
                if (condition.hasMatchedComposers()) {
                    orders.addAll(composerMatchOrders(condition));
                } else {
                    orders.add(relevance(condition.getWholeTerm()).desc());
                    orders.add(WORK.downloadCount.desc());
                    orders.add(WORK.id.asc());
                }
            }
            case DOWNLOADS -> {
                orders.add(WORK.downloadCount.desc());
                orders.add(WORK.id.asc());
            }
            case OPUS -> {
                orders.add(new OrderSpecifier<>(Order.ASC, PRIMARY_CATALOG.sortKey,
                        OrderSpecifier.NullHandling.NullsLast));
                orders.add(WORK.titleOriginal.asc());
                orders.add(WORK.id.asc());
            }
            case UPDATED -> {
                orders.add(WORK.updatedAt.desc());
                orders.add(WORK.id.desc());
            }
        }
        return orders.toArray(new OrderSpecifier<?>[0]);
    }

    /**
     * 02 §3-1 정렬 <b>4-b</b> — 작곡가 카드가 뜬 검색의 목록은 <b>두 묶음을 이은 하나</b>다
     * (가) 걸린 작곡가의 곡: 다운로드 → 난이도 → 가나다 → id (일치도 미사용)
     * (나) 그 밖의 곡: 일치도 → 다운로드 → id (4-a 와 같다)
     *
     * <p><b>키 하나짜리 {@code ORDER BY} 로 두 정렬을 함께 담는다</b> — 페이지 20개 계약이 있어 "한 페이지를
     * 뽑고 메모리에서 다시 세우기" 는 2페이지부터 틀린다(03 §38-1 결정 ③). 첫 키가 두 묶음을 완전히 가르므로
     * 각 묶음 안에서 상대 묶음의 키는 상수(0·NULL)가 되어 영향이 없다.
     */
    private List<OrderSpecifier<?>> composerMatchOrders(WorkSearchCondition condition) {
        BooleanExpression inMatchedComposers = COMPOSER.id.in(condition.getMatchedComposerIds());
        NumberExpression<Integer> group = new CaseBuilder().when(inMatchedComposers).then(0).otherwise(1);
        // (나)에만 걸리는 일치도 — (가)에서는 상수 0 이라 순서를 바꾸지 못한다(별칭 전방·정확 일치도 마찬가지다)
        NumberExpression<Integer> relevanceForB = new CaseBuilder()
                .when(inMatchedComposers).then(0)
                .otherwise(relevance(condition.getWholeTerm()));
        // (가)에만 걸리는 난이도·가나다 — 기획이 말한 "큐레이션 노출 순서(입문 → 고급)" 가 level 이다(03 §38-1 결정 ①)
        NumberExpression<Integer> levelForA = new CaseBuilder()
                .when(inMatchedComposers).then(levelOrder())
                .otherwise(0);
        StringExpression titleKoForA = new CaseBuilder()
                .when(inMatchedComposers).then(WORK.titleKo)
                .otherwise(Expressions.nullExpression(String.class));

        return List.of(
                group.asc(),
                relevanceForB.desc(),
                WORK.downloadCount.desc(),
                levelForA.asc(),
                // title_ko 는 NULL 이 올 수 있다(고아 곡, 01_ERD §6) — MySQL ASC 기본은 NULL 이 앞이라 명시한다
                new OrderSpecifier<>(Order.ASC, titleKoForA, OrderSpecifier.NullHandling.NullsLast),
                WORK.id.asc());
    }

    /** 02 §3-1 4번 일치도: 제목·별칭 정확 3 / 전방 2 / 그 외 1. */
    private NumberExpression<Integer> relevance(String wholeTerm) {
        if (wholeTerm == null || wholeTerm.isEmpty()) {
            return Expressions.numberTemplate(Integer.class, "1");
        }
        BooleanExpression exactAlias = JPAExpressions.selectOne().from(SUB_ALIAS)
                .where(SUB_ALIAS.work.eq(WORK), SUB_ALIAS.aliasNormalized.eq(wholeTerm))
                .exists();
        BooleanExpression prefixAlias = JPAExpressions.selectOne().from(SUB_ALIAS)
                .where(SUB_ALIAS.work.eq(WORK), SUB_ALIAS.aliasNormalized.startsWith(wholeTerm))
                .exists();
        return new CaseBuilder()
                .when(WORK.titleKoNormalized.eq(wholeTerm).or(exactAlias)).then(3)
                .when(WORK.titleKoNormalized.startsWith(wholeTerm).or(prefixAlias)).then(2)
                .otherwise(1);
    }
}
