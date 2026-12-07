package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.AdminApiTestSupport;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 곡 설명 {@code description} — 02 §3-3·§4-7·§4-8·§0-6, 01_ERD §3-3, 기획 `01` §18-4 (2026-11-27 신설, <b>Red</b>).
 *
 * <p>주인 요구: "상세설명에서는 곡에 대한 간단한 설명이 있었음 좋겠음." 우리가 직접 쓴 한국어 1~2문장을
 * 곡마다 하나 들고 있는다(출처를 가져오지 않는 이유는 기획 §18-4-1).
 *
 * <p>이 계약이 잡는 것 넷:
 * <ol>
 *   <li><b>공개 곡 상세가 내려준다</b> — 없으면 null(모든 곡에 있는 값이 아니다).</li>
 *   <li><b>관리자가 고친다</b> — §4-7 로 읽고 §4-8 전체 교체로 저장한다. <b>폼 왕복에서 사라지면 안 된다</b>
 *       (section 이 그렇게 한 번 조용히 PIANO 로 되돌아간 적이 있다 — {@code workSaveBodyFrom} 주석).</li>
 *   <li><b>200자 상한</b>(§0-6 — 컬럼 길이가 곧 API 상한). 실제 원고는 52~126자(평균 90)라 상한에 여유가 있다.</li>
 *   <li><b>검색 카드에는 싣지 않는다</b> — 한 화면에 20장이고 화면이 쓰지 않는다(02 §2-2 그대로).</li>
 * </ol>
 *
 * <p>시드 적재(103곡)는 {@code seed/works.csv} + 1회 백필이다(01_ERD §6, 03 §35) — 테스트도 같은 CSV 를 읽으므로
 * ({@code app.seed.enabled: true}) 시드 곡으로 직접 검증한다.
 */
class WorkDescriptionApiIntegrationTest extends AdminApiTestSupport {

    private static final int MAX = 200;
    private static final String SAMPLE =
            "세 악장을 모두 치면 15분쯤 되고, 느리고 어두운 1악장이 가장 널리 알려져 있어요.";

    // ===== 공개 곡 상세 (§3-3) =====

    @Test
    @DisplayName("공개 곡 상세가 description 을 그대로 내려준다 (서버가 조립하지 않는다)")
    void publicDetail_carriesDescription() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWorkWithDescription(admin, SAMPLE);

        mockMvc.perform(get("/api/works/{id}", workId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value(SAMPLE));
    }

    @Test
    @DisplayName("설명이 없는 곡은 description 이 null — 모든 곡이 가진 값이 아니다")
    void publicDetail_nullWhenAbsent() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWorkWithDescription(admin, null);

