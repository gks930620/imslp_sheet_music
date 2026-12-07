import { beforeEach, describe, expect, it } from "vitest";
import * as recentWorks from "./recentWorks.js";

/**
 * 최근 본 곡 — **폐기** (기획 `01` §18-2 · `05` §4-0, 주인 2026-11-27).
 *
 * 남는 일은 하나뿐이다: **이미 브라우저에 쌓인 기록을 지우는 것.** 읽기·저장은 사라진다.
 * 모듈 자체는 `purgeRecentWorks` 와 키 이름만 남긴다 — 지우는 코드가 지울 대상의 이름을 알아야 하기 때문이다.
 * (03_기술결정 §34-2: 몇 릴리스 뒤 이 모듈째 지운다.)
 */

beforeEach(() => localStorage.clear());

describe("최근 본 곡 폐기", () => {
  it("쌓여 있던 기록을 지운다", () => {
    localStorage.setItem(recentWorks.RECENT_WORKS_KEY, JSON.stringify({ PIANO: [21, 23], VIOLIN: [5] }));

    recentWorks.purgeRecentWorks();

    expect(localStorage.getItem(recentWorks.RECENT_WORKS_KEY)).toBeNull();
  });

  it("남의 저장은 건드리지 않는다 — 즐겨찾기 로그인 의도 같은 다른 키는 그대로", () => {
    localStorage.setItem(recentWorks.RECENT_WORKS_KEY, JSON.stringify({ PIANO: [21] }));
    localStorage.setItem("sheetmusic.somethingElse", "keep");

    recentWorks.purgeRecentWorks();

    expect(localStorage.getItem("sheetmusic.somethingElse")).toBe("keep");
  });

  it("지울 것이 없어도, 저장이 막힌 환경이어도 조용히 끝난다", () => {
    expect(() => recentWorks.purgeRecentWorks()).not.toThrow();
    expect(() => recentWorks.purgeRecentWorks()).not.toThrow();
  });

  it("읽기·저장 함수는 더 이상 없다 — 되살려 쓰지 못하게", () => {
    expect(recentWorks.rememberRecentWork).toBeUndefined();
    expect(recentWorks.readRecentWorkIds).toBeUndefined();
    expect(recentWorks.clearRecentWorks).toBeUndefined();
  });
});
