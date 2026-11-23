import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { FileFetchPanel } from "./FileFetchPanel.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch, fakeResponse, findCall, findCalls } from "../../../test/apiMock.js";
import { filePlan, filePlanItem } from "../../../test/fixtures.js";
import { bodyText, expectNoText, expectText, findText } from "../../../test/text.js";

/**
 * 수집 운영 — 1단계 "이미 있는 곡의 파일 받기" 패널 (02_API_명세서 §13-8, 2026-11-24 senior-dev).
 *
 *   GET  /api/admin/reselect/file-plan   → { workCount, fileCount, estimatedSeconds, inProgress, failed, items[] }
 *   POST /api/admin/reselect/fetch-files → 202 { queued, alreadyInProgress }   (본문 {})
 *
 * <p>고정하는 계약:
 * <ol>
 *   <li><b>진행은 file-plan 을 다시 불러 fileCount 가 줄어드는 것으로 보여 준다</b> — 진행 테이블이 따로 없다.
 *       그래서 받기를 시작하면 {@code POLL_MS=10초} 마다 다시 부르고, <b>화면을 새로 열었을 때 inProgress &gt; 0 이면 시작을
 *       누르지 않았어도 폴링을 이어 간다</b>(20분짜리 작업 도중 새로고침하는 일은 반드시 생긴다).</li>
 *   <li><b>예상 시간은 분으로</b> — {@code formatEstimatedTime}("약 20분" / "약 1시간 10분")을 쓴다. 초 단위 숫자를 내면 "곧 끝난다" 로
 *       읽히고, 실측 70개가 20분이었다. 받는 동안 <b>서버를 끄거나 다시 띄우지 말라</b>는 한 줄도 같이 낸다(어제 사고).</li>
 *   <li><b>재시도는 같은 버튼</b> — 서버가 null·FAILED 만 다시 큐에 넣는다. failed &gt; 0 이면 그 버튼의 이름에 "다시" 가 들어간다
 *       (버튼을 둘로 나누지 않는다).</li>
 *   <li>받는 중(inProgress &gt; 0)에는 시작 버튼을 못 누른다 — 같은 파일을 두 번 큐에 넣지 않는다.</li>
 * </ol>
 */
const PLAN = /\/api\/admin\/reselect\/file-plan$/;
const FETCH = /\/api\/admin\/reselect\/fetch-files$/;
const POLL_MS = 10_000;

/** file-plan 을 호출 순서대로 돌려준다(마지막 값은 반복) */
function planSequence(plans) {
  let n = 0;
  return {
    url: PLAN,
    handler: () => {
      const data = plans[Math.min(n, plans.length - 1)];
      n += 1;
      return fakeResponse({ success: true, message: "성공", data });
    },
  };
}

function renderPanel(plans, extra = []) {
  const list = Array.isArray(plans) ? plans : [plans];
  mockFetch([
    planSequence(list),
    { url: FETCH, method: "POST", data: { queued: list[0].fileCount, alreadyInProgress: 0 }, status: 202 },
    ...extra,
  ]);
  return renderWithProviders(<FileFetchPanel />, { route: "/admin/reselect", path: "/admin/reselect", auth: "admin" });
}

const startButton = () => screen.getByRole("button", { name: /받기/ });

