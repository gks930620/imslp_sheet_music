package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.PracticeTestSupport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 사람이 손으로 지정할 때의 안전장치 — 경고 7(자필 원고)·독주 문턱·공개 가드 (기획 07 §4-1·§6-2, 설계 02 §5-6·§4-8) — TDD Red.
 *
 * <p>원칙은 기획 06 §3 그대로다: <b>경고는 막지 않는다</b>(그 곡의 읽을 수 있는 악보가 원고뿐인 드문 경우는 사람이 결정한다).
 * 반대로 혼자 칠 수 없는 판본은 <b>막는다</b> — 파트보를 경고에서 차단으로 올린 기획 01 §16-1 의 선례와 같은 이유다
 * (사용자가 혼자 연습한다는 서비스 정의에 어긋나고, 경고를 보고도 눌러 공개해 버리면 되돌릴 수 없는 사용자 피해가 난다).
 */
class ManualPickGuardsIntegrationTest extends PracticeTestSupport {

    // ===== 경고 7: MANUSCRIPT =====

    @Test
    @DisplayName("미리보기: 자필 원고를 고르면 경고 목록 맨 끝에 MANUSCRIPT 가 붙는다 (9-D 4)")
    void preview_warns_about_a_manuscript_as_the_last_warning() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        makeReady(admin, work);
        long manuscript = fileEdition(admin, work, manuscriptSpec());

        List<String> warnings = changePreviewWarnings(admin, work, manuscript);

        assertThat(warnings).containsExactly("MANUSCRIPT");
        // 다른 경고와 함께일 때도 맨 끝이다 — 기존 6종의 상대 순서는 바뀌지 않는다
        Map<String, Object> scoped = manuscriptSpec();
        scoped.put("scope", "MOVEMENT");
        scoped.put("movementNumber", 2);
        long movementManuscript = fileEdition(admin, work, scoped);
        assertThat(changePreviewWarnings(admin, work, movementManuscript)).containsExactly("PARTIAL_SCOPE", "MANUSCRIPT");
    }

    @Test
    @DisplayName("자필 원고가 아닌 판본에는 MANUSCRIPT 경고가 없다")
    void no_manuscript_warning_for_normal_editions() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        makeReady(admin, work);
        long printed = fileEdition(admin, work, editedSpec());

        assertThat(changePreviewWarnings(admin, work, printed)).doesNotContain("MANUSCRIPT");
    }

    @Test
    @DisplayName("지정: 자필 원고도 막지 않는다 — 200 이고 응답 warnings 에 MANUSCRIPT 가 실리며 추천이 바뀐다")
    void manual_pick_of_a_manuscript_is_allowed_with_a_warning() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        makeReady(admin, work);
        long manuscript = fileEdition(admin, work, manuscriptSpec());

        JsonNode result = setRecommended(admin, work, manuscript);

        assertThat(strings(result.path("warnings"))).contains("MANUSCRIPT");
        assertThat(recommendedIdOf(admin, work)).isEqualTo(manuscript);
    }

    // ===== 독주 문턱: nonSolo 는 추천이 될 수 없다 =====

    @Test
    @DisplayName("혼자 칠 수 없는 판본(nonSolo)은 수동으로도 추천이 될 수 없다 — 400 이고 추천·이력이 그대로다")
    void non_solo_edition_cannot_be_recommended_manually() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long current = makeReady(admin, work);
        int historyBefore = recommendation(admin, work).path("historyCount").asInt();
        Map<String, Object> flagged = firstPrintSpec();
        flagged.put("nonSolo", true);
        long fourHands = fileEdition(admin, work, flagged);

        adminPut(admin, "/api/admin/works/{workId}/recommended-edition",
                recommendBody(fourHands, "BETTER_READABILITY", null, null), work)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BUSINESS_RULE_VIOLATION"))
                .andExpect(jsonPath("$.message").value("혼자 칠 수 없는 판본이라 추천으로 지정할 수 없어요"));

        assertThat(recommendedIdOf(admin, work)).isEqualTo(current);
        assertThat(recommendation(admin, work).path("historyCount").asInt()).isEqualTo(historyBefore);
    }

    // ===== 공개 가드: 추천이 혼자 칠 수 없는 판본인 곡은 공개로 풀 수 없다 =====

    @Test
    @DisplayName("추천이 nonSolo 인 곡을 숨김 → 공개로 바꾸려 하면 400 — 4手 원곡이 추천인 채 공개되지 않는다 (9-D 1)")
    void work_whose_recommendation_is_non_solo_cannot_be_made_public() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long fourHands = makeReady(admin, work);
        setWorkHidden(admin, work, true);
        // 4手 판본임을 나중에 알게 된 상황 — 이미 추천인 판본에 표시를 단다(표시 자체는 막지 않는다)
        Map<String, Object> flag = editionSaveBodyFrom(getEdition(admin, fourHands));
        flag.put("nonSolo", true);
        adminPut(admin, "/api/admin/editions/{id}", flag, fourHands).andExpect(status().isOk());

        Map<String, Object> unhide = workSaveBodyFrom(getWork(admin, work));
        unhide.put("hidden", false);
        adminPut(admin, "/api/admin/works/{id}", unhide, work)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BUSINESS_RULE_VIOLATION"))
                .andExpect(jsonPath("$.message").value("추천 판본이 혼자 칠 수 없는 악보라 공개할 수 없어요 — 독주용 판본을 추천으로 지정해 주세요"));

        assertThat(getWork(admin, work).path("hidden").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("독주용 판본을 추천으로 지정한 뒤에는 공개할 수 있다 — 숨김 해제의 정상 경로")
    void work_can_be_made_public_after_a_solo_edition_is_recommended() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long fourHands = makeReady(admin, work);
        setWorkHidden(admin, work, true);
        Map<String, Object> flag = editionSaveBodyFrom(getEdition(admin, fourHands));
        flag.put("nonSolo", true);
        adminPut(admin, "/api/admin/editions/{id}", flag, fourHands).andExpect(status().isOk());

        long solo = fileEdition(admin, work, editedSpec());
        setRecommended(admin, work, solo);

        Map<String, Object> unhide = workSaveBodyFrom(getWork(admin, work));
        unhide.put("hidden", false);
        adminPut(admin, "/api/admin/works/{id}", unhide, work).andExpect(status().isOk());
        assertThat(getWork(admin, work).path("hidden").asBoolean(true)).isFalse();
    }

    @Test
    @DisplayName("추천이 없거나 일반 판본인 곡의 숨김 해제는 이 가드와 무관하다 — 기존 동작 유지")
    void guard_does_not_affect_ordinary_unhiding() throws Exception {
        Tokens admin = loginAdmin();
        long withoutRecommendation = newWork(admin);
        setWorkHidden(admin, withoutRecommendation, true);
        setWorkHidden(admin, withoutRecommendation, false);

        long ordinary = newWork(admin);
        makeReady(admin, ordinary);
        setWorkHidden(admin, ordinary, true);
        setWorkHidden(admin, ordinary, false);

        assertThat(getWork(admin, ordinary).path("hidden").asBoolean(true)).isFalse();
    }
}
