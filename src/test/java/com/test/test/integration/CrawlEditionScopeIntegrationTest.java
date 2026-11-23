package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.CrawlTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실데이터 사고 — IMSLP 가 전곡 악보를 <b>판(version)별 탭</b>으로 묶어 두면({@code "Revised Version"},
 * {@code "2nd version, S.172"}, {@code "Later version (B.49)"}) {@code ImslpWorkPageParser.parseBlock} 이
 * "정확히 `Complete` 가 아니면 전부 `MOVEMENT`" 로 읽어, 실제로는 전곡인 판본이 발췌로 분류되고 자동 추천
 * 후보(§01_ERD "추천 후보 자격" — {@code scope=COMPLETE} 만 본다)에서 영원히 빠진다(01_ERD §9-7).
 *
 * <p>실데이터 111곡 전수 조사: "version"(즈)이 들어간 섹션 제목 6종(36개 판본)은 전부 판 구분(=전곡)이고,
 * 들어가지 않은 5종(9개 판본, "1st Book"·"Aria"·"Selections" 등)은 전부 진짜 부분이다 — 한 규칙으로 뭉개면
 * "발췌를 전곡으로 추천"하는 더 나쁜 결함이 되므로, 이 테스트는 <b>두 방향 다</b> 검증한다.
 */
class CrawlEditionScopeIntegrationTest extends CrawlTestSupport {

    private static final String VERSION_SECTIONS_URL =
            "https://imslp.org/wiki/Version_Sections_Test_Piece_(Test,_Versionist)";

    @Test
    void version_labeled_section_is_complete_but_genuine_subset_section_stays_movement() throws Exception {
        Tokens admin = loginAdmin();
        fakeImslp.registerFixture(VERSION_SECTIONS_URL, "version_sections");

        long jobId = startJob(admin, false, VERSION_SECTIONS_URL).path("id").asLong();
        JsonNode job = awaitJobStatus(admin, jobId, "COMPLETED");

        JsonNode item = item(job, 1);
        assertThat(item.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(item.path("editionCount").asInt()).isEqualTo(2);

        JsonNode work = getWork(admin, item.path("workId").asLong());

        // "2nd version, S.172" — 전곡의 다른 판이다. scope=COMPLETE, 악장 정보 없음(§9-7 정책: sectionLabel/movementNumber 는
        // 리터럴 "Complete" 탭과 똑같이 비운다).
        JsonNode versionEdition = editionByImslpFileId(work, "070001");
        assertThat(versionEdition.path("scope").asText()).isEqualTo("COMPLETE");
        assertThat(versionEdition.path("sectionLabel").isNull()).isTrue();
        assertThat(versionEdition.path("movementNumber").isNull()).isTrue();

        // "Selections" — 진짜 발췌다. 지금 동작(MOVEMENT) 그대로 — 이 규칙이 과잉 적용되면 안 된다는 회귀 가드.
        JsonNode subsetEdition = editionByImslpFileId(work, "070002");
        assertThat(subsetEdition.path("scope").asText()).isEqualTo("MOVEMENT");
        assertThat(subsetEdition.path("sectionLabel").asText()).isEqualTo("Selections");
    }
}
