import { screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { SearchResultPage } from "./SearchResultPage.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch, findCall, findCalls } from "../../test/apiMock.js";
import { searchResponse, workNocturne2, popularWorks } from "../../test/fixtures.js";
import { expectNoText, expectText, findText } from "../../test/text.js";

/**
 * 검색 결과 — **통합 검색으로 복귀** (기획 `04` §0-5·§4-A, 주인 2026-11-27 "곡명/작곡가 선택은 의미없는 듯").
 *
 * 사라지는 것: 검색 기준 세그먼트 · 주소/요청의 `in` · 건수 옆 "· 곡명에서 찾음" ·
 * 0건의 "전체로 찾기"([B])와 "지금은 '곡명'에서만 찾고 있어요" 고지 · 결과의 기준 탭.
 * 남는 것: 작곡가 카드 + 곡 목록 하나 · 필터 · 페이지 · 0건 두 갈래(필터 / 기존 안내 + 인기곡 5개).
 */

const SEARCH = /\/api\/works\/search/;
const POPULAR = "/api/works/popular";
const COMPOSER_CARD = { id: 6, nameKo: "쇼팽", nameOriginal: "Chopin, Frédéric", workCount: 10 };

function renderSearch(route, routes) {
  mockFetch(routes);
  return renderWithProviders(<SearchResultPage />, { route, path: "/search" });
}

describe("검색 기준이 화면에서 사라진다", () => {
  it("세그먼트(전체·곡명·작곡가) 자리가 없다", async () => {
    renderSearch("/search?q=녹턴", [{ url: SEARCH, data: searchResponse() }]);
    await findText("녹턴 2번");

    expect(document.querySelector(".search-scope")).toBeNull();
    expect(screen.queryByRole("radio", { name: "곡명" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "작곡가" })).not.toBeInTheDocument();
    expect(screen.queryAllByRole("tab")).toHaveLength(0);
  });

  it("건수 줄에 기준 표시가 붙지 않는다", async () => {
    renderSearch("/search?q=녹턴", [
      { url: SEARCH, data: searchResponse({ totalElements: 21, unfilteredTotal: 21 }) },
    ]);
    await findText("'녹턴' 검색 결과 21곡");

    expectNoText("에서 찾음");
  });

  it("API 요청에 in 을 싣지 않는다", async () => {
    renderSearch("/search?q=녹턴", [{ url: SEARCH, data: searchResponse() }]);
    await findText("녹턴 2번");

    expect(findCall(SEARCH).params.has("in")).toBe(false);
  });
});

describe("옛 주소 (`04` §4-A-5)", () => {
  it("?in=COMPOSER 가 붙은 옛 링크도 오류 없이 통합 결과로 열리고, 그 값은 서버로 가지 않는다", async () => {
    renderSearch("/search?q=쇼팽&in=COMPOSER", [
      { url: SEARCH, data: searchResponse({ q: "쇼팽", composers: [COMPOSER_CARD] }) },
    ]);
    await findText("녹턴 2번");

    expect(findCall(SEARCH).params.has("in")).toBe(false);
    expectText("작곡가: 쇼팽 (Chopin, Frédéric)");
    expectNoText("에서 찾음");
  });

  it("?in=TITLE 이어도 작곡가 카드를 숨기지 않는다 — 기준이 없으므로 서버가 준 카드를 그대로 그린다", async () => {
    renderSearch("/search?q=쇼팽&in=TITLE", [
      { url: SEARCH, data: searchResponse({ q: "쇼팽", composers: [COMPOSER_CARD] }) },
    ]);
    await findText("녹턴 2번");

    expectText("작곡가: 쇼팽 (Chopin, Frédéric)");
    expectText("등록된 곡 10개 모두 보기");
  });
});

describe("작곡가가 걸린 결과는 한 목록이다 (`04` §4-A-3)", () => {
  it("작곡가 카드 → 곡 목록 순서로 한 화면, 탭·소제목이 없다", async () => {
    renderSearch("/search?q=쇼팽", [
      {
        url: SEARCH,
        data: searchResponse({ q: "쇼팽", works: [workNocturne2], composers: [COMPOSER_CARD], totalElements: 10 }),
      },
    ]);
    await findText("녹턴 2번");

    expect(document.querySelectorAll(".composer-match-card")).toHaveLength(1);
    expect(screen.queryAllByRole("tab")).toHaveLength(0);
    expect(screen.queryByRole("heading", { name: "곡" })).not.toBeInTheDocument();
    // 카드가 목록보다 먼저 온다
    const card = document.querySelector(".composer-match-card");
    const list = document.querySelector(".post-list");
    expect(card.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});

describe("0건은 두 갈래다 (`04` §4-A-4)", () => {
  it("필터 없는 0건: 기존 안내 + 인기곡 5개. '전체로 찾기'·기준 고지는 어디에도 없다", async () => {
    renderSearch("/search?q=없는곡", [
      { url: SEARCH, data: searchResponse({ q: "없는곡", works: [], totalElements: 0, unfilteredTotal: 0 }) },
      { url: POPULAR, data: popularWorks(5) },
    ]);
    await findText("'없는곡'에 맞는 곡을 찾지 못했어요");

    expectText("작곡가 이름으로 찾아보세요");
    expectText("지금은 피아노 악보만 있어요");
    expect(screen.getByRole("link", { name: /IMSLP 에서 직접 찾아보기/ })).toBeInTheDocument();
    await findText("인기곡 1");
    expectNoText("전체로 찾기");
    expectNoText("에서만 찾고 있어요");
    expectNoText("전체에서 찾으면");
  });

  it("필터 때문에 0건: 필터 안내만, 인기곡·기존 안내는 겹치지 않는다", async () => {
    const fetchMock = mockFetch([
      { url: SEARCH, data: searchResponse({ q: "녹턴", works: [], totalElements: 0, unfilteredTotal: 21 }) },
      { url: POPULAR, data: popularWorks(5) },
    ]);
    renderWithProviders(<SearchResultPage />, { route: "/search?q=녹턴&level=ELEMENTARY", path: "/search" });
    await findText("이 조건에 맞는 곡이 없어요");

    expectNoText("맞는 곡을 찾지 못했어요");
    expectNoText("전체로 찾기");
    expect(findCalls(POPULAR, fetchMock)).toHaveLength(0);
  });
});
