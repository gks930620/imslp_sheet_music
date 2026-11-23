package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.PracticeTestSupport;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 연습용 기준 재선정 — 미리보기·실행·되돌리기 (기획 07 §7, 설계 02 §5-14) — TDD Red.
 *
 * <p>기획 06 §4-2 의 안전 조건 네 가지가 이 파일의 뼈대다: ① <b>사람이 고른 곡은 건드리지 않는다</b>(C 묶음 불가침)
 * ② <b>미리보기는 읽기다</b>(실행 전에는 아무것도 안 바뀐다) ③ <b>이력에 "자동 재지정" 한 줄</b>(이전 근거는 지우지 않는다)
 * ④ <b>실행 단위 되돌리기</b>(그 사이 사람이 바꾼 곡은 되돌리지 않는다).
 *
 * <p>※ 1단계(파일 받기)는 {@code PracticeFetchTargetsIntegrationTest} 가 덮는다. 여기서는 파일이 이미 있는 상태에서 시작한다.
 * 파일이 있고 판정이 FREE 인 후보만 "새 추천" 이 될 수 있다 — 판정이 안 된 후보는 {@code needsJudgmentCount} 로만 센다.
 *
 * <p>묶음 분류는 곡의 <b>맨 위 근거 줄</b>로 한다: 줄 없음 → B(기록 없음), 사람(ADMIN) → C, 자동(AUTO) → A,
 * 단 재선정을 되돌린 줄({@code PRACTICE_TIER_UNDO})은 C 로 본다(되돌린 것은 사람의 판단이라 다시 건드리지 않는다).
 */
class PracticeReselectIntegrationTest extends PracticeTestSupport {

    private static final String PREVIEW_URL = "/api/admin/reselect/preview";
    private static final String APPLY_URL = "/api/admin/reselect/apply";
    private static final String UNDO_URL = "/api/admin/reselect/undo";

    /** 곡 7개 시나리오 — 각 곡이 서로 다른 분기를 대표한다. */
    private record Scenario(long autoWork, long autoOld, long autoModern,
                            long noRecordWork, long noRecordOld, long noRecordModern,
                            long humanWork, long humanOld, long humanModern,
                            long unchangedWork, long unchangedBest,
                            long needsJudgmentWork, long needsJudgmentCandidate,
                            long manuscriptWork, long manuscriptEdition,
                            long hiddenWork) {
    }

    private Scenario scenario(Tokens admin) throws Exception {
        long composer = createComposer(admin);

        // W1 AUTO — 자동으로 골랐다(옛 인쇄본). 나중에 현대 조판이 생긴다 → 바뀔 곡
        long autoWork = newWork(admin, composer);
        long autoOld = fileEdition(admin, autoWork, editedSpec());
        // W4 변화 없음 — 처음부터 현대 조판이 1위
        long unchangedWork = newWork(admin, composer);
        long unchangedBest = fileEdition(admin, unchangedWork, modernSpec());
        fileEdition(admin, unchangedWork, editedSpec());
        // W5 판정 필요 — 자동으로 골랐고, 나중에 파일은 있지만 판정 안 된 현대 조판이 생긴다
        long needsJudgmentWork = newWork(admin, composer);
        fileEdition(admin, needsJudgmentWork, editedSpec());
        // W7 숨김 — 자동으로 골랐고, 나중에 현대 조판이 생기고, 숨긴다
        long hiddenWork = newWork(admin, composer);
        fileEdition(admin, hiddenWork, editedSpec());

        autoJudge(admin);   // 위 곡들에 자동 지정 근거(AUTO)가 쌓인다

        long autoModern = fileEdition(admin, autoWork, modernSpec());
        long needsJudgmentCandidate = unjudgedFileEdition(admin, needsJudgmentWork, modernSpec());
        fileEdition(admin, hiddenWork, modernSpec());
        setWorkHidden(admin, hiddenWork, true);

        // W2 기록 없음 — 추천은 있는데 근거 줄이 없다(실데이터 42곡의 상태)
        long noRecordWork = newWork(admin, composer);
        long noRecordOld = fileEdition(admin, noRecordWork, editedSpec());
        setRecommended(admin, noRecordWork, noRecordOld);
        clearRecommendationLog(noRecordWork);
        long noRecordModern = fileEdition(admin, noRecordWork, modernSpec());

        // W3 사람이 골랐다 — 불가침
        long humanWork = newWork(admin, composer);
        long humanOld = fileEdition(admin, humanWork, editedSpec());
        setRecommended(admin, humanWork, humanOld);
        long humanModern = fileEdition(admin, humanWork, modernSpec());

        // W6 자필 원고만 추천 중(월광 사례) — 대체할 판본이 없다. 기록 없음
        long manuscriptWork = newWork(admin, composer);
        long manuscriptEdition = fileEdition(admin, manuscriptWork, manuscriptSpec());
        setRecommended(admin, manuscriptWork, manuscriptEdition);
        clearRecommendationLog(manuscriptWork);

        return new Scenario(autoWork, autoOld, autoModern, noRecordWork, noRecordOld, noRecordModern,
                humanWork, humanOld, humanModern, unchangedWork, unchangedBest,
                needsJudgmentWork, needsJudgmentCandidate, manuscriptWork, manuscriptEdition, hiddenWork);
    }

