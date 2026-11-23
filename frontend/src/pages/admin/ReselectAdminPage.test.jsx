import { screen, waitFor } from "@testing-library/react";
import App from "../../App.jsx";
import { CrawlAdminPage } from "./CrawlAdminPage.jsx";
import { ReselectAdminPage } from "./ReselectAdminPage.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch, findCalls } from "../../test/apiMock.js";
import { filePlan, reselectPreview } from "../../test/fixtures.js";
import { bodyText, findText } from "../../test/text.js";

/**
 * 판본 재선정 화면 — /admin/reselect (02_API_명세서 §13-8 · §13-9 운영 순서, 2026-11-24 senior-dev).
 *
 * <p><b>결정: 수집 화면(CrawlAdminPage)에 얹지 않고 별도 화면으로 둔다.</b> 수집 화면은 "URL 붙여넣기 → 확인 → 시작" 한 흐름이고
 * 테스트도 많다 — 20분짜리 파일 받기와 되돌리기 가능한 재선정을 그 안에 넣으면 한 화면이 두 일을 한다.
 * 대신 수집 화면에 이 화면으로 가는 링크를 둔다("수집 운영 화면" 의 일부로 도달 가능).
 *
 * <p>순서가 곧 운영 순서다 — ① 파일 받기 → (§5-11 자동 판정) → ② 재선정. 위에서 아래로 읽으면 일이 된다.
 */
const PLAN = /\/api\/admin\/reselect\/file-plan$/;
const PREVIEW = /\/api\/admin\/reselect\/preview$/;

describe("ReselectAdminPage", () => {
  beforeEach(() => {
    mockFetch([
      { url: PLAN, data: filePlan() },
      { url: PREVIEW, data: reselectPreview() },
    ]);
  });

  it("제목과 두 패널이 한 화면에 있고, 파일 받기가 재선정보다 위에 있다", async () => {
    renderWithProviders(<ReselectAdminPage />, { route: "/admin/reselect", path: "/admin/reselect", auth: "admin" });
    expect(screen.getByRole("heading", { level: 1, name: /재선정/ })).toBeInTheDocument();
    await findText("엘리제를 위하여"); // file-plan 의 곡 (월광은 양쪽에 있다)
    await waitFor(() => expect(findCalls(PLAN)).toHaveLength(1));
    await waitFor(() => expect(findCalls(PREVIEW)).toHaveLength(1));
    expect(screen.getByTestId("file-fetch-panel").compareDocumentPosition(screen.getByTestId("reselect-panel"))).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    );
  });

  it("두 패널은 서로 독립이다 — 한쪽이 실패해도 다른 쪽은 그려진다", async () => {
    mockFetch([
      { url: PLAN, status: 500, error: "INTERNAL_ERROR", message: "오류" },
      { url: PREVIEW, data: reselectPreview() },
    ]);
    renderWithProviders(<ReselectAdminPage />, { route: "/admin/reselect", path: "/admin/reselect", auth: "admin" });
    await findText("월광 소나타");
    expect(bodyText()).toContain("연결을 확인해 주세요");
  });
});

describe("진입 — 라우트와 링크", () => {
  it("수집 관리 화면에 '판본 재선정' 링크가 있다", async () => {
    mockFetch([
      { url: /\/api\/admin\/crawl\/jobs(\?|$)/, data: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0, first: true, last: true } },
      { url: /\/api\/admin\/crawl\/jobs\/active$/, data: null },
    ]);
    renderWithProviders(<CrawlAdminPage />, { route: "/admin/crawl", path: "/admin/crawl", auth: "admin" });
    expect(await screen.findByRole("link", { name: /재선정/ })).toHaveAttribute("href", "/admin/reselect");
  });

  it("관리자는 /admin/reselect 로 들어가 화면을 본다", async () => {
    mockFetch([
      { url: PLAN, data: filePlan() },
      { url: PREVIEW, data: reselectPreview() },
    ]);
    renderWithProviders(<App />, { route: "/admin/reselect", auth: "admin" });
    expect(await screen.findByRole("heading", { level: 1, name: /재선정/ })).toBeInTheDocument();
  });

  it("관리자가 아니면 화면이 열리지 않는다 (AdminRoute 안에 있다)", async () => {
    mockFetch([
      { url: PLAN, data: filePlan() },
      { url: PREVIEW, data: reselectPreview() },
    ]);
    renderWithProviders(<App />, { route: "/admin/reselect", auth: "user" });
    await waitFor(() => expect(screen.queryByRole("heading", { level: 1, name: /재선정/ })).not.toBeInTheDocument());
    expect(findCalls(PREVIEW)).toHaveLength(0);
  });
});
