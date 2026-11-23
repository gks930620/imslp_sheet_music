import { formatClearedReason, RECOMMEND_WARNING_ORDER } from "./format.js";

/** 초보자 연습용 판본 기준 — 02_API_명세서 §13-5 · §13-9 (2026-11-24 senior-dev) */
describe("경고 순서 상수 (§13-5)", () => {
  it("MANUSCRIPT 가 맨 끝, 그 앞은 기존 6종 순서 그대로", () => {
    expect(RECOMMEND_WARNING_ORDER).toEqual([
      "WORK_BECOMES_CLOSED",
      "HAS_DOWNLOAD_HISTORY",
      "NOT_DOWNLOADABLE",
      "PARTS",
      "ARRANGEMENT",
      "PARTIAL_SCOPE",
      "MANUSCRIPT",
    ]);
  });
});

describe("formatClearedReason — NOT_PRACTICE_READY (§13-9 CLEAR)", () => {
  it("모르는 코드의 폴백이 아니라 전용 문구이고, 연습용 기준 때문임을 말한다", () => {
    const text = formatClearedReason("NOT_PRACTICE_READY");
    expect(text).not.toBe(formatClearedReason("SOMETHING_NEW"));
    expect(text).toMatch(/연습용/);
    // 다른 CLEARED 문구들과 같은 머리말 — 이력 줄이 한 가족으로 읽힌다
    expect(text.startsWith("추천을 뺐어요")).toBe(true);
  });
});