describe("FileFetchPanel — 계획 보여 주기", () => {
  it("곡 수·파일 수와 곡 이름 목록을 보여 준다", async () => {
    renderPanel(filePlan());
    await findText("월광 소나타");
    expectText("엘리제를 위하여");
    expectText("2곡");
    expectText("2개");
  });

  it("예상 시간은 분으로 — 1200초는 '약 20분', 초 단위 숫자는 내지 않는다", async () => {
    renderPanel(filePlan({ estimatedSeconds: 1200 }));
    await findText("약 20분");
    expectNoText("1200");
    expectNoText("1,200");
  });

  it("1시간이 넘으면 '약 1시간 10분'", async () => {
    renderPanel(filePlan({ estimatedSeconds: 4200 }));
    await findText("약 1시간 10분");
  });

  it("받는 동안 서버를 건드리지 말라는 안내가 있다", async () => {
    renderPanel(filePlan());
    await findText("월광 소나타");
    expect(bodyText()).toMatch(/서버/);
  });

  it("각 줄에 판본 성격 배지가 붙는다 (관리자 화면이므로 같은 3개 문구)", async () => {
    renderPanel(
      filePlan({
        items: [
          filePlanItem({ editionId: 1, titleKo: "곡A", editionNature: "MODERN" }),
          filePlanItem({ editionId: 2, titleKo: "곡B", editionNature: "PRINTED" }),
        ],
      }),
    );
    await findText("곡A");
    expect(screen.getByTestId("file-plan-row-1")).toHaveTextContent("현대 조판");
    expect(screen.getByTestId("file-plan-row-2")).toHaveTextContent("인쇄본");
  });

  it("실패한 줄은 실패라고 표시된다 (fileFetchStatus=FAILED)", async () => {
    renderPanel(
      filePlan({
        failed: 1,
        items: [
          filePlanItem({ editionId: 1, titleKo: "곡A", fileFetchStatus: "FAILED" }),
          filePlanItem({ editionId: 2, titleKo: "곡B", fileFetchStatus: null }),
        ],
      }),
    );
    await findText("곡A");
    expect(screen.getByTestId("file-plan-row-1")).toHaveTextContent("실패");
    expect(screen.getByTestId("file-plan-row-2")).not.toHaveTextContent("실패");
  });

  it("받을 파일이 없으면 그렇게 말하고 시작 버튼이 없다", async () => {
    renderPanel(filePlan({ items: [], workCount: 0, fileCount: 0, estimatedSeconds: 0 }));
    await findText("받을 파일이 없어요");
    expect(screen.queryByRole("button", { name: /받기/ })).not.toBeInTheDocument();
  });

  it("불러오지 못하면 '다시 시도' — 누르면 같은 요청을 다시 한다", async () => {
    const user = userEvent.setup();
    mockFetch([{ url: PLAN, status: 500, error: "INTERNAL_ERROR", message: "오류" }]);
    renderWithProviders(<FileFetchPanel />, { route: "/admin/reselect", path: "/admin/reselect", auth: "admin" });
    await findText("연결을 확인해 주세요");
    await user.click(screen.getByRole("button", { name: "다시 시도" }));
    await waitFor(() => expect(findCalls(PLAN)).toHaveLength(2));
  });
});

describe("FileFetchPanel — 받기 시작", () => {
  it("버튼을 누르면 POST fetch-files 를 빈 객체 {} 로 보낸다", async () => {
    const user = userEvent.setup();
    renderPanel(filePlan());
    await findText("월광 소나타");
    await user.click(startButton());

    await waitFor(() => expect(findCall(FETCH)).toBeDefined());
    expect(findCall(FETCH).method).toBe("POST");
    expect(findCall(FETCH).body).toEqual({});
  });

  it("응답의 queued 를 알려 준다", async () => {
    const user = userEvent.setup();
    renderPanel(filePlan(), [{ url: FETCH, method: "POST", data: { queued: 2, alreadyInProgress: 0 }, status: 202 }]);
    await findText("월광 소나타");
    await user.click(startButton());
    await findText("2개를 받기 시작했어요");
  });

  it("alreadyInProgress 가 있으면 이미 받는 중인 개수를 따로 알려 준다", async () => {
    const user = userEvent.setup();
    renderPanel(filePlan(), [{ url: FETCH, method: "POST", data: { queued: 1, alreadyInProgress: 4 }, status: 202 }]);
    await findText("월광 소나타");
    await user.click(startButton());
    await findText("이미 받는 중");
    expectText("4개");
  });

  it("누른 뒤에는 응답이 올 때까지 다시 못 누른다 (같은 요청 두 번 금지)", async () => {
    const user = userEvent.setup();
    let release;
    const gate = new Promise((resolve) => {
      release = resolve;
    });
    renderPanel(filePlan(), [
      {
        url: FETCH,
        method: "POST",
        handler: async () => {
          await gate;
          return fakeResponse({ success: true, message: "성공", data: { queued: 2, alreadyInProgress: 0 } }, 202);
        },
      },
    ]);
    await findText("월광 소나타");
    await user.click(startButton());
    expect(startButton()).toBeDisabled();
    release();
    await findText("받기 시작했어요");
    expect(findCalls(FETCH)).toHaveLength(1);
  });

  it("실패하면 안내 문구가 뜨고 버튼이 다시 눌린다", async () => {
    const user = userEvent.setup();
    renderPanel(filePlan(), [{ url: FETCH, method: "POST", status: 500, error: "INTERNAL_ERROR", message: "오류" }]);
    await findText("월광 소나타");
    await user.click(startButton());
    await findText("받기를 시작하지 못했어요");
    expect(startButton()).toBeEnabled();
  });
});

