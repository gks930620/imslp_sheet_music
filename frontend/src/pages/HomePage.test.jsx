import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it } from "vitest";
import { HomePage } from "./HomePage.jsx";
import { renderWithProviders } from "../test/renderWithProviders.jsx";
import { mockFetch, fetchCalls } from "../test/apiMock.js";
import { expectNoText, expectText } from "../test/text.js";
import { RECENT_WORKS_KEY } from "../lib/recentWorks.js";

/**
 * 01_홈 — **검색창 하나뿐인 홈** (기획 `01` §18-1, 주인 2026-11-27 "구글처럼 그냥 검색만").
 *
 * 2026-11-27 이전의 홈은 인기곡 10 · 작곡가 8 · 최근 본 곡을 각각 요청해 진열했다. 셋 다 빠졌다:
 * - **인기곡**: 홈에서 뺀다. 0건 안내의 인기곡 5개는 그대로다(`04` §4-A-4 — 거긴 막다른 곳의 출구다).
 * - **작곡가 영역**: 홈에서만 뺀다. **헤더 "작곡가" 메뉴와 작곡가 목록 화면은 그대로 산다**(`01` §18-1 표).
 * - **최근 본 곡**: 기능째 폐기(`05` §4-0) — 저장도 멈추고 쌓인 기록도 지운다(RecentWorksRetired.test.jsx).
 *
 * 그래서 이 화면의 계약은 한 줄이다: **홈은 API 를 하나도 부르지 않는다.**
 */

const PLACEHOLDER = "곡 이름, 작곡가, 작품번호로 찾기 — 예: 월광, 쇼팽 녹턴, K.545";
/** `01` §18-1 2번 — 서로 다른 입력 방식 4가지. 고정이고, 전부 시드에서 1건 이상 걸린다 */
const CHIPS = ["월광", "쇼팽", "체르니 100번", "K.545"];

function renderHome() {
  const fetchMock = mockFetch([]);
  const rendered = renderWithProviders(<HomePage />);
  return { ...rendered, fetchMock };
}

beforeEach(() => localStorage.clear());

describe("HomePage — 검색창 하나", () => {
  it("서비스 이름·한 줄 설명·검색창, 보일러플레이트 흔적 없음", () => {
    renderHome();

    expect(screen.getByRole("heading", { level: 1, name: "쉬운악보" })).toBeInTheDocument();
    expect(screen.getByText("한국어로 검색하고 바로 받는 피아노 악보")).toBeInTheDocument();
    expect(screen.getByPlaceholderText(PLACEHOLDER)).toBeInTheDocument();
    expectNoText("Spring Boot Boilerplate");
  });

  it("화면이 열리면 커서가 검색창에 있다", () => {
    renderHome();
    expect(screen.getByPlaceholderText(PLACEHOLDER)).toHaveFocus();
  });

  it("입력 후 Enter → /piano/search?q= (주소에 검색 기준 in 이 붙지 않는다)", async () => {
    const user = userEvent.setup();
    const { getLocation } = renderHome();

    await user.type(screen.getByPlaceholderText(PLACEHOLDER), "엘리제{Enter}");

    expect(getLocation().pathname).toBe("/piano/search");
    expect(getLocation().params.get("q")).toBe("엘리제");
    expect(getLocation().params.get("in")).toBeNull();
  });

  it("빈 검색어 Enter → 이동 없음", async () => {
    const user = userEvent.setup();
    const { getLocation } = renderHome();

    await user.type(screen.getByPlaceholderText(PLACEHOLDER), "{Enter}");

    expect(getLocation().pathname).toBe("/");
  });
});

describe("HomePage — 예시 칩 4개 (`01` §18-1)", () => {
  it("월광 · 쇼팽 · 체르니 100번 · K.545 가 그 순서로 있다", () => {
    renderHome();

    expectText("예:");
    const chips = [...document.querySelectorAll(".example-chip")].map((chip) => chip.textContent.trim());
    expect(chips).toEqual(CHIPS);
  });

  it("누르면 그 검색어로 바로 검색한다 — 기준이 없으므로 다른 부수 동작이 없다", async () => {
    const user = userEvent.setup();
    const { getLocation } = renderHome();

    await user.click(screen.getByText("체르니 100번"));

    expect(getLocation().pathname).toBe("/piano/search");
    expect(getLocation().params.get("q")).toBe("체르니 100번");
    expect(getLocation().params.get("in")).toBeNull();
  });
});

describe("HomePage — 빠진 것들 (`01` §18-1)", () => {
  it("인기곡·작곡가·최근 본 곡 영역이 없다", () => {
    renderHome();

    expectNoText("지금 바로 받을 수 있는 인기곡");
    expectNoText("최근 본 곡");
    expectNoText("모든 작곡가 보기");
    expect(screen.queryByRole("heading", { name: "작곡가" })).not.toBeInTheDocument();
    expect(document.querySelector(".home-popular")).toBeNull();
    expect(document.querySelector(".home-composers")).toBeNull();
    expect(document.querySelector(".home-recent")).toBeNull();
  });

  it("검색 기준(전체·곡명·작곡가) 고르는 자리가 없다 (`04` §0-5 철회)", () => {
    renderHome();

    expect(document.querySelector(".search-scope")).toBeNull();
    expect(screen.queryByRole("radio", { name: "곡명" })).not.toBeInTheDocument();
    expectNoText("곡명");
  });

  it("**API 를 하나도 부르지 않는다** — 홈은 네트워크 없이 완성된다", () => {
    const { fetchMock } = renderHome();

    expect(fetchCalls(fetchMock)).toHaveLength(0);
  });

  it("최근 본 곡 기록이 남아 있어도 영역도 요청도 없다", () => {
    localStorage.setItem(RECENT_WORKS_KEY, JSON.stringify({ PIANO: [21, 23] }));

    const { fetchMock } = renderHome();

    expectNoText("최근 본 곡");
    expect(fetchCalls(fetchMock)).toHaveLength(0);
  });
});
