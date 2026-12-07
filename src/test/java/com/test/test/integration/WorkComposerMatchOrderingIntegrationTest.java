package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <b>작곡가가 걸린 검색 결과의 정렬</b> — 02 §3-1 정렬 규칙 <b>4-b</b> + {@code matchedAlias} 규칙 <b>6-0</b>,
 * 기획 04 §4-A-3(§9 8-13 이 senior-dev 에게 넘긴 질문), 03 §38-1.
 *
 * <p>주인의 말에서 시작한 요구다 — <i>"쇼팽이라고 검색하면 곡명도 검색이 됨"</i>. 지금은 그 19건 안에
 * <b>쇼팽의 곡</b>과 <b>제목에 '쇼팽'이 든 다른 작곡가의 곡</b>이 섞여 있고, 섞인 순서를 정하는 것이 일치도
 * (= 그 곡 별칭에 작곡가 이름이 들어 있는가)라 <b>큐레이션 습관이 곡의 우열처럼 보인다</b>.
 *
 * <p>그래서 카드가 뜬 검색의 목록은 <b>두 묶음을 이은 하나</b>다(화면에는 소제목·구획이 없다).
 * <ul>
 *   <li><b>(가)</b> 걸린 작곡가의 곡 — 다운로드 많은 순 → <b>난이도 오름차순</b>(= 기획이 말한 "큐레이션 노출 순서
 *       입문 → 고급", 03 §38-1 결정 ①: 컬럼을 만들지 않고 {@code level} 로 대신한다) → 한국어 제목 가나다 → id.
 *       <b>일치도를 쓰지 않고</b>, {@code matchedAlias} 를 붙이지 않는다(카드가 이미 이유를 말했다).</li>
 *   <li><b>(나)</b> 그 밖의 곡 — 기존 규칙 그대로(일치도 → 다운로드 → id)이고 {@code matchedAlias} 도 그대로다.
 *       (나)가 왜 거기 있는지 사용자가 아는 유일한 단서다.</li>
 * </ul>
 *
 * <p><b>픽스처가 왜 이 모양인가</b> — 검색어 {@code zzchopin} 은 작곡가 <b>원어 표기</b>에만 걸린다.
 * 그래서 (가)의 다섯 곡은 <b>작곡가로만</b> 걸리고(제목·별칭에 그 글자가 없다), 그중 한 곡({@code a5})만
 * 일부러 별칭 {@code "zzchopin 야상곡"} 을 갖는다 — 옛 규칙이라면 그 곡이 전방일치(일치도 2)로 <b>맨 앞</b>에
 * 올라오고 "'zzchopin 야상곡'으로 찾음" 줄이 붙는다. 그 두 가지가 사라지는 것이 이 변경의 핵심이다.
 * 시드에는 (나)에 해당하는 곡이 0건이라(〈쇼팽 주제에 의한 변주곡〉류가 아직 없다) 관리 API 로 만든다.
 */
class WorkComposerMatchOrderingIntegrationTest extends SheetMusicFixtureSupport {

    /** 작곡가 원어 표기에만 걸리는 토큰 — 시드·다른 테스트와 겹치지 않는다. */
    private static final String Q = "zzchopin";

    private Tokens admin;

    /** (가) — 걸린 작곡가의 곡. 기대 순서는 a1 → a2 → a3 → a5 → a6 → a4. */
    private long a1DownloadedAdvanced;
    private long a2Beginner;
    private long a3IntermediateDa;
    private long a4NoLevel;
    private long a5IntermediateMaWithAlias;
    private long a6IntermediateBaExactAlias;

    /** (나) — 작곡가는 안 걸리고 곡 칸으로 걸린 곡. 기대 순서는 b1 → b3 → b2. */
    private long b1TitlePrefix;
    private long b2TitleMiddle;
    private long b3AliasPrefix;

    @BeforeEach
    void buildFixture() throws Exception {
        admin = loginAdmin();

        long matched = createComposer(admin, "쯔쇼팽", "Zzchopin, Test");
        long other = createComposer(admin, "쯔다른작곡가", "Zzother, Test");

        // (가) — 제목·별칭에 검색어가 없다. 오직 작곡가 표기로 걸린다.
        ReadyWork downloaded = createWorkWithRecommendedEdition(admin, matched,
                "zzc가 받은곡", "Zzc Downloaded", List.of(), List.of(), "ADVANCED", 5, "FREE");
        a1DownloadedAdvanced = downloaded.workId();
        mockMvc.perform(get("/api/editions/{id}/download", downloaded.editionId()))
                .andExpect(status().isOk());

        a2Beginner = createWork(admin, matched, "zzc나 입문곡", "Zzc Beginner",
                List.of(), List.of(), "BEGINNER", false);
        a3IntermediateDa = createWork(admin, matched, "zzc다 중급곡", "Zzc Intermediate Da",
                List.of(), List.of(), "INTERMEDIATE", false);
        a4NoLevel = createWork(admin, matched, "zzc라 난이도없는곡", "Zzc No Level",
                List.of(), List.of(), null, false);
        a5IntermediateMaWithAlias = createWork(admin, matched, "zzc마 별칭있는곡", "Zzc Alias Ma",
                List.of(), List.of("zzchopin 야상곡"), "INTERMEDIATE", false);
        // 🚨 별칭이 검색어와 **정확히 같은** 곡 — matchedAlias 규칙 1(한 단어 = 별칭 정확 일치)이 걸리는
        //    유일한 경우다. 옛 규칙이면 일치도 3으로 맨 앞에 서고 "'zzchopin'으로 찾음" 줄까지 붙는다.
        a6IntermediateBaExactAlias = createWork(admin, matched, "zzc바 정확별칭곡", "Zzc Exact Alias Ba",
                List.of(), List.of("zzchopin"), "INTERMEDIATE", false);

        // (나) — 작곡가는 안 걸리고 곡 칸(제목·별칭)으로 걸린다.
        b1TitlePrefix = createWork(admin, other, "zzchopin 주제에 의한 변주곡", "Zzother Variations",
                List.of(), List.of(), "INTERMEDIATE", false);
        b3AliasPrefix = createWork(admin, other, "다른 제목의 환상곡", "Zzother Fantasy",
                List.of(), List.of("zzchopin 환상곡"), "INTERMEDIATE", false);
        b2TitleMiddle = createWork(admin, other, "변주곡 zzchopin 풍으로", "Zzother Late Match",
                List.of(), List.of(), "INTERMEDIATE", false);
    }

    // ===== 1. 두 묶음으로 갈리고, (가)가 먼저다 =====

    @Test
    @DisplayName("카드가 뜬 검색: 걸린 작곡가의 곡이 전부 앞, 제목에 이름이 든 다른 작곡가 곡이 전부 뒤")
    void matchedComposerWorks_comeBeforeTitleMatchedWorks() throws Exception {
        assertThat(searchIds(Q)).containsExactly(
                // (가) 다운로드 → 난이도(입문 → 고급, NULL 맨 뒤) → 가나다
                a1DownloadedAdvanced, a2Beginner, a3IntermediateDa, a5IntermediateMaWithAlias,
                a6IntermediateBaExactAlias, a4NoLevel,
                // (나) 일치도(전방 2 > 그 외 1) → 다운로드 → id
                b1TitlePrefix, b3AliasPrefix, b2TitleMiddle);
    }

    @Test
    @DisplayName("작곡가 카드가 실제로 떠 있다 — 이 규칙이 적용되는 전제 조건")
    void composerCard_isPresent() throws Exception {
        JsonNode data = search(Q);
        assertThat(data.path("composerMatchCount").asInt()).isEqualTo(1);
        assertThat(data.path("composers").get(0).path("nameKo").asText()).isEqualTo("쯔쇼팽");
    }

    // ===== 2. (가) 안의 순서 =====

    @Test
    @DisplayName("(가) 안: 다운로드가 1순위 — 고급이어도 받은 곡이 입문곡보다 앞선다")
    void groupA_downloadCountFirst() throws Exception {
        List<Long> ids = searchIds(Q);
        assertThat(ids.indexOf(a1DownloadedAdvanced)).isZero();
        assertThat(ids.indexOf(a1DownloadedAdvanced)).isLessThan(ids.indexOf(a2Beginner));
    }

    @Test
    @DisplayName("(가) 안: 동점이면 난이도 오름차순, 난이도가 같으면 가나다, 난이도 미정은 맨 뒤")
    void groupA_levelThenTitleThenNullLast() throws Exception {
        List<Long> ids = searchIds(Q);
        assertThat(ids.subList(1, 6)).containsExactly(
                a2Beginner,                     // BEGINNER
                a3IntermediateDa,               // INTERMEDIATE · "zzc다…"
                a5IntermediateMaWithAlias,      // INTERMEDIATE · "zzc마…"  (가나다로 뒤)
                a6IntermediateBaExactAlias,     // INTERMEDIATE · "zzc바…"
                a4NoLevel);                     // level NULL → 맨 뒤 (가나다로는 "zzc라…" 가 앞이지만 난이도가 이긴다)
    }

    @Test
    @DisplayName("🚨 (가)는 일치도를 쓰지 않는다 — 별칭이 검색어로 시작하는 곡이 앞으로 끌려오지 않는다")
    void groupA_ignoresRelevance() throws Exception {
        List<Long> ids = searchIds(Q);
        // a5 는 별칭 "zzchopin 야상곡" 으로 전방일치(옛 일치도 2)다. 옛 규칙이면 (가)의 맨 앞이었다.
        assertThat(ids.indexOf(a5IntermediateMaWithAlias))
                .as("별칭 전방일치가 순서를 바꾸지 않는다")
                .isGreaterThan(ids.indexOf(a3IntermediateDa));
        // a6 은 별칭이 검색어와 정확히 같아 옛 일치도 3이다 — 그래도 가나다 자리를 지킨다.
        assertThat(ids.indexOf(a6IntermediateBaExactAlias))
                .as("별칭 정확일치도 순서를 바꾸지 않는다")
                .isGreaterThan(ids.indexOf(a5IntermediateMaWithAlias));
    }

    @Test
    @DisplayName("작곡가로도 별칭으로도 걸리는 곡은 한 번만, (가)에 놓인다 — 같은 곡이 두 번 나오지 않는다")
    void workMatchedTwice_appearsOnceInGroupA() throws Exception {
        List<Long> ids = searchIds(Q);
        assertThat(ids).hasSize(9).doesNotHaveDuplicates();
        assertThat(ids.indexOf(a5IntermediateMaWithAlias)).isLessThan(ids.indexOf(b1TitlePrefix));
    }

    // ===== 3. (나) 안의 순서는 기존 규칙 그대로 =====

    @Test
    @DisplayName("(나) 안: 일치도(전방일치 > 그 외) → id — 기존 정렬 그대로다")
    void groupB_keepsRelevanceOrdering() throws Exception {
        assertThat(searchIds(Q).subList(6, 9))
                .containsExactly(b1TitlePrefix, b3AliasPrefix, b2TitleMiddle);
    }

    // ===== 4. matchedAlias =====

    @Test
    @DisplayName("(가)의 곡은 matchedAlias 가 전부 null — 별칭으로 걸린 곡도 그렇다(카드가 이미 말했다)")
    void groupA_hasNoMatchedAlias() throws Exception {
        // 🚨 a6 하나가 이 규칙의 전부다 — 다른 (가) 곡은 "모든 단어가 작곡가 이름으로 설명된다"는
        //    옛 규칙 2 때문에 이미 null 이고, 옛 규칙 1(한 단어 = 별칭 정확 일치)만 그 벽을 넘는다.
        assertThat(matchedAliasOf(a6IntermediateBaExactAlias)).isNull();
        for (JsonNode item : searchWorks(Q)) {
            long id = item.path("id").asLong();
            if (id == b1TitlePrefix || id == b2TitleMiddle || id == b3AliasPrefix) {
                continue;
            }
            assertThat(item.path("matchedAlias").isNull())
                    .as("(가) 곡 %s 의 matchedAlias", item.path("titleOriginal").asText())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("(나)의 곡은 matchedAlias 가 기존 규칙대로 붙는다 — 별칭으로만 설명되는 곡은 그 별칭 원문")
    void groupB_keepsMatchedAlias() throws Exception {
        assertThat(matchedAliasOf(b3AliasPrefix)).isEqualTo("zzchopin 환상곡");
        // 제목으로 설명되는 곡은 기존 규칙 그대로 null
        assertThat(matchedAliasOf(b1TitlePrefix)).isNull();
        assertThat(matchedAliasOf(b2TitleMiddle)).isNull();
    }

    // ===== 5. 페이지를 넘어가도 한 순서다 =====

    @Test
    @DisplayName("size=3 으로 세 페이지를 이어 붙인 순서가 한 페이지 순서와 같다 — 정렬이 SQL 에 있다는 뜻")
    void ordering_survivesPaging() throws Exception {
        List<Long> paged = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            paged.addAll(idsOf(search(Q, "size", "3", "page", String.valueOf(page))));
        }
        assertThat(paged).isEqualTo(searchIds(Q));
    }

    // ===== 6. (가)는 "카드 3장" 이 아니라 "걸린 작곡가 전원" 이다 =====

    @Test
    @DisplayName("🚨 카드에 못 든 4번째 작곡가의 곡도 (가)다 — 카드 수(3)와 묶음 기준이 다르다")
    void groupA_coversEveryMatchedComposer_notOnlyTheThreeCards() throws Exception {
        String q = "zzmulti";
        long first = createComposer(admin, "쯔가작곡가", "Zzmulti, Aa");
        long second = createComposer(admin, "쯔나작곡가", "Zzmulti, Bb");
        long third = createComposer(admin, "쯔다작곡가", "Zzmulti, Cc");
        long fourth = createComposer(admin, "쯔라작곡가", "Zzmulti, Dd");
        long unmatched = createComposer(admin, "쯔마작곡가", "Zzelse, Ee");

        createWork(admin, first, "zzm가 곡하나", "Zzm One", List.of(), List.of(), "INTERMEDIATE", false);
        createWork(admin, first, "zzm나 곡둘", "Zzm Two", List.of(), List.of(), "INTERMEDIATE", false);
        createWork(admin, second, "zzm다 곡셋", "Zzm Three", List.of(), List.of(), "INTERMEDIATE", false);
        createWork(admin, third, "zzm라 곡넷", "Zzm Four", List.of(), List.of(), "INTERMEDIATE", false);
        long fourthComposerWork = createWork(admin, fourth, "zzm마 네번째작곡가곡", "Zzm Fifth",
                List.of(), List.of(), "INTERMEDIATE", false);
        // (나) — 제목으로만 걸린다(전방일치라 옛 규칙이면 1위였다)
        long titleMatched = createWork(admin, unmatched, "zzmulti 주제에 의한 변주곡", "Zzelse Variations",
                List.of(), List.of(), "INTERMEDIATE", false);

        JsonNode data = search(q);
        assertThat(data.path("composerMatchCount").asInt()).as("걸린 작곡가 수").isEqualTo(4);
        assertThat(data.path("composers").size()).as("카드는 최대 3명").isEqualTo(3);

        List<Long> ids = idsOf(data);
        assertThat(ids.indexOf(fourthComposerWork))
                .as("카드에 안 보이는 작곡가의 곡도 (가) — 제목으로 걸린 곡보다 앞이다")
                .isLessThan(ids.indexOf(titleMatched));
        assertThat(ids.get(ids.size() - 1)).as("(나)가 맨 뒤").isEqualTo(titleMatched);
    }

    // ===== 7. 카드가 없는 검색은 한 글자도 달라지지 않는다 =====

    @Test
    @DisplayName("회귀: 작곡가가 걸리지 않는 검색은 기존 정렬(일치도 → 다운로드 → id) 그대로다")
    void withoutComposerCard_orderingIsUnchanged() throws Exception {
        // 두 단어 중 "변주곡" 이 작곡가 칸에 없으므로 카드가 뜨지 않는다(규칙 5 는 모든 단어 AND).
        // 그러면 (가)/(나) 분기 자체가 없고, 일치도 동점이라 id 순이다 — 옛 계약과 한 글자도 다르지 않다.
        JsonNode data = search(Q + " 변주곡");
        assertThat(data.path("composerMatchCount").asInt()).as("카드 없음이 전제").isZero();
        assertThat(idsOf(data))
                .as("제목에 두 단어가 다 든 곡만, 일치도 동점이라 id 순")
                .containsExactly(b1TitlePrefix, b2TitleMiddle);
    }

    // ===== 헬퍼 =====

    private JsonNode search(String q, String... params) throws Exception {
        var request = get("/api/works/search").param("q", q);
        for (int i = 0; i + 1 < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<Long> searchIds(String q) throws Exception {
        return idsOf(search(q));
    }

    private List<Long> idsOf(JsonNode data) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : data.path("works").path("content")) {
            ids.add(item.path("id").asLong());
        }
        return ids;
    }

    private String matchedAliasOf(long workId) throws Exception {
        for (JsonNode item : searchWorks(Q)) {
            if (item.path("id").asLong() == workId) {
                return item.path("matchedAlias").isNull() ? null : item.path("matchedAlias").asText();
            }
        }
        throw new AssertionError("검색 결과에 없는 곡: " + workId);
    }
}
