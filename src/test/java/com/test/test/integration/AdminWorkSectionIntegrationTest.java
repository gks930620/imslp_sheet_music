package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.AdminApiTestSupport;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자가 곡의 악기 구분을 정하는 유일한 경로 — TDD Red (02_API_명세서 §4-8-1, 01_ERD §3-3,
 * 2026-09-23 senior-dev — 기획 04 §9 8-7 "구분 배정은 구분을 여는 시점의 과제, 곡마다 사람이 본다").
 *
 * <p>{@code collectionGuide} 왕복 사고({@code AdminWorkCollectionGuideIntegrationTest})와 같은 함정이 있다 —
 * PUT 은 전체 교체이므로 응답에 필드가 있어야 하고, 폼(테스트에서는 {@code workSaveBodyFrom})이 그 값을
 * 들고 있다가 되돌려 보내야 한다. 그렇지 않으면 관리자가 바이올린 곡을 "제목만 고쳐 저장"해도 section 이
 * 조용히 PIANO 로 되돌아간다.
 */
class AdminWorkSectionIntegrationTest extends AdminApiTestSupport {

    @Test
    @DisplayName("생성 시 section 을 명시하면 그 값으로 저장되고 상세 응답에도 실려 온다")
    void creatingWithExplicitSection_persistsAndReturnsIt() throws Exception {
        Tokens admin = loginAdmin();
        long composerId = createComposer(admin);
        Map<String, Object> body = workBody(composerId, "바이올린곡 " + uniq(), "Violin Piece " + uniq());
        body.put("section", "VIOLIN");

        JsonNode created = data(adminPost(admin, "/api/admin/works", body).andExpect(status().isCreated()));
        assertThat(created.path("section").asText()).isEqualTo("VIOLIN");

        long workId = created.path("id").asLong();
        assertThat(getWork(admin, workId).path("section").asText()).isEqualTo("VIOLIN");
    }

    @Test
    @DisplayName("section 을 생략하면 PIANO 다 — 엔티티 기본값과 같은 규칙(회귀)")
    void omittingSection_defaultsToPiano() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));

        assertThat(getWork(admin, workId).path("section").asText()).isEqualTo("PIANO");
    }

    @Test
    @DisplayName("대소문자를 무시한다 — 02 §0-7 과 같은 파서")
    void sectionIsCaseInsensitive() throws Exception {
        Tokens admin = loginAdmin();
        long composerId = createComposer(admin);
        Map<String, Object> body = workBody(composerId, "바이올린소문자곡 " + uniq(), "Violin Lowercase " + uniq());
        body.put("section", "violin");

        JsonNode created = data(adminPost(admin, "/api/admin/works", body).andExpect(status().isCreated()));
        assertThat(created.path("section").asText()).isEqualTo("VIOLIN");
    }

    @Test
    @DisplayName("정의되지 않은 section 값은 400 이다")
    void undefinedSection_isRejected() throws Exception {
        Tokens admin = loginAdmin();
        long composerId = createComposer(admin);
        Map<String, Object> body = workBody(composerId, "이상한구분곡 " + uniq(), "Weird Section " + uniq());
        body.put("section", "CELLO");

        adminPost(admin, "/api/admin/works", body).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("상세 응답으로 만든 PUT 본문(= 관리 화면 폼 왕복)이 바이올린 곡의 section 을 지우지 않는다")
    void adminFormRoundTrip_keepsSection() throws Exception {
        Tokens admin = loginAdmin();
        long composerId = createComposer(admin);
        Map<String, Object> body = workBody(composerId, "바이올린왕복곡 " + uniq(), "Violin RoundTrip " + uniq());
        body.put("section", "VIOLIN");
        long workId = createWork(admin, body);

        JsonNode before = getWork(admin, workId);
        assertThat(before.path("section").asText()).isEqualTo("VIOLIN");

        // 관리자가 상세 화면에서 제목만 고치고 저장한다 — 폼은 상세 응답에 있는 필드만 들고 있다
        Map<String, Object> form = workSaveBodyFrom(before);
        form.put("titleKo", "바이올린왕복곡(수정) " + uniq());
        JsonNode saved = data(adminPut(admin, "/api/admin/works/{id}", form, workId).andExpect(status().isOk()));

        assertThat(saved.path("section").asText()).isEqualTo("VIOLIN");
        assertThat(getWork(admin, workId).path("section").asText()).isEqualTo("VIOLIN");
    }

    @Test
    @DisplayName("전체 교체 계약 그대로 — 본문에서 section 을 빼면 PIANO 로 돌아간다(지울 수 있다기보다 기본값으로 리셋)")
    void omittingItOnUpdate_resetsToPiano() throws Exception {
        Tokens admin = loginAdmin();
        long composerId = createComposer(admin);
        Map<String, Object> body = workBody(composerId, "구분리셋곡 " + uniq(), "Section Reset " + uniq());
        body.put("section", "VIOLIN");
        long workId = createWork(admin, body);
        assertThat(getWork(admin, workId).path("section").asText()).isEqualTo("VIOLIN");

        body.remove("section");
        JsonNode saved = data(adminPut(admin, "/api/admin/works/{id}", body, workId).andExpect(status().isOk()));
        assertThat(saved.path("section").asText()).isEqualTo("PIANO");
    }
}
