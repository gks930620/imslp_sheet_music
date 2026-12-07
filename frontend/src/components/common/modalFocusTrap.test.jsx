import { fireEvent, waitFor } from "@testing-library/react";
import { PreviewLightbox } from "./PreviewLightbox.jsx";
import { ConfirmDialog } from "./ConfirmDialog.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";

/**
 * 모달 **공통** Tab 포커스 트랩 — 00_공통 §5("라이트박스·모달은 포커스를 안에"),
 * 11 §4-4("Tab 순환: 닫기 → 이전 → 다음 → 다시 닫기. 포커스는 라이트박스 밖으로 나가지 않는다"),
 * 계약·근거는 03_기술결정 §38-3(`useFocusTrap` 훅 하나를 두 모달이 쓴다).
 *
 * 🚨 **한 파일에 두 모달을 담은 것이 의도다.** §36-2 가 이 항목을 "모달 공통으로 한 번에" 로 미룬 이유가
 * 그것이다 — 한쪽만 고치면 모달 둘이 서로 다르게 동작하고, 다음 모달에서 또 빠진다. 같은 단언이 두 모달에
 * 걸려 있으면 **하나만 고쳤을 때 테스트가 그 사실을 말해 준다.**
 *
 * **왜 `userEvent.tab()` 이 아니라 `fireEvent.keyDown` 인가**(§38-3): `userEvent` 의 Tab 은 "다음 포커스"를
 * **자기가 계산해** 옮긴다 — 트랩이 없어도 통과하거나, 우리 구현과 다른 순서를 기대해 거짓 실패를 만든다.
 * 우리가 시험하는 것은 **"우리 코드가 Tab 을 보고 포커스를 옮기는가"** 다. 그래서 키 이벤트만 보내고
 * `document.activeElement` 를 본다.
 */

/** 모달 안에서 지금 포커스된 요소에 Tab(또는 Shift+Tab)을 보낸다 — 실제 사용자와 같은 경로(버블링)다. */
function pressTab({ shift = false } = {}) {
  fireEvent.keyDown(document.activeElement ?? document.body, {
    key: "Tab",
    code: "Tab",
    shiftKey: shift,
  });
}

function focusables(container) {
  return [...container.querySelectorAll("button, a[href], input, select, textarea, [tabindex]")].filter(
    (el) => !el.hasAttribute("disabled"),
  );
}

describe("ConfirmDialog — Tab 이 모달 안을 돈다 (00 §5)", () => {
  function renderDialog(props = {}) {
    const result = renderWithProviders(
      <ConfirmDialog title="곡을 삭제할까요?" confirmLabel="삭제" cancelLabel="취소" {...props} />,
    );
    return { ...result, dialog: () => document.querySelector(".confirm-dialog") };
  }

  it("열면 포커스가 모달 안(확인 버튼)에 있다 — 기존 동작", async () => {
    const { getByRole } = renderDialog();
    await waitFor(() => expect(document.activeElement).toBe(getByRole("button", { name: "삭제" })));
  });

  it("마지막 버튼에서 Tab → 첫 버튼으로 돌아온다 (밖으로 나가지 않는다)", async () => {
    const { getByRole } = renderDialog();
    await waitFor(() => expect(document.activeElement).toBe(getByRole("button", { name: "삭제" })));

    pressTab();

    expect(document.activeElement).toBe(getByRole("button", { name: "취소" }));
  });

  it("첫 버튼에서 Shift+Tab → 마지막 버튼으로 돌아온다", async () => {
    const { getByRole } = renderDialog();
    await waitFor(() => expect(document.activeElement).not.toBe(document.body));

    getByRole("button", { name: "취소" }).focus();
    pressTab({ shift: true });

    expect(document.activeElement).toBe(getByRole("button", { name: "삭제" }));
  });

  it("선택지가 셋이어도(취소·숨김·삭제) 순환 안에 다 들어 있다 — 05-E 곡 삭제", async () => {
    const { getByRole } = renderDialog({ extraLabel: "숨김으로 바꾸기" });
    await waitFor(() => expect(document.activeElement).toBe(getByRole("button", { name: "삭제" })));

    pressTab(); // 삭제(마지막) → 취소(첫)
    expect(document.activeElement).toBe(getByRole("button", { name: "취소" }));

    pressTab({ shift: true }); // 취소(첫) → 삭제(마지막)
    expect(document.activeElement).toBe(getByRole("button", { name: "삭제" }));
  });

  it("Tab 을 몇 번 눌러도 포커스가 모달 밖으로 나가지 않는다", async () => {
    const { getByRole } = renderDialog({ extraLabel: "숨김으로 바꾸기" });
    await waitFor(() => expect(document.activeElement).toBe(getByRole("button", { name: "삭제" })));

    const dialog = document.querySelector(".confirm-dialog");
    for (let i = 0; i < 6; i++) {
      pressTab();
      expect(dialog.contains(document.activeElement)).toBe(true);
    }
  });
});

