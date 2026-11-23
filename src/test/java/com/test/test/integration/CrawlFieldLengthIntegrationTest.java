package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.CrawlTestSupport;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실데이터 사고 — IMSLP 문자열 필드가 컬럼 길이를 넘으면 <b>그 필드 하나 때문에 곡 전체의 수집이 실패했다</b>
 * (01_ERD §9-6). 예: 라흐마니노프 전주곡 Op.23 은 {@code Key} 가 "Uses all major and minor keys …" 같은
 * 문장형이라 옛 {@code work.musical_key VARCHAR(50)} 을 넘겼고, {@code CrawlPersistService.upsertWork} 의
 * 단일 트랜잭션이 {@code DataIntegrityViolationException} 으로 롤백돼 곡·판본이 통째로 사라졌다
 * (관리 화면에는 "처리 중 오류가 났어요" 만 남고 원인은 서버 로그에만 있었다).
 *
 * <p>여기서는 IMSLP 원문이 곧이곧대로 사람이 쓴 위키이므로 <b>어떤 문자열 필드든 길 수 있다</b>는 전제로,
 * {@code ImslpWorkPageParser} 가 컬럼 길이에 맞춰 자르는지(TDD Red — backend-dev 구현 전 실패해야 정상)를
 * 컨트롤러 통합테스트로 확인한다. 각 값은 <b>새/기존 컬럼 길이보다 명백히 길게</b> 만들어 truncate 가
 * 실제로 동작하는지까지 본다(단순히 넓힌 컬럼 안에 우연히 들어가는 경우와 구분하기 위해).
 */
class CrawlFieldLengthIntegrationTest extends CrawlTestSupport {

    private static final String LONG_FIELDS_URL =
            "https://imslp.org/wiki/Long_Field_Test_Piece_(Test,_Longname)";

    @Test
    void oversized_string_fields_are_truncated_instead_of_failing_the_whole_work() throws Exception {
        Tokens admin = loginAdmin();
        fakeImslp.registerFixture(LONG_FIELDS_URL, "long_fields");

        long jobId = startJob(admin, false, LONG_FIELDS_URL).path("id").asLong();
        JsonNode job = awaitJobStatus(admin, jobId, "COMPLETED");

        JsonNode item = item(job, 1);
        // 핵심 회귀 가드 — 예전에는 이 항목이 FAILED/INTERNAL_ERROR, 판본 0개로 끝났다.
        assertThat(item.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(item.path("editionCount").asInt()).isEqualTo(1);

        JsonNode work = getWork(admin, item.path("workId").asLong());

        // title_original VARCHAR(300) — 340자 원문이 300자로 잘린다.
        assertThat(work.path("titleOriginal").asText()).isEqualTo("T".repeat(300));
        assertThat(work.path("titleOriginal").asText()).hasSize(300);

        // musical_key — 2026-09-23 50 → 300 확장(01_ERD §9-6) + 그래도 넘치는 340자는 300자로 잘린다.
        assertThat(work.path("musicalKey").asText()).isEqualTo("K".repeat(300));

        // composer.name_original VARCHAR(200) — 230자 원문이 200자로 잘린다.
        assertThat(work.path("composer").path("nameOriginal").asText()).isEqualTo("M".repeat(200));

        // work_alias.alias VARCHAR(200) — 230자 원문이 200자로 잘린다.
        List<String> aliases = strings(work.path("aliases"));
        assertThat(aliases).containsExactly("S".repeat(200));

        // work_catalog_number.catalog_value VARCHAR(100) — 130자 원문이 100자로 잘린다.
        List<String> catalogNumbers = strings(work.path("catalogNumbers"));
        assertThat(catalogNumbers).containsExactly("C".repeat(100));
    }
}
