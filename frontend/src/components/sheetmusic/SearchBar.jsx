import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { useSectionPath } from "../../hooks/useSection.js";
import { useMediaQuery } from "../../hooks/useMediaQuery.js";

/** 헤더(compact)의 자리 문구 (08 §4-3·§4-6 D7) */
const COMPACT_PLACEHOLDER = "곡 이름, 작곡가, 작품번호";
/**
 * 통합 검색의 자리 문구 한 벌 (08 §4-3). `short` 는 360px 급에서 긴 문구가 잘릴 때의 짧은 버전이다.
 * 검색 기준(곡명·작곡가)은 2026-11-27 에 철회됐다(기획 04 §0-5) — 기준별 문구는 더 없다.
 */
const LARGE_PLACEHOLDER = {
  long: "곡 이름, 작곡가, 작품번호로 찾기 — 예: 월광, 쇼팽 녹턴, K.545",
  short: "곡 이름, 작곡가, 작품번호 — 예: 월광, K.545",
};
/** 00 §3-1 — 이 폭 아래에서는 긴 자리 문구가 잘리므로 짧은 버전(08 §4-3)을 쓴다. 검색창 높이 분기(600px)와 같은 선 */
const NARROW_QUERY = "(max-width: 599px)";

/**
 * 00_공통 §3-1 검색창.
 * large: 홈·검색 결과·찾을 수 없음 / compact: 헤더
 * 공백만 입력하면 이동하지 않고 입력칸만 흔들린다 (오류 문구 없음).
 * 이동 주소는 현재 구분의 검색 결과(`/{구분}/search`, 02 §0-5) — 구분은 주소에서 읽는다(03 §21-6).
 * 주소는 이 검색창이 직접 만든다: `?q=…[&from=…]` 뿐이다(03_기술결정 §34-3 — 검색 기준 `in` 은 사라졌다).
 *
 * @param from  준비 중 구분의 헤더 검색이 붙이는 화면 전용 쿼리(`violin`|`orchestra`, 08 §2-4)
 */
export function SearchBar({
  variant = "large",
  initialValue = "",
  autoFocus = false,
  className = "",
  from,
}) {
  const navigate = useNavigate();
  const sectionPath = useSectionPath();
  const narrow = useMediaQuery(NARROW_QUERY);
  const inputRef = useRef(null);
  const [value, setValue] = useState(initialValue);
  const [shaking, setShaking] = useState(false);

  useEffect(() => {
    setValue(initialValue);
  }, [initialValue]);

  useEffect(() => {
    if (autoFocus) inputRef.current?.focus();
  }, [autoFocus]);

  const isCompact = variant === "compact";
  const placeholder = isCompact ? COMPACT_PLACEHOLDER : narrow ? LARGE_PLACEHOLDER.short : LARGE_PLACEHOLDER.long;

  const submit = (event) => {
    event.preventDefault();
    const keyword = value.trim();
    if (!keyword) {
      setShaking(true);
      window.setTimeout(() => setShaking(false), 400);
      inputRef.current?.focus();
      return;
    }
    const href = `${sectionPath("/search")}?q=${encodeURIComponent(keyword)}`;
    navigate(from ? `${href}&from=${encodeURIComponent(from)}` : href);
  };

  return (
    <form className={`search-bar search-bar-${variant} ${className}`.trim()} role="search" onSubmit={submit}>
      <div className={`search-bar-field${shaking ? " shaking" : ""}`}>
        <span className="material-icons search-bar-icon" aria-hidden="true">
          search
        </span>
        <input
          ref={inputRef}
          className="search-bar-input"
          type="text"
          value={value}
          placeholder={placeholder}
          onChange={(event) => setValue(event.target.value)}
        />
        {value ? (
          <button
            className="search-bar-clear"
            type="button"
            aria-label="지우기"
            onClick={() => {
              setValue("");
              inputRef.current?.focus();
            }}
          >
            <span className="material-icons" aria-hidden="true">
              close
            </span>
          </button>
        ) : null}
      </div>
      {variant === "large" ? (
        <button className="btn btn-primary search-bar-submit" type="submit">
          <span className="material-icons" aria-hidden="true">
            search
          </span>
          <span className="search-bar-submit-text">검색</span>
        </button>
      ) : null}
    </form>
  );
}
