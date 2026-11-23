package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.PracticeTestSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 판본 성격 배지 노출·독주 표시·준비 중 곡의 IMSLP 후보 (기획 07 §1-4·§3-3·§6, 설계 02 §2-3·§3-3·§5-2·§5-4) — TDD Red.
 *
 * <p>{@code editionNature}(MODERN / PRINTED / MANUSCRIPT)는 <b>계산값</b>이다 — DB 컬럼이 아니고 저장 요청 DTO 에도 없다.
 * 같은 필드가 {@code EditionDTO}(공개)와 그것을 상속한 {@code AdminEditionDTO}(관리)에 함께 실린다.
 * 계층 계산식 자체는 {@code PracticeTierTest} 가 덮고, 여기서는 <b>응답에 실리는지·입력을 무시하는지</b>를 본다.
 */
class EditionNatureApiIntegrationTest extends PracticeTestSupport {

    private JsonNode publicDetail(long workId) throws Exception {
        return data(mockMvc.perform(get("/api/works/{id}", workId)).andExpect(status().isOk()));
    }

    private List<Long> ids(JsonNode editions) {
        List<Long> list = new ArrayList<>();
        editions.forEach(e -> list.add(e.path("id").asLong()));
        return list;
    }

    private JsonNode byId(JsonNode editions, long id) {
        for (JsonNode e : editions) {
            if (e.path("id").asLong() == id) {
                return e;
            }
        }
        throw new AssertionError("판본 " + id + " 이 응답에 없음: " + editions);
    }

    // ===== editionNature =====

    @Test
    @DisplayName("공개 곡 상세: 추천 카드와 다른 판본 줄에 editionNature 가 실린다 (9-B 2·3)")
    void public_work_detail_carries_edition_nature_on_recommended_and_other_editions() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long modern = fileEdition(admin, work, modernSpec());
        long printed = fileEdition(admin, work, editedSpec());
        long manuscript = fileEdition(admin, work, manuscriptSpec());
        setRecommended(admin, work, modern);

        JsonNode data = publicDetail(work);

