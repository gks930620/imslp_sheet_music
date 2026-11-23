package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.CrawlTestSupport;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 파일 받기 선택 규칙 (기획 07 §3-3·§0-2 원인 ③, 설계 02 §6-10 개정·§5-13) — TDD Red.
 *
 * <p>옛 규칙은 "전체 악보·재배포 라이선스 중 <b>다운로드 수 상위 2개</b>" 였다. 새 규칙은 <b>1위 + 성격이 다른 것 중 최고 순위 1개</b>
 * (자필 원고·NC 는 받지 않는다). 현대 조판은 파일이 없어 추천 후보가 되지도 못했다 — 추천 규칙만 고치면 안 바뀌는 이유다.
 *
 * <p>픽스처 {@code practice_fetch} (실제 IMSLP 를 치지 않는다 — {@link com.test.test.integration.support.FakeImslpClient}):
 * <pre>
 *   91001 현대 조판  CC BY-SA 2019  100회        (같은 성격의 2등 → 받지 않는다)
 *   91002 현대 조판  CC BY    2015  500회        ← 1위
 *   91003 교정 인쇄본 PD 1900 편집자 있음 90,000회 ← 성격이 다른 것 중 최고 순위
 *   91004 초판 인쇄본 PD 1870 편집자 없음 70,000회 (같은 성격이지만 계층이 아래 → 받지 않는다)
 *   91005 자필 원고  PD  "Holograph manuscript" 99,999회 (표기로 탐지, 옛 규칙이면 받았을 파일)
 *   91006 NC 현대 조판 CC BY-NC 2020 99,999회   (재배포 불가 → 받지 않는다)
 *   91007 자필 원고  PD  Image Type=Manuscript Scan 99,998회 (표기 문구 없이 구조화된 신호로만 탐지)
 *   91008 "Color Cover"(표지 이미지) 교정 인쇄본 꼴 PD 1905 편집자 있음 95,000회 (전곡으로 분류돼 있지만 설명이 표지다 → 문턱 밖.
 *         제외되지 않으면 91003 을 밀어내고 받아진다 — 2026-11-23 실데이터 25건 구멍)
 * </pre>
 */
class PracticeFetchTargetsIntegrationTest extends CrawlTestSupport {

    private static final String PRACTICE_URL = "https://imslp.org/wiki/Practice_Piece_(Testcomposer,_Fake)";

    @BeforeEach
    void registerPracticeFixture() {
        fakeImslp.registerFixture(PRACTICE_URL, "practice_fetch");
    }

    private JsonNode filePlan(Tokens admin) throws Exception {
        return data(adminGet(admin, "/api/admin/reselect/file-plan").andExpect(status().isOk()));
    }

    private List<String> planFileIds(JsonNode plan) {
        List<String> ids = new ArrayList<>();
        plan.path("items").forEach(item -> ids.add(item.path("imslpFileId").asText()));
        return ids;
    }

    // ===== 수집 중 파일 받기 (CrawlPersistService.fetchTargets) =====

    @Test
    @DisplayName("수집이 받는 파일은 1위(현대 조판 91002) + 성격이 다른 최고 순위(교정 인쇄본 91003) 둘이다 (9-A 4, 9-B 3)")
    void crawl_fetches_the_best_edition_and_the_best_of_a_different_nature() throws Exception {
        Tokens admin = loginAdmin();

        crawlSingle(admin, PRACTICE_URL, true);

        assertThat(fakeImslp.getDownloadedFileIds()).containsExactly("91002", "91003");
    }

    @Test
    @DisplayName("자필 원고·NC 는 다운로드 수가 가장 많아도 받지 않는다 — 옛 규칙은 91005·91006 을 받았다 (9-B 6)")
    void crawl_never_fetches_manuscripts_or_non_redistributable_editions() throws Exception {
        Tokens admin = loginAdmin();

        crawlSingle(admin, PRACTICE_URL, true);

        assertThat(fakeImslp.getDownloadedFileIds()).doesNotContain("91005", "91007", "91006", "91008");
    }

    @Test
    @DisplayName("파일을 받지 않은 판본도 판본 정보는 전부 저장된다 — 선택은 '받을 파일' 만 거른다")
    void unselected_editions_are_still_saved_as_info_only() throws Exception {
        Tokens admin = loginAdmin();

        long workId = crawlSingle(admin, PRACTICE_URL, true);

        JsonNode work = getWork(admin, workId);
        assertThat(work.path("editions")).hasSize(8);
        assertThat(editionByImslpFileId(work, "91001").path("hasFile").asBoolean()).isFalse();
        assertThat(editionByImslpFileId(work, "91002").path("hasFile").asBoolean()).isTrue();
        assertThat(editionByImslpFileId(work, "91003").path("hasFile").asBoolean()).isTrue();
    }

    // ===== 수집이 판본 성격에 필요한 값을 채운다 =====

