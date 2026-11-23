package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.CrawlTestSupport;
import com.test.test.integration.support.FakeImslpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실데이터 사고 — IMSLP 는 {@code Editor}/{@code Arranger} 칸 안에서 공동 편집자·판 표기를 {@code <br>} 로
 * 줄바꿔 적는데, {@code td.text()} 가 {@code <br>} 를 공백 하나로 뭉개 경계를 지운다
 * ("Louis Köhler (1820–1886)" + "Adolf Ruthardt (1849–1934)" 가 한 사람처럼 붙는 식). 02_저작권_판정_지침
 * 부록 B 의 "editor 완전 일치"(`First edition` 등 4개 값) 판정이 이 경계에 기댄다 — 경계가 없으면 이름 뒤에
 * 붙은 판 표기까지 한 값으로 읽어 판정이 어긋난다.
 *
 * <p>새 픽스처를 만들지 않는다 — 기본 픽스처 {@code moonlight}(공동 편집자 2명, IMSLP#32718)와
 * {@code elise}(편집자+"First edition" 판 표기, IMSLP#103834)에 이미 이 모양의 실제 IMSLP HTML 구조가 있다.
 */
class CrawlEditorFieldIntegrationTest extends CrawlTestSupport {

    @Test
    void editor_field_keeps_br_separated_lines_apart_with_semicolons() throws Exception {
        Tokens admin = loginAdmin();

        long moonlightWorkId = crawlSingle(admin, FakeImslpClient.MOONLIGHT_URL, false);
        JsonNode moonlightWork = getWork(admin, moonlightWorkId);
        // 공동 편집자 2명 — 이전에는 "Louis Köhler Adolf Ruthardt"(이름이 붙어 몇 명인지 읽을 수 없었다).
        assertThat(editionByImslpFileId(moonlightWork, "32718").path("editor").asText())
                .isEqualTo("Louis Köhler; Adolf Ruthardt");

        long eliseWorkId = crawlSingle(admin, FakeImslpClient.ELISE_URL, false);
        JsonNode eliseWork = getWork(admin, eliseWorkId);
        // 편집자 이름 + "First edition" 판 표기 — 이전에는 "Ludwig Nohl First edition"(공백으로만 붙어 있었다).
        // 실제 편집자 이름이 있으므로 02_저작권_판정_지침 부록 B 의 "First edition" 완전 일치에는 여전히 안 걸린다(의도된 동작).
        assertThat(editionByImslpFileId(eliseWork, "103834").path("editor").asText())
                .isEqualTo("Ludwig Nohl; First edition");
    }
}
