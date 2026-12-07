import { useEffect, useRef, useState } from "react";
import { PagePager } from "./PagePager.jsx";
import { useFocusTrap } from "../../hooks/useFocusTrap.js";
import { useScrollLock } from "../../hooks/useScrollLock.js";
import { fetchPublicRaw } from "../../lib/http.js";

/** 11 §4-1 — 300ms 넘으면 스피너, 1.5초 넘으면 한 줄 더. 그 전에는 **아무 변화가 없다** */
const SPINNER_AFTER_MS = 300;
const SLOW_AFTER_MS = 1_500;
const SLOW_NOTICE = "큰 악보는 몇 초 걸려요";

/** 11 §4-2 — 404·503 을 가르지 않는다(본문 없는 오류라 `<img onerror>` 가 둘을 못 가른다). 원인을 단정하지 않는다 */
const PAGE_FAILED_TITLE = "이 쪽을 지금 불러오지 못했어요";
const PAGE_FAILED_DESC = "잠시 후 다시 시도해 주세요";

/**
 * 00_공통 §3-10 미리보기 크게 보기 — **두 가지 모드**(03_기술결정 §34-1).
 * 닫기: 닫기 버튼 / 바깥 클릭 / Esc. 열 때 포커스를 안으로, 닫으면 원래 요소로, 그 사이 Tab 은 안을 돈다(`useFocusTrap`).
 *
 * - `paging` 이 없으면 **기존 1쪽 모드 그대로**다(관리 화면 2곳·총 1쪽 판본·비 FREE 판본이 여기 머문다).
 * - `paging = { editionId, totalPages, title }` 이면 쪽 넘기기 모드 — 전부 `11_악보_크게보기_쪽넘기기.md`.
 *   켤지 말지는 **호출자가 판단한다**(11 §3-0). 캡션도 호출자가 만든다(켜짐이면 쪽 숫자가 빠진다).
 */
