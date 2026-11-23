package com.test.test.sheetmusic;

import com.test.test.sheetmusic.edition.EditionEntity;
import com.test.test.sheetmusic.edition.EditionKind;
import com.test.test.sheetmusic.edition.EditionScope;
import com.test.test.sheetmusic.edition.LicenseCode;
import com.test.test.sheetmusic.edition.PracticeRanking;
import com.test.test.sheetmusic.work.WorkEntity;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 순위 비교자·파일 두 칸 선택 (기획 07 §1-3·§3-3, 설계 02 §5-11-1) — TDD Red.
 *
 * <p>{@code PracticeRanking} 은 자동 추천 지정·파일 받기·재선정이 공유하는 하나의 규칙이라, DB 없이 순수하게 시험한다.
 * 엔티티의 {@code id} 는 영속 전이라 리플렉션으로 넣는다(빌더에 없다). {@code nonSolo} 는 통합테스트가 덮는다.
 */
class PracticeRankingTest {

    private static final LicenseCode PD = LicenseCode.PD;

    /** 현대 조판(계층 1) */
    private static EditionEntity modern(long id, Integer downloads) {
        return edition(id, "Typesetter, 2015.", 2015, LicenseCode.CC_BY, null, downloads,
                EditionKind.COMPLETE_SCORE, EditionScope.COMPLETE);
    }

    /** 교정 인쇄본(계층 2) */
    private static EditionEntity edited(long id, Integer downloads) {
        return edition(id, "Stuttgart: Cotta, 1900.", 1900, PD, "Sigmund Lebert", downloads,
                EditionKind.COMPLETE_SCORE, EditionScope.COMPLETE);
    }

    /** 초판 인쇄본(계층 3) */
    private static EditionEntity firstPrint(long id, Integer downloads) {
        return edition(id, "Leipzig: Breitkopf, 1870.", 1870, PD, null, downloads,
                EditionKind.COMPLETE_SCORE, EditionScope.COMPLETE);
    }

    /** 1741년 원판(계층 4) */
    private static EditionEntity old(long id, Integer downloads) {
        return edition(id, "Nuremberg: Schmid, 1741.", 1741, PD, null, downloads,
                EditionKind.COMPLETE_SCORE, EditionScope.COMPLETE);
    }

    private static EditionEntity manuscript(long id, Integer downloads) {
        return edition(id, "Holograph manuscript, 1810.", 1810, PD, null, downloads,
                EditionKind.COMPLETE_SCORE, EditionScope.COMPLETE);
    }

