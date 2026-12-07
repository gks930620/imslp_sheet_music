import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { WorkFormPage } from "./WorkFormPage.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch } from "../../test/apiMock.js";
import { adminComposers, adminEdition, adminWorkDetail, pageResponse } from "../../test/fixtures.js";

/**
 * **저장으로 닫은 뒤 포커스** — 화면정의 `06` §B-1-3 ②, `00_공통` §5-1("어떤 경우에도 `<body>` 에 떨어뜨리지 않는다"),
 * 계약·근거는 `03_기술결정` §38-7.
 *
 * <p>🚨 <b>왜 모달 테스트가 아니라 화면 테스트인가</b> — designer 가 찾아낸 사고가 **모달 밖**에 있다.
 * {@code 저장} → {@code onSaved} → 섹션의 {@code onChanged} → 곡 상세 {@code reload} → {@code useApiResource} 가
 * {@code loading: true} 로 돌아가고 {@code WorkFormPage} 가 화면을 <b>스켈레톤으로 바꿔 판본 섹션을 통째로 떼어낸다.</b>
 * 그래서 <b>모달이 닫히는 순간 포커스를 되돌려도 그 직후 그 요소가 사라져 `<body>` 로 떨어진다</b> —
 * 되돌리는 시점이 "닫을 때" 가 아니라 <b>"목록이 다시 그려진 뒤"</b> 여야 한다.
 *
 * <p>designer 는 수단을 구현자에게 넘기고 <b>결과 하나만</b> 요구했다: <b>닫은 뒤 포커스는 판본 섹션 안에 있다.</b>
 *
 * <p>🚨 <b>이 파일이 가르지 못하는 것 (2026-12-07 정정 — 머리글이 과장이었다)</b>: 여기서는 <b>`+ 판본 추가` 로 열어</b> 저장하므로
 * <b>연 요소와 복귀 자리가 같은 버튼</b>이다. 그래서 모달이 ①(연 요소로 되돌리기)만 해도 통과한다 — <b>②(연 요소가 사라진 길)는 잠그지 못한다.</b>
 * 게다가 처음 적은 메커니즘("재조회가 스켈레톤으로 섹션을 떼어낸다")은 <b>현 코드에서 성립하지 않는다</b>:
 * `WorkFormPage` 의 `loading` 은 `isEdit && !loaded` 라 `detail.loading` 을 쓰지 않고, `useApiResource` 의 재조회는 `data` 를 보존한다
 * → 재조회 중에도 섹션이 살아 있다(03 §39-2 의 ⛔ 상자).
 *
 * <p><b>그래서 이 파일이 실제로 잠그는 것</b>: <b>저장으로 닫은 뒤에도 — 재조회가 한 번 돌아간 뒤에도 — 포커스가 섹션 안에 남는다</b>(①의 통합 경로 회귀).
 * <b>②를 가르는 것은 `EditionListSection.focusReturn.test.jsx`</b> 다(`판정하기` → FREE → 저장: 경고 줄째 사라져 연 버튼이 정말로 없어진다).
 * 두 파일을 합치지 않는 이유는 03 §39-2 에 적었다 — 각 파일이 <b>자기 경로의 목 전략</b>을 들고 있다.
 */

const DETAIL = /\/api\/admin\/works\/21$/;
const CREATE = /\/api\/admin\/works\/21\/editions$/;
const OVERLAP = /\/api\/admin\/works\/aliases\/overlap/;
const COMPOSERS = /\/api\/admin\/composers(\?|$)/;

function renderWorkForm() {
  mockFetch([
    { url: COMPOSERS, method: "GET", data: pageResponse(adminComposers) },
    { url: OVERLAP, method: "GET", data: { alias: "월광", overlapCount: 0 } },
    { url: DETAIL, method: "GET", data: adminWorkDetail() },
    { url: CREATE, method: "POST", status: 201, data: { ...adminEdition(), id: 777, isRecommended: false } },
  ]);
  return renderWithProviders(<WorkFormPage />, {
    route: "/admin/works/21",
    path: "/admin/works/:id",
    auth: "admin",
  });
}

/** 판본 섹션 제목 줄의 `판본 추가` — 섹션에 언제나 있는 조작이고 §B-1-3 ② 의 되돌아갈 자리다 */
function addButton() {
  const head = document.querySelector(".edition-section-head");
  return head.querySelector("button");
}

function editionSection() {
  return document.querySelector(".edition-section");
}

describe("저장으로 닫은 뒤 포커스는 판본 섹션 안에 있다 (06 §B-1-3 ②)", () => {
  it("판본 추가 → 저장 → 목록이 다시 그려진 뒤, 포커스가 섹션의 `판본 추가` 버튼에 있다", async () => {
    renderWorkForm();
    await waitFor(() => expect(editionSection()).not.toBeNull());

    const opener = addButton();
    opener.focus();
    fireEvent.click(opener);

    // 모달이 열리고 포커스는 제목에(§B-1-1)
    await waitFor(() => expect(screen.getByRole("heading", { name: "판본 추가" })).toBeInTheDocument());

    // 🚨 `저장` 버튼이 둘이다 — 곡 폼의 저장과 모달의 저장. 화면 전체를 렌더하는 첫 모달 테스트라 이번에 드러났다.
    fireEvent.click(within(document.querySelector(".edition-form-modal")).getByRole("button", { name: "저장" }));

    // 저장 → 모달 닫힘 → 곡 상세 재조회(스켈레톤) → 섹션 다시 그려짐
    await waitFor(() => expect(screen.queryByRole("heading", { name: "판본 추가" })).not.toBeInTheDocument());
    await waitFor(() => expect(editionSection()).not.toBeNull());

    await waitFor(() => expect(document.activeElement).toBe(addButton()));
  });

  it("🚨 그 길에서 포커스가 <body> 로 떨어지지 않는다 — 20여 칸을 채운 사람을 화면 맨 위로 보내는 셈이다", async () => {
    renderWorkForm();
    await waitFor(() => expect(editionSection()).not.toBeNull());

    const opener = addButton();
    opener.focus();
    fireEvent.click(opener);
    await waitFor(() => expect(screen.getByRole("heading", { name: "판본 추가" })).toBeInTheDocument());

    // 🚨 `저장` 버튼이 둘이다 — 곡 폼의 저장과 모달의 저장. 화면 전체를 렌더하는 첫 모달 테스트라 이번에 드러났다.
    fireEvent.click(within(document.querySelector(".edition-form-modal")).getByRole("button", { name: "저장" }));
    await waitFor(() => expect(screen.queryByRole("heading", { name: "판본 추가" })).not.toBeInTheDocument());
    await waitFor(() => expect(editionSection()).not.toBeNull());

    await waitFor(() => expect(document.activeElement).not.toBe(document.body));
    expect(editionSection().contains(document.activeElement)).toBe(true);
  });
});