describe("FileFetchPanel — 진행은 file-plan 재조회로 (별도 진행 테이블 없음)", () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
  });

  it("시작 뒤 10초마다 file-plan 을 다시 불러 남은 개수를 갱신한다", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const items5 = Array.from({ length: 5 }, (_, i) => filePlanItem({ editionId: 500 + i, workId: 30 + i, titleKo: `곡${i}` }));
    renderPanel([
      filePlan({ items: items5 }),
      filePlan({ items: items5.slice(0, 3), inProgress: 1 }),
      filePlan({ items: items5.slice(0, 1), inProgress: 1 }),
    ]);
    await findText("곡0");
    expect(findCalls(PLAN)).toHaveLength(1);

    await user.click(startButton());
    await findText("받기 시작했어요");

    await vi.advanceTimersByTimeAsync(POLL_MS);
    await waitFor(() => expect(findCalls(PLAN)).toHaveLength(2));
    await waitFor(() => expect(bodyText()).toMatch(/남은 [^.]*3개/));

    await vi.advanceTimersByTimeAsync(POLL_MS);
    await waitFor(() => expect(findCalls(PLAN)).toHaveLength(3));
    await waitFor(() => expect(bodyText()).toMatch(/남은 [^.]*1개/));
  });

  it("fileCount 와 inProgress 가 모두 0 이 되면 '다 받았어요' 로 바뀌고 폴링을 멈춘다", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderPanel([
      filePlan(),
      filePlan({ items: [], workCount: 0, fileCount: 0, estimatedSeconds: 0, inProgress: 0 }),
    ]);
    await findText("월광 소나타");
    await user.click(startButton());
    await findText("받기 시작했어요");

    await vi.advanceTimersByTimeAsync(POLL_MS);
    await findText("다 받았어요");
    const calls = findCalls(PLAN).length;
    await vi.advanceTimersByTimeAsync(POLL_MS * 3);
    expect(findCalls(PLAN)).toHaveLength(calls);
  });

  it("화면을 열었을 때 이미 받는 중(inProgress>0)이면 시작을 안 눌러도 폴링을 이어 가고, 시작 버튼은 막힌다", async () => {
    renderPanel([filePlan({ inProgress: 2 }), filePlan({ inProgress: 1 })]);
    await findText("월광 소나타");
    expect(startButton()).toBeDisabled();

    await vi.advanceTimersByTimeAsync(POLL_MS);
    await waitFor(() => expect(findCalls(PLAN)).toHaveLength(2));
    expect(findCalls(FETCH)).toHaveLength(0);
  });

  it("받는 중이 아니면(inProgress=0) 시작 전에는 폴링하지 않는다", async () => {
    renderPanel(filePlan());
    await findText("월광 소나타");
    await vi.advanceTimersByTimeAsync(POLL_MS * 3);
    expect(findCalls(PLAN)).toHaveLength(1);
  });
});

describe("FileFetchPanel — 실패한 파일의 재시도는 같은 버튼이다", () => {
  it("failed>0 이면 버튼 이름에 '다시' 가 들어가고 실패 개수가 보인다. 버튼은 하나다", async () => {
    renderPanel(filePlan({ failed: 3 }));
    await findText("월광 소나타");
    const buttons = screen.getAllByRole("button", { name: /받기/ });
    expect(buttons).toHaveLength(1);
    expect(buttons[0]).toHaveAccessibleName(/다시/);
    expectText("실패 3개");
  });

  it("failed=0 이면 '다시' 라는 말이 버튼에 없다", async () => {
    renderPanel(filePlan({ failed: 0 }));
    await findText("월광 소나타");
    expect(startButton()).not.toHaveAccessibleName(/다시/);
  });

  it("그 버튼도 같은 fetch-files 를 {} 로 부른다 (재시도 전용 API 가 없다)", async () => {
    const user = userEvent.setup();
    renderPanel(filePlan({ failed: 1 }));
    await findText("월광 소나타");
    await user.click(screen.getByRole("button", { name: /다시/ }));
    await waitFor(() => expect(findCalls(FETCH)).toHaveLength(1));
    expect(findCall(FETCH).body).toEqual({});
  });

});
