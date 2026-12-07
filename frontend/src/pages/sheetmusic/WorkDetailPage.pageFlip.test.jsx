import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { WorkDetailPage } from "./WorkDetailPage.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch } from "../../test/apiMock.js";
import { edition, workDetail } from "../../test/fixtures.js";
import { expectNoText, expectText, findText } from "../../test/text.js";

/**
 * 곡 상세가 **언제 쪽 넘기기를 켜는가** — 화면정의 `11 §3-0` · `03_곡상세 §3-5`.
 * 조작 줄 자체의 동작은 `PreviewLightbox.paging.test.jsx` 가 본다. 여기서는 **켜는 조건과 캡션**만 본다.
 *
 * 규칙(11 §3-0): `previewUrl != null` ∧ `downloadable == true` ∧ 총 쪽수 ≥ 2 → 켜짐.
 * 켜지면 캡션에서 `(1쪽/12쪽)` 이 빠진다(쪽 숫자는 조작 줄에 한 번만).
 */

function renderDetail(data) {
  mockFetch([
    { url: "/api/editions/301/download", method: "HEAD", raw: "" },
    { url: /\/api\/works\/21$/, data },
  ]);
  return renderWithProviders(<WorkDetailPage />, { route: "/works/21", path: "/works/:id" });
}

async function openRecommendedLightbox(data) {
  const user = userEvent.setup();
  renderDetail(data);
  await findText("추천 판본");
  await user.click(screen.getByAltText("월광 소나타 첫 페이지 미리보기"));
  return user;
}

const pager = () => screen.queryByRole("button", { name: "다음" });
const loader = () => document.querySelector("img.page-loader");

describe("곡 상세 — 쪽 넘기기를 켜는 조건 (11 §3-0)", () => {
  it("받을 수 있는 12쪽 판본: 조작 줄이 서고 캡션에서 쪽 숫자가 빠진다", async () => {
    await openRecommendedLightbox(workDetail());

    expect(pager()).toBeInTheDocument();
    expectText("월광 소나타 — 전체 악보 · 전곡");
    expectNoText("(1쪽/12쪽)");
    // 1쪽은 가진 PNG 로 즉시, 선명한 쪽은 그 판본의 주소에서 받는다
    expect(loader()).toHaveAttribute("src", "/api/editions/301/pages/1");
  });

  it("받을 수 없는 판본(downloadable=false)은 꺼짐 — 기존 1쪽 라이트박스와 캡션 그대로", async () => {
    await openRecommendedLightbox(
      workDetail({
        recommendedEdition: edition({ koreaCopyright: "RESTRICTED", downloadable: false, downloadUrl: null }),
      }),
    );

    expect(pager()).not.toBeInTheDocument();
    expect(loader()).toBeNull();
    expectText("월광 소나타 — 전체 악보 · 전곡 (1쪽/12쪽)");
  });

  it("총 1쪽이면 꺼짐 — 조작 줄도 없고 캡션의 쪽 부분도 없다('(1쪽/1쪽)' 은 소음)", async () => {
    await openRecommendedLightbox(workDetail({ recommendedEdition: edition({ pageCount: 1 }) }));

    expect(pager()).not.toBeInTheDocument();
    expectText("월광 소나타 — 전체 악보 · 전곡");
    expectNoText("(1쪽/1쪽)");
    expectNoText("1쪽/");
  });

  it("쪽수를 모르는 판본(pageCount=null)은 켜짐 — 캡션에 'null쪽' 이 새지 않는다(계약 §14-3)", async () => {
    await openRecommendedLightbox(workDetail({ recommendedEdition: edition({ pageCount: null }) }));

    expect(pager()).toBeInTheDocument();
    expectNoText("null");
  });

  it("다른 판본 행의 썸네일에서 열어도 같은 규칙이고, 쪽 주소는 그 판본의 것이다", async () => {
    const user = userEvent.setup();
    renderDetail(
      workDetail({
        otherEditions: [edition({ id: 302, pageCount: 8, previewUrl: "/uploads/302.png", downloadUrl: "/api/editions/302/download" })],
      }),
    );
    await findText("다른 판본 보기 (1개)");

    await user.click(screen.getByRole("button", { name: /다른 판본 보기/ }));
    await user.click(screen.getByAltText("전체 악보 미리보기"));

    expect(pager()).toBeInTheDocument();
    expect(loader()).toHaveAttribute("src", "/api/editions/302/pages/1");
  });
});
