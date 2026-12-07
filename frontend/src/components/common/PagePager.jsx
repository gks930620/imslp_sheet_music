/**
 * 00_공통 §3-10-1 · 11_악보_크게보기_쪽넘기기 §3-2·§3-3·§4-3 — 라이트박스의 쪽 넘기기 조작 줄.
 * 계약: 03_기술결정 §34-1 — `<PagePager page totalPages onChange />`, `totalPages` 가 null 이면 "총 쪽수를 모름".
 *
 * 지키는 것 세 가지
 *   ⑴ 글자가 뜻이고 아이콘은 방향 보조다 — `chevron_left` + `이전` / `다음` + `chevron_right`(아이콘은 `aria-hidden`).
 *   ⑵ 경계에서도 **자리를 지키고 비활성**이다. 숨기면 조작 줄이 쪽마다 흔들린다(§4-3).
 *   ⑶ 비활성은 `aria-disabled` + `.is-disabled` 뿐이다 — 진짜 `disabled` 는 모달 안의 포커스를 밖으로 날리고
 *      `.btn.is-disabled`(회색 채움)는 어두운 overlay 위에서 활성보다 도드라진다(§3-2, 선례 03 §28-2).
 */
export function PagePager({ page, totalPages, onChange }) {
  const atFirst = page <= 1;
  const atLast = totalPages != null && page >= totalPages;
  // 보이는 글자는 `3 / 13`(단위 없음), 읽어 주기는 단위와 전후 관계를 온전히 준다(§3-3).
  // 총 쪽수를 모르면 숫자 하나다 — `1 / ?` 는 고장으로 읽힌다(§4-3)
  const known = totalPages != null;

  const move = (next, blocked) => {
    if (blocked) return; // 흔들림·소리·안내 없이 아무 일도 하지 않는다(§3-2)
    onChange?.(next);
  };

  return (
    <div className="page-pager">
      <button
        className={`page-pager-btn${atFirst ? " is-disabled" : ""}`}
        type="button"
        aria-disabled={atFirst ? "true" : undefined}
        onClick={() => move(page - 1, atFirst)}
      >
        <span className="material-icons" aria-hidden="true">
          chevron_left
        </span>
        이전
      </button>

      <span className="page-pager-count" aria-live="polite" aria-label={known ? `${totalPages}쪽 중 ${page}쪽` : `${page}쪽`}>
        {known ? `${page} / ${totalPages}` : `${page}`}
      </span>

      <button
        className={`page-pager-btn${atLast ? " is-disabled" : ""}`}
        type="button"
        aria-disabled={atLast ? "true" : undefined}
        onClick={() => move(page + 1, atLast)}
      >
        다음
        <span className="material-icons" aria-hidden="true">
          chevron_right
        </span>
      </button>
    </div>
  );
}
