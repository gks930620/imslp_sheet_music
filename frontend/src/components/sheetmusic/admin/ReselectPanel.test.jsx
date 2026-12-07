import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ReselectPanel } from "./ReselectPanel.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch, findCall, findCalls } from "../../../test/apiMock.js";
import { reselectItem, reselectPreview, reselectSide } from "../../../test/fixtures.js";
import { bodyText, expectNoText, expectText, findText } from "../../../test/text.js";

/**
 * 수집 운영 — 2단계 "추천 판본 재선정" 패널 (02_API_명세서 §13-9, 2026-11-24 senior-dev).
 * 이 패널이 없으면 기능을 못 쓴다(실데이터 재선정을 API 로 직접 돌렸다).
 *
 *   GET  /api/admin/reselect/preview → { changeCount, autoCount, noRecordCount, excludedHumanCount, needsJudgmentCount, items[] }
 *   POST /api/admin/reselect/apply   { workIds }  → { batchId, changed, skipped:[{workId, reason}] }
 *   POST /api/admin/reselect/undo    { batchId }  → { reverted, skippedChangedByHuman, skippedUnavailable }
 *
 * <p><b>결정 1 — "전체 선택" 은 목록 머리의 체크박스 하나다</b>(이름 "전체 선택"). 실데이터에서 39곡 중 37곡이 NO_RECORD(기본 해제)였다 —
 * 추천 이력 표가 비어 있었기 때문이지 "위험해서" 가 아니다. 그래서 관리자가 37번 클릭하는 일이 없어야 한다.
 * 일부만 골랐으면 indeterminate. 그룹별 일괄 버튼은 만들지 않는다(체크박스 하나로 충분하다 — 과하게 만들지 않는다).
 * 줄에는 "기록 없음" 표시를 남겨, 전체 선택해도 무엇을 고르는 건지 보이게 한다.
 *
 * <p><b>결정 2 — apply 는 체크된 workIds 만, 목록 순서대로 보낸다.</b> 0곡이면 버튼이 막힌다.
 *
 * <p><b>결정 3 — undo 의 batchId 는 localStorage `reselect.lastBatch` = {@code {"batchId":7,"changed":3,"appliedAt":ISO}} 에 보관한다.</b>
 * 새로고침해도 "직전 재선정 되돌리기" 가 살아 있다. 마지막 1건만 보관한다(배치 목록 조회 API 가 없다 — 미결).
 * 성공하면 지운다. 실패하면 남긴다(다시 눌러 볼 수 있어야 한다).
 *
 * <p><b>결정 4 — 되돌리면 그 곡은 "사람이 정한 곡" 이 되어 이후 자동 재선정에서 빠진다</b>(§13-9, PRACTICE_TIER_UNDO → HUMAN).
 * 관리자가 모르고 누르면 다음 재선정에서 그 곡이 조용히 안 바뀐다 — 되돌리기 버튼 옆에 그 사실을 적는다.
 */
const PREVIEW = /\/api\/admin\/reselect\/preview$/;
const APPLY = /\/api\/admin\/reselect\/apply$/;
const UNDO = /\/api\/admin\/reselect\/undo$/;
const STORAGE_KEY = "reselect.lastBatch";

const auto = (workId, titleKo, extra = {}) => reselectItem({ workId, titleKo, group: "AUTO", defaultChecked: true, ...extra });
const noRecord = (workId, titleKo, extra = {}) =>
  reselectItem({ workId, titleKo, group: "NO_RECORD", defaultChecked: false, ...extra });

/** AUTO 2곡 + NO_RECORD 3곡 — 체크 상태가 섞여 있는 기본 목록 */
const mixedItems = () => [
  auto(21, "월광 소나타"),
  auto(22, "엘리제를 위하여"),
  noRecord(23, "비창 소나타"),
  noRecord(24, "터키 행진곡"),
  noRecord(25, "트로이메라이"),
];

