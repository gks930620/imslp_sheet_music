import { readFileSync } from "node:fs";
import { resolve } from "node:path";

/**
 * 공용 `.form-textarea` 정리 — 03_기술결정 §37-4 가 **"커뮤니티 제거 라운드에서"** 로 예약한 항목,
 * 기획 `01` §19(게시판 폐기)와 같은 변경에서 함께 푼다. 계약·근거는 03 §38-2 의 마지막 문단.
 *
 * <p>무엇이 문제였나: `styles.css` 에 `.form-textarea` 선언이 **여러 번** 나오고 그중 하나가
 * `min-height: 300px` 를 건다. 그 값의 주인은 **커뮤니티 글쓰기 본문 한 칸**(`rows=14`)이었고,
 * 그 때문에 **관리 폼의 `rows` 가 지금까지 전혀 먹지 않았다** — 2줄 칸(판본 모달 `판정 메모`)이 300px 였다.
 * 원인이 사라지므로 ① 중복 선언을 하나로 ② `min-height: 300px` 삭제 ③ 🚨 **그 값에 우연히 기대어 있던
 * 수집 주소 칸(`rows=8`)에 명시 높이** ④ 우회였던 관리 폼 override 제거.
 *
 * <p>**왜 CSS 원문을 테스트가 읽나**: jsdom 에는 레이아웃 엔진이 없어 `rows`·`min-height` 의 실제 높이를
 * 잴 수 없다(§37-3 — 그래서 픽셀은 qa 수동이다). 그러나 "`min-height: 300px` 가 남아 있는가" 와
 * "선언이 중복인가" 는 **원문에 그대로 적혀 있는 사실**이고, 어긋나도 다른 신호가 전혀 없다.
 * 신호가 없는 규칙에는 신호를 둔다(선례 §37-5 홈 칩).
 *
 * <p>잠그지 않는 것: 명시 높이의 **값**(몇 px / 몇 rem 인지)과 실제 렌더 높이 — designer·qa 몫이다.
 */

// vitest 는 `frontend/` 를 cwd 로 돈다. `import.meta.url` 은 변환된 모듈 URL(file: 아님)이라 쓸 수 없다.
const CSS = readFileSync(resolve(process.cwd(), "src/styles.css"), "utf8");

/** `.form-textarea` 자체를 가리키는 조각만 센다(`.form-textarea-xxx` 같은 파생 이름은 제외). */
function mentionsOfFormTextarea() {
  return CSS.match(/\.form-textarea(?![-\w])/g) ?? [];
}

describe("공용 .form-textarea (03 §37-4 · §38-2)", () => {
  it("min-height: 300px 가 사라진다 — 커뮤니티 글쓰기 본문 칸이 기준이던 값이다", () => {
    expect(CSS).not.toMatch(/min-height:\s*300px/);
  });

  it("선언이 하나로 합쳐진다 — 같은 선택자가 여러 번 나오면 다음 사람이 어느 쪽이 이기는지 묻는다", () => {
    // 남는 둘: 기본 규칙(.form-input 과 공유) + :focus 규칙.
    expect(mentionsOfFormTextarea()).toHaveLength(2);
  });

  it("textarea 의 세로 리사이즈는 남는다 — 사용자가 칸을 늘릴 수 있는 것은 min-height 와 무관하다", () => {
    expect(CSS).toMatch(/resize:\s*vertical/);
  });

  it("🚨 수집 주소 칸(.crawl-urls, rows=8)은 명시 높이를 받는다 — 300px 에 우연히 기대어 있던 자리다", () => {
    const rule = CSS.match(/\.crawl-urls\s*\{[^}]*\}/);
    expect(rule, ".crawl-urls 규칙이 있어야 한다").not.toBeNull();
    expect(rule[0]).toMatch(/min-height:/);
  });

  it("관리 폼의 우회(.admin-work-form .work-text-field { min-height: 0 })는 함께 사라진다 — 되돌릴 원인이 없다", () => {
    expect(CSS).not.toMatch(/\.admin-work-form\s+\.work-text-field/);
  });
});
