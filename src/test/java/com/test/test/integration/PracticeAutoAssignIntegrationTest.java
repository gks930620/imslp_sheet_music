package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.PracticeTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 추천 자동 지정의 새 순위 (기획 07 §1-2·§1-3·§4, 설계 02 §5-11 개정) — TDD Red.
 *
 * <p>대상 API 는 기존 {@code POST /api/admin/copyright/auto-judge} 다 — <b>요청·응답 JSON 모양은 바뀌지 않고</b>
 * 후보를 고르는 규칙만 바뀐다. 계층 경계 자체(2000 / 1850 / 편집자 판단)는 {@code PracticeTierTest} 가 덮고,
 * 여기서는 규칙이 <b>실제 추천 지정에 이르는 배선</b>만 본다. 기획 07 §9-A 1·3·4·5·6·8·9 와 §9-D 의 독주 문턱을 옮긴 것이다.
 *
 * <p>픽스처의 판본은 전부 "파일 있음 + FREE" 라 문턱의 저작권·파일 조건은 통과한 상태다 — 이 파일이 가르는 것은 순위와
 * 자필·독주 문턱이다.
 */
class PracticeAutoAssignIntegrationTest extends PracticeTestSupport {

    @Test
    @DisplayName("현대 조판이 다운로드가 훨씬 많은 옛 판본보다 추천이 된다 — 골드베르크 사례 (9-A 3·4·9)")
    void modern_typesetting_beats_a_much_more_downloaded_old_edition() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long oldOriginal = fileEdition(admin, work, json("publisher", "Nuremberg: Balthasar Schmid, 1741.",
                "publishYear", 1741, "editor", null, "imslpCopyrightText", PD));
        long modern = fileEdition(admin, work, modernSpec());
        setImslpDownloadCount(oldOriginal, 101_837);
        setImslpDownloadCount(modern, 17_542);

        autoJudge(admin);

        assertThat(recommendedIdOf(admin, work)).isEqualTo(modern);
    }

    @Test
    @DisplayName("교정 인쇄본(편집자 있음)이 편집자 없는 초판보다 다운로드가 적어도 추천이 된다 (9-A 6)")
    void edited_print_beats_unedited_first_print_regardless_of_downloads() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long firstPrint = fileEdition(admin, work, firstPrintSpec());
        long edited = fileEdition(admin, work, editedSpec());
        setImslpDownloadCount(firstPrint, 90_000);
        setImslpDownloadCount(edited, 10);

        autoJudge(admin);

        assertThat(recommendedIdOf(admin, work)).isEqualTo(edited);
    }

    @Test
    @DisplayName("같은 계층 안에서는 다운로드 수로 가른다 — 다운로드 수는 동점 처리로만 쓰인다 (9-A 9)")
    void within_the_same_tier_download_count_decides() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long fewer = fileEdition(admin, work, editedSpec());
        long more = fileEdition(admin, work, editedSpec());
        setImslpDownloadCount(fewer, 50);
        setImslpDownloadCount(more, 500);

        autoJudge(admin);

        assertThat(recommendedIdOf(admin, work)).isEqualTo(more);
    }

    @Test
    @DisplayName("자필 원고는 다운로드가 가장 많아도 추천이 되지 않는다 — 월광 사례 (9-A 1·2)")
    void manuscript_is_never_auto_recommended() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long manuscript = fileEdition(admin, work, manuscriptSpec());
        long printed = fileEdition(admin, work, firstPrintSpec());
        setImslpDownloadCount(manuscript, 999_999);
        setImslpDownloadCount(printed, 5);

        autoJudge(admin);

        assertThat(recommendedIdOf(admin, work)).isEqualTo(printed);
    }

    @Test
    @DisplayName("자필 원고뿐인 곡은 추천이 지정되지 않고 준비 중으로 남는다 — 읽을 수 없는 것을 받으세요로 내놓지 않는다")
    void work_with_only_a_manuscript_stays_preparing() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        fileEdition(admin, work, manuscriptSpec());

        JsonNode result = autoJudge(admin);

        assertThat(result.path("recommendedAssigned").asInt()).isZero();
        JsonNode detail = getWork(admin, work);
        assertThat(detail.path("recommendedEditionId").isNull()).isTrue();
        assertThat(detail.path("status").asText()).isEqualTo("PREPARING");
    }

    @Test
    @DisplayName("혼자 칠 수 없다고 표시된 판본(nonSolo)은 후보가 아니다 — 헝가리 무곡 4手 사례")
    void non_solo_edition_is_never_auto_recommended() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long fourHands = fileEdition(admin, work, json("publisher", "Berlin: N. Simrock, n.d.[1869/1880]",
                "publishYear", 1869, "editor", null, "imslpCopyrightText", PD, "nonSolo", true));
        long solo = fileEdition(admin, work, firstPrintSpec());
        setImslpDownloadCount(fourHands, 999_999);
        setImslpDownloadCount(solo, 5);

        autoJudge(admin);

        assertThat(recommendedIdOf(admin, work)).isEqualTo(solo);
    }

    @Test
    @DisplayName("근거 한 줄: 규칙은 PRACTICE_TIER, 후보 수는 문턱을 통과한 것만 센다(자필 제외)")
    void evidence_names_the_new_rule_and_counts_only_candidates_that_passed_the_threshold() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        fileEdition(admin, work, manuscriptSpec());
        long best = fileEdition(admin, work, editedSpec());
        fileEdition(admin, work, firstPrintSpec());
        setImslpDownloadCount(best, 7);

        autoJudge(admin);

        JsonNode current = recommendation(admin, work).path("current");
        assertThat(current.path("source").asText()).isEqualTo("AUTO");
        assertThat(current.path("previousEdition").isNull()).isTrue();
        JsonNode auto = current.path("auto");
        assertThat(auto.path("rule").asText()).isEqualTo("PRACTICE_TIER");
        assertThat(auto.path("candidateCount").asInt()).isEqualTo(2);
        assertThat(auto.path("rank").asInt()).isEqualTo(1);
        assertThat(auto.path("imslpDownloadCount").asInt()).isEqualTo(7);
    }

    @Test
    @DisplayName("이미 추천이 있는 곡은 새 규칙으로도 건드리지 않는다 — 사람이 고른 곡 불가침(기획 07 §7-4)")
    void works_that_already_have_a_recommendation_are_not_touched() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long current = makeReady(admin, work);
        fileEdition(admin, work, modernSpec());

        autoJudge(admin);

        assertThat(recommendedIdOf(admin, work)).isEqualTo(current);
    }
}