function renderPanel({ preview = reselectPreview({ items: mixedItems() }), extra = [] } = {}) {
  mockFetch([
    { url: PREVIEW, data: preview },
    { url: APPLY, method: "POST", data: { batchId: 7, changed: 2, skipped: [] } },
    { url: UNDO, method: "POST", data: { reverted: 2, skippedChangedByHuman: 0, skippedUnavailable: 0 } },
    ...extra,
  ]);
  return renderWithProviders(<ReselectPanel />, { route: "/admin/reselect", path: "/admin/reselect", auth: "admin" });
}

const row = (workId) => screen.getByTestId(`reselect-row-${workId}`);
const rowBox = (workId) => within(row(workId)).getByRole("checkbox");
const selectAll = () => screen.getByRole("checkbox", { name: "전체 선택" });
const applyButton = () => screen.getByRole("button", { name: /바꾸/ });

beforeEach(() => {
  window.localStorage.clear();
});

describe("ReselectPanel — 요약과 목록", () => {
  it("요약에 바뀔 곡·사람이 고른 곡·판정 대기 곡 수가 보인다", async () => {
    renderPanel({
      preview: reselectPreview({
        items: mixedItems(),
        changeCount: 6,
        autoCount: 2,
        noRecordCount: 4,
        excludedHumanCount: 9,
        needsJudgmentCount: 3,
      }),
    });
    await findText("월광 소나타");
    const summary = screen.getByTestId("reselect-summary");
    expect(summary).toHaveTextContent(/6곡/);
    expect(summary).toHaveTextContent(/9곡/); // 사람이 고른 곡 — 목록에는 없고 숫자로만
    expect(summary).toHaveTextContent(/3곡/); // 판정이 안 돼 아직 후보가 못 된 곡
    expect(summary).toHaveTextContent(/사람/);
    expect(summary).toHaveTextContent(/판정/);
  });

  it("줄마다 곡 이름과 지금 추천 → 바뀔 추천(출판사·연도·성격 배지)이 보인다", async () => {
    renderPanel({ preview: reselectPreview({ items: [auto(21, "월광 소나타")] }) });
    await findText("월광 소나타");
    const r = row(21);
    expect(r).toHaveTextContent("자필 원고"); // 지금
    expect(r).toHaveTextContent("1801");
    expect(r).toHaveTextContent("인쇄본"); // 바뀔
    expect(r).toHaveTextContent("1921");
    expect(r).toHaveTextContent("Peters");
  });

  it("CLEAR 줄은 바뀔 쪽이 없다 — 추천을 내린다고 말하고 'null' 을 그리지 않는다", async () => {
    renderPanel({
      preview: reselectPreview({ items: [auto(21, "월광 소나타", { action: "CLEAR", next: null })] }),
    });
    await findText("월광 소나타");
    expect(row(21)).toHaveTextContent(/추천.*(내려|빼|없)/);
    expect(row(21).textContent).not.toMatch(/null|undefined/);
  });

  it("받아 간 사람이 있는 곡(hasDownloadHistory)에는 그 표시가 있고, 없는 곡에는 없다", async () => {
    renderPanel({
      preview: reselectPreview({
        items: [auto(21, "월광 소나타", { hasDownloadHistory: true }), auto(22, "엘리제를 위하여")],
      }),
    });
    await findText("월광 소나타");
    expect(row(21)).toHaveTextContent(/받아 간/);
    expect(row(22)).not.toHaveTextContent(/받아 간/);
  });

  it("NO_RECORD 줄에는 '기록 없음' 표시가 있다 — AUTO 줄에는 없다", async () => {
    renderPanel();
    await findText("월광 소나타");
    expect(row(23)).toHaveTextContent("기록");
    expect(row(21)).not.toHaveTextContent("기록 없");
  });

  it("바꿀 곡이 없으면 그렇게 말하고 '바꾸기' 버튼이 없다", async () => {
    renderPanel({ preview: reselectPreview({ items: [] }) });
    await findText("바꿀 곡이 없어요");
    expect(screen.queryByRole("button", { name: /바꾸/ })).not.toBeInTheDocument();
  });

  it("불러오지 못하면 '다시 시도'", async () => {
    const user = userEvent.setup();
    mockFetch([{ url: PREVIEW, status: 500, error: "INTERNAL_ERROR", message: "오류" }]);
    renderWithProviders(<ReselectPanel />, { route: "/admin/reselect", path: "/admin/reselect", auth: "admin" });
    await findText("연결을 확인해 주세요");
    await user.click(screen.getByRole("button", { name: "다시 시도" }));
    await waitFor(() => expect(findCalls(PREVIEW)).toHaveLength(2));
  });
});

