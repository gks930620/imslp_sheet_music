package com.test.test.integration;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <b>게시판(커뮤니티)·채팅방 폐기</b> — 기획 {@code 01} §19(인수 조건 §19-3 7개), 02 §15, 03 §38-2.
 *
 * <p>기획 문서에 한 번도 정의된 적 없던 보일러플레이트 화면이 <b>처음 기획에 들어오면서 바로 폐기됐다.</b>
 * 폐기의 근거는 "쓰는 사람이 적다" 가 아니라 <b>"이 서비스의 것이 아니다"</b> 이고, 요구는 두 가지뿐이다:
 * ① 주소가 <b>"찾을 수 없는 페이지"로 끝난다</b>(로그인 화면으로 새지 않는다) ② <b>남는 화면이 하나도 깨지지 않는다.</b>
 *
 * <p><b>이 파일이 잠그는 것(서버 몫)</b> — 보이는 404 화면은 SPA 가 그리므로 프론트 테스트가 본다
 * ({@code App.boardRetired.test.jsx}). 서버에서 잠글 것은 셋이다.
 * <ol>
 *   <li><b>화면 주소는 계속 200 셸</b>이다 — 로그인(401·302)으로 새지 않는다. 🚨 {@code SecurityConfig} 의
 *       {@code /community/**}·{@code /rooms/**} 열거를 지우는 변경에서, {@code SpaShellRequestMatcher}(§0-5)까지
 *       함께 건드리면 비로그인이 401 을 받는다 — 기획 §19-2-1 이 금지한 "로그인하면 열린다는 오해" 가 그 순간 생긴다.</li>
 *   <li><b>API 는 핸들러째 사라진다</b> — 기획이 말한 "스팸이 쌓이는 구멍" 은 화면이 아니라 {@code POST /api/communities} 다.
 *       <b>인가를 통과한 관리자에게 404</b> 인 것이 "핸들러가 정말 없다" 의 증거다(비로그인 응답이 401 인지 404 인지는
 *       계약으로 정하지 않는다 — 02 §15-2, 선례 03 §35-3).</li>
 *   <li><b>적재 스크립트</b> — {@code data-local.sql} 에 없는 테이블의 INSERT 가 남으면 <b>로컬 8104 가 기동부터 죽는다.</b>
 *       테스트는 그 덤프를 읽지 않으므로(곡 0개 전제) 여기 텍스트 단언을 둔다(선례 03 §37-5).</li>
 * </ol>
 */
class BoardAndChatRetiredIntegrationTest extends ApiIntegrationTestSupport {

    // ===== 1. 화면 주소: 200 셸을 유지한다(로그인으로 새지 않는다) =====

    @ParameterizedTest(name = "GET {0} → 200 forward:/index.html (비로그인)")
    @DisplayName("폐기된 화면 주소도 비로그인으로 SPA 셸을 받는다 — 라우트가 없어 SPA 가 404 화면을 그린다")
    @ValueSource(strings = {
            "/community", "/community/detail", "/community/write", "/community/edit", "/community/list",
            "/rooms", "/rooms/3"
    })
    void retiredScreenRoutes_stillServeTheShell_notLogin(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
    }

    @ParameterizedTest(name = "GET {0} → 200 forward:/index.html (남는 화면)")
    @DisplayName("회원가입·마이페이지·남는 화면 주소는 그대로다 (§19-3-6·§19-3-7)")
    @ValueSource(strings = {"/login", "/signup", "/mypage", "/piano", "/piano/search", "/piano/library/favorites"})
    void survivingScreenRoutes_areUnchanged(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
    }

    // ===== 2. API: 인가를 통과해도 핸들러가 없다 =====

    @ParameterizedTest(name = "{0} {1} → 404 (관리자 토큰)")
    @DisplayName("게시판·댓글·채팅방 API 는 관리자로도 404 — 권한을 올려도 열리지 않는다 (§19-3-4)")
    @CsvSource({
            "GET,/api/communities",
            "GET,/api/communities/1",
            "GET,/api/communities/1/comments",
            "POST,/api/communities",
            "POST,/api/communities/1/comments",
            "PUT,/api/communities/1",
            "DELETE,/api/communities/1",
            "PUT,/api/comments/1",
            "DELETE,/api/comments/1",
            "GET,/api/rooms",
            "POST,/api/rooms",
            "GET,/api/rooms/1"
    })
    void retiredApis_areGoneEvenForAdmin(String method, String path) throws Exception {
        Tokens admin = loginAdmin();
        mockMvc.perform(authorized(method, path, admin))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "GET {0} 는 비로그인에게 200 을 주지 않는다")
    @DisplayName("공개였던 게시판 읽기 API 도 더는 데이터를 주지 않는다 (401 이든 404 든 200 이 아니다)")
    @ValueSource(strings = {"/api/communities", "/api/communities/1", "/api/communities/1/comments"})
    void retiredPublicReads_neverReturnData(String path) throws Exception {
        int status = mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getStatus();
        assertThat(status).as("GET %s", path).isNotEqualTo(200);
    }

    @ParameterizedTest(name = "GET {0} 에 웹소켓 핸드셰이크가 없다")
    @DisplayName("웹소켓(SockJS) 핸드셰이크 자리가 사라진다 — 아무 일도 아닌 주소가 된다 (02 §15-2)")
    @ValueSource(strings = {"/ws-chat", "/ws-chat/info"})
    void websocketHandshake_isGone(String path) throws Exception {
        // `ws-chat` 을 HomeController 의 제외 목록과 SpaShellRequestMatcher 에서 함께 지우므로
        // 이 주소는 다른 모르는 주소와 똑같이 SPA 셸로 떨어진다(= 찾을 수 없는 페이지). 없어진 기능의
        // 이름이 설정 두 곳에 남으면 다음 사람이 "웹소켓이 아직 있나" 를 다시 묻는다.
        mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
    }

    // ===== 3. 적재 스크립트 (테스트가 놓치면 로컬이 안 뜬다) =====

    @ParameterizedTest(name = "data-local.sql 에 {0} 적재가 없다")
    @DisplayName("🚨 로컬 덤프에 폐기 테이블 INSERT 가 남아 있지 않다 — 남으면 8104 가 기동부터 죽는다 (02 §15-4a)")
    @ValueSource(strings = {"\"COMMUNITY\"", "\"COMMENT\"", "\"CHAT_ROOM\""})
    void localDump_hasNoRetiredTableInserts(String quotedTable) throws Exception {
        assertThat(localDumpSql())
                .as("엔티티가 사라지면 ddl-auto 가 그 테이블을 만들지 않는다 — 덤프의 INSERT 도 같은 변경에서 지운다")
                .doesNotContain("INSERT INTO " + quotedTable);
    }

    // ===== 4. 남는 공용 부품 (§19-4) =====

    @Test
    @DisplayName("파일 모듈은 남는다 — 판본 PDF 업로드·미리보기가 이 위에 서 있다 (02 §15-3)")
    void fileModule_survives() throws Exception {
        mockMvc.perform(get("/api/files/paths")
                        .param("refId", "1")
                        .param("refType", "USER")
                        .param("usage", "THUMBNAIL"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("검색·곡 상세로 이어지는 공개 API 는 이 변경과 무관하다 (§19-3-7)")
    void sheetMusicApis_areUntouched() throws Exception {
        mockMvc.perform(get("/api/works/search").param("q", "월광")).andExpect(status().isOk());
        mockMvc.perform(get("/api/composers")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("로그인·내 정보는 남는다 — 즐겨찾기·내 악보가 쓴다 (기획 §19-1)")
    void authEndpoints_survive() throws Exception {
        Tokens member = loginUser();
        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(member.accessToken())))
                .andExpect(status().isOk());
    }

    // ===== 헬퍼 =====

    private MockHttpServletRequestBuilder authorized(String method, String path, Tokens admin) {
        MockHttpServletRequestBuilder request = switch (method) {
            case "GET" -> get(path);
            case "POST" -> post(path);
            case "PUT" -> put(path);
            case "DELETE" -> delete(path);
            default -> throw new IllegalArgumentException("지원하지 않는 메서드: " + method);
        };
        return request.header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
    }

    private String localDumpSql() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/data-local.sql")) {
            assertThat(in).as("src/main/resources/data-local.sql 이 클래스패스에 있어야 한다").isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