    private static EditionEntity edition(long id, String publisher, Integer year, LicenseCode license, String editor,
                                         Integer downloads, EditionKind kind, EditionScope scope) {
        EditionEntity entity = EditionEntity.builder()
                .kind(kind).scope(scope)
                .publisher(publisher).publishYear(year)
                .imslpLicenseCode(license).editor(editor)
                .imslpDownloadCount(downloads)
                .build();
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private static List<Long> ids(List<EditionEntity> editions) {
        return editions.stream().map(EditionEntity::getId).toList();
    }

    private static List<Long> sortedIds(EditionEntity... editions) {
        List<EditionEntity> list = new ArrayList<>(List.of(editions));
        list.sort(PracticeRanking.order());
        return ids(list);
    }

    // ===== 순위 =====

    @Test
    @DisplayName("계층이 다운로드 수보다 먼저다 — 다운로드 수가 많은 옛 판본이 현대 조판을 이기지 못한다 (원인 1)")
    void tier_beats_download_count() {
        // 골드베르크: 1741년 원판 수십만 회, Open Goldberg 현대 조판 47,523회 — 계층이 위인 쪽이 이긴다
        assertThat(sortedIds(old(1, 900_000), firstPrint(2, 500_000), edited(3, 100_000), modern(4, 47_523)))
                .containsExactly(4L, 3L, 2L, 1L);
    }

    @Test
    @DisplayName("같은 계층 안에서는 다운로드 수 내림차순이다")
    void same_tier_is_decided_by_download_count() {
        assertThat(sortedIds(edited(1, 50), edited(2, 500), edited(3, 5))).containsExactly(2L, 1L, 3L);
    }

    @Test
    @DisplayName("다운로드 수가 없는 것은 같은 계층에서 맨 뒤, 같으면 id 오름차순(먼저 등록)")
    void missing_download_count_goes_last_and_ties_break_by_id() {
        assertThat(sortedIds(edited(7, null), edited(3, 10), edited(5, null))).containsExactly(3L, 5L, 7L);
        assertThat(sortedIds(edited(9, 100), edited(4, 100))).containsExactly(4L, 9L);
    }

    // ===== 문턱 =====

    @Test
    @DisplayName("문턱: 자필 원고·편곡·파트보·악장 발췌는 후보가 아니다")
    void practice_candidate_excludes_manuscript_arrangement_parts_and_movements() {
        assertThat(PracticeRanking.isPracticeCandidate(edited(1, 1))).isTrue();
        assertThat(PracticeRanking.isPracticeCandidate(modern(2, 1))).isTrue();
        assertThat(PracticeRanking.isPracticeCandidate(manuscript(3, 1))).isFalse();
        assertThat(PracticeRanking.isPracticeCandidate(edition(4, "Paris: Durand, 1908.", 1908, PD, null, 1,
                EditionKind.ARRANGEMENT, EditionScope.COMPLETE))).isFalse();
        assertThat(PracticeRanking.isPracticeCandidate(edition(5, "Paris: Durand, 1908.", 1908, PD, null, 1,
                EditionKind.PARTS, EditionScope.COMPLETE))).isFalse();
        assertThat(PracticeRanking.isPracticeCandidate(edition(6, "Paris: Durand, 1908.", 1908, PD, null, 1,
                EditionKind.COMPLETE_SCORE, EditionScope.MOVEMENT))).isFalse();
    }

    // ===== 파일 두 칸: 1위 + 성격이 다른 것 중 최고 순위 1개 =====

    @Test
    @DisplayName("추천이 현대 조판이면 다른 칸은 인쇄본 중 최고 순위다 — 다운로드가 더 많아도 계층이 낮은 것은 밀린다")
    void pair_is_best_plus_best_of_a_different_nature() {
        List<EditionEntity> pair = PracticeRanking.pickPair(List.of(
                firstPrint(1, 70_000), edited(2, 90_000), modern(3, 500), modern(4, 100), old(5, 1_000_000)));
        // 1위 = 현대 조판 중 다운로드가 많은 3, 다른 성격 = 인쇄본 중 최고 계층(교정 인쇄본) 2
        assertThat(ids(pair)).containsExactly(3L, 2L);
    }

    @Test
    @DisplayName("같은 성격의 2등은 채우지 않는다 — 현대 조판 둘이면 1개, 인쇄본 둘 이상이면 1개")
    void second_of_the_same_nature_is_not_filled() {
        assertThat(ids(PracticeRanking.pickPair(List.of(modern(1, 100), modern(2, 50))))).containsExactly(1L);
        assertThat(ids(PracticeRanking.pickPair(List.of(edited(1, 100), firstPrint(2, 900), old(3, 9_000)))))
                .containsExactly(1L);
    }

    @Test
    @DisplayName("자필 원고는 어느 칸에도 채우지 않는다 — 다운로드 수가 가장 많아도")
    void manuscript_never_fills_either_slot() {
        assertThat(ids(PracticeRanking.pickPair(List.of(manuscript(1, 999_999), firstPrint(2, 10)))))
                .containsExactly(2L);
        assertThat(PracticeRanking.pickPair(List.of(manuscript(1, 999_999)))).isEmpty();
    }

    @Test
    @DisplayName("전체 악보·전곡이 아닌 것은 칸을 차지하지 못한다")
    void non_complete_editions_are_ignored() {
        EditionEntity arrangement = edition(1, "Paris: Durand, 1908.", 1908, PD, "Editor", 9_999_999,
                EditionKind.ARRANGEMENT, EditionScope.COMPLETE);
        EditionEntity movement = edition(2, "Paris: Durand, 1908.", 1908, PD, "Editor", 9_999_999,
                EditionKind.COMPLETE_SCORE, EditionScope.MOVEMENT);
        assertThat(ids(PracticeRanking.pickPair(List.of(arrangement, movement, firstPrint(3, 1))))).containsExactly(3L);
    }

    @Test
    @DisplayName("후보가 없으면 빈 리스트다")
    void empty_input_gives_empty_pair() {
        assertThat(PracticeRanking.pickPair(List.of())).isEmpty();
    }

    @Test
    @DisplayName("선택은 입력 순서에 의존하지 않는다 — 같은 후보면 같은 쌍")
    void pick_is_independent_of_input_order() {
        List<EditionEntity> a = List.of(modern(3, 500), edited(2, 90_000), firstPrint(1, 70_000));
        List<EditionEntity> b = List.of(firstPrint(1, 70_000), modern(3, 500), edited(2, 90_000));
        assertThat(ids(PracticeRanking.pickPair(a))).isEqualTo(ids(PracticeRanking.pickPair(b))).containsExactly(3L, 2L);
    }

    // ===== 문턱: 설명 화이트리스트 (2026-11-23 실데이터 — 후보 풀 147개 중 137 이 Complete Score/빈값, 290종 설명) =====
    // 규칙: 설명이 비어 있거나 "complete" 로 시작하면 통과. 그 밖은 제외. 단 숫자 접두사("1. Sonatina in G major")는
    // 곡이 묶음(collection_guide 있음)이 아닐 때만 통과 — 단일 곡의 파일이 묶음의 1번으로 올라온 경우다(work 109).

    private static WorkEntity work(String collectionGuide) {
        return WorkEntity.builder().titleKo("테스트").titleOriginal("Test").collectionGuide(collectionGuide).build();
    }

    private static boolean candidate(String description, String collectionGuide) {
        EditionEntity entity = EditionEntity.builder()
                .work(work(collectionGuide))
                .kind(EditionKind.COMPLETE_SCORE).scope(EditionScope.COMPLETE)
                .publisher("Stuttgart: Cotta, 1905. Plate 4321.").publishYear(1905).imslpLicenseCode(PD)
                .editor("Sigmund Lebert").imslpDescription(description).imslpDownloadCount(1)
                .build();
        ReflectionTestUtils.setField(entity, "id", 1L);
        return PracticeRanking.isPracticeCandidate(entity);
    }

    @Test
    @DisplayName("설명이 표지·미완성·발췌·머리말·권/부/Heft·번호 범위면 전곡으로 분류돼 있어도 후보가 아니다 — 실데이터 문구")
    void descriptions_that_are_not_a_complete_score_are_excluded() {
        for (String description : new String[]{"Color Cover", "Colour Covers", "Cover Page", "Cover", "Cover and index",
                "Cover and Title Pages", "Color Covers", "Cover Pages", "Incomplete Score",
                "Incomplete Score - plus 14 Canons in MS (Variations only; Aria missing)",
                "Incomplete Score (fragment)", "Selections: BWV 812-816", "  incomplete score  ",
                "Preface", "Part I", "Part II", "Part III", "Vol.1: Nos.1–49", "Volume I (Nos.1-3)",
                "Volume III (Nos.9-12)", "Heft I (Nos.1-4)", "Title Pages, Contents, Manuscript Page",
                "Præludium and Fuga Nos.1–12, BWV 870–881", "Autograph Version"}) {
            assertThat(candidate(description, null)).as(description).isFalse();
            assertThat(candidate(description, "이 악보에는 25곡이 들어 있어요")).as("묶음 곡: " + description).isFalse();
        }
    }

    @Test
    @DisplayName("Complete 로 시작하는 설명·빈 값·null 은 통과한다 — 원전 사본 이름이 들어 있어도(골드베르크 추천 판본 포함)")
    void complete_score_descriptions_and_blank_pass() {
        for (String description : new String[]{"Complete Score", "Complete Score (filter)", "Complete Score (scan)",
                "Complete Score (with cover)", "Complete Score (Version A, London Manuscript)",
                "Complete Score (Version B, Altnickol Manuscript)",
                "Complete Score - plus 14 Canons in MS (cleaned B&W scan)", "  complete score", "", "   ", null}) {
            assertThat(candidate(description, null)).as(String.valueOf(description)).isTrue();
            assertThat(candidate(description, "묶음 안내")).as("묶음 곡: " + description).isTrue();
        }
    }

    @Test
    @DisplayName("숫자 접두사: 단일 곡이면 통과(work 109 소나티네 G장조 \"1. Sonatina in G major\"), 묶음 곡이면 제외(work 111 \"24. Etude in C major\")")
    void numeric_prefix_passes_only_for_a_single_work() {
        assertThat(candidate("1. Sonatina in G major", null)).isTrue();
        assertThat(candidate("1. Sonatina in G major", "   ")).as("공백뿐인 안내는 없는 것").isTrue();
        assertThat(candidate("24. Etude in C major", "이 악보에는 25곡이 들어 있어요")).isFalse();
        assertThat(candidate("10. Lento (B minor)", "이 악보에는 12곡이 들어 있어요")).isFalse();
        assertThat(candidate("2. Prélude", "묶음 안내")).isFalse();
    }

    @Test
    @DisplayName("월광 ed 947: 자필 + Incomplete Score 라 어느 칸에도 못 든다")
    void moonlight_edition_947_is_excluded() {
        EditionEntity moonlight = EditionEntity.builder().work(work(null))
                .kind(EditionKind.COMPLETE_SCORE).scope(EditionScope.COMPLETE)
                .publisher("Holograph manuscript, n.d.[1802].").publishYear(1802).imslpLicenseCode(PD)
                .imslpDescription("Incomplete Score").build();
        ReflectionTestUtils.setField(moonlight, "id", 947L);
        assertThat(PracticeRanking.isPracticeCandidate(moonlight)).isFalse();
        assertThat(PracticeRanking.pickPair(List.of(moonlight))).isEmpty();
    }

    @Test
    @DisplayName("하농 \"Part I\" · 체르니 100번 \"Vol.1: Nos.1–49\" 는 다운로드가 가장 많아도 1위로 뽑히지 않는다")
    void partial_collection_volumes_never_win() {
        EditionEntity hanon = EditionEntity.builder().work(work("이 악보에는 60곡이 들어 있어요"))
                .kind(EditionKind.COMPLETE_SCORE).scope(EditionScope.COMPLETE)
                .publisher("Stuttgart: Cotta, 1905. Plate 4321.").publishYear(1905).imslpLicenseCode(PD)
                .editor("Sigmund Lebert").imslpDescription("Part I").imslpDownloadCount(9_999_999).build();
        ReflectionTestUtils.setField(hanon, "id", 1L);
        assertThat(ids(PracticeRanking.pickPair(List.of(hanon, firstPrint(2, 5))))).containsExactly(2L);
    }
}