describe("ReselectPanel — 선택 (기본 체크 + 전체 선택)", () => {
  it("AUTO 는 기본 체크, NO_RECORD 는 기본 해제다 (defaultChecked 를 따른다)", async () => {
    renderPanel();
    await findText("월광 소나타");
    expect(rowBox(21)).toBeChecked();
    expect(rowBox(22)).toBeChecked();
    expect(rowBox(23)).not.toBeChecked();
    expect(rowBox(24)).not.toBeChecked();
    expect(rowBox(25)).not.toBeChecked();
  });

  it("'전체 선택' 을 누르면 NO_RECORD 까지 전부 체크된다 — 37번 클릭하지 않는다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    await user.click(selectAll());
    [21, 22, 23, 24, 25].forEach((id) => expect(rowBox(id)).toBeChecked());
    expect(selectAll()).toBeChecked();
  });

  it("전부 체크된 상태에서 다시 누르면 전부 해제된다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    await user.click(selectAll());
    await user.click(selectAll());
    [21, 22, 23, 24, 25].forEach((id) => expect(rowBox(id)).not.toBeChecked());
  });

  it("일부만 체크된 상태(기본)에서는 '전체 선택' 이 indeterminate 이고, 누르면 전부 체크된다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    // 🚨 `indeterminate` 는 마크업에 없는 **DOM 프로퍼티**다(effect 가 ref 에 직접 꽂는다 — ReselectPanel.jsx).
    //    글자(`findText`)와는 **독립**이라, 부하가 걸리면 글자가 먼저 그려진 커밋에서 동기 단언이 떨어진다.
    //    그래서 반드시 `waitFor` 로 단언한다 — 자세한 기전은 `src/test/setup.js` 주석(간헐 실패 제3 원인).
    await waitFor(() => expect(selectAll().indeterminate).toBe(true));
    expect(selectAll()).not.toBeChecked();
    await user.click(selectAll());
    expect(rowBox(23)).toBeChecked();
    await waitFor(() => expect(selectAll().indeterminate).toBe(false));
  });

  it("줄을 직접 체크·해제할 수 있고, 선택 개수가 버튼에 따라간다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    expect(applyButton()).toHaveAccessibleName(/2곡/);
    await user.click(rowBox(23));
    expect(applyButton()).toHaveAccessibleName(/3곡/);
    await user.click(rowBox(21));
    expect(applyButton()).toHaveAccessibleName(/2곡/);
  });

  it("0곡 선택이면 버튼이 막힌다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    await user.click(rowBox(21));
    await user.click(rowBox(22));
    expect(applyButton()).toBeDisabled();
  });
});