        // DTO 는 null 을 그대로 직렬화한다(ErrorResponse 만 NON_NULL) — "키가 없다" 가 아니라 "값이 null" 이다
        assertThat(getJsonData("/api/works/" + workId).path("description").asText(null)).isNull();
    }

    @Test
    @DisplayName("시드 곡(월광)은 설명을 갖고 들어온다 — seed/works.csv + 1회 백필(01_ERD §6)")
    void seededWork_hasDescription() throws Exception {
        long workId = seedWorkId("월광", "Piano Sonata No.14, Op.27 No.2");

        JsonNode data = getJsonData("/api/works/" + workId);

        String description = data.path("description").asText(null);
        assertThat(description).as("시드 설명").isNotBlank();
        assertThat(description.length()).as("설명 길이(공백 포함)").isLessThanOrEqualTo(MAX);
        // 기획 `01` §18-4-2 — 어미는 ~예요/~어요 한 가지로 통일한다
        assertThat(description).as("어미").endsWith("요.");
    }

    @Test
    @DisplayName("검색 카드(WorkSummaryDTO)에는 description 이 없다 — 한 화면 20장에 싣지 않는다")
    void searchSummary_hasNoDescription() throws Exception {
        JsonNode content = getJsonData("/api/works/search?q=월광").path("works").path("content");

        assertThat(content).isNotEmpty();
        for (JsonNode item : content) {
            assertThat(item.has("description")).as("id=%s", item.path("id")).isFalse();
        }
    }

    // ===== 관리자 (§4-7 · §4-8) =====

    @Test
    @DisplayName("관리 곡 상세(§4-7)에 description 이 있고, 폼 왕복(§4-8 전체 교체)에서 사라지지 않는다")
    void adminDetail_andFormRoundTrip() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWorkWithDescription(admin, SAMPLE);

        JsonNode detail = data(adminGet(admin, "/api/admin/works/{id}", workId).andExpect(status().isOk()));
        assertThat(detail.path("description").asText()).isEqualTo(SAMPLE);

        // 설명을 건드리지 않는 저장(제목만 수정) — 그래도 값이 남아 있어야 한다
        Map<String, Object> body = workSaveBodyFrom(detail);
        body.put("titleKo", "제목만 바꾼 곡");
        adminPut(admin, "/api/admin/works/{id}", body, workId).andExpect(status().isOk());

        mockMvc.perform(get("/api/works/{id}", workId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.titleKo").value("제목만 바꾼 곡"))
                .andExpect(jsonPath("$.data.description").value(SAMPLE));
    }

    @Test
    @DisplayName("관리자가 설명을 고치고 지울 수 있다 — 공백만 보내면 null 로 저장(trim)")
    void adminCanEditAndClear() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWorkWithDescription(admin, SAMPLE);

        Map<String, Object> body = workSaveBodyFrom(
                data(adminGet(admin, "/api/admin/works/{id}", workId).andExpect(status().isOk())));
        body.put("description", "  고친 설명이에요.  ");
        adminPut(admin, "/api/admin/works/{id}", body, workId).andExpect(status().isOk());
        mockMvc.perform(get("/api/works/{id}", workId))
                .andExpect(jsonPath("$.data.description").value("고친 설명이에요."));

        body.put("description", "   ");
        adminPut(admin, "/api/admin/works/{id}", body, workId).andExpect(status().isOk());
        assertThat(getJsonData("/api/works/" + workId).path("description").asText(null)).isNull();
    }

    // ===== 길이 상한 (§0-6) =====

    @Test
    @DisplayName("정확히 200자는 통과하고 201자는 400 VALIDATION_ERROR field=description")
    void maxLength_boundary() throws Exception {
        Tokens admin = loginAdmin();

        long ok = createWorkWithDescription(admin, "가".repeat(MAX));
        mockMvc.perform(get("/api/works/{id}", ok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value("가".repeat(MAX)));

        Map<String, Object> tooLong = workBody(admin, "설명 길이 초과", "Zz Description Too Long " + uniq());
        tooLong.put("description", "가".repeat(MAX + 1));
        adminPost(admin, "/api/admin/works", tooLong)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("description")))
                .andExpect(jsonPath("$.errors[*].message", hasItem("200자를 넘을 수 없어요")));
    }

    // ===== 헬퍼 =====

    private long createWorkWithDescription(Tokens admin, String description) throws Exception {
        Map<String, Object> body = workBody(admin, "설명 있는 곡", "Zz Described Work " + uniq());
        body.put("description", description);
        return createWork(admin, body);
    }

    /** {@link AdminApiTestSupport#workBody(long, String, String)} + 작곡가 1명. */
    private Map<String, Object> workBody(Tokens admin, String titleKo, String titleOriginal) throws Exception {
        return workBody(createComposer(admin), titleKo, titleOriginal);
    }

    private long seedWorkId(String q, String titleOriginal) throws Exception {
        for (JsonNode item : getJsonData("/api/works/search?q=" + q).path("works").path("content")) {
            if (titleOriginal.equals(item.path("titleOriginal").asText())) {
                return item.path("id").asLong();
            }
        }
        throw new AssertionError("시드 곡을 찾지 못함: " + titleOriginal);
    }

    private JsonNode getJsonData(String url) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get(url))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString())
                .path("data");
    }
}
