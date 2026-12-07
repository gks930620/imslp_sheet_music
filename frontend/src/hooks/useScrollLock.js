import { useEffect } from "react";

/**
 * 모달 **공통** 뒤 화면 스크롤 잠금 — `00_공통` §5-1("모달 셋 다 잠근다"), 계약·근거는 `03_기술결정` §39-4(§36-2 의 연장).
 *
 * 열려 있는 동안 뒤 화면은 스크롤되지 않고, **닫으면 원래 값으로 되돌린다** — 잠금(mount)·해제(cleanup)가 한 쌍이다.
 *
 * 🚨 **`previous` 를 저장해 그 값으로 복원하는 것이 이 훅의 전부이자 핵심이다.** 모달이 겹치면(폼 모달 → 확인창)
 * 잠금도 두 겹이 되는데, 안쪽이 열릴 때 저장한 `previous` 가 이미 `"hidden"`(바깥이 잠근 값)이라
 * **안쪽이 닫히며 되돌려도 바깥 잠금이 유지**된다 — 중첩이 저절로 맞는다.
 * `""` 로 지우는 구현은 안쪽이 닫힐 때 **바깥 모달이 열린 채 뒤 화면이 스크롤된다**(`00` §5-1 🚨 ③).
 * 그 성질을 **한 곳에** 두어야 다음 모달에서 깨지지 않으므로 모달마다 손으로 쓰지 않는다
 * (`useFocusTrap` 과 같은 이유로 훅이다 — 잠금은 `body` 를 만지므로 모달의 DOM 구조와 아예 무관하다).
 *
 * `document.body.style.overflow` 를 켜고 되돌리는 것뿐이라 **새 토큰·새 CSS 가 없다**(`00` §5-1 ④).
 */
export function useScrollLock() {
  useEffect(() => {
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = previous;
    };
  }, []);
}
