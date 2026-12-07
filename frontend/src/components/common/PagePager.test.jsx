import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { PagePager } from "./PagePager.jsx";
import { renderWithProviders } from "../../test/renderWithProviders.jsx";

/**
 * 쪽 넘기기 조작 줄 — 화면정의 `00_공통 §3-10-1` · `11_악보_크게보기_쪽넘기기 §3-2·§3-3·§4-3`.
 * 계약(03_기술결정 §34-1): `<PagePager page totalPages onChange />`. `totalPages` 가 null 이면 "총 쪽수를 모름".
 *
 * 여기서 잠그는 것은 **보이는 구조와 경계 동작**이다 — 모양(색·여백)은 토큰·CSS 몫이라 보지 않는다.
 */

function renderPager(props = {}) {
  const onChange = vi.fn();
  const result = renderWithProviders(<PagePager page={3} totalPages={13} onChange={onChange} {...props} />);
  return { ...result, onChange };
}

const prev = () => screen.getByRole("button", { name: "이전" });
const next = () => screen.getByRole("button", { name: "다음" });

describe("PagePager — 구조", () => {
  it("이전 / 쪽 표시 / 다음 세 칸, 쪽 표시는 '3 / 13' 이고 읽어 주기는 '13쪽 중 3쪽'", () => {
    renderPager();

    // 아이콘은 aria-hidden 이라 버튼 이름이 글자뿐이다(chevron_left 가 이름에 섞이면 이 조회가 실패한다)
    expect(prev()).toBeInTheDocument();
    expect(next()).toBeInTheDocument();

    const count = screen.getByLabelText("13쪽 중 3쪽");
    expect(count).toHaveTextContent("3 / 13");
    expect(count).toHaveAttribute("aria-live", "polite");
  });

  it("방향 아이콘은 기존 Pagination 과 같은 chevron 두 개 — 아이콘만 있는 버튼이 아니다", () => {
    renderPager();

    expect(prev().querySelector(".material-icons")).toHaveTextContent("chevron_left");
    expect(next().querySelector(".material-icons")).toHaveTextContent("chevron_right");
    expect(prev()).toHaveTextContent("이전");
    expect(next()).toHaveTextContent("다음");
  });

  it("버튼은 .btn 계열이 아니다 — 어두운 overlay 위에서 .btn.is-disabled 회색 채움이 활성보다 도드라진다(§3-2)", () => {
    renderPager({ page: 1 });

    for (const button of [prev(), next()]) {
      expect(button).not.toHaveClass("btn");
      expect(button).toHaveClass("page-pager-btn");
    }
  });
});

describe("PagePager — 경계는 자리를 지키고 비활성(§4-3)", () => {
  it("첫 쪽: 이전은 자리에 남아 aria-disabled, 눌러도 아무 일 없음. 다음은 활성", async () => {
    const user = userEvent.setup();
    const { onChange } = renderPager({ page: 1, totalPages: 13 });

    expect(prev()).toHaveAttribute("aria-disabled", "true");
    expect(prev()).toHaveClass("is-disabled");
    // 진짜 disabled 를 쓰면 모달 안의 포커스가 밖으로 사라진다(00 §5, 03 §28-2 선례)
    expect(prev()).not.toHaveAttribute("disabled");

    await user.click(prev());
    expect(onChange).not.toHaveBeenCalled();

    expect(next()).not.toHaveAttribute("aria-disabled");
    await user.click(next());
    expect(onChange).toHaveBeenCalledWith(2);
  });

  it("마지막 쪽: 다음이 비활성이고 눌러도 아무 일 없음. 이전은 활성", async () => {
    const user = userEvent.setup();
    const { onChange } = renderPager({ page: 13, totalPages: 13 });

    expect(next()).toHaveAttribute("aria-disabled", "true");
    expect(next()).toHaveClass("is-disabled");
    expect(next()).not.toHaveAttribute("disabled");

    await user.click(next());
    expect(onChange).not.toHaveBeenCalled();

    await user.click(prev());
    expect(onChange).toHaveBeenCalledWith(12);
  });

  it("가운데 쪽: 양쪽 다 활성이고 한 쪽씩 움직인다", async () => {
    const user = userEvent.setup();
    const { onChange } = renderPager({ page: 3, totalPages: 13 });

    await user.click(prev());
    await user.click(next());
    expect(onChange).toHaveBeenNthCalledWith(1, 2);
    expect(onChange).toHaveBeenNthCalledWith(2, 4);
  });
});

describe("PagePager — 총 쪽수를 모를 때(§4-3)", () => {
  it("숫자 하나만 보인다 — '1 / ?' 를 쓰지 않는다. 다음은 활성, 이전은 비활성", async () => {
    const user = userEvent.setup();
    const { onChange } = renderPager({ page: 1, totalPages: null });

    const count = screen.getByLabelText("1쪽");
    expect(count).toHaveTextContent("1");
    expect(count.textContent).not.toContain("?");
    expect(count.textContent).not.toContain("/");

    expect(prev()).toHaveAttribute("aria-disabled", "true");
    expect(next()).not.toHaveAttribute("aria-disabled");
    await user.click(next());
    expect(onChange).toHaveBeenCalledWith(2);
  });
});
