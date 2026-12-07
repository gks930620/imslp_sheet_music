import { fireEvent, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PreviewLightbox } from "./PreviewLightbox.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";
import { mockFetch, fakeResponse, findCalls } from "../../test/apiMock.js";
import { tick } from "../../test/fakeClock.js";
import { expectNoText, expectText } from "../../test/text.js";

/**
 * 라이트박스의 **쪽 넘기기 모드** — 화면정의 `11_악보_크게보기_쪽넘기기.md` 전부, 계약 `02_API §14`.
 * 컴포넌트 계약은 `03_기술결정 §34`:
 *
 *   <PreviewLightbox src={previewUrl} caption={...} onClose={...}
 *                    paging={{ editionId, totalPages, title }} />   // paging 이 없으면 기존(1쪽) 모드
 *
 * 쪽 이미지는 **숨은 로더 `<img class="page-loader">` 가 먼저 받고**, 다 받으면 보이는 이미지를 바꾼다
 * (§4-1 "0~300ms 변화 없음" 을 지키려면 새 쪽을 눈에 보이는 자리에서 받을 수 없다). 다음 쪽은
 * `<img class="page-prefetch">` 로 미리 받는다. jsdom 은 이미지를 실제로 받지 않으므로
 * 테스트가 그 두 `<img>` 에 load/error 를 직접 쏜다.
 */

const PREVIEW_PNG = "/uploads/3f2a-c1.png";
const CAPTION = "월광 소나타 — 전체 악보 · 전곡";
const pageUrl = (page) => `/api/editions/301/pages/${page}`;

function renderLightbox(paging = {}, props = {}) {
  return renderWithProviders(
    <PreviewLightbox
      src={PREVIEW_PNG}
      caption={CAPTION}
      onClose={() => {}}
      paging={{ editionId: 301, totalPages: 12, title: "월광 소나타", ...paging }}
      {...props}
    />,
  );
}

const visibleImage = () => document.querySelector("img.lightbox-image");
const loader = () => document.querySelector("img.page-loader");
const prefetch = () => document.querySelector("img.page-prefetch");
const spinner = () => document.querySelector(".spinner");
const imageArea = () => document.querySelector(".lightbox-image-area");
const prev = () => screen.getByRole("button", { name: "이전" });
const next = () => screen.getByRole("button", { name: "다음" });
const countText = () => document.querySelector(".page-pager-count")?.textContent?.replace(/\s+/g, " ").trim();

/** 숨은 로더가 받은 셈 치고 알린다 */
function finishLoad() {
  fireEvent.load(loader());
}

afterEach(() => vi.useRealTimers());

describe("쪽 넘기기 — 켜짐/꺼짐", () => {
  it("paging 이 없으면 기존 모드 그대로 — 조작 줄도 로더도 없고 캡션·이미지는 받은 그대로(관리 화면 2곳 회귀)", () => {
    renderWithProviders(
      <PreviewLightbox src={PREVIEW_PNG} caption="월광 소나타 — 전체 악보 · 전곡 (1쪽/12쪽)" onClose={() => {}} />,
    );

    expect(screen.queryByRole("button", { name: "이전" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "다음" })).not.toBeInTheDocument();
    expect(loader()).toBeNull();
    expect(visibleImage()).toHaveAttribute("src", PREVIEW_PNG);
    expectText("월광 소나타 — 전체 악보 · 전곡 (1쪽/12쪽)");
  });

  it("열면 1쪽은 기다림이 없다 — 가진 PNG 를 바로 보여주고 선명한 1쪽은 숨은 로더가 받는다(§3-1)", () => {
    renderLightbox();

    expect(visibleImage()).toHaveAttribute("src", PREVIEW_PNG);
    expect(spinner()).toBeNull();
    expect(loader()).toHaveAttribute("src", pageUrl(1));
    expect(countText()).toBe("1 / 12");
  });

  it("1쪽이 도착하면 깜빡임 없이 교체되고 alt 가 '월광 소나타 1쪽', 다음 쪽을 미리 받는다", () => {
    renderLightbox();

    finishLoad();

    expect(visibleImage()).toHaveAttribute("src", pageUrl(1));
    expect(visibleImage()).toHaveAttribute("alt", "월광 소나타 1쪽");
    expect(prefetch()).toHaveAttribute("src", pageUrl(2));
    // 프리페치는 앞뒤 1장뿐이다 — 02 §14-3(1장 0.3~0.5MB)
    expect(document.querySelectorAll("img.page-prefetch")).toHaveLength(1);
  });
});

