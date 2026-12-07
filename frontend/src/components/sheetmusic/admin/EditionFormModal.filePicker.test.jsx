import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { fireEvent, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { EditionFormModal } from "./EditionFormModal.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch } from "../../../test/apiMock.js";
import { adminEdition } from "../../../test/fixtures.js";

/**
 * 판본 모달의 **파일 선택 상자** — designer 가 `06` §B-1-7(미결 5)에서 의심하고 coordinator 가 코드로 **결함을 확정**했다.
 * 계약·방향 판정은 `03_기술결정` **§40**.
 *
 * <p><b>확인된 사실 넷</b>(2026-12-07): ① 점선 상자가 **두 겹**(`.file-upload-area` 2px + `.file-upload-label` 1px)
 * ② **둘 다 눌리지 않는다**(div 에 `onClick` 없음 · `label` 에 `htmlFor` 없고 입력을 감싸지도 않음) **그런데 둘 다 `cursor: pointer`**
 * ③ 네이티브 파일 입력을 **숨기는 CSS 가 0건** ④ 🚨 **끌어다 놓기가 아예 없다**(`onDrop`·`dataTransfer` 0건).
 * → 문구 <i>"PDF 파일을 끌어다 놓거나 눌러서 선택"</i> 이 **두 가지를 다 거짓말한다.** 고치는 방향은 **(A) 최소 수정**이다(§40).
 *
 * <p>🚨 <b>누르는 요소는 `label` 이 아니라 `<button>` 이다 (2026-12-07 designer 반박 채택, §40-1).</b>
 * 처음 내 결정은 `<label htmlFor>` + `hidden` 입력이었다 — <b>틀렸다.</b> `label` 은 포커스를 받지 않고 `hidden` 입력은
 * 접근성 트리에도 없어서, <b>키보드·스크린리더로는 PDF 를 올릴 수 없다.</b> 그러면 "파일이 있을 때는 `교체` 로 되는데
 * 처음 올리는 길만 막힌다" — <b>지금 고치는 결함과 똑같은 모양</b>을 접근성 쪽에 새로 만드는 셈이다.
 * 선례도 같은 파일 안에 있다: <b>`교체` 는 이미 `<button>` 이 숨은 입력을 `click()` 한다</b>(그래서 그 길만 살아 있었다).
 * 빈 상태에 **같은 패턴**을 쓰는 것이지 새 발명이 아니다.
 *
 * <p><b>잠그는 다섯</b>(designer 합의): `끌어다 놓` 이 화면에 없다 · 점선 블록이 **정확히 하나** ·
 * 파일 입력이 **`hidden` 속성**을 갖는다 · 점선 상자가 **진짜 `<button>` 이고 키보드로 열린다** · Tab 칸 **19**(두 모드).
 * <b>잠그지 않는 것</b>: 새 문구 자체와 점선을 어느 요소에 두는가 — 소유자는 designer 다(선례 §37-5).
 */

const CSS = readFileSync(resolve(process.cwd(), "src/styles.css"), "utf8");
const composer = { id: 4, nameKo: "베토벤", nameOriginal: "Beethoven, Ludwig van", deathYear: 1827 };

function renderModal(props = {}) {
  mockFetch([]);
  const utils = renderWithProviders(
    <EditionFormModal
      mode="create"
      workId={21}
      edition={null}
      composer={composer}
      onClose={() => {}}
      onSaved={() => {}}
      {...props}
    />,
    { auth: "admin" },
  );
  return utils;
}

function fileInput() {
  return document.querySelector('input[type="file"]');
}

function closeButton() {
  return screen.getByRole("button", { name: "닫기" });
}

/** 파일이 없을 때의 점선 상자 — 문구는 designer 소유라 "선택" 으로만 찾는다 */
function pickerButton() {
  return screen.getByRole("button", { name: /선택/ });
}

/** 숨은 파일 입력이 눌렸는지 — `교체` 가 이미 쓰는 길과 같다 */
function watchPickerOpen() {
  const opened = vi.fn();
  fileInput().addEventListener("click", opened);
  return opened;
}

function pressTab({ shift = false } = {}) {
  fireEvent.keyDown(document.activeElement ?? document.body, { key: "Tab", code: "Tab", shiftKey: shift });
}

function stopName(el) {
  return (
    el.getAttribute?.("aria-label") ||
    el.id ||
    el.getAttribute?.("name") ||
    el.textContent?.trim().slice(0, 14) ||
    el.tagName
  );
}

/** 닫기 버튼에서 시작해 한 바퀴 도는 Tab 칸들 — 트랩이 실제로 세우는 자리를 센다 */
function tabCycleFromClose() {
  const first = closeButton();
  first.focus();
  const stops = [first];
  for (let i = 0; i < 40; i++) {
    pressTab();
    if (document.activeElement === first) break;
    stops.push(document.activeElement);
  }
  return stops;
}

/** CSS 원문에서 선택자 블록 하나 — jsdom 은 레이아웃·스타일시트를 보지 못한다(§37-3) */
function cssBlock(selector) {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const match = CSS.match(new RegExp(`${escaped}\\s*\\{[^}]*\\}`));
  return match ? match[0] : null;
}

describe("파일 선택 상자는 실제로 눌린다 — 마우스·키보드 둘 다 (03 §40)", () => {
  it("🚨 점선 상자는 진짜 `<button>` 이다 — div+role 이 아니라(그러면 Enter·Space 를 손으로 달아야 한다)", () => {
    renderModal();
    const picker = pickerButton();

    expect(picker.tagName).toBe("BUTTON");
    expect(picker, "진짜 button 에는 role 을 적을 필요가 없다").not.toHaveAttribute("role");
  });

  it("마우스: 상자를 누르면 숨은 파일 입력이 열린다 — `교체` 와 같은 패턴이다", () => {
    renderModal();
    const opened = watchPickerOpen();

    fireEvent.click(pickerButton());

    expect(opened).toHaveBeenCalled();
  });

  it.each(["{Enter}", " "])(
    "🚨 키보드(%s): 상자에 포커스를 두고 눌러도 파일 선택이 열린다 — designer 반박의 핵심이다",
    async (key) => {
      const user = userEvent.setup();
      renderModal();
      const opened = watchPickerOpen();

      pickerButton().focus();
      await user.keyboard(key);

      expect(opened).toHaveBeenCalled();
    },
  );

  it("🚨 네이티브 파일 입력은 `hidden` 속성으로 감춘다 — CSS 클래스가 아니다", () => {
    // 왜 속성인가: 트랩의 포커스 가능 목록은 **속성만** 본다(jsdom 에 레이아웃이 없다 — §38-3).
    // CSS 로만 감추면 **브라우저와 테스트가 센 칸 수가 어긋난다.**
    renderModal();
    expect(fileInput()).toHaveAttribute("hidden");
  });

  it("보조 줄(상한 안내)은 버튼 **안**에 있다 — 스크린리더가 버튼 이름으로 함께 읽는다", () => {
    // designer 결정(§40-1): 보조 줄은 버튼 밖의 설명이 아니라 **버튼의 일부**다.
    // 잠그는 것은 **상한 숫자와 그 자리**다 — 100MB 는 제품 상한(기획 §9 8-6 · 02 §5-1)이고,
    // 문구 자체(어떻게 쓰는지)는 designer 소유라 잠그지 않는다.
    renderModal();
    expect(pickerButton().textContent).toContain("100MB");
  });

  it("문구가 없는 기능을 광고하지 않는다 — '끌어다 놓' 이 화면에 없다", () => {
    renderModal();
    // 새 문구(designer: `PDF 파일을 눌러서 선택`)는 잠그지 않는다. 여기서 막는 것은 **거짓**뿐이다.
    expect(document.body.textContent).not.toContain("끌어다 놓");
  });

  it("점선 상자는 하나다 — `.file-upload-area` 와 `.file-upload-label` 중 한쪽만 점선을 갖는다", () => {
    const area = cssBlock(".file-upload-area");
    const label = cssBlock(".file-upload-label");
    const dashed = [area, label].filter((block) => block && /dashed/.test(block));
    expect(dashed, "두 겹이면 그림과 다르고, 0이면 상자가 사라진 것이다").toHaveLength(1);
  });

  it("회귀: 파일이 이미 있으면 `교체` 버튼은 전과 같이 동작한다 (지금 유일하게 살아 있던 길)", () => {
    renderModal({ mode: "edit", edition: adminEdition() });
    const opened = watchPickerOpen();

    fireEvent.click(screen.getByRole("button", { name: "교체" }));

    expect(opened).toHaveBeenCalled();
  });
});

describe("Tab 칸은 두 모드 모두 19다 (06 §B-1-5, 03 §39-3 라디오 접기 + §40 파일 입력 숨김 반영)", () => {
  it("추가 모드(파일 없음): 닫기 → **점선 상자** → 판본 종류 … 19칸", () => {
    renderModal();

    const stops = tabCycleFromClose();

    expect(stops[1], "파일 입력이 아니라 점선 상자 버튼이 둘째 칸이다").toBe(pickerButton());
    expect(stops[2]).toBe(screen.getByLabelText("전체 악보"));
    expect(stops.map(stopName), `칸: ${stops.map(stopName).join(" → ")}`).toHaveLength(19);
  });

  it("수정 모드(파일 있음): 닫기 → **교체** → 판본 종류 … 19칸 (점선 상자가 없고 교체가 그 자리다)", () => {
    renderModal({ mode: "edit", edition: adminEdition() });

    const stops = tabCycleFromClose();

    expect(stops[1]).toBe(screen.getByRole("button", { name: "교체" }));
    expect(stops[2]).toBe(screen.getByLabelText("전체 악보"));
    expect(stops.map(stopName), `칸: ${stops.map(stopName).join(" → ")}`).toHaveLength(19);
  });
});

// 끌어다 놓기를 **만들지 않는 것**은 테스트로 금지하지 않는다 — 범위 경계는 계약 문서의 일이다(§40 "하지 않는 것").
// 다만 위 "'끌어다 놓' 이 화면에 없다" 가 신호로 남는다: 나중에 만들면서 문구를 되살리면 그 테스트가 먼저 깨지고,
// 깨진 사람은 §40 의 "왜 미뤘나" 넷(특히 **상자 밖에 떨어뜨리면 브라우저가 PDF 를 탭에 열어 작성 중인 모달을 날린다**)에 닿는다.
