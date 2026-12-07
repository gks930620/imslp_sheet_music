import { useState } from "react";
import { fireEvent, screen, waitFor } from "@testing-library/react";
import { EditionFormModal } from "./EditionFormModal.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch } from "../../../test/apiMock.js";
import { adminEdition } from "../../../test/fixtures.js";

/**
 * 판본 추가·수정 모달의 **포커스·키보드·닫기** — 화면정의 `06` **§B-1**(B-1-1 ~ B-1-5),
 * `00_공통` **§5-1**(모달 셋 공통 표), 계약·근거는 `03_기술결정` **§38-3 · §38-7**.
 *
 * <p>이 모달에는 포커스 처리가 **한 줄도 없었다** — 열 때 안으로 / Esc / 닫은 뒤 되돌리기 / Tab 트랩 넷 다.
 * `useFocusTrap`(§38-3)을 만들 때 "20여 칸 폼이라 '열면 어느 칸에' 를 화면정의가 정해야 한다" 며 빼 두었고,
 * designer 가 `06` §B-1 로 셋을 확정해 이제 전부 Red 로 적는다.
 *
 * <p><b>이 파일이 잡는 두 가지 겹침 사고</b>(§38-7) — 모달 위에 모달이 뜨는 첫 자리라 이번에 처음 드러난다.
 * <ol>
 *   <li><b>Esc 가 양쪽에서 돈다</b> — `ConfirmDialog` 도 `document` 에 Esc 를 단다. 바깥 모달이 그대로 두면
 *       Esc 한 번에 확인창이 떴다 사라지거나(순서에 따라) 두 번째 Esc 로 폼이 닫힌다. 계약은
 *       <b>"확인창을 띄운 쪽이 자기 Esc 를 끈다 — 안쪽이 이긴다"</b> 이고, 결과는 <b>Esc 두 번으로 닫히지 않는다</b>.</li>
 *   <li><b>Tab 이 두 칸 뛴다</b> — 확인창 DOM 이 폼 모달 overlay <b>안</b>에 있어 같은 Tab 이 두 트랩에서 돈다.
 *       계약은 <b>안쪽 트랩이 처리한 Tab 의 전파를 멈춘다</b>(§38-7).</li>
 * </ol>
 *
 * <p>Tab 은 §38-3 지침대로 <b>`fireEvent.keyDown`</b> 으로 보낸다(`userEvent.tab()` 은 다음 포커스를 자기가
 * 계산해 트랩 없이도 통과할 수 있다). 포커스는 테스트가 `focus()` 로 직접 놓는다 — jsdom 은 클릭으로 포커스를 옮기지 않는다.
 */

const CREATE = /\/api\/admin\/works\/21\/editions$/;
const composer = { id: 4, nameKo: "베토벤", nameOriginal: "Beethoven, Ludwig van", deathYear: 1827 };

/** 모달 제목 — 포커스가 여기서 시작한다(§B-1-1) */
function title(mode = "create") {
  return screen.getByRole("heading", { name: mode === "edit" ? "판본 수정" : "판본 추가" });
}

function dialog() {
  return document.querySelector(".edition-form-modal");
}

function overlay() {
  return document.querySelector(".modal-overlay");
}

function closeButton() {
  return screen.getByRole("button", { name: "닫기" });
}

function saveButton() {
  return screen.getByRole("button", { name: /^저장/ });
}

function cancelButton() {
  return screen.getByRole("button", { name: "취소" });
}

/** 지금 포커스된 요소에 Tab(또는 Shift+Tab)을 보낸다 — 실제 사용자와 같은 버블링 경로 */
function pressTab({ shift = false } = {}) {
  fireEvent.keyDown(document.activeElement ?? document.body, { key: "Tab", code: "Tab", shiftKey: shift });
}

function pressEsc() {
  fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape", code: "Escape" });
}