describe("쪽을 넘기는 동안 (§4-1)", () => {
  it("쪽 표시는 누른 즉시 목표 쪽 · 0~300ms 변화 없음 · 300ms 스피너 · 1.5초 안내 한 줄", async () => {
    // ⚠️ 가짜 시계 위에서는 `userEvent` 를 쓰지 않는다 — `await user.click()` 이 영영 끝나지 않는다(fakeClock.js 주석).
    //    같은 이유로 `waitFor`·`findBy*` 도 못 쓴다. 누르기는 fireEvent, 기다림은 tick() 이다.
    vi.useFakeTimers();
    renderLightbox();
    finishLoad();

    fireEvent.click(next());

    // 누른 즉시 숫자가 목표 쪽으로 (늦게 따라오면 두 번 누르게 된다)
    expect(countText()).toBe("2 / 12");
    expect(loader()).toHaveAttribute("src", pageUrl(2));
    // 0~300ms: 이전 쪽 그림을 그대로 둔다 (서버 캐시로 돌아오는 쪽에서 흰 자리가 번쩍이지 않게)
    await tick(290);
    expect(visibleImage()).toHaveAttribute("src", pageUrl(1));
    expect(spinner()).toBeNull();
    expectNoText("큰 악보는 몇 초 걸려요");

    await tick(20);
    expect(spinner()).not.toBeNull();
    expect(visibleImage()).toBeNull();
    expectNoText("큰 악보는 몇 초 걸려요");

    await tick(1300);
    expect(spinner()).not.toBeNull();
    expectText("큰 악보는 몇 초 걸려요");

    finishLoad();
    await tick();
    expect(spinner()).toBeNull();
    expect(visibleImage()).toHaveAttribute("src", pageUrl(2));
    expect(visibleImage()).toHaveAttribute("alt", "월광 소나타 2쪽");
  });

  it("기다리는 중에도 조작은 살아 있다 — 연타하면 중간 쪽을 건너뛰고 마지막 쪽만 받는다(§4-3)", async () => {
    const user = userEvent.setup();
    renderLightbox();
    finishLoad();

    await user.click(next());
    await user.click(next());

    expect(countText()).toBe("3 / 12");
    expect(loader()).toHaveAttribute("src", pageUrl(3));
    expect(document.querySelectorAll("img.page-loader")).toHaveLength(1);
  });

  it("쪽을 넘기면 이미지 영역 스크롤이 맨 위로 돌아간다(§4-3)", async () => {
    const user = userEvent.setup();
    renderLightbox();
    finishLoad();
    imageArea().scrollTop = 120;

    await user.click(next());
    finishLoad();

    // 🚨 `scrollTop` 도 effect 가 ref 에 직접 꽂는 **DOM 프로퍼티**라 마크업에 신호가 없다(위 ReselectPanel 과 같은 함정).
    //    지금은 깨지지 않지만 **같은 경주에서 운이 좋은 쪽**일 뿐이다 — 안 깨진 것을 남기면 다음에 그것이 깨진다.
    await waitFor(() => expect(imageArea().scrollTop).toBe(0));
  });
});