export function PreviewLightbox({ src, caption, onClose, paging = null }) {
  const closeRef = useRef(null);
  const openerRef = useRef(null);
  /**
   * 11 §4-4 — Tab 은 라이트박스 안을 돈다(`닫기 → 이전 → 다음 → 다시 닫기`).
   * 트랩은 `ConfirmDialog` 와 **같은 훅**(§38-3)이고, 컨테이너는 overlay 다 — 닫기 버튼이 `.lightbox-body` 밖이다.
   */
  const overlayRef = useRef(null);
  useFocusTrap(overlayRef);

  useEffect(() => {
    openerRef.current = document.activeElement;
    closeRef.current?.focus();
    const opener = openerRef.current;
    return () => {
      if (opener && typeof opener.focus === "function") opener.focus();
    };
  }, []);

  useEffect(() => {
    const onKeyDown = (event) => {
      if (event.key === "Escape") onClose?.();
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [onClose]);

  /**
   * 11 §4-3 · 03_기술결정 §36-2 — 열려 있는 동안 **뒤 화면(곡 상세)은 스크롤되지 않는다.**
   * 휠·스와이프로 쪽을 넘기려다 뒤 화면이 밀리면 닫았을 때 엉뚱한 곳에 있다.
   * 1라운드에 여기서 손으로 쓴 `previous` 저장·복원이 **모달 셋의 공통 훅**이 됐다(`00` §5-1 · 03 §39-4) —
   * 동작은 한 글자도 바뀌지 않는다(두 모드 공통).
   */
  useScrollLock();

  return (
    <div className="lightbox-overlay" ref={overlayRef} onClick={() => onClose?.()}>
      <button ref={closeRef} className="lightbox-close" type="button" aria-label="닫기" onClick={() => onClose?.()}>
        <span className="material-icons">close</span>
      </button>
      <div className="lightbox-body" onClick={(event) => event.stopPropagation()}>
        {paging ? <PagingBody src={src} caption={caption} paging={paging} /> : <SinglePageBody src={src} caption={caption} />}
      </div>
    </div>
  );
}

/** 쪽 넘기기가 꺼진 기존 모드 — 실패는 **캡션 자리**에서 알린다(00 §3-10) */
function SinglePageBody({ src, caption }) {
  const [failed, setFailed] = useState(false);

  return (
    <>
      {failed ? null : <img className="lightbox-image" src={src} alt={caption} onError={() => setFailed(true)} />}
      <p className="lightbox-caption">{failed ? "미리보기를 불러오지 못했어요" : caption}</p>
    </>
  );
}

/**
 * 쪽 넘기기 모드.
 *
 * 보이는 이미지와 **받는 이미지를 분리한다**(§34-1): 목표 쪽은 숨은 `<img class="page-loader">` 가 받고,
 * `load` 가 와야 보이는 `<img class="lightbox-image">` 가 바뀐다. 보이는 쪽의 src 를 먼저 바꾸면
 * 그 순간 흰 자리가 번쩍여 "0~300ms 변화 없음"(11 §4-1)이 깨진다.
 *
 * 쪽 표시는 **누른 즉시** 목표 쪽이고(숫자가 늦게 따라오면 두 번 누른다), 기다리는 중에도 조작은 살아 있다.
 * 연타하면 목표만 앞서가고 중간 쪽은 받지 않는다 — 로더가 **언제나 한 장**이기 때문이다.
 */
function PagingBody({ src, caption, paging }) {
  const { editionId, title } = paging;
  const pageUrl = (page) => `/api/editions/${editionId}/pages/${page}`;

  // 총 쪽수 = `edition.pageCount ?? X-Page-Count` (계약 02 §14-3)
  const [total, setTotal] = useState(paging.totalPages ?? null);
  /** 쪽 표시가 말하는 쪽 = 지금 받고 있는 목표 쪽 */
  const [page, setPage] = useState(1);
  /** 쪽 이동·다시 시도마다 1 증가. 로더 remount 의 열쇠이자 "어느 시도가 실패했나" 의 표식 */
  const [nav, setNav] = useState(0);
  const [failedNav, setFailedNav] = useState(null);
  /** 지금 보이는 그림. 열 때는 이미 가진 1쪽 PNG 다 — 1쪽은 기다림이 없다(§3-1) */
  const [shown, setShown] = useState({ page: 1, src, loaded: false });
  const [phase, setPhase] = useState("quiet"); // quiet | waiting | spinner | slow
  const [direction, setDirection] = useState(1);
  const areaRef = useRef(null);
  /** 한 번도 넘기지 않았으면 "열 때의 1쪽" 이라 기다리는 화면을 만들지 않는다(§4-1 마지막 줄) */
  const movedRef = useRef(false);

  const failed = failedNav !== null && failedNav === nav;
  const waiting = !(shown.page === page && shown.loaded);

  const goTo = (next) => {
    if (next < 1 || (total != null && next > total)) return; // 경계에서는 아무 일도 없다
    movedRef.current = true;
    setDirection(next >= page ? 1 : -1);
    setPage(next);
    setNav((value) => value + 1);
  };

  // 다시 시도는 **같은 주소를 remount** 로 다시 받는다 — `?t=…` 를 붙이면 서버 캐시·ETag 를 매번 비켜 간다(§34-1)
  const retry = () => setNav((value) => value + 1);

  // ← / → (§4-4). 입력칸이 없는 화면이라 포커스가 어디 있어도 동작한다. 최신 상태를 보도록 ref 로 건넨다
  const stepRef = useRef(null);
  useEffect(() => {
    stepRef.current = (delta) => goTo(page + delta);
  });
  useEffect(() => {
    const onKeyDown = (event) => {
      if (event.key === "ArrowLeft") stepRef.current?.(-1);
      else if (event.key === "ArrowRight") stepRef.current?.(1);
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, []);

  // 새 내용은 맨 위부터 — 악보는 위에서 아래로 읽는다(§4-3)
  useEffect(() => {
    if (areaRef.current) areaRef.current.scrollTop = 0;
  }, [page]);

  // 지연 표시 2단. 목표 쪽이 도착하거나 실패하면 타이머는 정리에서 함께 사라진다
  useEffect(() => {
    if (!waiting || failed || !movedRef.current) {
      setPhase("quiet");
      return undefined;
    }
    setPhase("waiting");
    const spinner = window.setTimeout(() => setPhase("spinner"), SPINNER_AFTER_MS);
    const slow = window.setTimeout(() => setPhase("slow"), SLOW_AFTER_MS);
    return () => {
      window.clearTimeout(spinner);
      window.clearTimeout(slow);
    };
  }, [waiting, failed, nav]);

  /**
   * 총 쪽수를 모르면 **GET 한 번**으로 `X-Page-Count` 를 읽어 조용히 채운다(§34-1).
   * HEAD 는 비로그인 401 이라 쓰지 않고, `<img>` 와 같은 주소라 브라우저 캐시에서 재사용된다.
   */
  const askedRef = useRef(false);
  useEffect(() => {
    if (total != null || askedRef.current) return undefined;
    askedRef.current = true;
    let alive = true;
    fetchPublicRaw(pageUrl(1))
      .then((response) => {
        const count = Number(response?.headers?.get?.("X-Page-Count"));
        if (alive && Number.isFinite(count) && count > 0) setTotal(count);
      })
      .catch(() => {
        /* 못 읽으면 숫자 하나를 유지한다 — 오류 문구를 만들지 않는다(§4-3) */
      });
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 프리페치는 지금 쪽을 보여준 뒤 **진행 방향의 다음 한 쪽만**(계약 §14-3 — 1장 0.3~0.5MB)
  const settled = !waiting && !failed;
  const prefetchPage = settled ? page + direction : null;
  const showPrefetch =
    prefetchPage != null && prefetchPage >= 1 && (total == null || prefetchPage <= total) && prefetchPage !== page;

  return (
    <>
      <div className="lightbox-image-area" ref={areaRef}>
        {failed ? (
          <div className="page-error">
            <span className="material-icons page-error-icon" aria-hidden="true">
              broken_image
            </span>
            <p className="page-error-title">{PAGE_FAILED_TITLE}</p>
            <p className="page-error-desc">{PAGE_FAILED_DESC}</p>
            <button className="btn btn-outline" type="button" onClick={retry}>
              다시 시도
            </button>
          </div>
        ) : phase === "spinner" || phase === "slow" ? (
          <div className="page-waiting">
            <span className="spinner" aria-hidden="true" />
            {phase === "slow" ? <p className="page-waiting-note">{SLOW_NOTICE}</p> : null}
          </div>
        ) : (
          <img className="lightbox-image" src={shown.src} alt={`${title} ${shown.page}쪽`} />
        )}

        {/* 숨은 로더 — 목표 쪽을 보이지 않는 곳에서 받는다. key 가 바뀌면 같은 주소를 다시 받는다 */}
        <img
          key={`${page}-${nav}`}
          className="page-loader"
          src={pageUrl(page)}
          alt=""
          aria-hidden="true"
          onLoad={() => setShown({ page, src: pageUrl(page), loaded: true })}
          onError={() => setFailedNav(nav)}
        />

        {showPrefetch ? (
          <img className="page-prefetch" src={pageUrl(prefetchPage)} alt="" aria-hidden="true" />
        ) : null}
      </div>

      <p className="lightbox-caption">{caption}</p>
      <PagePager page={page} totalPages={total} onChange={goTo} />
    </>
  );
}