function renderModal(props = {}) {
  const onClose = vi.fn();
  const onSaved = vi.fn();
  const onFocusFallback = vi.fn();
  const utils = renderWithProviders(
    <EditionFormModal
      mode="create"
      workId={21}
      edition={null}
      composer={composer}
      onClose={onClose}
      onSaved={onSaved}
      onFocusFallback={onFocusFallback}
      {...props}
    />,
    { auth: "admin" },
  );
  return { ...utils, onClose, onSaved, onFocusFallback };
}

/** 폼을 "작성 중"(dirty)으로 만든다 — 아무 칸 하나를 고치면 된다 */
function typeSomething() {
  fireEvent.change(screen.getByLabelText("출판사"), { target: { value: "Henle" } });
}

describe("열 때 포커스 — 모달 제목 (06 §B-1-1 · 00 §5-1)", () => {
  beforeEach(() => {
    mockFetch([]);
  });

  it.each([
    ["create", null, "판본 추가"],
    ["edit", adminEdition(), "판본 수정"],
  ])("%s 모드: 포커스가 제목 '%s' 에 있다 — 모드를 가르지 않는다", async (mode, edition, heading) => {
    renderModal({ mode, edition });
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("heading", { name: heading })));
  });

  it("제목은 Tab 순환에 들어가지 않는다 — 읽는 순서용 tabIndex={-1} 이다", () => {
    renderModal();
    expect(title()).toHaveAttribute("tabindex", "-1");
  });

  it("모달 이름은 aria-labelledby 로 그 제목을 가리킨다 — aria-label 을 두 벌로 적지 않는다", () => {
    renderModal();
    const labelledBy = dialog().getAttribute("aria-labelledby");
    expect(labelledBy, "aria-labelledby 가 있어야 한다").toBeTruthy();
    expect(document.getElementById(labelledBy)).toBe(title());
    expect(dialog()).not.toHaveAttribute("aria-label");
  });

  it("본문은 맨 위부터 보인다 — 아래쪽 칸으로 스크롤돼 열리지 않는다(포커스가 제목이라 자동으로 지켜진다)", () => {
    renderModal();
    expect(document.activeElement).not.toBe(screen.getByLabelText("출판사"));
    expect(dialog().contains(document.activeElement)).toBe(true);
  });
});

