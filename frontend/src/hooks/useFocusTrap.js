import { useEffect } from "react";

/**
 * 모달 **공통** Tab 포커스 트랩 — 00_공통 §5("라이트박스·모달은 포커스를 안에"),
 * 11 §4-4(라이트박스 순환: `닫기 → 이전 → 다음 → 다시 닫기`). 계약·근거는 03_기술결정 §38-3.
 *
 * `<FocusTrap>` 컴포넌트가 아니라 **훅**인 이유: 두 모달의 DOM 구조가 다르다
 * (라이트박스는 닫기 버튼이 `.lightbox-body` **밖**에 있어 overlay 가 컨테이너다).
 * 감싸는 컴포넌트를 쓰면 마크업을 옮기게 되고 기존 스타일·테스트를 건드린다(선례 §28-4 `useDownloadStart`).
 *
 * 여기서 하는 일은 **Tab 하나**다. 열 때 포커스를 안으로 / 닫을 때 원래 요소로 / `Esc` / 바깥 클릭 /
 * 스크롤 잠금은 각 모달이 이미 하고 있고 이 훅이 건드리지 않는다.
 *
 * @param {import("react").RefObject<HTMLElement>} containerRef 모달 바깥 테두리 요소의 ref
 */
export function useFocusTrap(containerRef) {
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return undefined;

    const onKeyDown = (event) => {
      if (event.key !== "Tab") return;

      // 🚨 목록은 **Tab 을 누른 그 순간** 계산한다(§38-3) — 모달 내용이 바뀌는 화면이다
      // (쪽 받기 실패 → `다시 시도` 등장, 총 쪽수 도착 → 쪽 넘김 조작). 마운트 때 한 번 세어 두면
      // 새로 생긴 버튼이 순환에서 빠진다.
      const items = focusableItems(container);
      if (items.length === 0) return;

      // Tab 을 **우리가 처리한다** — 중간 요소에서도 preventDefault 후 다음 요소로 옮긴다.
      // 브라우저의 기본 이동과 결과가 같고(DOM 순서), 경계의 순환이 한 가지 경로로 끝난다.
      const index = items.indexOf(document.activeElement);
      const step = event.shiftKey ? -1 : 1;
      // 🚨 포커스가 **목록에 없는 자리**에 있을 때(index = -1): `Tab` → 첫 칸, `Shift+Tab` → **마지막 칸**(§38-3).
      // 산술 `(index + step + n) % n` 은 이 자리에서 끝에서 두 번째를 주므로 따로 가른다 — 폼 모달이 포커스를
      // 제목(`tabIndex={-1}`, 목록 밖)에 두면서(06 §B-1-1) **열자마자 Shift+Tab** 이 실제 경로가 됐다.
      const next = index === -1 ? (step === 1 ? 0 : items.length - 1) : (index + step + items.length) % items.length;

      event.preventDefault();
      // 🚨 처리한 Tab 은 **전파를 멈춘다**(§39-1) — 모달이 겹치면 같은 Tab 이 두 트랩에서 돌아
      // 안쪽이 옮긴 자리에서 바깥이 또 한 칸 옮긴다(Tab 한 번에 두 칸). 멈추면 깊이와 무관하게 안쪽이 이긴다.
      event.stopPropagation();
      // 포커스 가능 요소가 하나면 next === index 라 제자리다(1쪽 모드 라이트박스 = 닫기 버튼 하나).
      items[next].focus();
    };

    container.addEventListener("keydown", onKeyDown);
    return () => container.removeEventListener("keydown", onKeyDown);
  }, [containerRef]);
}

/** 03 §38-3 의 포커스 가능 선택자 — `[tabindex="-1"]` 은 Tab 으로 닿지 않으므로 뺀다 */
const FOCUSABLE_SELECTOR = 'button, a[href], input, select, textarea, [tabindex]:not([tabindex="-1"])';

/**
 * 컨테이너 안의 포커스 가능 요소를 **DOM 순서 그대로**.
 *
 * 🚨 **`aria-disabled="true"` 는 제외하지 않는다** — 경계에서 비활성이 된 `이전`/`다음` 이 순환에 남아야
 * 포커스가 모달 밖으로 사라지지 않는다. 라이트박스가 진짜 `disabled` 를 쓰지 않는 이유가 바로 이것이다
 * (11 §3-2 · 선례 03 §28-2).
 *
 * 숨은 요소 판정은 **속성만** 본다 — jsdom 에는 레이아웃이 없어 `offsetParent` 가 언제나 null 이고
 * 모달 CSS 도 올라오지 않는다(§37-3). 실제로 모달에 들어오는 숨은 조작은 `hidden` 과 `type="hidden"` 둘이다.
 *
 * 🚨 **같은 `name` 의 라디오는 한 칸으로 접는다**(§39-3) — 브라우저 기본값("그룹은 한 칸, 안에서는 `←→`")과
 * 같게 만드는 것이고, 그래야 "Tab 을 전부 처리해도 우리가 옮기는 다음 요소는 브라우저 기본 이동과 같다" 는
 * §38-3 의 근거가 라디오에서도 참이 된다. **접기는 `disabled` 를 걸러낸 뒤** 한다.
 */
function focusableItems(container) {
  const items = [...container.querySelectorAll(FOCUSABLE_SELECTOR)].filter(
    (el) => !el.hasAttribute("disabled") && el.type !== "hidden" && el.closest("[hidden]") === null,
  );
  return collapseRadioGroups(items);
}

/** `name` 이 **있는** 라디오만 그룹이다 — 이름이 없으면 그룹이 아니라 각각 한 칸이다(§39-3 적용 세부) */
function isGroupedRadio(el) {
  return el.tagName === "INPUT" && el.type === "radio" && el.name !== "";
}

/** 그룹마다 한 칸만 남긴다 — **선택된 것 하나, 선택이 없으면 첫 번째**(DOM 순서 그대로) */
function collapseRadioGroups(items) {
  const representatives = new Map();
  items.forEach((el) => {
    if (!isGroupedRadio(el)) return;
    const current = representatives.get(el.name);
    // 목록은 Tab 을 누른 순간 계산하므로(§38-3), `←→` 로 선택을 옮기면 다음 Tab 칸도 따라 옮겨간다.
    if (!current || (el.checked && !current.checked)) representatives.set(el.name, el);
  });
  return items.filter((el) => !isGroupedRadio(el) || representatives.get(el.name) === el);
}
