import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { WorkFormPage } from "../../../pages/admin/WorkFormPage.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { fakeResponse, mockFetch } from "../../../test/apiMock.js";
import { adminComposers, adminEdition, adminWorkDetail, pageResponse } from "../../../test/fixtures.js";

/**
 * **저장으로 닫은 뒤 복귀 자리는 `+ 판본 추가` 다** — 화면정의 `06` §B-1-3 ②, `00` §5-1("어떤 경우에도
 * `<body>` 에 떨어뜨리지 않는다"), 계약은 `03` §39-2 · §39-6 4번(섹션이 복귀 요청을 들고 처리한다).
 *
 * <p>작성: frontend-dev(§39-6 4번 구현의 내부 수단을 잠근다 — senior-dev 의
 * `WorkFormPage.editionFocusReturn.test.jsx` 머리글이 "구현자가 자기 테스트를 더해도 좋다" 고 적어 둔 자리다).
 *
 * <p>🚨 <b>senior-dev 의 파일이 못 가르는 것</b>: 그 파일은 `+ 판본 추가` 로 모달을 열어 저장한다 —
 * <b>연 요소와 복귀 자리가 같은 버튼</b>이라, 모달이 ①(연 요소로 되돌리기)만 해도 통과한다.
 * ②(연 요소가 사라진 길)가 실제로 오는 경로는 <b>경고 줄의 `판정하기`</b> 다: FREE 로 판정해 저장하면
 * <b>그 경고 줄 자체가 재조회 뒤 사라진다</b>(designer 가 §B-1-3 ② 에 "연 버튼이 정말로 사라지는 실제 경우" 로
 * 적어 둔 바로 그것). 모달이 닫히는 <b>순간에는 그 버튼이 아직 문서에 있어</b> ① 이 성립하고,
 * <b>그 직후</b> 재조회 결과가 경고 줄을 지워 포커스가 `<body>` 로 떨어진다 — 구현 전 이 테스트가 잡은 실제 동작이다.
 */

const DETAIL = /\/api\/admin\/works\/21$/;
const EDITION_PUT = /\/api\/admin\/editions\/301$/;
const OVERLAP = /\/api\/admin\/works\/aliases\/overlap/;
const COMPOSERS = /\/api\/admin\/composers(\?|$)/;

function detailWith(koreaCopyright) {
  return adminWorkDetail({ editions: [adminEdition({ koreaCopyright })] });
}

/** 첫 조회는 `확인 중`(경고 줄 = `판정하기` 가 있다), 재조회부터는 FREE(경고 줄이 사라진다) */
function renderJudgePath() {
  let detailCalls = 0;
  mockFetch([
    { url: COMPOSERS, method: "GET", data: pageResponse(adminComposers) },
    { url: OVERLAP, method: "GET", data: { alias: "월광", overlapCount: 0 } },
    {
      url: DETAIL,
      method: "GET",
      handler: () => {
        detailCalls += 1;
        return fakeResponse({
          success: true,
          message: "성공",
          data: detailWith(detailCalls === 1 ? "UNKNOWN" : "FREE"),
        });
      },
    },
    { url: EDITION_PUT, method: "PUT", data: adminEdition({ koreaCopyright: "FREE" }) },
  ]);
  return renderWithProviders(<WorkFormPage />, {
    route: "/admin/works/21",
    path: "/admin/works/:id",
    auth: "admin",
  });
}

/** 판본 섹션 제목 줄의 `+ 판본 추가` — 섹션에 언제나 있는 조작이고 §B-1-3 ② 의 복귀 자리다 */
function addButton() {
  return document.querySelector(".edition-section-head").querySelector("button");
}

function editionSection() {
  return document.querySelector(".edition-section");
}

async function saveFreeJudgement() {
  await waitFor(() => expect(editionSection()).not.toBeNull());
  const judge = screen.getByRole("button", { name: "판정하기" });
  judge.focus();
  fireEvent.click(judge);

  await waitFor(() => expect(screen.getByRole("heading", { name: "판본 수정" })).toBeInTheDocument());
  const modal = document.querySelector(".edition-form-modal");
  fireEvent.click(within(modal).getByLabelText("자유 이용 가능"));
  fireEvent.change(within(modal).getByLabelText("판정 메모"), { target: { value: "사후 70년 경과" } });
  fireEvent.click(within(modal).getByRole("button", { name: "저장" }));

  await waitFor(() => expect(screen.queryByRole("heading", { name: "판본 수정" })).not.toBeInTheDocument());
  // 재조회 결과가 도착해 경고 줄(= 연 버튼)이 사라진 뒤를 본다
  await waitFor(() => expect(screen.queryByRole("button", { name: "판정하기" })).not.toBeInTheDocument());
}

describe("판정하기로 열어 저장하면 — 연 버튼이 사라진다 (06 §B-1-3 ②)", () => {
  it("포커스가 `+ 판본 추가` 버튼에 있다", async () => {
    renderJudgePath();

    await saveFreeJudgement();

    expect(document.activeElement).toBe(addButton());
  });

  it("🚨 포커스가 <body> 로 떨어지지 않는다 — 다음 Tab 이 헤더 로고부터 시작하면 안 된다", async () => {
    renderJudgePath();

    await saveFreeJudgement();

    expect(document.activeElement).not.toBe(document.body);
    expect(editionSection().contains(document.activeElement)).toBe(true);
  });
});
