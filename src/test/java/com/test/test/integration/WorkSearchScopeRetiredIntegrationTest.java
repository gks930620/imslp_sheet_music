package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 검색 기준 {@code in} <b>철회</b> — 02 §3-1(2026-11-27 개정), 기획 04 §0-5·§4-A.
 *
 * <p>주인이 실사용 후 "곡명/작곡가 선택은 의미없는 듯" 이라 판정했고, 검색은 통합(= 옛 {@code ALL})으로 돌아간다.
 * 이 파일이 대체하는 {@code WorkSearchScopeIntegrationTest}(기준별 좁히기 34건)는 삭제했다 — 없어진 기능의 테스트다.
 *
 * <p>여기서 잠그는 것은 <b>철회의 세 가지 사실</b>이다.
 * <ol>
 *   <li><b>{@code in} 은 무시된다</b> — 주고 말고가 결과를 바꾸지 않는다. 이미 공유된 옛 링크가 살아 있어야 하고
 *       (04 §4-A-5), 그 링크는 이제 <b>더 넓은</b> 결과를 연다(사용자가 잃는 것이 없다).</li>
 *   <li><b>응답에서 {@code in}·{@code totalInAll} 이 사라진다</b> — 기준이 없으니 "확정된 기준" 도, "전체로 찾으면 N곡" 출구도 없다.</li>
 *   <li>작곡가 카드는 <b>검색어와 무관하게 규칙 5 하나</b>로만 정해진다(옛 {@code in=TITLE} 의 "카드 없음" 분기 제거).</li>
 * </ol>
 *
 * <p>통합 검색 자체의 인수 조건(월광·엘리제·Op.27 No.2·필터·페이지…)은 {@code WorkSearchApiIntegrationTest} 가
 * 이미 전부 들고 있다 — 그 파일은 손대지 않는다(04 §8-H 2: "01 §6 인수 조건 전부가 그대로 통과한다").
 */
class WorkSearchScopeRetiredIntegrationTest extends SheetMusicFixtureSupport {

    // ===== 1. in 은 무시된다 =====

    @ParameterizedTest(name = "q=\"{0}\", in={1} → in 을 생략했을 때와 같은 결과")
    @DisplayName("in 을 어떤 값으로 주든 결과가 같다 — 좁히기가 사라졌다(04 §4-A-5)")
    @CsvSource({
            "Chopin,TITLE",
            "쇼팽,TITLE",
            "월광,COMPOSER",
            "Op.27 No.2,COMPOSER",
            "녹턴,COMPOSER",
            "K.545,TITLE",
            "쇼팽 녹턴,TITLE",
            "베토벤,xyz",
            "월광,ALL"
    })
    void in_isIgnored(String q, String in) throws Exception {
        assertThat(ids(search(q, in))).as("q=%s in=%s", q, in).isEqualTo(searchWorkIds(q));
    }

    @Test
    @DisplayName("옛 in=TITLE 링크는 더 넓은 결과를 연다 — \"Chopin\" 이 0건이 아니다(예전 계약은 0건이었다)")
    void oldTitleLink_opensWiderResult() throws Exception {
        assertThat(ids(search("Chopin", "TITLE"))).isNotEmpty();
        assertThat(ids(search("월광", "COMPOSER"))).isNotEmpty();
    }

    @ParameterizedTest(name = "in={0} → 200 (오류 화면 없음)")
    @DisplayName("알 수 없는 값·빈 값도 오류가 아니다 — 주소가 상했다고 결과를 뺏지 않는다")
    @ValueSource(strings = {"TITLE", "composer", "xyz", "0", ""})
    void in_isAlwaysTolerated(String in) throws Exception {
        mockMvc.perform(get("/api/works/search").param("q", "월광").param("in", in))
                .andExpect(status().isOk());
    }

    // ===== 2. 응답에서 사라지는 두 필드 =====

    @Test
    @DisplayName("응답에 in 이 없다 — 화면이 그릴 기준이 없다")
    void response_hasNoIn() throws Exception {
        mockMvc.perform(get("/api/works/search").param("q", "월광"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.q").value("월광"))
                .andExpect(jsonPath("$.data.in").doesNotExist());

        mockMvc.perform(get("/api/works/search").param("q", "월광").param("in", "TITLE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.in").doesNotExist());
    }

    @Test
    @DisplayName("응답에 totalInAll 이 없다 — 0건의 '전체로 찾기' 출구가 사라졌다(04 §4-A-4)")
    void response_hasNoTotalInAll() throws Exception {
        for (String in : new String[] {"TITLE", "COMPOSER"}) {
            mockMvc.perform(get("/api/works/search").param("q", "없는검색어zzz").param("in", in))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalInAll").doesNotExist())
                    .andExpect(jsonPath("$.data.works.totalElements").value(0));
        }
    }

    // ===== 3. 작곡가 카드는 규칙 하나뿐 =====

    @Test
    @DisplayName("in=TITLE 이어도 작곡가 카드가 그대로 내려온다 — '곡명이면 카드 없음' 분기가 사라졌다")
    void composerCards_doNotDependOnIn() throws Exception {
        JsonNode plain = search("쇼팽", null);
        JsonNode withIn = search("쇼팽", "TITLE");

        assertThat(plain.path("composerMatchCount").asInt()).isPositive();
        assertThat(withIn.path("composerMatchCount").asInt()).isEqualTo(plain.path("composerMatchCount").asInt());
        assertThat(withIn.path("composers").get(0).path("nameKo").asText())
                .isEqualTo(plain.path("composers").get(0).path("nameKo").asText());
    }

    @Test
    @DisplayName("회귀: 통합 검색의 기본(검색어 하나로 곡명·작곡가를 함께 찾는다)은 그대로다")
    void unifiedSearch_stillFindsBothFields() throws Exception {
        assertThat(ids(search("쇼팽", null))).as("작곡가 이름").isNotEmpty();
        assertThat(ids(search("월광", null))).as("곡 별칭").isNotEmpty();
        assertThat(ids(search("K.545", null))).as("작품번호").isNotEmpty();
    }

    // ===== 헬퍼 =====

    /** {@code in} 이 null 이면 파라미터 자체를 보내지 않는다. */
    private JsonNode search(String q, String in) throws Exception {
        MvcResult result = mockMvc.perform(in == null
                        ? get("/api/works/search").param("q", q)
                        : get("/api/works/search").param("q", q).param("in", in))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<Long> ids(JsonNode data) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : data.path("works").path("content")) {
            ids.add(item.path("id").asLong());
        }
        return ids;
    }
}