describe("닫기 ✕ — 그림에는 있고 구현에는 없었다 (06 §B-1-4)", () => {
  beforeEach(() => {
    mockFetch([]);
  });

  it("제목 줄에 aria-label='닫기' 버튼이 있다", () => {
    renderModal();
    expect(closeButton()).toBeInTheDocument();
  });

  it("DOM 자리는 제목 다음·본문 앞 — 그래서 Tab 순환의 첫 칸이 닫기다(라이트박스와 같은 순서)", () => {
    renderModal();
    const close = closeButton();
    expect(title().compareDocumentPosition(close) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(close.compareDocumentPosition(document.querySelector(".modal-body")) & Node.DOCUMENT_POSITION_FOLLOWING)
      .toBeTruthy();
  });

  it("✕ 는 취소와 같은 길이다 — 바꾼 게 없으면 바로 닫힌다", () => {
    const { onClose } = renderModal();
    fireEvent.click(closeButton());
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("✕ 도 작성 중이면 확인창을 거친다", () => {
    const { onClose } = renderModal();
    typeSomething();
    fireEvent.click(closeButton());
    expect(screen.getByText("작성 중인 내용이 사라져요")).toBeInTheDocument();
    expect(onClose).not.toHaveBeenCalled();
  });
});

describe("Tab 순환 — 트랩은 §38-3 을 따른다 (06 §B-1-5)", () => {
  beforeEach(() => {
    mockFetch([]);
  });

  it("제목에서 Tab → 첫 칸(닫기)", async () => {
    renderModal();
    await waitFor(() => expect(document.activeElement).toBe(title()));

    pressTab();

    expect(document.activeElement).toBe(closeButton());
  });

  it("🚨 제목에서 Shift+Tab → 마지막 칸(저장) — 목록 밖에서 들어오는 경로가 이번에 처음 생겼다", async () => {
    // §38-3 은 "포커스가 목록에 없을 때" 를 '도달하지 않는다' 며 정의하지 않았다. 제목에 포커스를 두는
    // 결정(06 §B-1-1)이 그 자리를 **실제 경로로** 만들었다 — 열자마자 Shift+Tab 은 흔한 조작이다.
    renderModal();
    await waitFor(() => expect(document.activeElement).toBe(title()));

    pressTab({ shift: true });

    expect(document.activeElement).toBe(saveButton());
  });

  it("마지막 칸(저장)에서 Tab → 첫 칸(닫기), 첫 칸에서 Shift+Tab → 마지막 칸", () => {
    renderModal();

    saveButton().focus();
    pressTab();
    expect(document.activeElement).toBe(closeButton());

    pressTab({ shift: true });
    expect(document.activeElement).toBe(saveButton());
  });

  it("Tab 을 여러 번 눌러도 포커스가 모달 밖으로 나가지 않는다", () => {
    renderModal();
    closeButton().focus();
    for (let i = 0; i < 30; i++) {
      pressTab();
      expect(dialog().contains(document.activeElement)).toBe(true);
    }
  });
});

describe("🚨 트랩과 라디오 그룹 — 그룹은 한 칸이다 (03 §38-7, 06 §B-1-5 미결 3 판정)", () => {
  beforeEach(() => {
    mockFetch([]);
  });

  it("종류(선택된 칸)에서 Tab → 다음 그룹의 선택된 칸 — 그룹 안을 돌지 않는다", () => {
    renderModal();
    screen.getByLabelText("전체 악보").focus(); // 종류 3개 중 선택된 것

    pressTab();

    expect(document.activeElement).toBe(screen.getByLabelText("전곡")); // 범위 2개 중 선택된 것
  });

  it("선택되지 않은 라디오는 Tab 칸이 아니다 — 범위에서 Tab 은 '특정 악장' 을 건너뛴다", () => {
    renderModal();
    screen.getByLabelText("전곡").focus();

    pressTab();

    expect(document.activeElement).not.toBe(screen.getByLabelText("특정 악장"));
    expect(document.activeElement).toBe(
      screen.getByLabelText("혼자 칠 수 없는 악보예요 (두 사람이 함께 치는 곡)"),
    );
  });

  it("Shift+Tab 도 같다 — 범위에서 종류로 한 번에 돌아온다", () => {
    renderModal();
    screen.getByLabelText("전곡").focus();

    pressTab({ shift: true });

    expect(document.activeElement).toBe(screen.getByLabelText("전체 악보"));
  });

  it("선택을 옮기면 Tab 칸도 그 칸으로 옮겨간다 — 목록은 Tab 을 누른 순간 계산된다", () => {
    renderModal();
    fireEvent.click(screen.getByLabelText("편곡")); // 종류를 셋째로 옮긴다
    screen.getByLabelText("전곡").focus();

    pressTab({ shift: true });

    expect(document.activeElement).toBe(screen.getByLabelText("편곡"));
  });
});

describe("Esc — 받는다. 단 작성 중이면 취소와 같은 길 (06 §B-1-2)", () => {
  beforeEach(() => {
    mockFetch([]);
  });

  it("바꾼 게 없으면 바로 닫힌다", async () => {
    const { onClose } = renderModal();
    await waitFor(() => expect(document.activeElement).toBe(title()));

    pressEsc();

    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("바꾼 게 있으면 닫히지 않고 확인창이 뜬다 — 문구는 기존 것 그대로", () => {
    const { onClose } = renderModal();
    typeSomething();

    pressEsc();

    expect(screen.getByText("작성 중인 내용이 사라져요")).toBeInTheDocument();
    expect(onClose).not.toHaveBeenCalled();
  });

  it("확인창의 취소 글자는 '계속 작성' 이다 — 05 §화면 D·작곡가 편집과 한 단어로 맞춘다", () => {
    renderModal();
    typeSomething();
    pressEsc();

    expect(screen.getByRole("button", { name: "계속 작성" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "나가기" })).toBeInTheDocument();
  });

  it("[나가기] 를 누르면 닫힌다", () => {
    const { onClose } = renderModal();
    typeSomething();
    pressEsc();

    fireEvent.click(screen.getByRole("button", { name: "나가기" }));

    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("🚨 확인창이 떠 있는 동안 Esc 한 번 더 → 확인창만 사라지고 모달은 남는다 (Esc 두 번으로 닫히지 않는다)", () => {
    // 겹친 `document` Esc 리스너 사고를 잡는 단 하나의 테스트다 — 둘째 Esc 는 확인창의 것이고
    // 그 뜻은 [계속 작성] 이다. 바깥 모달이 같은 Esc 를 또 처리하면 폼이 닫히거나 확인창이 떴다 사라진다.
    const { onClose } = renderModal();
    typeSomething();

    pressEsc(); // 확인창 띄움
    expect(screen.getByText("작성 중인 내용이 사라져요")).toBeInTheDocument();

    pressEsc(); // 확인창의 Esc = 계속 작성

    expect(screen.queryByText("작성 중인 내용이 사라져요")).not.toBeInTheDocument();
    expect(onClose).not.toHaveBeenCalled();
    expect(title()).toBeInTheDocument();
  });

  it("확인창이 닫힌 뒤 Esc 는 다시 동작한다 — 바깥 모달의 Esc 를 영구히 끄는 것이 아니다", () => {
    const { onClose } = renderModal();
    typeSomething();

    pressEsc();
    pressEsc();
    pressEsc(); // 세 번째 — 다시 확인창

    expect(screen.getByText("작성 중인 내용이 사라져요")).toBeInTheDocument();
    expect(onClose).not.toHaveBeenCalled();
  });

  it("🚨 확인창이 떠 있는 동안 Tab 은 확인창 안만 돈다 — 안쪽 트랩이 이긴다(두 칸씩 뛰지 않는다)", () => {
    renderModal();
    typeSomething();
    pressEsc();

    const keep = screen.getByRole("button", { name: "계속 작성" });
    const leave = screen.getByRole("button", { name: "나가기" });
    const confirmBox = document.querySelector(".confirm-dialog");

    keep.focus();
    pressTab();
    expect(document.activeElement).toBe(leave);

    pressTab();
    expect(document.activeElement).toBe(keep);

    for (let i = 0; i < 6; i++) {
      pressTab();
      expect(confirmBox.contains(document.activeElement), "포커스가 폼으로 새면 트랩이 겹친 것이다").toBe(true);
    }
  });
});

describe("저장 중에는 닫히지 않는다 (06 §B-1-2)", () => {
  /** 끝나지 않는 POST — `저장 중…` 상태에 머문다 */
  function renderSaving() {
    mockFetch([{ url: CREATE, method: "POST", handler: () => new Promise(() => {}) }]);
    const utils = renderModal();
    fireEvent.click(screen.getByRole("button", { name: "저장" }));
    return utils;
  }

  it("취소 버튼이 비활성이고 ✕·Esc 도 무반응이다 — 결과를 모르는 채 닫으면 저장됐는지 알 길이 없다", async () => {
    const { onClose } = renderSaving();
    await waitFor(() => expect(screen.getByRole("button", { name: "저장 중…" })).toBeInTheDocument());

    expect(cancelButton()).toBeDisabled();

    fireEvent.click(closeButton());
    pressEsc();
    fireEvent.click(cancelButton());

    expect(onClose).not.toHaveBeenCalled();
    expect(screen.queryByText("작성 중인 내용이 사라져요")).not.toBeInTheDocument();
  });
});

describe("바깥(어두운 영역) 클릭 — 폼 모달은 닫지 않는다 (00 §5-1)", () => {
  beforeEach(() => {
    mockFetch([]);
  });

  it("오클릭 한 번에 20여 칸이 사라지지 않는다 — 지금 동작 그대로의 회귀 가드", () => {
    const { onClose } = renderModal();
    fireEvent.click(overlay());
    expect(onClose).not.toHaveBeenCalled();
  });
});

describe("닫은 뒤 포커스 — 3단 (06 §B-1-3)", () => {
  /** 모달을 연 버튼 + 되돌아갈 자리(섹션의 `판본 추가`)를 가진 작은 화면 */
  function FocusHarness({ onClose, onFocusFallback }) {
    const [open, setOpen] = useState(false);
    const [openerPresent, setOpenerPresent] = useState(true);
    return (
      <>
        {openerPresent ? (
          <button type="button" data-testid="opener" onClick={() => setOpen(true)}>
            수정
          </button>
        ) : null}
        <button type="button" data-testid="section-add">
          판본 추가
        </button>
        {/* 저장이 목록을 다시 그려 연 버튼이 사라지는 상황을 그대로 만든다(§B-1-3 ②) */}
        <button type="button" data-testid="drop-opener" onClick={() => setOpenerPresent(false)}>
          섹션 다시 그리기
        </button>
        {open ? (
          <EditionFormModal
            mode="create"
            workId={21}
            edition={null}
            composer={composer}
            onClose={() => {
              setOpen(false);
              onClose?.();
            }}
            onSaved={() => {}}
            onFocusFallback={onFocusFallback}
          />
        ) : null}
      </>
    );
  }

  function renderHarness() {
    const onClose = vi.fn();
    const onFocusFallback = vi.fn(() => {
      // `?.` — 단언이 던져 teardown 으로 바로 넘어가면 이 하네스가 언마운트 중에 불릴 수 있다.
      // 그때 `null.focus()` TypeError 가 실패 메시지 뒤에 한 줄 더 찍혀 원인을 가린다.
      document.querySelector('[data-testid="section-add"]')?.focus();
    });
    mockFetch([]);
    const utils = renderWithProviders(
      <FocusHarness onClose={onClose} onFocusFallback={onFocusFallback} />,
      { auth: "admin" },
    );
    const opener = screen.getByTestId("opener");
    opener.focus();
    fireEvent.click(opener);
    return { ...utils, onClose, onFocusFallback, opener };
  }

  it("① 연 요소가 아직 문서에 있으면 그 요소로 돌아간다", async () => {
    const { opener } = renderHarness();
    await waitFor(() => expect(document.activeElement).toBe(title()));

    pressEsc();

    await waitFor(() => expect(document.activeElement).toBe(opener));
  });

  it("② 연 요소가 사라졌으면 onFocusFallback 을 부른다 — 떼어진 노드에 focus() 는 조용히 실패한다", async () => {
    const { onFocusFallback } = renderHarness();
    await waitFor(() => expect(document.activeElement).toBe(title()));

    fireEvent.click(screen.getByTestId("drop-opener")); // 연 버튼이 문서에서 사라진다
    pressEsc();

    await waitFor(() => expect(onFocusFallback).toHaveBeenCalledTimes(1));
  });

  it("🚨 연 요소가 사라진 길에서도 포커스가 <body> 에 떨어지지 않는다 — 다음 Tab 이 헤더 로고부터 시작하면 안 된다", async () => {
    // designer 가 요구한 결과는 하나다: **닫은 뒤 포커스는 판본 섹션 안에 있다**(§B-1-3).
    // 여기서는 그 결과를 모달 계약으로 좁혀 본다 — 모달이 `onFocusFallback` 을 부르고, 그 자리가 실제로 포커스를 받는다.
    renderHarness();
    await waitFor(() => expect(document.activeElement).toBe(title()));

    fireEvent.click(screen.getByTestId("drop-opener"));
    // 🚨 여기서 `activeElement === body` 를 기대하면 안 된다(2026-12-07 정정) — 그 전제는
    // **지워지는 노드가 포커스를 갖고 있을 때만** 참이다. 지금 포커스는 **모달 제목**에 있고(§B-1-1,
    // 바로 위에서 그렇게 단언했다) 포커스가 없는 노드를 지워도 포커스는 움직이지 않는다.
    // 이 테스트의 실제 전제는 "연 요소가 문서에서 사라졌다" 하나다.
    expect(screen.queryByTestId("opener"), "연 버튼이 문서에서 사라져야 폴백 경로가 선다").toBeNull();

    pressEsc();

    await waitFor(() => expect(document.activeElement).toBe(screen.getByTestId("section-add")));
    expect(document.activeElement).not.toBe(document.body);
  });
});