describe("실패 — 404·503 을 가르지 않는다 (§4-2)", () => {
  it("합친 안내 + 다시 시도, 조작 줄은 살아 있고 쪽 표시는 실패한 쪽 그대로", async () => {
    const user = userEvent.setup();
    renderLightbox();
    finishLoad();
    await user.click(next());

    fireEvent.error(loader());

    expectText("이 쪽을 지금 불러오지 못했어요");
    expectText("잠시 후 다시 시도해 주세요");
    expect(screen.getByRole("button", { name: "다시 시도" })).toBeInTheDocument();
    // 원인을 단정하는 문구는 쓰지 않는다
    expectNoText("마지막 쪽");
    expectNoText("볼 수 없어요");
    expect(countText()).toBe("2 / 12");

    // 실패한 쪽에 갇히지 않는다
    expect(prev()).not.toHaveAttribute("aria-disabled");
    await user.click(prev());
    expect(countText()).toBe("1 / 12");
  });

  it("'다시 시도' 는 같은 쪽을 다시 받는다 — 안내가 사라지고 로더가 다시 선다", async () => {
    const user = userEvent.setup();
    renderLightbox();
    finishLoad();
    await user.click(next());
    fireEvent.error(loader());

    await user.click(screen.getByRole("button", { name: "다시 시도" }));

    expectNoText("이 쪽을 지금 불러오지 못했어요");
    expect(loader()).toHaveAttribute("src", pageUrl(2));
    expect(countText()).toBe("2 / 12");
  });
});

describe("키보드·조작 범위 (§4-4, 플랫폼 차이)", () => {
  it("← / → 로 넘기고, 경계에서는 아무 일도 일어나지 않는다", async () => {
    renderLightbox();
    finishLoad();

    fireEvent.keyDown(document, { key: "ArrowLeft" });
    expect(countText()).toBe("1 / 12");

    fireEvent.keyDown(document, { key: "ArrowRight" });
    expect(countText()).toBe("2 / 12");
    finishLoad();
    fireEvent.keyDown(document, { key: "ArrowLeft" });
    expect(countText()).toBe("1 / 12");
  });

  it("이미지를 눌러서는 넘어가지 않는다(휠·스와이프도 없다) — 보이지 않는 조작을 더하지 않는다", async () => {
    const user = userEvent.setup();
    renderLightbox();
    finishLoad();

    await user.click(visibleImage());
    fireEvent.wheel(imageArea(), { deltaY: 240 });

    expect(countText()).toBe("1 / 12");
  });
});

describe("모달이 열려 있는 동안 뒤 화면 (§4-3) — 두 모드 모두", () => {
  it("뒤 화면은 스크롤되지 않고, 닫으면 원래대로 돌아온다", () => {
    const { unmount } = renderLightbox();

    expect(document.body.style.overflow).toBe("hidden");

    unmount();
    expect(document.body.style.overflow).not.toBe("hidden");
  });

  it("쪽 넘기기가 꺼진 라이트박스(관리 화면 2곳)도 같다 — 모달의 기본 동작이다", () => {
    const { unmount } = renderWithProviders(
      <PreviewLightbox src={PREVIEW_PNG} caption={CAPTION} onClose={() => {}} />,
    );

    expect(document.body.style.overflow).toBe("hidden");

    unmount();
    expect(document.body.style.overflow).not.toBe("hidden");
  });
});

describe("닫고 다시 열기 (§4-3)", () => {
  it("본 쪽을 기억하지 않는다 — 다시 열면 항상 1쪽", async () => {
    const user = userEvent.setup();
    const first = renderLightbox();
    finishLoad();
    await user.click(next());
    expect(countText()).toBe("2 / 12");

    first.unmount();
    renderLightbox();

    expect(countText()).toBe("1 / 12");
    expect(loader()).toHaveAttribute("src", pageUrl(1));
  });
});

describe("총 쪽수를 모를 때 (§4-3, 계약 §14-3)", () => {
  it("숫자 하나로 시작해 X-Page-Count 를 읽으면 조용히 '1 / 13' 이 된다", async () => {
    mockFetch([
      { url: pageUrl(1), handler: () => fakeResponse("", 200, { "X-Page-Count": "13" }) },
    ]);
    renderLightbox({ totalPages: null });

    expect(countText()).toBe("1");
    expect(countText()).not.toContain("?");

    await waitFor(() => expect(countText()).toBe("1 / 13"));
    // 헤더를 읽으려고 한 번만 묻는다
    expect(findCalls(pageUrl(1))).toHaveLength(1);
  });
});
