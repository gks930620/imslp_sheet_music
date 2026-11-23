package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.CrawlTestSupport;
import com.test.test.integration.support.FakeImslpClient;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 수집 작업의 대상 구분 {@code target_section} — TDD Red (02_API_명세서 §6-2·§6-3·§6-10·§6-11-1, 01_ERD §9-4,
 * 2026-09-23 senior-dev — 사용자 요청 "피아노 말고 다른 악보들도 다 하자").
 *
 * <p>핵심 계약 셋:
 * <ol>
 *   <li>수집 작업은 무엇을 찾는지(target_section) 스스로 안다 — 생략하면 옛 동작과 같은 {@code PIANO}.</li>
 *   <li>신규 곡의 {@code work.section} 은 그 작업의 대상 구분으로 정해진다. 편성이 안 맞으면 숨기되
 *       {@code hiddenReason}·메시지는 대상 구분마다 다르다.</li>
 *   <li>이미 있는 곡의 {@code section} 은 재수집이 <b>절대</b> 바꾸지 않는다 — 관리자만 바꾼다(§4-8-1,
 *       {@code AdminWorkSectionIntegrationTest}).</li>
 * </ol>
 */
class CrawlTargetSectionIntegrationTest extends CrawlTestSupport {

    @Test
    @DisplayName("section 을 생략하면 PIANO 다 — 옛 동작과 완전히 같다(회귀)")
    void omittingSection_defaultsToPiano() throws Exception {
        Tokens admin = loginAdmin();

        JsonNode job = startJob(admin, false, FakeImslpClient.MOONLIGHT_URL);
        assertThat(job.path("targetSection").asText()).isEqualTo("PIANO");

        JsonNode completed = awaitJobStatus(admin, job.path("id").asLong(), "COMPLETED");
        JsonNode item = item(completed, 1);
        assertThat(item.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(getWork(admin, item.path("workId").asLong()).path("section").asText()).isEqualTo("PIANO");
    }

    @Test
    @DisplayName("VIOLIN 대상 작업이 바이올린+피아노 소나타를 수집하면 곡은 VIOLIN 으로 만들어지고 보인다")
    void violinTargetJob_createsMatchingWorkAsVisible() throws Exception {
        Tokens admin = loginAdmin();

        JsonNode job = startJob(admin, "VIOLIN", false, FakeImslpClient.VIOLIN_PIANO_SONATA_URL);
        assertThat(job.path("targetSection").asText()).isEqualTo("VIOLIN");

        JsonNode completed = awaitJobStatus(admin, job.path("id").asLong(), "COMPLETED");
        JsonNode item = item(completed, 1);
        assertThat(item.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(item.path("editionCount").asInt()).isEqualTo(1);

        JsonNode work = getWork(admin, item.path("workId").asLong());
        assertThat(work.path("section").asText()).isEqualTo("VIOLIN");
        assertThat(work.path("hidden").asBoolean()).isFalse();
        assertThat(work.path("hiddenReason").isNull()).isTrue();
    }

    @Test
    @DisplayName("VIOLIN 대상 작업이 편성이 안 맞는 곡(오케스트라)을 만나면 NOT_VIOLIN_ENSEMBLE 로 숨긴다")
    void violinTargetJob_hidesMismatchedWorkWithViolinReason() throws Exception {
        Tokens admin = loginAdmin();

        JsonNode job = startJob(admin, "VIOLIN", false, FakeImslpClient.SYMPHONY5_URL);
        JsonNode completed = awaitJobStatus(admin, job.path("id").asLong(), "COMPLETED");
        JsonNode item = item(completed, 1);

        assertThat(item.path("status").asText()).isEqualTo("HIDDEN");
        assertThat(item.path("message").asText()).isEqualTo("바이올린 편성이 아닌 것 같아요");

        JsonNode work = getWork(admin, item.path("workId").asLong());
        assertThat(work.path("section").asText()).isEqualTo("VIOLIN");
        assertThat(work.path("hidden").asBoolean()).isTrue();
        assertThat(work.path("hiddenReason").asText()).isEqualTo("NOT_VIOLIN_ENSEMBLE");
    }

    @Test
    @DisplayName("PIANO 대상(기본값) 작업이 바이올린+피아노 소나타를 만나면 지금까지와 같은 사유로 숨긴다(회귀)")
    void pianoTargetJob_stillHidesViolinWorkWithOriginalReason() throws Exception {
        Tokens admin = loginAdmin();

        JsonNode job = startJob(admin, false, FakeImslpClient.VIOLIN_PIANO_SONATA_URL);
        JsonNode completed = awaitJobStatus(admin, job.path("id").asLong(), "COMPLETED");
        JsonNode item = item(completed, 1);

        assertThat(item.path("status").asText()).isEqualTo("HIDDEN");
        assertThat(item.path("message").asText()).isEqualTo("피아노 독주곡이 아닌 것 같아요");

        JsonNode work = getWork(admin, item.path("workId").asLong());
        assertThat(work.path("section").asText()).isEqualTo("PIANO");
        assertThat(work.path("hiddenReason").asText()).isEqualTo("NOT_PIANO_SOLO");
    }

    @Test
    @DisplayName("이미 있는 곡을 다른 구분 작업으로 재수집해도 section 은 절대 바뀌지 않는다")
    void recrawlingUnderADifferentTarget_neverChangesExistingWorksSection() throws Exception {
        Tokens admin = loginAdmin();

        // 1) VIOLIN 대상으로 처음 수집 — 곡이 VIOLIN 으로 만들어지고 보인다
        long firstJobId = startJob(admin, "VIOLIN", false, FakeImslpClient.VIOLIN_PIANO_SONATA_URL)
                .path("id").asLong();
        JsonNode firstItem = item(awaitJobStatus(admin, firstJobId, "COMPLETED"), 1);
        long workId = firstItem.path("workId").asLong();
        assertThat(getWork(admin, workId).path("section").asText()).isEqualTo("VIOLIN");
        assertThat(getWork(admin, workId).path("hidden").asBoolean()).isFalse();

        // 2) 같은 주소를 PIANO 대상(기본값) 작업으로 재수집 — 관리자가 구분을 잘못 고른 상황을 흉내 낸다.
        //    이 작업 기준으로는 편성이 안 맞으므로 항목은 HIDDEN 이지만,
        long secondJobId = data(postJob(admin, jobBody(false,
                List.of(item(FakeImslpClient.VIOLIN_PIANO_SONATA_URL, true))))
                .andExpect(status().isCreated())).path("id").asLong();
        JsonNode secondItem = item(awaitJobStatus(admin, secondJobId, "COMPLETED"), 1);
        assertThat(secondItem.path("status").asText()).isEqualTo("HIDDEN");

        //    곡의 section 은 VIOLIN 그대로이고, 이미 보이던 곡이라 hidden 도 다시 true 가 되지 않는다
        //    (기존 규칙 "수집이 이미 공개된 곡을 갑자기 감추지 않는다", 02 §6-11 표).
        JsonNode after = getWork(admin, workId);
        assertThat(after.path("section").asText()).isEqualTo("VIOLIN");
        assertThat(after.path("hidden").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("ORCHESTRA 대상 작업 생성은 아직 400 — 2단계 범위")
    void orchestraTargetJobCreation_isRejected() throws Exception {
        Tokens admin = loginAdmin();

        postJob(admin, jobBody("ORCHESTRA", false, FakeImslpClient.SYMPHONY5_URL))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("정의되지 않은 section 값은 작업 생성을 400 으로 막는다")
    void invalidSection_isRejected() throws Exception {
        Tokens admin = loginAdmin();

        postJob(admin, jobBody("CELLO", false, FakeImslpClient.MOONLIGHT_URL))
                .andExpect(status().isBadRequest());
    }
}
