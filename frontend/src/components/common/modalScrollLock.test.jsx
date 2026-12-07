import { fireEvent, screen } from "@testing-library/react";
import { ConfirmDialog } from "./ConfirmDialog.jsx";
import { PreviewLightbox } from "./PreviewLightbox.jsx";
import { EditionFormModal } from "../sheetmusic/admin/EditionFormModal.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch } from "../../test/apiMock.js";

/**
 * 모달 **공통** 뒤 화면 스크롤 잠금 — `00_공통` **§5-1**(2026-12-07 designer 가 칸을 채웠다: **셋 다 잠근다**),
 * 계약·근거는 `03_기술결정` **§39-4**(§36-2 의 연장).
 *
 * <p>규칙은 두 줄이다. **열려 있는 동안 뒤 화면은 스크롤되지 않고, 닫으면 원래 값으로 되돌린다**(잠금·해제가 한 쌍).
 * 구현은 **공통 훅 `useScrollLock`** 하나이고 모달마다 손으로 쓰지 않는다.
 *
 * <p>🚨 <b>이 파일의 넷째 테스트가 "훅 하나" 의 이유 전부다.</b> 폼 모달이 확인창을 띄우면 잠금이 **두 겹**이 된다.
 * 라이트박스가 하던 대로 <b>열 때 `previous` 를 저장하고 닫을 때 그 값으로 되돌리면</b> 중첩이 저절로 맞는다 —
 * 안쪽이 열릴 때 저장한 `previous` 가 이미 {@code "hidden"}(바깥이 잠근 값)이라 안쪽이 닫히며 되돌려도
 * <b>바깥 잠금이 유지</b>된다. <b>손으로 두 곳에 쓰면</b> 안쪽이 닫힐 때 {@code ""} 로 풀어 버려
 * <b>바깥 모달이 열린 채 뒤 화면이 스크롤된다</b>(`00` §5-1 🚨 ③).
 *
 * <p>라이트박스는 **이미 이 방식**이라 3번은 통과할 것이다 — 그게 "훅으로 뽑을 때 동작이 바뀌지 않는다" 의 증거다
 * (기존 `PreviewLightbox.paging.test.jsx` 의 잠금 2건은 그대로 두고, 여기서는 **모달 공통 규칙**의 자리에서 한 번 더 본다).
 */

const composer = { id: 4, nameKo: "베토벤", nameOriginal: "Beethoven, Ludwig van", deathYear: 1827 };

function lockedState() {
  return document.body.style.overflow;
}

function renderConfirmDialog() {
  return renderWithProviders(
    <ConfirmDialog title="곡을 삭제할까요?" confirmLabel="삭제" cancelLabel="취소" onConfirm={() => {}} onCancel={() => {}} />,
  );
}

function renderLightbox() {
  return renderWithProviders(
    <PreviewLightbox src="/uploads/preview.png" caption="월광 소나타 1쪽" onClose={() => {}} />,
  );
}

function renderEditionFormModal() {
  mockFetch([]);
  return renderWithProviders(
    <EditionFormModal
      mode="create"
      workId={21}
      edition={null}
      composer={composer}
      onClose={() => {}}
      onSaved={() => {}}
    />,
    { auth: "admin" },
  );
}

describe("모달이 열려 있는 동안 뒤 화면은 스크롤되지 않는다 (00 §5-1 · 03 §39-4)", () => {
  beforeEach(() => {
    // 이 테스트들은 document.body 를 함께 쓴다 — 앞 테스트의 값이 새지 않게 매번 비운다.
    document.body.style.removeProperty("overflow");
  });

  it.each([
    ["ConfirmDialog", renderConfirmDialog],
    ["PreviewLightbox (이미 구현 — 회귀 가드)", renderLightbox],
    ["EditionFormModal", renderEditionFormModal],
  ])("%s: 열면 잠기고 닫으면 풀린다", (_name, render) => {
    const { unmount } = render();

    expect(lockedState()).toBe("hidden");

    unmount();
    expect(lockedState()).not.toBe("hidden");
  });

  it.each([
    ["ConfirmDialog", renderConfirmDialog],
    ["PreviewLightbox", renderLightbox],
    ["EditionFormModal", renderEditionFormModal],
  ])("%s: 닫을 때 **원래 값으로** 되돌린다 — 빈 값으로 지우는 것이 아니다", (_name, render) => {
    // 이 한 줄이 중첩(아래 겹침 테스트)이 저절로 맞는 이유다. "원래 값" 을 저장하지 않으면 셋 다 통과하지만
    // 겹쳤을 때 안쪽이 바깥의 잠금을 풀어 버린다.
    document.body.style.overflow = "auto";

    const { unmount } = render();
    expect(lockedState()).toBe("hidden");

    unmount();
    expect(lockedState()).toBe("auto");
  });
});

describe("🚨 겹친 모달 — 안쪽이 닫혀도 바깥 잠금은 유지된다 (00 §5-1 🚨 ③)", () => {
  beforeEach(() => {
    document.body.style.removeProperty("overflow");
  });

  /** 폼 모달을 작성 중으로 만든 뒤 `취소` 로 확인창을 띄운다 — 06 §B-1-2 의 그 길이다 */
  function openConfirmInsideForm() {
    const utils = renderEditionFormModal();
    fireEvent.change(screen.getByLabelText("출판사"), { target: { value: "Henle" } });
    fireEvent.click(screen.getByRole("button", { name: "취소" }));
    expect(screen.getByText("작성 중인 내용이 사라져요"), "확인창이 떠야 이 테스트가 뜻을 갖는다").toBeInTheDocument();
    return utils;
  }

  it("확인창만 닫으면 폼 모달이 열려 있으므로 잠금이 그대로다", () => {
    openConfirmInsideForm();
    expect(lockedState()).toBe("hidden");

    // 확인창의 Esc = [계속 작성] — 폼으로 돌아온다(03 §39-1: 안쪽이 이긴다)
    fireEvent.keyDown(document, { key: "Escape", code: "Escape" });

    expect(screen.queryByText("작성 중인 내용이 사라져요")).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "판본 추가" }), "폼 모달은 그대로 열려 있다").toBeInTheDocument();
    expect(lockedState(), "안쪽이 닫히며 바깥 잠금을 풀어 버리면 뒤 화면이 스크롤된다").toBe("hidden");
  });

  it("폼 모달까지 닫으면 원래 값으로 돌아온다 — 두 겹이 순서대로 풀린다", () => {
    document.body.style.overflow = "auto";

    const { unmount } = openConfirmInsideForm();
    expect(lockedState()).toBe("hidden");

    fireEvent.keyDown(document, { key: "Escape", code: "Escape" }); // 확인창만 닫는다
    expect(lockedState()).toBe("hidden");

    unmount(); // 폼 모달까지 사라진다
    expect(lockedState()).toBe("auto");
  });
});
