import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { RecommendChangePanel } from "./RecommendChangePanel.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch, findCalls } from "../../../test/apiMock.js";
import { adminEdition, adminEditionRecommended, autoRecommendationLog } from "../../../test/fixtures.js";
import { bodyText, expectText, findText } from "../../../test/text.js";

/**
 * 경고 7번째 `MANUSCRIPT` — 02_API_명세서 §13-5 (2026-11-24 senior-dev). 기존 6종은 RecommendChangePanel.test.jsx.
 *
 * <p>고정하는 것 셋:
 * <ol>
 *   <li><b>목록 맨 끝</b>에 온다 — {@code … → PARTIAL_SCOPE → MANUSCRIPT}. 서버가 어떤 순서로 주든 화면 순서가 이긴다
 *       (RECOMMEND_WARNING_ORDER 가 순서의 단일 출처다).</li>
 *   <li><b>"이 판본은 이런 판본이에요" 묶음</b>(판본의 성질)에 속한다 — "바뀌면 생기는 일"(변경의 결과)이 아니다.</li>
 *   <li><b>지정을 막지 않는다</b> — 경고만이다. 버튼이 그대로 켜져 있고 PUT 이 나간다(서버도 200).</li>
 * </ol>
 * 문구는 designer 확정 대기라 "자필" 이라는 단어만 잠근다.
 */
const PREVIEW = /\/api\/admin\/works\/21\/recommended-edition\/preview\?/;
const RECOMMEND = /\/api\/admin\/works\/21\/recommended-edition$/;
const manuscript = adminEdition({ id: 302, isRecommended: false, editionNature: "MANUSCRIPT", scope: "MOVEMENT", movementNumber: 2 });

function renderPanel(warnings) {
  mockFetch([
    { url: PREVIEW, data: { workId: 21, editionId: 302, warnings } },
    { url: RECOMMEND, method: "PUT", data: { workId: 21, editionId: 302, workStatus: "READY", recommendationReviewed: false, warnings } },
  ]);
  const onDone = vi.fn();
  renderWithProviders(
    <RecommendChangePanel
      workId={21}
      edition={manuscript}
      currentEdition={adminEditionRecommended}
      currentReason={autoRecommendationLog()}
      onCancel={vi.fn()}
      onDone={onDone}
    />,
    { route: "/admin/works/21", path: "/admin/works/:id", auth: "admin" },
  );
  return { onDone };
}

describe("경고 7 — 자필 원고 (MANUSCRIPT)", () => {
  it("단독이면 경고 상자에 자필 원고 안내가 뜬다", async () => {
    renderPanel(["MANUSCRIPT"]);
    await findText("자필");
  });

  it("맨 끝이다 — 서버가 앞에 주어도 PARTIAL_SCOPE 뒤에 나온다", async () => {
    renderPanel(["MANUSCRIPT", "PARTIAL_SCOPE", "ARRANGEMENT"]);
    await findText("자필");
    const text = bodyText();
    const arrangement = text.indexOf("편곡이에요");
    const partial = text.indexOf("2악장만 들어 있어요");
    const handwritten = text.indexOf("자필");
    expect(arrangement).toBeGreaterThan(-1);
    expect(partial).toBeGreaterThan(arrangement);
    expect(handwritten).toBeGreaterThan(partial);
  });

  it("'이 판본은 이런 판본이에요' 묶음에 들어간다 — 변경 결과 묶음과 함께 있어도 그쪽이 아니다", async () => {
    renderPanel(["HAS_DOWNLOAD_HISTORY", "MANUSCRIPT"]);
    await findText("자필");
    const text = bodyText();
    expect(text.indexOf("바뀌면 생기는 일")).toBeLessThan(text.indexOf("이 판본은 이런 판본이에요"));
    expect(text.indexOf("이 판본은 이런 판본이에요")).toBeLessThan(text.indexOf("자필"));
  });

  it("개수에 센다 — 경고 2개면 '2가지'", async () => {
    renderPanel(["PARTIAL_SCOPE", "MANUSCRIPT"]);
    await findText("바꾸기 전에 확인할 것 2가지");
  });

  it("지정을 막지 않는다 — 버튼이 켜져 있고, 사유를 고르면 PUT 이 나가 onDone 이 불린다", async () => {
    const user = userEvent.setup();
    const { onDone } = renderPanel(["MANUSCRIPT"]);
    await findText("자필");

    const button = screen.getByRole("button", { name: "이 판본으로 바꾸기" });
    expect(button).toBeEnabled();
    await user.click(screen.getAllByRole("radio")[0]);
    await user.click(button);

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    expect(findCalls(RECOMMEND).filter((call) => call.method === "PUT")).toHaveLength(1);
  });

  it("경고가 없으면 자필 안내도 없다", async () => {
    renderPanel([]);
    await findText("지금 추천");
    expect(bodyText()).not.toContain("자필");
    expectText("이 판본으로 바꾸기");
  });
});
