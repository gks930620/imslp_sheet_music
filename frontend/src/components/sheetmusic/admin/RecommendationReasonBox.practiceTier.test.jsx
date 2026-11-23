import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { RecommendationReasonBox } from "./RecommendationReasonBox.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch } from "../../../test/apiMock.js";
import {
  adminEditionRecommended,
  adminRecommendationLog,
  autoRecommendationLog,
  clearedRecommendationLog,
  recommendationBlock,
  recommendationEditionRef,
} from "../../../test/fixtures.js";
import { bodyText, expectNoText, expectText } from "../../../test/text.js";

/**
 * "이 판본을 고른 이유" 의 연습용 기준 문구 — 02_API_명세서 §13-2 · §13-9, 기획 07 (2026-11-24 senior-dev).
 *
 * <p>`auto.rule` 이 세 가지로 늘었다: 옛 {@code MOST_IMSLP_DOWNLOADS}(그대로 둔다 — 옛 줄은 옛 규칙으로 읽혀야 한다) ·
 * {@code PRACTICE_TIER} · {@code PRACTICE_TIER_UNDO}.
 * <ul>
 *   <li>PRACTICE_TIER + previousEdition 있음 → "자동 재지정 — 연습용 기준" (재선정이 앞 추천을 갈아 끼운 줄)</li>
 *   <li>PRACTICE_TIER + previousEdition 없음 → "자동 지정 — 연습용 기준" (첫 지정)</li>
 *   <li>PRACTICE_TIER_UNDO → 되돌렸다는 말. 주의: 이 줄의 auto 에는 후보 수·순위가 없다 — "후보 null개" 로 그리면 안 된다.</li>
 * </ul>
 * 문구는 designer 확정 대기 — 아래는 "자동 (재)지정" 과 "연습용 기준" 의 구분만 잠근다.
 */
const practiceAuto = { rule: "PRACTICE_TIER", imslpDownloadCount: 120, candidateCount: 2, rank: 1 };
const undoAuto = { rule: "PRACTICE_TIER_UNDO", imslpDownloadCount: null, candidateCount: null, rank: null };

function renderBox(current, extra = {}) {
  mockFetch([]);
  return renderWithProviders(
    <RecommendationReasonBox
      workId={21}
      hasRecommendation
      reviewed={false}
      recommendation={recommendationBlock({ current, ...extra })}
      recommendedEdition={adminEditionRecommended}
      onChanged={vi.fn()}
      onToast={vi.fn()}
    />,
    { route: "/admin/works/21", path: "/admin/works/:id", auth: "admin" },
  );
}

describe("A-1 상자 — PRACTICE_TIER", () => {
  it("앞 추천이 있었으면 '자동 재지정 — 연습용 기준'", () => {
    renderBox(autoRecommendationLog({ auto: practiceAuto, previousEdition: recommendationEditionRef({ editionId: 300 }) }));
    expectText("자동 재지정");
    expectText("연습용 기준");
  });

  it("앞 추천이 없으면 '자동 지정 — 연습용 기준' (재지정이라고 쓰지 않는다)", () => {
    renderBox(autoRecommendationLog({ auto: practiceAuto, previousEdition: null }));
    expectText("자동 지정");
    expectText("연습용 기준");
    expectNoText("재지정");
  });

  it("옛 규칙(MOST_IMSLP_DOWNLOADS) 줄은 옛 문구 그대로다 — 연습용 기준이라고 다시 쓰지 않는다", () => {
    renderBox(autoRecommendationLog());
    expectText("IMSLP 다운로드가 가장 많은 것");
    expectNoText("연습용 기준");
  });
});

describe("A-1 상자 — PRACTICE_TIER_UNDO", () => {
  it("되돌린 줄이라고 말하고, 비어 있는 후보 수·순위를 그리지 않는다", () => {
    renderBox(autoRecommendationLog({ auto: undoAuto, previousEdition: recommendationEditionRef({ editionId: 300 }) }));
    expect(bodyText()).toMatch(/되돌/);
    expectNoText("후보");
    expectNoText("null");
    expectNoText("NaN");
    expectNoText("undefined");
  });

  it("이력 줄에서도 같다 — '자동으로 골랐어요 · 후보 …위' 로 새지 않는다", async () => {
    const user = userEvent.setup();
    const undo = autoRecommendationLog({ id: 50, auto: undoAuto, previousEdition: recommendationEditionRef({ editionId: 300 }) });
    renderBox(undo, { history: [undo, adminRecommendationLog({ id: 91 })], historyCount: 2 });
    await user.click(screen.getByRole("button", { name: /바뀐 이력 \(2\)/ }));
    const row = document.querySelectorAll(".recommendation-history-row")[0];
    expect(row.textContent).toMatch(/되돌/);
    expect(row.textContent).not.toMatch(/후보|NaN|null/);
  });
});

describe("이력 줄 — NOT_PRACTICE_READY (재선정이 추천을 내린 줄)", () => {
  it("뺀 사유가 연습용 기준임을 말한다", async () => {
    const user = userEvent.setup();
    const cleared = clearedRecommendationLog({ id: 93, clearedReason: "NOT_PRACTICE_READY" });
    renderBox(null, { history: [cleared, autoRecommendationLog()], historyCount: 2 });
    await user.click(screen.getByRole("button", { name: /바뀐 이력 \(2\)/ }));
    expectText("연습용");
  });
});