describe("ReselectPanel — 실행 (apply)", () => {
  it("체크된 곡의 workId 만, 목록 순서대로 보낸다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    await user.click(rowBox(24)); // NO_RECORD 하나를 직접 추가
    await user.click(rowBox(21)); // AUTO 하나는 뺀다
    await user.click(applyButton());

    await waitFor(() => expect(findCall(APPLY)).toBeDefined());
    expect(findCall(APPLY).method).toBe("POST");
    expect(findCall(APPLY).body).toEqual({ workIds: [22, 24] });
  });

  it("전체 선택 뒤 실행하면 5곡 모두 간다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    await user.click(selectAll());
    await user.click(applyButton());
    await waitFor(() => expect(findCall(APPLY)).toBeDefined());
    expect(findCall(APPLY).body).toEqual({ workIds: [21, 22, 23, 24, 25] });
  });

  it("결과: 바뀐 곡 수를 말하고, 목록을 다시 불러온다 (바뀐 곡은 더 이상 후보가 아니다)", async () => {
    const user = userEvent.setup();
    renderPanel({ extra: [{ url: APPLY, method: "POST", data: { batchId: 7, changed: 2, skipped: [] } }] });
    await findText("월광 소나타");
    await user.click(applyButton());
    await findText("2곡을 바꿨어요");
    await waitFor(() => expect(findCalls(PREVIEW)).toHaveLength(2));
  });

  it("건너뛴 곡이 있으면 곡 이름과 이유를 보여 준다 — HUMAN_CHOSEN 은 '사람' 이 골랐다는 말, 모르는 코드는 코드 그대로", async () => {
    const user = userEvent.setup();
    renderPanel({
      extra: [
        {
          url: APPLY,
          method: "POST",
          data: {
            batchId: 7,
            changed: 0,
            skipped: [
              { workId: 21, reason: "HUMAN_CHOSEN" },
              { workId: 22, reason: "SOMETHING_NEW" },
            ],
          },
        },
      ],
    });
    await findText("월광 소나타");
    await user.click(applyButton());
    await findText("건너뛴");
    const skipped = screen.getByTestId("reselect-skipped");
    expect(skipped).toHaveTextContent("월광 소나타");
    expect(skipped).toHaveTextContent("엘리제를 위하여");
    expect(skipped).toHaveTextContent(/사람/);
    expect(skipped).toHaveTextContent("SOMETHING_NEW");
  });

  it("실패하면 안내가 뜨고 체크 상태는 그대로이며, 되돌리기 대상도 생기지 않는다", async () => {
    const user = userEvent.setup();
    renderPanel({ extra: [{ url: APPLY, method: "POST", status: 500, error: "INTERNAL_ERROR", message: "오류" }] });
    await findText("월광 소나타");
    await user.click(rowBox(23));
    await user.click(applyButton());
    await findText("바꾸지 못했어요");
    expect(rowBox(23)).toBeChecked();
    expect(applyButton()).toBeEnabled();
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull();
    expect(screen.queryByRole("button", { name: /되돌리기/ })).not.toBeInTheDocument();
  });
});

