import "@testing-library/jest-dom/vitest";
import { cleanup, configure } from "@testing-library/react";
import { afterEach, vi } from "vitest";
import { dismissToast } from "../components/common/Toast.jsx";

// waitFor/findBy* 의 기본 대기는 1000ms 다 — vitest 의 testTimeout(20000) 과는 별개의 시계다.
// 병렬 워커·큰 파일로 jsdom 이 느려지면 "곡 로딩 → 폼 채움" 이 1초를 넘겨, 로딩이 끝나기도 전에
// waitFor 가 포기하고 빈 DOM 을 보고 실패한다(WorkFormPage 의 간헐 실패). 통과 경로는 그대로 즉시 반환되고
// 진짜로 안 나타나는 경우에만 이 시간만큼 더 기다린 뒤 실패한다 — 단언은 약해지지 않는다.
configure({ asyncUtilTimeout: 10000 });
// ⚠️ 남은 위험 (2026-11-24 실측): 이 수정 뒤 전체 스위트를 7회 돌려 6회 통과했다. 1회는 실패했고
// 어느 테스트였는지 못 잡았다. 즉 빈도는 줄었지만(이전 3~4회 중 1회) 원인이 하나 더 남아 있을 수 있다.
// 🚨 전체 스위트가 1~2건 실패하면 "또 그 불안정 테스트겠지" 로 넘기지 마라 — 실패한 테스트 이름과
// 단언 원문을 먼저 확인해라. 그걸 넘기는 순간 진짜 결함이 이 핑계 뒤에 숨는다.
// 알려진 원인 두 가지는 이미 고쳤다: ① 여기 1초 한도 ② 독립된 두 요청 중 하나만 기다린 뒤 부재 단언
// (HomePage). ②와 같은 모양이 `ComposerDetailPage`·`ComposerListPage` 에 있을 수 있으나,
// 그 파일들은 통과하고 있어 추측으로 고치지 않았다.

// AuthContext 는 모든 테스트에서 목으로 대체한다 (src/test/authMock.js).
// 실제 AuthProvider 는 마운트 시 /api/users/me 를 호출하므로 화면 테스트에 섞이면 fetch 목이 오염된다.
vi.mock("../context/AuthContext.jsx", async () => {
  const mock = await import("./authMock.js");
  return { AuthProvider: mock.MockAuthProvider, useAuth: mock.useAuth };
});

// jsdom 이 구현하지 않는 브라우저 API
window.scrollTo = vi.fn();
Element.prototype.scrollIntoView = vi.fn();
if (!window.matchMedia) {
  window.matchMedia = vi.fn().mockImplementation((query) => ({
    matches: false,
    media: query,
    onchange: null,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    addListener: vi.fn(),
    removeListener: vi.fn(),
    dispatchEvent: vi.fn(),
  }));
}

afterEach(() => {
  cleanup();
  // Toast 는 화면 언마운트 뒤에도 남도록 document.body 에 직접 붙는다(Toast.jsx) — RTL cleanup 이 걷어가지 못한다.
  // 3초 타이머가 다음 테스트까지 살아 있으면 앞 테스트의 문구가 남아 role="status" 조회가 둘이 된다.
  dismissToast();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});