        assertThat(data.path("recommendedEdition").path("id").asLong()).isEqualTo(modern);
        assertThat(data.path("recommendedEdition").path("editionNature").asText()).isEqualTo("MODERN");
        assertThat(byId(data.path("otherEditions"), printed).path("editionNature").asText()).isEqualTo("PRINTED");
        assertThat(byId(data.path("otherEditions"), manuscript).path("editionNature").asText())
                .as("이미 파일을 가진 자필 원고는 지우지 않고 다른 판본에 배지와 함께 남는다 (기획 07 §4-3)")
                .isEqualTo("MANUSCRIPT");
    }

    @Test
    @DisplayName("관리 응답(AdminEditionDTO)에도 같은 값이 실린다 — EditionDTO 를 상속하므로 한 번 계산한다")
    void admin_edition_dto_carries_the_same_field() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long modern = fileEdition(admin, work, modernSpec());
        long first = fileEdition(admin, work, firstPrintSpec());
        long manuscript = fileEdition(admin, work, manuscriptSpec());

        assertThat(getEdition(admin, modern).path("editionNature").asText()).isEqualTo("MODERN");
        assertThat(getEdition(admin, first).path("editionNature").asText()).isEqualTo("PRINTED");
        assertThat(getEdition(admin, manuscript).path("editionNature").asText()).isEqualTo("MANUSCRIPT");
    }

    @Test
    @DisplayName("editionNature 는 입력 항목이 아니다 — 저장 요청에 실어도 무시하고 계산값을 돌려준다")
    void edition_nature_cannot_be_set_by_the_client() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long printed = fileEdition(admin, work, editedSpec());

        Map<String, Object> body = editionSaveBodyFrom(getEdition(admin, printed));
        body.put("editionNature", "MANUSCRIPT");
        JsonNode saved = data(adminPut(admin, "/api/admin/editions/{id}", body, printed).andExpect(status().isOk()));

        assertThat(saved.path("editionNature").asText()).isEqualTo("PRINTED");
    }

    @Test
    @DisplayName("저장하면 성격도 다시 계산된다 — 표기를 고치면 배지가 따라온다")
    void edition_nature_follows_the_saved_values() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long id = fileEdition(admin, work, editedSpec());
        assertThat(getEdition(admin, id).path("editionNature").asText()).isEqualTo("PRINTED");

        Map<String, Object> body = editionSaveBodyFrom(getEdition(admin, id));
        body.putAll(manuscriptSpec());
        JsonNode saved = data(adminPut(admin, "/api/admin/editions/{id}", body, id).andExpect(status().isOk()));

        assertThat(saved.path("editionNature").asText()).isEqualTo("MANUSCRIPT");
    }

    // ===== nonSolo (혼자 칠 수 없는 판본: 4手·두 대 피아노·반주보) =====

    @Test
    @DisplayName("nonSolo 의 기본값은 false 이고, 저장하면 관리 응답에 실린다")
    void non_solo_defaults_to_false_and_is_stored() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long normal = fileEdition(admin, work, editedSpec());
        Map<String, Object> flagged = editedSpec();
        flagged.put("nonSolo", true);
        long fourHands = fileEdition(admin, work, flagged);

        assertThat(getEdition(admin, normal).path("nonSolo").asBoolean(true)).isFalse();
        assertThat(getEdition(admin, fourHands).path("nonSolo").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("PUT 에서 nonSolo 를 빼면 바뀌지 않는다 — 전체 교체 PUT 이 표시를 조용히 지우지 않는다")
    void omitting_non_solo_on_put_keeps_the_stored_value() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        Map<String, Object> flagged = editedSpec();
        flagged.put("nonSolo", true);
        long id = fileEdition(admin, work, flagged);

        // editionSaveBodyFrom 은 nonSolo 를 싣지 않는다 — 옛 클라이언트가 보내는 본문과 같다
        Map<String, Object> body = editionSaveBodyFrom(getEdition(admin, id));
        body.put("pageCount", 9);
        adminPut(admin, "/api/admin/editions/{id}", body, id).andExpect(status().isOk());

        assertThat(getEdition(admin, id).path("nonSolo").asBoolean()).isTrue();

        Map<String, Object> cleared = editionSaveBodyFrom(getEdition(admin, id));
        cleared.put("nonSolo", false);
        adminPut(admin, "/api/admin/editions/{id}", cleared, id).andExpect(status().isOk());
        assertThat(getEdition(admin, id).path("nonSolo").asBoolean(true)).isFalse();
    }

    @Test
    @DisplayName("사용자 화면 어디에도 nonSolo 판본이 나오지 않는다 — 다른 판본 목록과 받을 수 있는 다른 판본 수 (9-D 3)")
    void non_solo_editions_are_hidden_from_other_editions_and_counts() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long recommended = fileEdition(admin, work, modernSpec());
        long other = fileEdition(admin, work, editedSpec());
        Map<String, Object> flagged = firstPrintSpec();
        flagged.put("nonSolo", true);
        long fourHands = fileEdition(admin, work, flagged);
        setRecommended(admin, work, recommended);

        JsonNode data = publicDetail(work);

        assertThat(ids(data.path("otherEditions"))).containsExactly(other).doesNotContain(fourHands);
        assertThat(data.path("downloadableOtherCount").asInt()).isEqualTo(1);
        // 다운로드 자체도 닫는다 — 목록에서만 빼면 주소를 아는 사람이 받는다
        mockMvc.perform(get("/api/editions/{id}/download", fourHands)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("관리 화면은 nonSolo 판본도 그대로 보여 준다 — 관리자가 표시를 풀 수 있어야 한다")
    void admin_still_sees_non_solo_editions() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        Map<String, Object> flagged = firstPrintSpec();
        flagged.put("nonSolo", true);
        long fourHands = fileEdition(admin, work, flagged);

        assertThat(ids(getWork(admin, work).path("editions"))).contains(fourHands);
    }

    // ===== 준비 중 곡의 IMSLP 후보 링크 =====

    @Test
    @DisplayName("준비 중 곡의 imslpCandidateEdition 은 순위 1위다 — 다운로드가 가장 많은 자필 원고로 보내지 않는다")
    void imslp_candidate_follows_the_practice_ranking_and_skips_manuscripts() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        long manuscript = infoEdition(admin, work, manuscriptSpec());
        long firstPrint = infoEdition(admin, work, firstPrintSpec());
        long modern = infoEdition(admin, work, modernSpec());
        setImslpDownloadCount(manuscript, 999_999);
        setImslpDownloadCount(firstPrint, 90_000);
        setImslpDownloadCount(modern, 10);

        JsonNode data = publicDetail(work);

        assertThat(data.path("recommendedEdition").isNull()).isTrue();
        assertThat(data.path("imslpCandidateEdition").path("id").asLong()).isEqualTo(modern);
        assertThat(data.path("imslpCandidateEdition").path("editionNature").asText()).isEqualTo("MODERN");
    }

    @Test
    @DisplayName("자필 원고뿐이면 imslpCandidateEdition 은 null — 화면이 작품 페이지로 폴백한다")
    void imslp_candidate_is_null_when_only_manuscripts_exist() throws Exception {
        Tokens admin = loginAdmin();
        long work = newWork(admin);
        infoEdition(admin, work, manuscriptSpec());

        JsonNode data = publicDetail(work);

        assertThat(data.path("imslpCandidateEdition").isNull()).isTrue();
    }
}
