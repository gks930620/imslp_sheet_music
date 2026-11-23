import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { WorkDetailPage } from "./WorkDetailPage.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch } from "../../test/apiMock.js";
import { edition, editionOtherFree, workDetail } from "../../test/fixtures.js";
import { bodyText, expectNoText, expectText, findText } from "../../test/text.js";

/**
 * 판본 성격 배지 — 02_API_명세서 §13-4 `EditionDTO.editionNature`, 기획 07 §3 (2026-11-24 senior-dev).
 *
 * <p><b>고정인 것</b>: 배지 값 3개 — `현대 조판` / `인쇄본` / `자필 원고` (기획 07 §3).
 * <b>고정이 아닌 것</b>: 자필 원고 줄의 안내 문장(designer 가 확정 중) — 그래서 "연습용" 이라는 단어만 잠근다.
 *
 * <p><b>사용자 화면에 내부 용어를 내지 않는다</b>(기획 07 §3): 계층(tier)·순위·IMSLP 다운로드 수·코드 이름
 * (MODERN/PRINTED/MANUSCRIPT)은 관리자만 아는 말이다. 배지는 "무슨 판본인가" 만 말한다.
 */
/** 다른 판본 목록은 기본 접힘이다 — 줄을 보려면 펼친다 */
async function expandOthers(count) {
  const name = new RegExp(`다른 판본 보기 \\(${count}개\\)`);
  await userEvent.click(await screen.findByRole("button", { name }));
}

function renderDetail(data) {
  mockFetch([
    { url: "/api/editions/301/download", method: "HEAD", raw: "" },
    { url: /\/api\/works\/21$/, data },
  ]);
  return renderWithProviders(<WorkDetailPage />, { route: "/works/21", path: "/works/:id" });
}

const BADGES = [
  ["MODERN", "현대 조판"],
  ["PRINTED", "인쇄본"],
  ["MANUSCRIPT", "자필 원고"],
];

describe("WorkDetailPage — 추천 카드의 판본 성격 배지", () => {
  it.each(BADGES)("%s → '%s'", async (nature, label) => {
    renderDetail(workDetail({ recommendedEdition: edition({ editionNature: nature }) }));
    await findText("월광 소나타");

    const card = screen.getByTestId("recommended-edition");
    expect(card).toHaveTextContent(label);
    // 나머지 둘은 없다 — 배지는 하나만 붙는다
    BADGES.filter(([code]) => code !== nature).forEach(([, other]) => expect(card).not.toHaveTextContent(other));
  });

  it("자필 원고에는 '연습용' 취지의 안내 한 줄이 따라붙는다 — 인쇄본·현대 조판에는 없다", async () => {
    renderDetail(workDetail({ recommendedEdition: edition({ editionNature: "MANUSCRIPT" }) }));
    await findText("월광 소나타");
    expect(screen.getByTestId("recommended-edition")).toHaveTextContent(/연습용/);
  });

  it.each(["MODERN", "PRINTED"])("%s 에는 '연습용' 안내가 없다 (모든 카드에 경고를 붙이면 아무도 안 읽는다)", async (nature) => {
    renderDetail(workDetail({ recommendedEdition: edition({ editionNature: nature }) }));
    await findText("월광 소나타");
    expectNoText("연습용");
  });

  it("editionNature 가 없어도(null) 깨지지 않고 배지만 없다", async () => {
    renderDetail(workDetail({ recommendedEdition: edition({ editionNature: null }) }));
    await findText("월광 소나타");
    BADGES.forEach(([, label]) => expectNoText(label));
  });
});

describe("WorkDetailPage — '다른 판본' 줄의 배지", () => {
  it("각 줄에 그 판본의 성격이 붙는다 — 추천 카드와 같은 문구", async () => {
    renderDetail(
      workDetail({
        recommendedEdition: edition({ editionNature: "MODERN" }),
        otherEditions: [
          { ...editionOtherFree, id: 302, editionNature: "MANUSCRIPT" },
          { ...editionOtherFree, id: 305, editionNature: "PRINTED", publisher: "Schirmer" },
        ],
        downloadableOtherCount: 2,
      }),
    );
    await findText("월광 소나타");
    await expandOthers(2);

    const rows = document.querySelectorAll(".edition-row");
    expect(rows).toHaveLength(2);
    const texts = [...rows].map((row) => row.textContent);
    expect(texts.some((t) => t.includes("자필 원고"))).toBe(true);
    expect(texts.some((t) => t.includes("인쇄본"))).toBe(true);
    // 줄 하나에 배지는 하나
    texts.forEach((t) => expect(BADGES.filter(([, label]) => t.includes(label)).length).toBeLessThanOrEqual(1));
  });

  it("자필 원고 줄에도 '연습용' 안내가 있다", async () => {
    renderDetail(
      workDetail({
        recommendedEdition: edition({ editionNature: "PRINTED" }),
        otherEditions: [{ ...editionOtherFree, id: 302, editionNature: "MANUSCRIPT" }],
        downloadableOtherCount: 1,
      }),
    );
    await findText("월광 소나타");
    await expandOthers(1);
    const row = document.querySelector(".edition-row");
    expect(within(row).getByText(/자필 원고/)).toBeInTheDocument();
    expect(row).toHaveTextContent(/연습용/);
  });
});

describe("WorkDetailPage — 내부 용어를 사용자 화면에 내지 않는다 (기획 07 §3)", () => {
  const FORBIDDEN = ["계층", "순위", "다운로드 수", "다운로드수", "tier", "Tier", "MODERN", "PRINTED", "MANUSCRIPT", "editionNature", "nonSolo"];

  it.each(["MODERN", "PRINTED", "MANUSCRIPT"])("%s 판본이 있는 곡 상세 어디에도 금지어가 없다", async (nature) => {
    renderDetail(
      workDetail({
        recommendedEdition: edition({ editionNature: nature }),
        otherEditions: [{ ...editionOtherFree, editionNature: "MANUSCRIPT" }],
        downloadableOtherCount: 1,
      }),
    );
    await findText("월광 소나타");
    await expandOthers(1);
    const text = bodyText();
    FORBIDDEN.forEach((word) => expect(text, `금지어 '${word}'`).not.toContain(word));
    expectText("월광 소나타");
  });
});
