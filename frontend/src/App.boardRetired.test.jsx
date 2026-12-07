import { waitFor } from "@testing-library/react";
import App from "./App.jsx";
import { renderWithProviders, readLocation } from "./test/renderWithProviders.jsx";
import { mockFetch } from "./test/apiMock.js";
import { composerListResponse, dashboard, popularWorks, searchResponse, workDetail } from "./test/fixtures.js";
import { findText } from "./test/text.js";

// 기획 01 §19 — 게시판(커뮤니티)·채팅방 폐기. 인수 조건 §19-3 의 1·2·3·4·5·6·7.
// 계약: 02 §15-1 (화면 주소는 200 셸이고, SPA 라우트가 없어 `*` → 찾을 수 없는 페이지).
//
// 🚨 이 파일의 핵심은 "404 화면이 보인다" 가 아니라 **"로그인 화면이 보이지 않는다"** 다.
// 지금 `/community/write`·`/community/edit`·`/rooms`·`/rooms/:id` 는 `ProtectedRoute` 로 감싸여 있어
// 비로그인에게 **로그인 화면**을 보여준다 — 기획 §19-2-1 이 금지한 바로 그 모습("로그인하면 열린다는 오해").
// 고치는 방법은 가드를 손보는 게 아니라 **라우트를 지우는 것**이다(그러면 `*` 로 떨어진다).

const RETIRED_ROUTES = [
  "/community",
  "/community/detail",
  "/community/detail?id=1",
  "/community/write",
  "/community/edit?id=1",
  "/community/list",
  "/rooms",
  "/rooms/3",
];

function renderApp(route, auth = "guest") {
  mockFetch([
    { url: /\/api\/works\/search/, data: searchResponse() },
    { url: /\/api\/works\/popular/, data: popularWorks(3) },
    { url: /\/api\/composers(\?|$)/, data: composerListResponse },
    { url: /\/api\/works\/\d+(\?|$)/, data: { ...workDetail(), section: "PIANO" } },
  ]);
  return renderWithProviders(<App />, { route, auth });
}

describe("폐기된 주소는 '찾을 수 없는 페이지'로 끝난다 (§19-3-1·2)", () => {
  // 한 렌더로 두 가지를 함께 본다 — "404 화면이 보인다" 와 "로그인 화면이 아니다".
  // (Red 상태에서 렌더마다 10초를 기다리므로, 같은 주소를 두 번 렌더하지 않는다.)
  it.each(RETIRED_ROUTES)("%s → 찾을 수 없는 페이지이고, 로그인 화면으로 보내지 않는다", async (route) => {
    renderApp(route);
    await findText("찾을 수 없는 페이지");
    // 주소가 /login 으로 갈아타지 않고, 로그인 입력(비밀번호 칸)이 화면에 없다.
    // (헤더의 "로그인" 링크는 비로그인 모든 화면에 있으므로 문구로는 판정할 수 없다.)
    expect(readLocation().pathname).toBe(route.split("?")[0]);
    expect(document.querySelector('input[type="password"]')).toBeNull();
  });
});

describe("로그인·권한과 무관하다 (§19-3-4)", () => {
  it.each([
    ["user", "/community"],
    ["user", "/community/write"],
    ["user", "/rooms"],
    ["admin", "/community"],
    ["admin", "/community/write"],
    ["admin", "/rooms/3"],
  ])("%s 상태에서 %s → 찾을 수 없는 페이지 (권한을 올려도 열리지 않는다)", async (auth, route) => {
    renderApp(route, auth);
    await findText("찾을 수 없는 페이지");
  });
});

describe("옛 주소의 자동 이동도 없다 (§19-3-3)", () => {
  it("/community/list 는 /community 로 넘겨주지 않는다 — 곧바로 찾을 수 없는 페이지다", async () => {
    renderApp("/community/list");
    await findText("찾을 수 없는 페이지");
    // 404 로 넘겨주는 중간 이동(두 번 튕김)이 없다 — 주소가 그대로 남는다
    expect(readLocation().pathname).toBe("/community/list");
  });
});

describe("회원가입·마이페이지는 주소로 여전히 열린다 (§19-3-6)", () => {
  it("/signup 은 회원가입 화면이다", async () => {
    renderApp("/signup");
    await findText("회원가입");
  });

  it("/mypage 는 로그인한 사람에게 열린다", async () => {
    renderApp("/mypage", "user");
    await waitFor(() => expect(readLocation().pathname).toBe("/mypage"));
    expect(document.body.textContent).not.toContain("찾을 수 없는 페이지");
  });
});

describe("화면 어디에도 들어가는 길이 없다 (§19-3-5)", () => {
  const FORBIDDEN_WORDS = ["커뮤니티", "게시판", "채팅방", "채팅"];

  it.each([
    ["guest", "/piano"],
    ["user", "/piano"],
    ["admin", "/piano"],
    ["admin", "/admin"],
  ])("%s 상태의 %s — 헤더·푸터·본문에 커뮤니티·게시판·채팅 문구가 없다", async (auth, route) => {
    mockFetch([
      { url: /\/api\/works\/popular/, data: popularWorks(3) },
      { url: /\/api\/works\/search/, data: searchResponse() },
      { url: /\/api\/admin\/dashboard/, data: dashboard() },
      { url: "/api/admin/crawl/jobs/active", data: null },
    ]);
    renderWithProviders(<App />, { route, auth });
    await waitFor(() => expect(readLocation().pathname).toBe(route));
    for (const word of FORBIDDEN_WORDS) {
      expect(document.body.textContent).not.toContain(word);
    }
  });
});

describe("남는 화면이 전과 같다 (§19-3-7)", () => {
  it.each([
    ["/piano", "쉬운악보"],
    ["/piano/search?q=녹턴", "검색 결과"],
    ["/piano/works/21", "월광 소나타"],
  ])("%s 는 그 화면을 그린다", async (route, text) => {
    renderApp(route);
    await findText(text);
  });
});
