package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.AdminApiTestSupport;
import com.test.test.sheetmusic.seed.SeedService;
import com.test.test.sheetmusic.work.repository.WorkRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 실데이터 결함 재현·회귀 가드 (title_ko null 5곡, senior-dev 2026-09-23) — {@code SeedService} §6 백필.
 *
 * <p><b>왜 재수집이 만든 "고아 곡"을 여기서 흉내 내는가.</b> 시드 CSV 의 주소가 틀려 수집이 실패했다가, 주소를
 * 바로잡아 재수집하면 수집기가 <b>기존 곡을 못 찾아 새 곡을 만든다</b>(수집기는 원어 제목만 넣는다). 다음 기동에서
 * {@code loadWorks()} 는 그 URL 의 곡이 "이미 있다"며 기록만 남기고 건너뛰어, CSV 에 있는 한국어 제목·난이도·별칭이
 * 영원히 반영되지 않는다({@code SeedService.java:123-126}). 실데이터 곡 5개(id 101·102·103·104·106)가 이 상태다.
 *
 * <p><b>왜 컨트롤러 테스트가 아니라 {@code SeedService} 를 직접 부르는가.</b> 이 저장소의 원칙은 "컨트롤러
 * 통합테스트만"이지만 시드 적재에는 컨트롤러가 없다(재적재를 트리거하는 API 자체가 없다 — 매 기동에만 돈다).
 * 선례({@code AdminWorkCollectionGuideIntegrationTest})를 먼저 찾아 읽었지만, 그 테스트는 <b>백필이 실제로
 * 비어 있는 값을 채우는지는 검증하지 않는다</b> — 이미 채워진 시드 값이 관리자 PUT 왕복에 지워지지 않는지만 본다.
 * 진짜 채움 동작을 재현하려면 "고아 곡" 상태를 먼저 만들어야 하는데, 시드 CSV 의 실제 URL 은 최초 기동에서 전부
 * 정상 적재되어 있어(유니크 제약) 새로 고아를 끼워 넣을 자리가 없다. 그래서 <b>실제 시드 곡 하나를 방금 수집기가
 * 만든 것처럼</b> {@code title_ko}·{@code level}·별칭을 직접 비우고 백필 기록(seed_load)도 지운 뒤 {@link SeedService#load()}
 * 를 다시 불러 "재기동"을 흉내 낸다. 관찰은 그대로 관리 API 응답(§4-7 계약)으로 한다 — 트리거만 서비스 직접
 * 호출이고, 효과 검증은 여전히 컨트롤러 계약을 통과하는지로 한다.
 *
 * <p><b>왜 하필 "월광 소나타"인가.</b> 01_ERD §3-9 예시 행 그대로다 — 한국어 제목·난이도·별칭 10개가 CSV 에
 * 다 있어 회귀가 눈에 잘 띈다(실데이터 5곡과 같은 모양의 결함, 같은 CSV 스키마).
 */
class SeedWorkMetadataBackfillIntegrationTest extends AdminApiTestSupport {

    /** 01_ERD §3-9 예시 행 그대로 — works.csv seq 21. */
    private static final String SEED_URL =
            "https://imslp.org/wiki/Piano_Sonata_No.14,_Op.27_No.2_(Beethoven,_Ludwig_van)";
    private static final String EXPECTED_TITLE_KO = "월광 소나타";
    private static final String EXPECTED_LEVEL = "INTERMEDIATE";

    @Autowired
    private SeedService seedService;

    @Autowired
    private WorkRepository workRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    @DisplayName("수집기가 새로 만든 것처럼 title_ko·level·별칭이 빈 기존 곡을, 재적재가 CSV 값으로 채운다")
    void backfill_fillsBlankMetadata_onExistingWork() throws Exception {
        Tokens admin = loginAdmin();
        long workId = seedWorkId();

        makeOrphanLikeCrawlerCreated(workId);

        JsonNode before = getWork(admin, workId);
        assertThat(before.path("titleKo").isNull()).as("고아 상태 재현 — title_ko 비움").isTrue();
        assertThat(before.path("level").isNull()).as("고아 상태 재현 — level 비움").isTrue();
        assertThat(strings(before.path("aliases"))).as("고아 상태 재현 — 별칭 비움").isEmpty();
        // 실사용자 증상 그대로: 한국어로 찾을 수 없다(기획 §10-3 "한국어로 찾는다"가 이 서비스의 존재 이유).
        assertThat(searchResultIds("월광")).as("고아 상태에서는 검색이 못 찾는다").doesNotContain(workId);

        seedService.load(); // 재기동을 흉내 — SeedLoader 가 매 기동 부르는 바로 그 메서드

        JsonNode after = getWork(admin, workId);
        assertThat(after.path("titleKo").asText()).isEqualTo(EXPECTED_TITLE_KO);
        assertThat(after.path("level").asText()).isEqualTo(EXPECTED_LEVEL);
        assertThat(strings(after.path("aliases")))
                .as("CSV 의 한국어 별칭이 채워진다 (source=SEED)")
                .contains("월광", "문라이트 소나타", "베토벤 소나타 14번");
        assertThat(searchResultIds("월광")).as("채워진 뒤에는 한국어 검색으로 찾힌다").contains(workId);
    }

    @Test
    @DisplayName("[설계 가드] 관리자가 일부러 비운 title_ko 는 재적재가 되살리지 않는다 — 1회만 채운다")
    void secondLoad_doesNotResurrectAdminClearedTitleKo() throws Exception {
        Tokens admin = loginAdmin();
        long workId = seedWorkId();
        JsonNode seeded = getWork(admin, workId);
        assertThat(seeded.path("titleKo").asText()).as("전제 — 이미 정상 적재된 시드 곡").isEqualTo(EXPECTED_TITLE_KO);

        // 관리자가 상세 폼을 그대로 왕복시키되 titleKo 만 지운다(§4-8 전체 교체 — WorkSaveDTO.titleKo 는 필수가 아니다).
        var form = workSaveBodyFrom(seeded);
        form.put("titleKo", null);
        adminPut(admin, "/api/admin/works/{id}", form, workId).andExpect(status().isOk());
        assertThat(getWork(admin, workId).path("titleKo").isNull()).as("관리자가 지운 직후").isTrue();

        seedService.load(); // 재기동을 다시 흉내 — 이 URL 은 최초 기동에서 이미 백필 기록이 남아 있다

        assertThat(getWork(admin, workId).path("titleKo").isNull())
                .as("이미 seed_load 에 기록된 자연키라 두 번째 적재는 아무 일도 하지 않는다 — 관리자 삭제가 이긴다")
                .isTrue();
    }

    // ===== 헬퍼 =====

    private long seedWorkId() {
        return workRepository.findByImslpUrl(SEED_URL)
                .orElseThrow(() -> new AssertionError("시드 곡을 찾지 못함 — works.csv seq 21 확인 필요: " + SEED_URL))
                .getId();
    }

    /**
     * 방금 수집기가 만든 곡처럼 되돌린다 — title_ko/level 을 비우고 별칭을 지우고, 이 URL 의 백필 기록도 지운다.
     * {@code seed_type = 'WORK_METADATA'} 는 아직 존재하지 않는 값이라(backend-dev 구현 전) 지금은 지울 행이
     * 없어도 오류가 아니다 — 구현된 뒤에는 바로 이 행을 지우는 것이 된다.
     */
    private void makeOrphanLikeCrawlerCreated(long workId) {
        entityManager.flush();
        entityManager.createNativeQuery(
                        "update work set title_ko = null, title_ko_normalized = null, level = null where id = :id")
                .setParameter("id", workId)
                .executeUpdate();
        entityManager.createNativeQuery("delete from work_alias where work_id = :id")
                .setParameter("id", workId)
                .executeUpdate();
        entityManager.createNativeQuery(
                        "delete from seed_load where seed_type = 'WORK_METADATA' and natural_key = :url")
                .setParameter("url", SEED_URL)
                .executeUpdate();
        entityManager.clear();
    }

    private List<Long> searchResultIds(String query) throws Exception {
        JsonNode content = objectMapper.readTree(
                        mockMvc.perform(get("/api/works/search").param("q", query))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString())
                .path("data").path("works").path("content");
        return longs(content, "id");
    }
}
