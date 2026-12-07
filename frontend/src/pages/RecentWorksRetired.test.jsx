import { beforeEach, describe, expect, it } from "vitest";
import { Layout } from "../components/Layout.jsx";
import { WorkDetailPage } from "./sheetmusic/WorkDetailPage.jsx";
import { renderWithProviders } from "../test/renderWithProviders.jsx";
import { mockFetch, findCalls } from "../test/apiMock.js";
import { workDetail } from "../test/fixtures.js";
import { findText } from "../test/text.js";
import { RECENT_WORKS_KEY } from "../lib/recentWorks.js";

/**
 * 최근 본 곡 **폐기의 배선** — 기획 `01` §18-2 · `05` §4-0.
 * 규칙 두 줄: ① 더 저장하지 않는다 ② 쌓인 기록은 **아무 화면에나 한 번 들어오면** 지워진다(Layout, 03 §34-2).
 * 지우는 함수 자체는 `lib/recentWorks.test.js` 가 본다.
 */

beforeEach(() => localStorage.clear());

describe("최근 본 곡 — 저장하지 않는다", () => {
  it("곡 상세를 봐도 브라우저에 아무것도 쌓이지 않는다", async () => {
    mockFetch([
      { url: "/api/editions/301/download", method: "HEAD", raw: "" },
      { url: /\/api\/works\/21$/, data: workDetail() },
    ]);

    renderWithProviders(<WorkDetailPage />, { route: "/piano/works/21", path: "/:section/works/:id" });
    await findText("추천 판본");

    expect(localStorage.getItem(RECENT_WORKS_KEY)).toBeNull();
  });

  it("곡 상세는 /api/works/recent 를 부르지 않는다 — 계약에서 사라진 문이다(02 §3-9 폐기)", async () => {
    const fetchMock = mockFetch([
      { url: "/api/editions/301/download", method: "HEAD", raw: "" },
      { url: /\/api\/works\/21$/, data: workDetail() },
    ]);

    renderWithProviders(<WorkDetailPage />, { route: "/piano/works/21", path: "/:section/works/:id" });
    await findText("추천 판본");

    expect(findCalls("/api/works/recent", fetchMock)).toHaveLength(0);
  });
});

describe("최근 본 곡 — 쌓인 기록을 지운다", () => {
  it("아무 화면이나 한 번 들어오면(Layout 마운트) 남아 있던 기록이 사라진다", () => {
    localStorage.setItem(RECENT_WORKS_KEY, JSON.stringify({ PIANO: [21, 23] }));
    mockFetch([{ url: "/api/admin/crawl/jobs/active", data: null }]);

    renderWithProviders(<Layout />);

    expect(localStorage.getItem(RECENT_WORKS_KEY)).toBeNull();
  });
});