    @Test
    @DisplayName("IMSLP 위키텍스트의 Image Type 이 imslpImageType 으로 저장되고, 성격은 표기·Image Type 둘 중 하나로 자필이 된다")
    void crawl_mirrors_the_image_type_and_nature_is_computed_from_it() throws Exception {
        Tokens admin = loginAdmin();

        long workId = crawlSingle(admin, PRACTICE_URL, false);

        JsonNode work = getWork(admin, workId);
        assertThat(editionByImslpFileId(work, "91005").path("imslpImageType").asText()).isEqualTo("Manuscript Scan");
        assertThat(editionByImslpFileId(work, "91008").path("imslpDescription").asText()).isEqualTo("Color Cover");
        assertThat(editionByImslpFileId(work, "91002").path("imslpImageType").asText()).isEqualTo("Typeset");
        assertThat(editionByImslpFileId(work, "91003").path("imslpImageType").asText()).isEqualTo("Normal Scan");

        assertThat(editionByImslpFileId(work, "91001").path("editionNature").asText()).isEqualTo("MODERN");
        assertThat(editionByImslpFileId(work, "91002").path("editionNature").asText()).isEqualTo("MODERN");
        assertThat(editionByImslpFileId(work, "91003").path("editionNature").asText()).isEqualTo("PRINTED");
        assertThat(editionByImslpFileId(work, "91004").path("editionNature").asText()).isEqualTo("PRINTED");
        assertThat(editionByImslpFileId(work, "91005").path("editionNature").asText())
                .as("표기('Holograph manuscript') 로 탐지").isEqualTo("MANUSCRIPT");
        assertThat(editionByImslpFileId(work, "91007").path("editionNature").asText())
                .as("표기 문구 없이 Image Type=Manuscript Scan 만으로 탐지").isEqualTo("MANUSCRIPT");
        assertThat(editionByImslpFileId(work, "91006").path("editionNature").asText())
                .as("NC 는 2020년 조판이어도 현대 조판이 아니다").isEqualTo("PRINTED");
    }

    // ===== 1단계: 받을 파일 계획 (§5-13) — 이미 있는 곡이 대상 =====

    @Test
    @DisplayName("파일 계획: 메타만 수집된 곡에서 같은 규칙으로 받을 파일 2개를 목록으로 돌려준다 (9-C 1)")
    void file_plan_lists_the_files_the_same_rule_would_fetch() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, PRACTICE_URL, false);

        JsonNode plan = filePlan(admin);

        assertThat(plan.path("workCount").asInt()).isEqualTo(1);
        assertThat(plan.path("fileCount").asInt()).isEqualTo(2);
        assertThat(planFileIds(plan)).containsExactly("91002", "91003");
        assertThat(plan.path("estimatedSeconds").asInt())
                .as("파일당 17초(요청 간격 2초 + 파일 대기 15초) — 기획 07 §7-1").isEqualTo(2 * 17);
        assertThat(plan.path("inProgress").asInt()).isZero();
        assertThat(plan.path("failed").asInt()).isZero();
        JsonNode first = plan.path("items").get(0);
        assertThat(first.path("workId").asLong()).isEqualTo(workId);
        assertThat(first.path("editionId").asLong()).isPositive();
        assertThat(first.path("editionNature").asText()).isEqualTo("MODERN");
        assertThat(first.path("publishYear").asInt()).isEqualTo(2015);
        assertThat(first.path("fileFetchStatus").isNull()).isTrue();
        assertThat(plan.path("items").get(1).path("editionNature").asText()).isEqualTo("PRINTED");
        // 계획은 읽기다 — IMSLP 를 치지 않고 아무것도 받지 않는다
        assertThat(fakeImslp.getDownloadedFileIds()).isEmpty();
    }

    @Test
    @DisplayName("숨긴 곡은 계획에 들어가지 않는다 — 아무도 볼 수 없는 곡에 IMSLP 대기 시간을 쓰지 않는다")
    void file_plan_skips_hidden_works() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, PRACTICE_URL, false);
        setWorkHidden(admin, workId, true);

        JsonNode plan = filePlan(admin);

        assertThat(plan.path("workCount").asInt()).isZero();
        assertThat(plan.path("fileCount").asInt()).isZero();
        assertThat(plan.path("items")).isEmpty();
    }

    @Test
    @DisplayName("파일 받기 시작: 202 로 계획 전부를 대기열에 넣고, 끝나면 계획이 비며, 같은 파일을 두 번 받지 않는다 (9-C 9)")
    void fetch_files_queues_the_plan_and_the_plan_empties_when_done() throws Exception {
        Tokens admin = loginAdmin();
        crawlSingle(admin, PRACTICE_URL, false);

        fakeImslp.holdFiles();
        mockMvc.perform(post("/api/admin/reselect/fetch-files")
                        .header("Authorization", "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(2))
                .andExpect(jsonPath("$.data.alreadyInProgress").value(0));

        // 진행 중에는 계획이 "받는 중" 을 센다 — 두 번째 시작은 새로 대기열에 넣는 것이 없다(409 가 아니다)
        JsonNode during = filePlan(admin);
        assertThat(during.path("inProgress").asInt()).isEqualTo(2);
        mockMvc.perform(post("/api/admin/reselect/fetch-files")
                        .header("Authorization", "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.queued").value(0))
                .andExpect(jsonPath("$.data.alreadyInProgress").value(2));

        fakeImslp.releaseFiles();
        for (JsonNode item : during.path("items")) {
            awaitEdition(admin, item.path("editionId").asLong(), e -> e.path("hasFile").asBoolean(), "hasFile=true");
        }

        assertThat(fakeImslp.getDownloadedFileIds()).containsExactlyInAnyOrder("91002", "91003");
        JsonNode after = filePlan(admin);
        assertThat(after.path("fileCount").asInt()).isZero();
        assertThat(after.path("items")).isEmpty();
    }

    // ===== 인가 =====

    @Test
    @DisplayName("파일 계획·받기 시작은 관리자만 — 비로그인 401, USER 403")
    void file_plan_endpoints_require_admin() throws Exception {
        mockMvc.perform(get("/api/admin/reselect/file-plan"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("NOT_AUTHENTICATED"));
        mockMvc.perform(post("/api/admin/reselect/fetch-files").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        Tokens user = loginUser();
        mockMvc.perform(get("/api/admin/reselect/file-plan").header("Authorization", "Bearer " + user.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
        mockMvc.perform(post("/api/admin/reselect/fetch-files").header("Authorization", "Bearer " + user.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }
}
