import { useEffect, useRef } from "react";
import { useFocusTrap } from "../../hooks/useFocusTrap.js";
import { useScrollLock } from "../../hooks/useScrollLock.js";

/**
 * 00_공통 §3-14 ConfirmDialog — 브라우저 confirm() 을 쓰지 않는다.
 * 열릴 때 포커스를 안으로, 닫히면 원래 요소로, 그 사이 Tab 은 모달 안을 돈다 (§5 접근성).
 * extraLabel/onExtra: 선택지가 셋인 경우 (05-E 곡 삭제 — [취소] [숨김으로 바꾸기] [그래도 삭제]).
 *
 * `onFocusFallback`: 연 요소가 **문서에서 사라졌을 때** 어디로 되돌릴지 — 그건 **화면이 안다**(03 §39-2).
 * 주지 않으면 모달은 아무것도 하지 않는다(모달이 모르는 자리로 포커스를 던지지 않는다).
 */
export function ConfirmDialog({
  title,
  description,
  confirmLabel = "확인",
  cancelLabel = "취소",
  extraLabel = "",
  danger = false,
  onConfirm,
  onCancel,
  onExtra,
  onFocusFallback,
}) {
  const confirmRef = useRef(null);
  const openerRef = useRef(null);
  /** 00 §5 — Tab 이 모달 밖으로 나가지 않는다. 라이트박스와 **같은 훅**이다(03 §38-3) */
  const dialogRef = useRef(null);
  useFocusTrap(dialogRef);
  /**
   * 00 §5-1 — 열려 있는 동안 뒤 화면은 스크롤되지 않는다. 짧게 뜨는 확인창도 포함이다(03 §39-4):
   * 뒤 화면이 밀리면 닫은 뒤 위치가 달라지는 것은 같다.
   * 🚨 이 확인창은 **폼 모달 위에 겹쳐 뜨므로** 훅의 `previous` 복원이 여기서 값을 한다 —
   * 열 때 저장한 `previous` 가 이미 `"hidden"` 이라 이것만 닫혀도 **바깥 폼 모달의 잠금이 유지**된다.
   */
  useScrollLock();
  /** 닫는 순간의 최신 폴백을 쓰되 마운트 효과를 다시 돌리지 않는다(돌리면 포커스가 다시 `확인` 으로 튄다) */
  const fallbackRef = useRef(onFocusFallback);
  useEffect(() => {
    fallbackRef.current = onFocusFallback;
  }, [onFocusFallback]);

  useEffect(() => {
    openerRef.current = document.activeElement;
    confirmRef.current?.focus();
    const opener = openerRef.current;
    return () => {
      // 🚨 **떼어진 노드에 `focus()` 는 조용히 실패한다** — 그게 포커스가 `<body>` 로 떨어지는 길이다(03 §39-2).
      // 삭제 확인창이 바로 그 자리다(행의 `삭제` 버튼이 opener → 삭제되면 사라진다).
      if (opener?.isConnected && typeof opener.focus === "function") opener.focus();
      else fallbackRef.current?.();
    };
  }, []);

  useEffect(() => {
    const onKeyDown = (event) => {
      if (event.key === "Escape") onCancel?.();
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [onCancel]);

  return (
    <div className="modal-overlay" onClick={() => onCancel?.()}>
      <div
        ref={dialogRef}
        className="confirm-dialog"
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(event) => event.stopPropagation()}
      >
        <h3 className="confirm-dialog-title">{title}</h3>
        {description ? <p className="confirm-dialog-body">{description}</p> : null}
        <div className="confirm-dialog-actions">
          <button className="btn btn-secondary" type="button" onClick={() => onCancel?.()}>
            {cancelLabel}
          </button>
          {extraLabel ? (
            <button className="btn btn-secondary" type="button" onClick={() => onExtra?.()}>
              {extraLabel}
            </button>
          ) : null}
          <button
            ref={confirmRef}
            className={danger ? "btn btn-danger" : "btn btn-primary"}
            type="button"
            onClick={() => onConfirm?.()}
          >
            {confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}
