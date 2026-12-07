package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 홈 예시 칩 4개는 <b>0건이 되지 않는다</b> — 기획 `01` §18-1 칩 조건 ①(인수 조건 18-5-1), 04 §4-A-6.
 *
 * <p>홈이 검색창 하나가 되면서 칩 4개가 <b>유일한 안내</b>가 됐다. 그런데 칩은 <b>프론트 코드 상수</b>이고
 * 걸리는지 여부는 <b>시드·별칭 데이터</b>(관리자가 바꿀 수 있다)에 달려 있다 — 둘이 어긋나도 아무 신호가 없고,
 * 첫 화면에서 누른 것이 0건이면 잃는 것은 신뢰다. "사람이 지키는 규칙" 은 신호가 있을 때만 작동하므로 여기에 신호를 둔다.
 *
 * <p><b>무엇을 잠그고 무엇을 잠그지 않나</b>
 * <ul>
 *   <li>잠근다: <b>0건이 아니다</b>.</li>
 *   <li>잠그지 않는다: <b>문구 자체</b>(어떤 예시를 고르나)는 designer 몫이다. 문구를 바꾸면 이 목록과
 *       {@code HomePage.test.jsx} 를 <b>같이</b> 고친다 — 한쪽만 고치면 깨지는 것이 이 테스트의 목적이다.</li>
 * </ul>
 *
 * <p>🚨 <b>곡이 아니라 작곡가 카드로 성립하는 칩이 있다</b> — {@code 쇼팽} 은 곡 제목이 아니다.
 * 그래서 판정은 <b>곡 목록 ≥ 1 OR 작곡가 카드 ≥ 1</b> 이다(04 §4-A-3: 카드가 떠도 그 작곡가의 곡이 목록에 따라오지만,
 * 칩의 약속은 "누르면 **볼 것이 있다**" 이므로 둘 중 하나면 지켜진다). AND 로 짜면 거짓 실패가 난다.
 *
 * <p>이 저장소의 다른 시드 결합 단언들과 같은 성격이다({@code WorkSearchApiIntegrationTest} 의 "월광"→소나타 14번,
 * {@code WorkDescriptionApiIntegrationTest} 의 시드 설명) — 테스트는 운영과 <b>같은</b> {@code seed/works.csv} 를 읽는다.
 */
class HomeExampleChipsIntegrationTest extends SheetMusicFixtureSupport {

    @ParameterizedTest(name = "홈 예시 칩 \"{0}\" → 1건 이상")
    @DisplayName("홈 예시 칩 4개는 각각 곡이나 작곡가를 찾아낸다 (0건 함정을 우리가 파지 않는다)")
    @ValueSource(strings = {"월광", "쇼팽", "체르니 100번", "K.545"})
    void exampleChips_areNeverEmpty(String chip) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/works/search").param("q", chip).param("section", "PIANO"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");

        long works = data.path("works").path("totalElements").asLong();
        int composers = data.path("composers").size();
        assertThat(works + composers)
                .as("칩 \"%s\" — 곡 %d개 · 작곡가 카드 %d개", chip, works, composers)
                .isPositive();
    }
}
