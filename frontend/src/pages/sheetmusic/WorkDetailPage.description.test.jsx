import { describe, expect, it } from "vitest";
import { WorkDetailPage } from "./WorkDetailPage.jsx";
import { WorkCard } from "../../components/sheetmusic/WorkCard.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch } from "../../test/apiMock.js";
import { edition, workDetail, workMoonlight } from "../../test/fixtures.js";
import { expectNoText, expectText, findText } from "../../test/text.js";

/**
 * 곡 상세의 **곡 설명 문단** — 화면정의 `03_곡상세 §3-8`, 계약 02 §3-3, 기획 `01` §18-4.
 *
 * 이 파일이 잠그는 것은 **위계와 유무**뿐이다:
 * ① `연도·조성·악장` 줄 **아래**, `수록곡 안내` **위**(DOM 순서) ② 라벨·아이콘 없음
 * ③ 값이 없으면 **문단 자체가 없다**(자리 문구 금지) ④ 곡 상태 4종 전부에서 보인다
 * ⑤ 카드·목록에는 나오지 않는다 ⑥ 글자는 글자다(HTML 로 해석하지 않는다).
 *
 * **크기·색·줄간격(16px / #333 / 1.7)은 테스트하지 않는다** — 토큰과 CSS 의 몫이고 jsdom 이 못 본다.
 * designer 가 "위계를 지키는 유일한 자동 방어선" 이라고 적은 것은 **순서**이므로, 거기에 단언을 건다.
 */

const DESCRIPTION = workDetail().description;

function renderDetail(data = workDetail()) {
  mockFetch([
    { url: "/api/editions/301/download", method: "HEAD", raw: "" },
    { url: /\/api\/works\/21$/, data },
  ]);
  return renderWithProviders(<WorkDetailPage />, { route: "/works/21", path: "/works/:id" });
}

const paragraph = () => document.querySelector(".work-detail-description");
const facts = () => document.querySelector(".work-detail-facts");
const collection = () => document.querySelector(".work-detail-collection");

/** a 가 b 보다 DOM 에서 앞서는가 */
function comesBefore(a, b) {
  return Boolean(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
}

describe("곡 상세 — 곡 설명 문단 (03 §3-8)", () => {
  it("설명이 한 문단으로 보이고, 라벨도 아이콘도 없다", async () => {
    renderDetail();
    await findText("추천 판본");

    expect(paragraph()).not.toBeNull();
    expect(paragraph()).toHaveTextContent(DESCRIPTION);
    // 라벨을 붙이지 않는다(§3-8-2) — 안내문 71개가 이미 `이 악보에는` 으로 스스로를 라벨한다
    expectNoText("곡 설명");
    expect(paragraph().querySelector(".material-icons")).toBeNull();
  });

  it("자리: `연도·조성·악장` 줄 아래, `수록곡 안내` 위 — 위계를 지키는 자동 방어선", async () => {
    renderDetail(
      workDetail({ collectionGuide: "이 악보에는 3개 악장이 들어 있어요 — 흔히 아는 느린 선율은 1악장이에요" }),
    );
    await findText("추천 판본");

    expect(facts()).not.toBeNull();
    expect(collection()).not.toBeNull();
    expect(comesBefore(facts(), paragraph())).toBe(true);
    expect(comesBefore(paragraph(), collection())).toBe(true);
  });

  it("설명과 안내문은 서로 다른 두 요소다 — 한 문단에 이어 붙이지 않는다", async () => {
    renderDetail(workDetail({ collectionGuide: "이 악보에는 3개 악장이 들어 있어요" }));
    await findText("추천 판본");

    expect(paragraph()).not.toBe(collection());
    expect(paragraph().textContent).not.toContain("이 악보에는");
    expect(collection().textContent).not.toContain(DESCRIPTION);
  });
});

describe("설명이 없는 곡 (§3-8-6)", () => {
  it.each([
    ["null", null],
    ["빈 문자열", ""],
    ["공백뿐", "   "],
  ])("%s 이면 문단 자체가 없다 — 자리 문구도 빈 자리도 없다", async (_label, value) => {
    renderDetail(workDetail({ description: value }));
    await findText("추천 판본");

    expect(paragraph()).toBeNull();
    expectNoText("설명 준비 중");
  });
});

describe("곡 상태와 무관하다 (§18-4-4) — 카드 밖이라 분기가 없다", () => {
  it("준비 중(추천 판본 없음)에서도 보인다", async () => {
    renderDetail(workDetail({ status: "PREPARING", recommendedEdition: null, imslpCandidateEdition: null }));
    await findText("월광 소나타");

    expect(paragraph()).toHaveTextContent(DESCRIPTION);
  });

  it.each(["RESTRICTED", "UNKNOWN"])("%s 판본(받을 수 없음)에서도 보인다", async (koreaCopyright) => {
    renderDetail(
      workDetail({ recommendedEdition: edition({ koreaCopyright, downloadable: false, downloadUrl: null }) }),
    );
    await findText("월광 소나타");

    expect(paragraph()).toHaveTextContent(DESCRIPTION);
  });
});

describe("설명이 새어 나가지 않는 자리", () => {
  it("곡 카드(검색·인기곡·작곡가 상세)는 설명을 그리지 않는다 — 서버가 실어 보내도", () => {
    renderWithProviders(<WorkCard work={{ ...workMoonlight, description: DESCRIPTION }} />);

    expectNoText(DESCRIPTION);
  });
});

describe("글자는 글자다", () => {
  it("HTML 로 해석하지 않는다 — `<b>` 는 태그가 아니라 글자로 보인다", async () => {
    renderDetail(workDetail({ description: "<b>굵게</b> 보이지 않아요." }));
    await findText("추천 판본");

    expectText("<b>굵게</b> 보이지 않아요.");
    expect(paragraph().querySelector("b")).toBeNull();
  });

  it("개행이 섞여 와도 한 단락이다 — 줄을 쪼개지 않는다", async () => {
    renderDetail(workDetail({ description: "첫 줄이에요.\n둘째 줄이에요." }));
    await findText("추천 판본");

    expect(document.querySelectorAll(".work-detail-description")).toHaveLength(1);
    expect(paragraph().textContent).toContain("첫 줄이에요.");
    expect(paragraph().textContent).toContain("둘째 줄이에요.");
  });
});