describe("ReselectPanel — 되돌리기 (batchId 보관)", () => {
  it("실행이 성공하면 batchId 를 localStorage 에 남기고 '되돌리기' 가 나타난다", async () => {
    const user = userEvent.setup();
    renderPanel();
    await findText("월광 소나타");
    expect(screen.queryByRole("button", { name: /되돌리기/ })).not.toBeInTheDocument();
    await user.click(applyButton());
    await findText("바꿨어요");

    const saved = JSON.parse(window.localStorage.getItem(STORAGE_KEY));
    expect(saved.batchId).toBe(7);
    expect(saved.changed).toBe(2);
    expect(typeof saved.appliedAt).toBe("string");
    expect(screen.getByRole("button", { name: /되돌리기/ })).toBeInTheDocument();
  });

  it("새로고침해도(새로 렌더) 직전 재선정의 '되돌리기' 가 살아 있고, 같은 batchId 로 보낸다", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(
      STORAGE_KEY,
      JSON.stringify({ batchId: 41, changed: 5, appliedAt: "2026-11-24T01:00:00.000Z" }),
    );
    renderPanel({ preview: reselectPreview({ items: [] }) }); // 바꿀 곡이 더 없어도 되돌리기는 보인다
    await findText("바꿀 곡이 없어요");
    expectText("5곡"); // 무엇을 되돌리는 건지 — 개수

    await user.click(screen.getByRole("button", { name: /되돌리기/ }));
    await waitFor(() => expect(findCall(UNDO)).toBeDefined());
    expect(findCall(UNDO).method).toBe("POST");
    expect(findCall(UNDO).body).toEqual({ batchId: 41 });
  });

  it("되돌리기 옆에 '되돌린 곡은 이후 자동 재선정에서 빠진다' 는 안내가 있다", async () => {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ batchId: 41, changed: 5, appliedAt: "2026-11-24T01:00:00.000Z" }));
    renderPanel();
    await findText("월광 소나타");
    expect(bodyText()).toMatch(/되돌린 곡[^.]*자동[^.]*(제외|빠|건드리지|바꾸지)/);
  });

  it("결과: 되돌린 곡 수·사람이 그 사이 바꿔 건너뛴 곡·되돌릴 수 없던 곡을 각각 말한다", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ batchId: 41, changed: 6, appliedAt: "2026-11-24T01:00:00.000Z" }));
    renderPanel({
      extra: [{ url: UNDO, method: "POST", data: { reverted: 3, skippedChangedByHuman: 2, skippedUnavailable: 1 } }],
    });
    await findText("월광 소나타");
    await user.click(screen.getByRole("button", { name: /되돌리기/ }));
    const result = await screen.findByTestId("reselect-undo-result");
    expect(result).toHaveTextContent(/3곡/);
    expect(result).toHaveTextContent(/2곡/);
    expect(result).toHaveTextContent(/1곡/);
    expect(result).toHaveTextContent(/사람/);
  });

  it("성공하면 보관한 batchId 를 지우고 '되돌리기' 가 사라진다 (같은 배치를 두 번 되돌리지 않는다)", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ batchId: 41, changed: 6, appliedAt: "2026-11-24T01:00:00.000Z" }));
    renderPanel();
    await findText("월광 소나타");
    await user.click(screen.getByRole("button", { name: /되돌리기/ }));
    await screen.findByTestId("reselect-undo-result");
    expect(window.localStorage.getItem(STORAGE_KEY)).toBeNull();
    expect(screen.queryByRole("button", { name: /되돌리기/ })).not.toBeInTheDocument();
    await waitFor(() => expect(findCalls(PREVIEW)).toHaveLength(2)); // 되돌린 곡이 다시 목록에 나타난다
  });

  it("실패하면 안내가 뜨고 batchId 는 남는다 — 다시 누를 수 있다", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ batchId: 41, changed: 6, appliedAt: "2026-11-24T01:00:00.000Z" }));
    renderPanel({ extra: [{ url: UNDO, method: "POST", status: 500, error: "INTERNAL_ERROR", message: "오류" }] });
    await findText("월광 소나타");
    await user.click(screen.getByRole("button", { name: /되돌리기/ }));
    await findText("되돌리지 못했어요");
    expect(JSON.parse(window.localStorage.getItem(STORAGE_KEY)).batchId).toBe(41);
    expect(screen.getByRole("button", { name: /되돌리기/ })).toBeEnabled();
  });

  it("새 실행이 성공하면 보관값은 새 batchId 로 바뀐다 (마지막 1건만)", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify({ batchId: 41, changed: 6, appliedAt: "2026-11-24T01:00:00.000Z" }));
    renderPanel({ extra: [{ url: APPLY, method: "POST", data: { batchId: 52, changed: 2, skipped: [] } }] });
    await findText("월광 소나타");
    await user.click(applyButton());
    await findText("바꿨어요");
    expect(JSON.parse(window.localStorage.getItem(STORAGE_KEY)).batchId).toBe(52);
  });

  it("깨진 보관값(JSON 아님)이 있어도 화면은 정상이고 되돌리기만 없다", async () => {
    window.localStorage.setItem(STORAGE_KEY, "{not json");
    renderPanel();
    await findText("월광 소나타");
    expect(screen.queryByRole("button", { name: /되돌리기/ })).not.toBeInTheDocument();
  });
});

describe("ReselectPanel — 사용자 화면 용어는 해당 없음, 관리자 화면에서도 코드 이름은 안 낸다", () => {
  it("REPLACE · CLEAR · AUTO · NO_RECORD · MANUSCRIPT 같은 코드가 글자 그대로 보이지 않는다", async () => {
    renderPanel({
      preview: reselectPreview({
        items: [
          auto(21, "월광 소나타"),
          noRecord(23, "비창 소나타", { action: "CLEAR", next: null, current: reselectSide({ editionNature: "MANUSCRIPT" }) }),
        ],
      }),
    });
    await findText("월광 소나타");
    ["REPLACE", "CLEAR", "NO_RECORD", "MANUSCRIPT", "MODERN", "PRINTED", "HUMAN"].forEach((code) => expectNoText(code));
  });
});