    private JsonNode preview(Tokens admin) throws Exception {
        return data(adminGet(admin, PREVIEW_URL).andExpect(status().isOk()));
    }

    private JsonNode apply(Tokens admin, long... workIds) throws Exception {
        List<Long> ids = new ArrayList<>();
        for (long id : workIds) {
            ids.add(id);
        }
        return data(adminPost(admin, APPLY_URL, json("workIds", ids)).andExpect(status().isOk()));
    }

    private JsonNode undo(Tokens admin, String batchId) throws Exception {
        return data(adminPost(admin, UNDO_URL, json("batchId", batchId)).andExpect(status().isOk()));
    }

    private JsonNode itemOf(JsonNode preview, long workId) {
        for (JsonNode item : preview.path("items")) {
            if (item.path("workId").asLong() == workId) {
                return item;
            }
        }
        return null;
    }

    private List<Long> itemWorkIds(JsonNode preview) {
        List<Long> ids = new ArrayList<>();
        preview.path("items").forEach(item -> ids.add(item.path("workId").asLong()));
        return ids;
    }

    // ===== 미리보기 (9-C 2·3·4·7) =====

    @Test
    @DisplayName("미리보기는 바뀔 곡만 나열한다 — 사람이 고른 곡·변화 없는 곡·판정 안 된 후보뿐인 곡·숨긴 곡은 나오지 않는다")
    void preview_lists_only_works_that_would_change_and_never_human_chosen_ones() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);

        JsonNode preview = preview(admin);

        assertThat(itemWorkIds(preview)).containsExactlyInAnyOrder(s.autoWork, s.noRecordWork, s.manuscriptWork);
        assertThat(itemOf(preview, s.humanWork)).as("사람이 고른 곡은 목록에 하나도 나오지 않는다 (9-C 2)").isNull();
        assertThat(itemOf(preview, s.unchangedWork)).as("새 추천이 지금 추천과 같으면 나오지 않는다").isNull();
        assertThat(itemOf(preview, s.needsJudgmentWork)).as("후보가 FREE 가 아니면 대상이 아니다").isNull();
        assertThat(itemOf(preview, s.hiddenWork)).as("숨긴 곡은 대상이 아니다").isNull();

        assertThat(preview.path("changeCount").asInt()).isEqualTo(3);
        assertThat(preview.path("autoCount").asInt()).isEqualTo(1);
        assertThat(preview.path("noRecordCount").asInt()).isEqualTo(2);
        assertThat(preview.path("excludedHumanCount").asInt()).as("목록에서 뺀 사람이 고른 곡 수").isEqualTo(1);
        assertThat(preview.path("needsJudgmentCount").asInt()).as("'열려면 판정이 필요해요' 건수").isEqualTo(1);
    }

    @Test
    @DisplayName("묶음: 자동으로 골랐어요(A)는 기본 체크, 기록 없음(B)은 기본 체크 해제 (9-C 3)")
    void preview_groups_and_default_checks() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);

        JsonNode preview = preview(admin);

        JsonNode auto = itemOf(preview, s.autoWork);
        assertThat(auto.path("group").asText()).isEqualTo("AUTO");
        assertThat(auto.path("defaultChecked").asBoolean()).isTrue();
        JsonNode noRecord = itemOf(preview, s.noRecordWork);
        assertThat(noRecord.path("group").asText()).isEqualTo("NO_RECORD");
        assertThat(noRecord.path("defaultChecked").asBoolean(true)).isFalse();
        JsonNode manuscript = itemOf(preview, s.manuscriptWork);
        assertThat(manuscript.path("group").asText()).isEqualTo("NO_RECORD");
        assertThat(manuscript.path("defaultChecked").asBoolean(true)).isFalse();
    }

    @Test
    @DisplayName("한 줄에는 지금 추천 → 새 추천이 성격·연도와 함께 실리고, 받아 간 사람 표시가 있다 (9-C 7)")
    void preview_item_shows_current_and_next_with_nature() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        // 받아 간 사람이 있는 곡: 다운로드 기록을 만든다
        mockMvc.perform(get("/api/editions/{id}/download", s.autoOld)).andExpect(status().isOk());

        JsonNode item = itemOf(preview(admin), s.autoWork);

        assertThat(item.path("action").asText()).isEqualTo("REPLACE");
        assertThat(item.path("current").path("editionId").asLong()).isEqualTo(s.autoOld);
        assertThat(item.path("current").path("editionNature").asText()).isEqualTo("PRINTED");
        assertThat(item.path("current").path("publishYear").asInt()).isEqualTo(1900);
        assertThat(item.path("next").path("editionId").asLong()).isEqualTo(s.autoModern);
        assertThat(item.path("next").path("editionNature").asText()).isEqualTo("MODERN");
        assertThat(item.path("next").path("publishYear").asInt()).isEqualTo(2015);
        assertThat(item.path("hasDownloadHistory").asBoolean()).isTrue();
        assertThat(item.path("titleKo").asText()).isNotBlank();
        assertThat(itemOf(preview(admin), s.noRecordWork).path("hasDownloadHistory").asBoolean(true)).isFalse();
    }

    @Test
    @DisplayName("자필 원고만 추천 중인 곡은 '내리기'(CLEAR)로 나온다 — 새 추천이 없다 (월광)")
    void preview_marks_a_manuscript_only_recommendation_as_clear() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);

        JsonNode item = itemOf(preview(admin), s.manuscriptWork);

        assertThat(item.path("action").asText()).isEqualTo("CLEAR");
        assertThat(item.path("current").path("editionId").asLong()).isEqualTo(s.manuscriptEdition);
        assertThat(item.path("current").path("editionNature").asText()).isEqualTo("MANUSCRIPT");
        assertThat(item.path("next").isNull()).isTrue();
    }

    @Test
    @DisplayName("미리보기만으로는 어떤 곡의 추천도 이력도 바뀌지 않는다 (9-C 4)")
    void preview_changes_nothing() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        long[] works = {s.autoWork, s.noRecordWork, s.humanWork, s.manuscriptWork};
        List<Long> recommendationsBefore = new ArrayList<>();
        List<Integer> historyBefore = new ArrayList<>();
        for (long work : works) {
            recommendationsBefore.add(recommendedIdOf(admin, work));
            historyBefore.add(recommendation(admin, work).path("historyCount").asInt());
        }

        preview(admin);
        preview(admin);

        for (int i = 0; i < works.length; i++) {
            assertThat(recommendedIdOf(admin, works[i])).isEqualTo(recommendationsBefore.get(i));
            assertThat(recommendation(admin, works[i]).path("historyCount").asInt()).isEqualTo(historyBefore.get(i));
        }
    }

    // ===== 실행 (9-C 5) =====

    @Test
    @DisplayName("실행: 고른 곡만 바뀌고, 이력에 자동 재지정 한 줄이 쌓이며 이전 근거는 지워지지 않는다")
    void apply_changes_only_the_selected_works_and_appends_one_history_line() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        setImslpDownloadCount(s.autoModern, 47_523);
        int historyBefore = recommendation(admin, s.autoWork).path("historyCount").asInt();

        JsonNode result = apply(admin, s.autoWork, s.noRecordWork, s.humanWork);

        assertThat(result.path("batchId").asText()).isNotBlank();
        assertThat(result.path("changed").asInt()).isEqualTo(2);
        assertThat(recommendedIdOf(admin, s.autoWork)).isEqualTo(s.autoModern);
        assertThat(recommendedIdOf(admin, s.noRecordWork)).isEqualTo(s.noRecordModern);
        assertThat(recommendedIdOf(admin, s.humanWork)).as("사람이 고른 곡은 명시해도 건드리지 않는다").isEqualTo(s.humanOld);
        assertThat(recommendedIdOf(admin, s.manuscriptWork)).as("고르지 않은 곡은 그대로").isEqualTo(s.manuscriptEdition);

        JsonNode skipped = result.path("skipped");
        assertThat(skipped).hasSize(1);
        assertThat(skipped.get(0).path("workId").asLong()).isEqualTo(s.humanWork);
        assertThat(skipped.get(0).path("reason").asText()).isEqualTo("HUMAN_CHOSEN");

        JsonNode summary = recommendation(admin, s.autoWork);
        assertThat(summary.path("historyCount").asInt()).as("이전 근거는 지우지 않고 한 줄만 더한다").isEqualTo(historyBefore + 1);
        JsonNode current = summary.path("current");
        assertThat(current.path("source").asText()).isEqualTo("AUTO");
        assertThat(current.path("action").asText()).isEqualTo("ASSIGNED");
        assertThat(current.path("edition").path("editionId").asLong()).isEqualTo(s.autoModern);
        assertThat(current.path("previousEdition").path("editionId").asLong())
                .as("재선정은 처음 지정이 아니다 — 이전 추천이 남는다").isEqualTo(s.autoOld);
        assertThat(current.path("auto").path("rule").asText()).isEqualTo("PRACTICE_TIER");
        assertThat(current.path("auto").path("candidateCount").asInt()).isEqualTo(2);
        assertThat(current.path("auto").path("rank").asInt()).isEqualTo(1);
        assertThat(current.path("auto").path("imslpDownloadCount").asInt()).isEqualTo(47_523);
        assertThat(current.path("decidedByNickname").isNull()).as("자동이다 — 사람 이름이 없다").isTrue();
    }

    @Test
    @DisplayName("바뀐 곡은 다시 미검수가 된다 — 사람이 새 판본을 본 적이 없다 (기획 06 §0-1)")
    void changed_work_needs_review_again() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        adminPut(admin, "/api/admin/works/{workId}/recommended-edition/review", json("reviewed", true), s.autoWork)
                .andExpect(status().isOk());
        assertThat(getWork(admin, s.autoWork).path("recommendationReviewed").asBoolean()).isTrue();

        apply(admin, s.autoWork);

        assertThat(getWork(admin, s.autoWork).path("recommendationReviewed").asBoolean(true)).isFalse();
    }

    @Test
    @DisplayName("실행은 멱등이다 — 이미 바뀐 곡은 건너뛰고 이력을 또 쌓지 않는다")
    void apply_is_idempotent() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        apply(admin, s.autoWork);
        int historyAfterFirst = recommendation(admin, s.autoWork).path("historyCount").asInt();

        JsonNode second = apply(admin, s.autoWork);

        assertThat(second.path("changed").asInt()).isZero();
        assertThat(second.path("skipped").get(0).path("reason").asText()).isEqualTo("NO_CHANGE");
        assertThat(recommendation(admin, s.autoWork).path("historyCount").asInt()).isEqualTo(historyAfterFirst);
    }

    @Test
    @DisplayName("자필 원고만 추천 중인 곡을 실행하면 추천이 내려가 준비 중이 되고, 원고 파일은 지워지지 않는다 (9-B 5)")
    void apply_clears_a_manuscript_recommendation_but_keeps_the_file() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);

        JsonNode result = apply(admin, s.manuscriptWork);

        assertThat(result.path("changed").asInt()).isEqualTo(1);
        JsonNode work = getWork(admin, s.manuscriptWork);
        assertThat(work.path("recommendedEditionId").isNull()).isTrue();
        assertThat(work.path("status").asText()).isEqualTo("PREPARING");
        assertThat(getEdition(admin, s.manuscriptEdition).path("hasFile").asBoolean()).as("파일은 지우지 않는다").isTrue();

        JsonNode top = recommendation(admin, s.manuscriptWork).path("history").get(0);
        assertThat(top.path("action").asText()).isEqualTo("CLEARED");
        assertThat(top.path("clearedReason").asText()).isEqualTo("NOT_PRACTICE_READY");

        // 사용자 화면: 원고는 다른 판본에 자필 원고 배지와 함께 남는다
        JsonNode publicDetail = data(mockMvc.perform(get("/api/works/{id}", s.manuscriptWork)).andExpect(status().isOk()));
        assertThat(publicDetail.path("recommendedEdition").isNull()).isTrue();
        assertThat(publicDetail.path("status").asText()).isEqualTo("PREPARING");
        assertThat(publicDetail.path("otherEditions").get(0).path("editionNature").asText()).isEqualTo("MANUSCRIPT");
    }

    @Test
    @DisplayName("실행 입력 검증: workIds 가 비면 400, 없는 곡·숨긴 곡은 NOT_ELIGIBLE 로 건너뛴다(에러 아님)")
    void apply_validates_input_and_skips_ineligible_works() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);

        adminPost(admin, APPLY_URL, json("workIds", List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        adminPost(admin, APPLY_URL, json())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        JsonNode result = apply(admin, s.hiddenWork, 999_999_999L);
        assertThat(result.path("changed").asInt()).isZero();
        assertThat(result.path("skipped")).hasSize(2);
        result.path("skipped").forEach(entry -> assertThat(entry.path("reason").asText()).isEqualTo("NOT_ELIGIBLE"));
    }

    // ===== 되돌리기 (9-C 6) =====

    @Test
    @DisplayName("되돌리기: 실행 한 번을 통째로 되돌리고(교체·내리기 모두), 되돌린 것도 이력에 한 줄 남는다")
    void undo_reverts_the_whole_batch_and_leaves_a_history_line() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        String batchId = apply(admin, s.autoWork, s.noRecordWork, s.manuscriptWork).path("batchId").asText();
        int historyAfterApply = recommendation(admin, s.autoWork).path("historyCount").asInt();

        JsonNode result = undo(admin, batchId);

        assertThat(result.path("reverted").asInt()).isEqualTo(3);
        assertThat(result.path("skippedChangedByHuman").asInt()).isZero();
        assertThat(result.path("skippedUnavailable").asInt()).isZero();
        assertThat(recommendedIdOf(admin, s.autoWork)).isEqualTo(s.autoOld);
        assertThat(recommendedIdOf(admin, s.noRecordWork)).isEqualTo(s.noRecordOld);
        assertThat(recommendedIdOf(admin, s.manuscriptWork)).as("내렸던 원고 추천도 복원된다").isEqualTo(s.manuscriptEdition);

        JsonNode summary = recommendation(admin, s.autoWork);
        assertThat(summary.path("historyCount").asInt()).isEqualTo(historyAfterApply + 1);
        assertThat(summary.path("current").path("auto").path("rule").asText()).isEqualTo("PRACTICE_TIER_UNDO");
        assertThat(summary.path("current").path("edition").path("editionId").asLong()).isEqualTo(s.autoOld);
        assertThat(summary.path("current").path("previousEdition").path("editionId").asLong()).isEqualTo(s.autoModern);
    }

    @Test
    @DisplayName("되돌린 곡은 사람의 판단으로 되돌린 것이라 다음 미리보기에 다시 나오지 않는다 (불가침)")
    void undone_works_are_protected_from_the_next_preview() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        String batchId = apply(admin, s.autoWork).path("batchId").asText();
        undo(admin, batchId);

        assertThat(itemOf(preview(admin), s.autoWork)).isNull();
    }

    @Test
    @DisplayName("같은 실행을 두 번 되돌려도 안전하다 — 이미 되돌린 줄은 대상이 아니다")
    void undo_twice_is_safe() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        String batchId = apply(admin, s.autoWork).path("batchId").asText();
        undo(admin, batchId);

        JsonNode second = undo(admin, batchId);

        assertThat(second.path("reverted").asInt()).isZero();
        assertThat(second.path("skippedChangedByHuman").asInt()).isZero();
        assertThat(recommendedIdOf(admin, s.autoWork)).isEqualTo(s.autoOld);
    }

    @Test
    @DisplayName("실행 뒤 관리자가 손으로 바꾼 곡은 되돌리지 않는다 — 사람의 결정이 이기고 건수가 결과에 나온다")
    void undo_does_not_touch_a_work_a_human_changed_after_the_batch() throws Exception {
        Tokens admin = loginAdmin();
        Scenario s = scenario(admin);
        String batchId = apply(admin, s.autoWork, s.noRecordWork).path("batchId").asText();
        long humanPick = fileEdition(admin, s.autoWork, editedSpec());
        setRecommended(admin, s.autoWork, humanPick);

        JsonNode result = undo(admin, batchId);

        assertThat(result.path("reverted").asInt()).isEqualTo(1);
        assertThat(result.path("skippedChangedByHuman").asInt()).isEqualTo(1);
        assertThat(recommendedIdOf(admin, s.autoWork)).as("사람이 바꾼 곡").isEqualTo(humanPick);
        assertThat(recommendedIdOf(admin, s.noRecordWork)).as("그대로였던 곡은 되돌아간다").isEqualTo(s.noRecordOld);
    }

    @Test
    @DisplayName("없는 batchId 는 404, batchId 가 없으면 400")
    void undo_validates_the_batch_id() throws Exception {
        Tokens admin = loginAdmin();

        adminPost(admin, UNDO_URL, json("batchId", "no-such-batch"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"));
        adminPost(admin, UNDO_URL, json())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    // ===== 인가 =====

    @Test
    @DisplayName("재선정 API 는 관리자만 — 비로그인 401, USER 403")
    void reselect_endpoints_require_admin() throws Exception {
        mockMvc.perform(get(PREVIEW_URL))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value("NOT_AUTHENTICATED"));
        mockMvc.perform(post(APPLY_URL).contentType(MediaType.APPLICATION_JSON).content("{\"workIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(UNDO_URL).contentType(MediaType.APPLICATION_JSON).content("{\"batchId\":\"x\"}"))
                .andExpect(status().isUnauthorized());

        Tokens user = loginUser();
        String bearer = "Bearer " + user.accessToken();
        mockMvc.perform(get(PREVIEW_URL).header("Authorization", bearer))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
        mockMvc.perform(post(APPLY_URL).header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"workIds\":[1]}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(UNDO_URL).header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"batchId\":\"x\"}"))
                .andExpect(status().isForbidden());
    }
}