describe("PreviewLightbox — Tab 이 라이트박스 안을 돈다 (11 §4-4)", () => {
  function renderLightbox(props = {}) {
    renderWithProviders(
      <PreviewLightbox src="/uploads/preview.png" caption="월광 소나타 1쪽" onClose={() => {}} {...props} />,
    );
    return { overlay: () => document.querySelector(".lightbox-overlay") };
  }

  it("1쪽 모드: 포커스 가능한 것이 닫기 하나뿐이라 Tab 은 그 자리에 머문다", async () => {
    const { overlay } = renderLightbox();
    const close = document.querySelector(".lightbox-close");
    await waitFor(() => expect(document.activeElement).toBe(close));

    pressTab();
    expect(document.activeElement).toBe(close);

    pressTab({ shift: true });
    expect(document.activeElement).toBe(close);
    expect(overlay().contains(document.activeElement)).toBe(true);
  });

  it("쪽 넘기기 모드: 닫기 → 이전 → 다음 → 다시 닫기 순으로 돈다", async () => {
    renderLightbox({ paging: { editionId: 7, totalPages: 13, title: "월광 소나타" } });
    const close = document.querySelector(".lightbox-close");
    await waitFor(() => expect(document.activeElement).toBe(close));

    const [prev, next] = [...document.querySelectorAll(".page-pager-btn")];

    pressTab();
    expect(document.activeElement).toBe(prev);

    pressTab();
    expect(document.activeElement).toBe(next);

    pressTab();
    expect(document.activeElement).toBe(close);
  });

  it("🚨 경계에서 비활성(aria-disabled)이 된 버튼도 순환에 남는다 — 포커스가 밖으로 사라지지 않게 (11 §3-2)", async () => {
    renderLightbox({ paging: { editionId: 7, totalPages: 13, title: "월광 소나타" } });
    await waitFor(() => expect(document.activeElement).toBe(document.querySelector(".lightbox-close")));

    const [prev] = [...document.querySelectorAll(".page-pager-btn")];
    expect(prev.getAttribute("aria-disabled")).toBe("true"); // 1쪽이라 `이전` 은 비활성
    expect(focusables(document.querySelector(".lightbox-overlay"))).toContain(prev);

    pressTab();
    expect(document.activeElement).toBe(prev);
  });

  it("Tab 을 몇 번 눌러도 포커스가 라이트박스 밖으로 나가지 않는다", async () => {
    const { overlay } = renderLightbox({ paging: { editionId: 7, totalPages: 13, title: "월광 소나타" } });
    await waitFor(() => expect(document.activeElement).toBe(document.querySelector(".lightbox-close")));

    for (let i = 0; i < 8; i++) {
      pressTab();
      expect(overlay().contains(document.activeElement)).toBe(true);
    }
  });
});
