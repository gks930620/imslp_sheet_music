package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.CrawlTestSupport;
import com.test.test.integration.support.FakeImslpClient;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 화면의 "후보" 배지 `candidateEditionId` (01_ERD §3-3 개정, 02 §13-4) — TDD Red.
 *
 * <p><b>왜 이 테스트가 있나.</b> 사용자 요구는 "곡마다 왜 이 판본을 골랐는지 관리자 화면에서 볼 수 있게" 다.
 * 그런데 2026-11-23 개정에서 자동 지정·파일 받기·재선정만 {@code PracticeRanking} 으로 옮기고
 * 배지는 옛 규칙(파일 있는 전곡 중 <b>다운로드 수 최대</b>)에 남아 있었다 — 월광에서 배지는 #32718(77,476회)을,
 * 자동 지정은 #926972(2024년 CC BY-SA 조판, 3,083회)를 가리켰다. <b>근거를 보여 주려고 만든 화면이 근거를 흐린다.</b>
 *
 * <p><b>무엇을 계약으로 박는가.</b> 세 자리가 <b>같은 비교자</b>({@code PracticeRanking.order()})와
 * <b>같은 성질 문턱</b>({@code PracticeRanking.isPracticeCandidate})을 쓰고, 서로 다른 것은 <b>문턱 하나씩</b>뿐이다:
 *
 * <table>
 *   <tr><th>자리</th><th>추가 문턱</th><th>왜 다른가</th></tr>
 *   <tr><td>{@code imslpCandidateEdition}(공개, §3-3-2)</td><td>없음(파일 유무 무관)</td><td>준비 중 곡에는 파일이 없다</td></tr>
 *   <tr><td><b>{@code candidateEditionId}(관리자 배지, §4-7)</b></td><td>파일 있음</td><td>"이걸 추천으로 세우면 된다" = 지금 세울 수 있는 것</td></tr>
 *   <tr><td>추천 자동 지정(§5-11·§13-2)</td><td>파일 있음 + {@code FREE}</td><td>곡을 READY 로 만들어 <b>다운로드를 여는</b> 행위</td></tr>
 * </table>
 *
 * 그래서 배지와 자동 지정이 갈라질 수 있는 경우는 <b>단 하나</b> — 순위 1위가 아직 판정되지 않았을 때다.
 * 그건 사고가 아니라 배지의 목적이다(01_ERD §3-3: 판정 전에도 "이걸 세우면 된다"를 보여 준다).
 * 그 한 가지를 {@link #badge_keeps_the_unjudged_rank_one_while_auto_assignment_skips_it()} 가 명시적으로 못 박아
 * 뒷사람이 "배지가 자동과 다르다" 를 버그로 오해해 FREE 문턱을 더하지 않게 한다.
 *
 * <p>순위 계산식 자체는 {@code PracticeTierTest}·{@code PracticeRankingTest} 가 덮는다. 여기서는 <b>배선</b>만 본다.
 */
@DisplayName("관리자 후보 배지 — 연습용 순위 1위를 가리킨다")
class RecommendCandidateBadgeIntegrationTest extends CrawlTestSupport {

    private static final String MOONLIGHT = FakeImslpClient.MOONLIGHT_URL;

    /** 연습용 순위 1위 = 2024년 Lilypond·CC BY-SA 조판. 이 곡에서 다운로드가 가장 적은 전곡 판본이다(3,083회). */
    private static final String RANK_ONE = "926972";
    /** 다운로드 1위 = ca.1910 교정 인쇄본(77,476회). 옛 규칙의 배지였다. */
    private static final String MOST_DOWNLOADED = "32718";

    /** 실데이터 월광의 자필 원고 표기 원문 — 출판사 꼴이 아니라 자필로 탐지된다(02 §13-3). */
    private static final String HOLOGRAPH_PUBLISHER = "Holograph manuscript, 1810 (March 3).";

    private JsonNode publicDetail(long workId) throws Exception {
        return data(mockMvc.perform(get("/api/works/{id}", workId)).andExpect(status().isOk()));
    }

    private void judgeFree(Tokens admin, long editionId) throws Exception {
        adminPut(admin, "/api/admin/editions/{id}/copyright",
                json("koreaCopyright", "FREE", "copyrightNote", "사람이 확인함"), editionId)
                .andExpect(status().isOk());
    }

    private JsonNode autoJudge(Tokens admin) throws Exception {
        return data(adminPost(admin, "/api/admin/copyright/auto-judge",
                json("dryRun", false, "assignRecommended", true)).andExpect(status().isOk()));
    }

    private long editionId(JsonNode work, String imslpFileId) {
        return editionByImslpFileId(work, imslpFileId).path("id").asLong();
    }

    @Test
    @DisplayName("배지는 연습용 순위 1위를 가리킨다 — 다운로드 25배 많은 교정 인쇄본이 아니다")
    void badge_points_at_the_practice_rank_one_not_the_most_downloaded() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, MOONLIGHT, true);

        JsonNode work = getWork(admin, workId);

        assertThat(work.path("recommendedEditionId").isNull())
                .as("추천이 없는 준비 중 곡이라 배지가 유일한 안내다")
                .isTrue();
        assertThat(work.path("candidateEditionId").asLong())
                .as("01_ERD §3-3 개정 — 배지도 PracticeRanking.order() 1위다")
                .isEqualTo(editionId(work, RANK_ONE));
        assertThat(editionByImslpFileId(work, RANK_ONE).path("isCandidate").asBoolean()).isTrue();
        assertThat(editionByImslpFileId(work, MOST_DOWNLOADED).path("isCandidate").asBoolean())
                .as("다운로드 1위이고 파일도 있지만, 계층이 아래라 배지가 아니다")
                .isFalse();
        assertThat(work.path("editions").get(0).path("imslpFileId").asText())
                .as("§4-7 정렬 — 배지가 맨 앞이다")
                .isEqualTo(RANK_ONE);
    }

    @Test
    @DisplayName("판본 1건 조회(§5-4)의 isCandidate 도 같은 판본을 가리킨다 — 두 경로가 갈리면 화면이 두 답을 보여 준다")
    void single_edition_detail_agrees_with_the_work_detail_badge() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, MOONLIGHT, true);
        JsonNode work = getWork(admin, workId);

        JsonNode rankOne = data(adminGet(admin, "/api/admin/editions/{id}", editionId(work, RANK_ONE))
                .andExpect(status().isOk()));
        JsonNode mostDownloaded = data(adminGet(admin, "/api/admin/editions/{id}", editionId(work, MOST_DOWNLOADED))
                .andExpect(status().isOk()));

        assertThat(rankOne.path("isCandidate").asBoolean())
                .as("곡 상세가 배지로 지목한 판본은 단건 조회에서도 후보여야 한다")
                .isTrue();
        assertThat(mostDownloaded.path("isCandidate").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("배지와 자동 지정이 같은 판본을 고른다 — 판정이 열린 뒤에는 어긋날 수 없다")
    void badge_and_auto_assignment_choose_the_same_edition() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, MOONLIGHT, true);
        JsonNode before = getWork(admin, workId);
        judgeFree(admin, editionId(before, RANK_ONE));
        judgeFree(admin, editionId(before, MOST_DOWNLOADED));

        long badge = getWork(admin, workId).path("candidateEditionId").asLong();
        assertThat(autoJudge(admin).path("recommendedAssigned").asInt()).isEqualTo(1);

        JsonNode after = getWork(admin, workId);
        assertThat(after.path("recommendedEditionId").asLong())
                .as("배지가 가리킨 판본이 그대로 추천이 된다 — 관리자가 보던 근거와 자동의 선택이 같아야 한다")
                .isEqualTo(badge);
        assertThat(after.path("recommendedEditionId").asLong()).isEqualTo(editionId(after, RANK_ONE));
        assertThat(after.path("candidateEditionId").isNull())
                .as("추천이 생기면 배지는 사라진다(01_ERD §3-3 불변)")
                .isTrue();
    }

    /**
     * 배지와 자동 지정이 갈라지는 <b>유일한</b> 경우. 1위가 아직 UNKNOWN 이면 자동 지정은 그것을 열 수 없어
     * 판정된 아래 순위를 고르지만, 배지는 계속 1위를 가리킨다 — 관리자가 할 일은 "그 판본을 판정하라" 이고
     * 배지가 그 지시다. 배지에 {@code FREE} 문턱을 더하면 이 안내가 사라진다.
     */
    @Test
    @DisplayName("1위가 판정 전이면 배지는 1위를, 자동 지정은 판정된 아래 순위를 고른다 (의도된 차이)")
    void badge_keeps_the_unjudged_rank_one_while_auto_assignment_skips_it() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, MOONLIGHT, true);
        JsonNode before = getWork(admin, workId);
        judgeFree(admin, editionId(before, MOST_DOWNLOADED));   // 2위만 열어 둔다 — 1위는 UNKNOWN

        assertThat(getWork(admin, workId).path("candidateEditionId").asLong())
                .as("판정 전에도 '이걸 판정해서 세우면 된다'를 가리킨다")
                .isEqualTo(editionId(before, RANK_ONE));

        autoJudge(admin);

        JsonNode after = getWork(admin, workId);
        assertThat(after.path("recommendedEditionId").asLong())
                .as("자동 지정은 다운로드를 여는 행위라 판정된 판본만 고른다")
                .isEqualTo(editionId(after, MOST_DOWNLOADED));
    }

    /**
     * 실데이터 월광의 상황(02 §13-8) — 자필 원고에 <b>파일이 있고 다운로드가 가장 많다.</b>
     * 옛 배지 규칙은 이것을 "이걸 추천으로 세우면 된다" 라고 가리켰다. 읽을 수 없는 악보를 세우라는 안내다.
     *
     * <p>다운로드 수를 심는 대신 <b>이미 다운로드 1위인 판본(#32718, 77,476회·파일 있음)의 표기를 자필로 바꾼다</b>(§5-3).
     * {@code imslp_download_count} 는 IMSLP 거울 필드라 저장 API 에 경로가 없고, 수집 테스트는 비(非)트랜잭션이라
     * {@code setImslpDownloadCount}(EntityManager) 를 쓸 수 없다.
     */
    @Test
    @DisplayName("파일 있고 다운로드가 가장 많은 자필 원고도 배지가 아니다 — 월광 사례")
    void badge_skips_a_manuscript_that_has_a_file_and_the_most_downloads() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, MOONLIGHT, true);
        JsonNode mostDownloaded = editionByImslpFileId(getWork(admin, workId), MOST_DOWNLOADED);
        Map<String, Object> asManuscript = editionSaveBodyFrom(mostDownloaded);
        asManuscript.put("publisher", HOLOGRAPH_PUBLISHER);
        adminPut(admin, "/api/admin/editions/{id}", asManuscript, mostDownloaded.path("id").asLong())
                .andExpect(status().isOk());

        JsonNode work = getWork(admin, workId);
        JsonNode manuscript = editionByImslpFileId(work, MOST_DOWNLOADED);

        assertThat(manuscript.path("editionNature").asText()).isEqualTo("MANUSCRIPT");
        assertThat(manuscript.path("hasFile").asBoolean()).isTrue();
        assertThat(manuscript.path("imslpDownloadCount").asInt()).isEqualTo(77476);
        assertThat(manuscript.path("isCandidate").asBoolean())
                .as("파일도 있고 다운로드 1위지만 자필 원고는 순위가 아니라 문턱 밖이다 (02 §13-1)")
                .isFalse();
        assertThat(work.path("candidateEditionId").asLong())
                .as("배지는 그 아래 순위가 아니라 연습용 1위로 간다")
                .isEqualTo(editionId(work, RANK_ONE));
    }

    /**
     * 준비 중 곡에서 배지가 비는 경우. 파일이 하나도 없으면 배지는 null 이고, 그때 사용자에게 보여 줄 링크는
     * 공개 {@code imslpCandidateEdition}(§3-3-2 — 파일 유무를 보지 않는 같은 순위)이 맡는다.
     * <b>두 필드가 같은 순위 함수를 쓰는지</b>를 한 곳에서 대조한다 — 어긋나면 관리자가 보는 후보와 사용자가 받는 링크가 달라진다.
     */
    @Test
    @DisplayName("파일이 없으면 배지는 null 이고, 공개 IMSLP 링크가 같은 1위를 가리킨다")
    void badge_is_null_without_files_and_the_public_imslp_link_ranks_the_same() throws Exception {
        Tokens admin = loginAdmin();
        long workId = crawlSingle(admin, MOONLIGHT, false);

        JsonNode work = getWork(admin, workId);
        assertThat(work.path("candidateEditionId").isNull())
                .as("배지는 '지금 세울 수 있는 것' 이라 파일 조건이 있다")
                .isTrue();

        JsonNode picked = publicDetail(workId).path("imslpCandidateEdition");
        assertThat(picked.path("id").asLong())
                .as("공개 링크는 파일 유무를 보지 않지만 순위는 같다 — 두 필드가 다른 판본을 가리키면 안 된다")
                .isEqualTo(editionId(work, RANK_ONE));
        assertThat(picked.path("editionNature").asText()).isEqualTo("MODERN");
    }
}
