import { fireEvent, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { WorkFormPage } from "./WorkFormPage.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch, findCalls } from "../../test/apiMock.js";
import { adminComposers, adminWorkDetail, pageResponse } from "../../test/fixtures.js";
import { expectNoText, expectText, findText } from "../../test/text.js";

/**
 * 관리 곡 편집의 **곡 설명** — 화면정의 `05 §E-2`, 계약 02 §4-7·§4-8·§0-6, 01_ERD §3-3, 기획 `01` §18-4.
 *
 * 시드가 103곡을 채우지만 **고치는 유일한 경로가 이 화면**이다 — 시드 백필은 비어 있을 때만 채우므로
 * CSV 를 고쳐도 이미 들어간 설명은 바뀌지 않는다(01_ERD §6).
 *
 * <h3>🚨 200자 상한을 `maxLength` 로 막지 않는다 (2026-11-27 정정, designer 가 맞았다)</h3>
 * 처음 내 지시는 `maxLength={200}` 이었다. **틀렸다.** 관리자가 230자를 붙여넣으면 `maxLength` 는 조용히 200자에서
 * 자르고, **문장 중간에서 끊긴 설명은 틀린 설명**이다 — 붙여넣은 사람은 알아채지 못한 채 저장한다.
 * 이 제품에서 화면에 나가는 틀린 글은 가장 비싼 결함이다(이번 라운드에만 두 번 물렸다: 지어낸 월광 설명, 시드 안내문 7건).
 * 그래서 **값은 그대로 받고**, `230 / 200자` 를 빨갛게 보여 **관리자가 직접 줄이게** 한다.
 * 저장은 막되 **저장 버튼을 비활성으로 두지 않는다**(선례: `RecommendChangePanel`).
 */

const DETAIL = /\/api\/admin\/works\/21$/;
const OVERLAP = /\/api\/admin\/works\/aliases\/overlap/;
const COMPOSERS = /\/api\/admin\/composers(\?|$)/;
const SEED_TEXT = "세 악장을 모두 치면 15분쯤 되고, 느리고 어두운 1악장이 가장 널리 알려져 있어요.";
const MAX = 200;
/** §0-6 통일 문구 — 저장 전(화면)과 저장 후(서버 400)가 **같은 문자열**이어야 한다 */
const OVER_MESSAGE = "200자를 넘을 수 없어요";

function renderEdit(routes = []) {
  mockFetch([
    { url: COMPOSERS, method: "GET", data: pageResponse(adminComposers) },
    { url: OVERLAP, method: "GET", data: { alias: "월광", overlapCount: 0 } },
    { url: DETAIL, method: "GET", data: adminWorkDetail() },
    { url: DETAIL, method: "PUT", data: adminWorkDetail() },
    ...routes,
  ]);
  return renderWithProviders(<WorkFormPage />, { route: "/admin/works/21", path: "/admin/works/:id", auth: "admin" });
}

const field = () => screen.getByLabelText("곡 설명");
const counter = () => document.querySelector(".form-counter");
const save = () => screen.getByRole("button", { name: "저장" });
const putBodies = () => findCalls(DETAIL).filter((call) => call.method === "PUT").map((call) => call.body);

/** 긴 글은 붙여넣기로 넣는다 — 한 글자씩 치면 230번 렌더된다 */
function paste(text) {
  fireEvent.change(field(), { target: { value: text } });
}

async function waitLoaded() {
  await findText("곡 수정");
  await waitFor(() => expect(screen.getByLabelText("원어 제목")).toHaveValue("Piano Sonata No.14, Op.27 No.2"));
}

describe("관리 곡 편집 — 곡 설명", () => {
  it("입력 칸이 있고 기존 설명이 채워진다", async () => {
    renderEdit();
    await waitLoaded();

    expect(field()).toHaveValue(SEED_TEXT);
  });

  it("글자수는 공백 포함·앞뒤 공백 제외로 센다 (0일 때도 보인다)", async () => {
    renderEdit();
    await waitLoaded();

    expect(counter()).toHaveTextContent(`${SEED_TEXT.length} / ${MAX}자`);

    paste("  짧아요.  ");   // 앞뒤 공백을 뺀 4자
    expect(counter()).toHaveTextContent(`4 / ${MAX}자`);

    paste("");
    expect(counter()).toHaveTextContent(`0 / ${MAX}자`);
  });
});

describe("곡 설명 200자 초과 (05 §E-2)", () => {
  it("입력을 잘라 버리지 않는다 — maxLength 로 타이핑을 막지 않는다", async () => {
    renderEdit();
    await waitLoaded();

    // 붙여넣은 글이 조용히 200자에서 끊기면 **문장 중간에서 끊긴 틀린 설명**이 저장된다
    expect(field()).not.toHaveAttribute("maxLength");

    paste("가".repeat(230));
    expect(field()).toHaveValue("가".repeat(230));
    expect(counter()).toHaveTextContent(`230 / ${MAX}자`);
  });

  it("넘으면 글자수·입력칸이 오류 표시가 되고 아래 한 줄이 미리 보인다 (저장 전)", async () => {
    renderEdit();
    await waitLoaded();

    paste("가".repeat(MAX + 1));

    expect(counter()).toHaveTextContent(`201 / ${MAX}자`);
    expect(counter()).toHaveClass("form-counter-error");
    expect(field()).toHaveClass("form-input-error");
    expectText(OVER_MESSAGE);
  });

  it("정확히 200자는 오류가 아니다 — 경계", async () => {
    renderEdit();
    await waitLoaded();

    paste("가".repeat(MAX));

    expect(counter()).not.toHaveClass("form-counter-error");
    expect(field()).not.toHaveClass("form-input-error");
    expectNoText(OVER_MESSAGE);
  });

  it("넘은 채로 저장하면 보내지 않고, 상단 안내 + 그 칸으로 포커스. 저장 버튼은 비활성이 아니다", async () => {
    const user = userEvent.setup();
    renderEdit();
    await waitLoaded();

    paste("가".repeat(MAX + 1));
    expect(save()).not.toBeDisabled();
    expect(save()).not.toHaveAttribute("aria-disabled", "true");

    await user.click(save());

    expect(putBodies()).toHaveLength(0);
    expectText("입력을 확인해 주세요");
    expect(field()).toHaveFocus();
  });

  it("줄여서 다시 저장하면 그때는 나간다 — 막아 둔 채로 갇히지 않는다", async () => {
    const user = userEvent.setup();
    renderEdit();
    await waitLoaded();

    paste("가".repeat(MAX + 1));
    await user.click(save());
    expect(putBodies()).toHaveLength(0);

    paste("줄였어요.");
    await user.click(save());

    await waitFor(() => expect(putBodies()).toHaveLength(1));
    expect(putBodies()[0].description).toBe("줄였어요.");
    expectNoText(OVER_MESSAGE);
  });
});

describe("곡 설명 저장 (05 §E-2 PUT 전체 교체 보장)", () => {
  it("고쳐서 저장하면 PUT 본문에 실린다", async () => {
    const user = userEvent.setup();
    renderEdit();
    await waitLoaded();

    paste("짧은 소품이에요.");
    await user.click(save());

    await waitFor(() => expect(putBodies()).toHaveLength(1));
    expect(putBodies()[0].description).toBe("짧은 소품이에요.");
  });

  it("비워서 저장하면 null 로 보낸다 — 설명이 없는 곡이 될 수 있다", async () => {
    const user = userEvent.setup();
    renderEdit();
    await waitLoaded();

    paste("");
    await user.click(save());

    await waitFor(() => expect(putBodies()).toHaveLength(1));
    expect(putBodies()[0].description).toBeNull();
  });

  it("서버가 길이로 거절하면(400 field description) 그 칸에 오류 문구를 붙인다", async () => {
    const user = userEvent.setup();
    renderEdit([
      {
        url: DETAIL,
        method: "PUT",
        status: 400,
        error: "VALIDATION_ERROR",
        message: "입력을 확인해 주세요",
        errors: [{ field: "description", message: OVER_MESSAGE }],
      },
    ]);
    await waitLoaded();

    await user.click(save());

    await findText(OVER_MESSAGE);
  });
});
