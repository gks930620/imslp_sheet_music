import { Link, useSearchParams } from "react-router-dom";
import { Pagination } from "../../components/Pagination.jsx";
import { SearchBar } from "../../components/sheetmusic/SearchBar.jsx";
import { FilterBar } from "../../components/sheetmusic/FilterBar.jsx";
import { WorkCard } from "../../components/sheetmusic/WorkCard.jsx";
import { EmptyState } from "../../components/common/EmptyState.jsx";
import { ErrorState } from "../../components/common/ErrorState.jsx";
import { InlineAlert } from "../../components/common/InlineAlert.jsx";
import { useApiResource } from "../../hooks/useApiResource.js";
import { useSection, useSectionPath } from "../../hooks/useSection.js";
import { useDocumentTitle } from "../../hooks/useDocumentTitle.js";
import { callPublicApi } from "../../lib/http.js";
import { imslpSearchUrl } from "../../lib/imslp.js";
import { findSectionBySlug, linkSection } from "../../lib/sections.js";
import { applyWorkFilters, buildWorkQuery, readWorkFilters, withPage } from "../../lib/workQuery.js";

const MAX_COMPOSER_CARDS = 3;
/**
 * 02 §7 — 주소 쿼리 중 API 로 넘기는 것. 화면 전용 `from` 은 없다.
 * 검색 기준 `in` 도 없다(기획 04 §0-5 철회) — 옛 링크에 붙어 와도 **읽지 않고 보내지 않는다**(03 §34-3).
 */
const SEARCH_KEYS = ["q", "level", "pages", "downloadable", "page"];
/**
 * 08 §2-4 — 준비 중 구분의 헤더 검색으로 왔을 때의 한 줄. 조사는 구분마다 고정 문자열(계산하지 않는다).
 * 알 수 없는 값(`from=cello`, `from=piano`)은 줄을 만들지 않는다 — 오류 아님.
 */
const FROM_NOTICE = {
  violin: "바이올린은 준비 중이라 피아노 악보에서 찾았어요.",
  orchestra: "오케스트라는 준비 중이라 피아노 악보에서 찾았어요.",
};

/** 04 §4-A-4 — 0건 화면은 **두 갈래**뿐이다. 기준이 사라지면서 "전체로 찾기"([B]) 갈래가 없어졌다 */
const EMPTY = { FILTER: "FILTER", NONE: "NONE" };

function resolveEmptyKind({ data, hasFilter }) {
  const works = data?.works;
  const isEmpty = Boolean(data) && (works?.content?.length ?? 0) === 0;
  if (!isEmpty) return null;
  if ((works?.totalElements ?? 0) > 0) return "OUT_OF_RANGE";
  // [A] 필터가 선택돼 있으면 무조건 필터 안내 — 풀면 결과가 있는지 화면이 알 필요 없다(가까운 원인부터)
  if (hasFilter) return EMPTY.FILTER;
  return EMPTY.NONE;
}

/** 02_검색결과.md — URL 쿼리(q, level, pages, downloadable, page + 화면 전용 from)가 상태의 원본 */
export function SearchResultPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const section = linkSection(useSection());
  const sectionPath = useSectionPath();
  const q = searchParams.get("q") ?? "";
  const hasQuery = Boolean(q.trim());
  const filters = readWorkFilters(searchParams);
  useDocumentTitle(hasQuery ? `'${q.trim()}' 검색 결과 — 쉬운악보 ${section.label}` : `검색 — 쉬운악보 ${section.label}`);

  // 02 §7 — 주소 쿼리를 그대로 전달하되 from·in 은 보내지 않으며, 구분은 경로에서 읽어 싣는다
  const apiParams = new URLSearchParams(buildWorkQuery(searchParams, SEARCH_KEYS));
  apiParams.set("section", section.code);
  const query = apiParams.toString();

  const search = useApiResource(() => callPublicApi(`/api/works/search?${query}`).then((r) => r.data), {
    deps: [query],
    enabled: hasQuery,
  });

  const data = search.data;
  const works = data?.works;
  const emptyKind = resolveEmptyKind({ data, hasFilter: filters.hasFilter });

  const popular = useApiResource(
    () => callPublicApi(`/api/works/popular?section=${section.code}&limit=5`).then((r) => r.data ?? []),
    { deps: [emptyKind === EMPTY.NONE, section.code], enabled: emptyKind === EMPTY.NONE },
  );

  // 이 화면의 모든 주소 갱신은 push 이고, 화면 전용 from 을 이어 붙이지 않는다 — 안내 줄이 이 검색 한 번에만 보인다(08 §2-4)
  const push = (next) => {
    next.delete("from");
    setSearchParams(next);
  };

  const fromNotice = FROM_NOTICE[findSectionBySlug(searchParams.get("from"))?.slug] ?? null;
  const shownQ = data?.q ?? q;
  const showFilterBar = Boolean(data) && emptyKind !== EMPTY.NONE;
  // 04 §4-A-3 — 작곡가가 걸린 결과는 한 목록이다. 서버가 준 카드를 그대로 그린다(숨기는 기준이 없다)
  const composers = data?.composers ?? [];
  const moreComposers = (data?.composerMatchCount ?? 0) - composers.length;
  // 기획 §11-4 · 화면정의 02 "[A] 안에서 유일하게 허용되는 한 줄" — 카드가 정확히 1명일 때만 딸린 출구
  const exitComposer = composers.length === 1 && composers[0].workCount > 0 ? composers[0] : null;

  return (
    <div className="search-result">
      <div className="search-result-search">
        <SearchBar variant="large" initialValue={q} autoFocus={!hasQuery} />
      </div>

      {!hasQuery ? (
        <EmptyState icon="search" title="찾고 싶은 곡 이름, 작곡가, 작품번호를 입력해 주세요" />
      ) : search.error ? (
        <ErrorState onRetry={search.reload} />
      ) : (
        <>
          {fromNotice ? (
            <InlineAlert variant="info" className="search-from-notice">
              <p>{fromNotice}</p>
            </InlineAlert>
          ) : null}

          {composers.length ? (
            <div className="composer-match-list">
              {composers.slice(0, MAX_COMPOSER_CARDS).map((composer) => (
                <Link
                  key={composer.id}
                  className="composer-match-card"
                  to={sectionPath(`/composers/${composer.id}`)}
                >
                  <span className="material-icons">person</span>
                  <span className="composer-match-body">
                    <span className="composer-match-name">
                      {`작곡가: ${composer.nameKo || composer.nameOriginal}${composer.nameKo ? ` (${composer.nameOriginal})` : ""}`}
                    </span>
                    {/* 기획 §11-4 — 이 숫자는 필터·페이지와 무관한 "작곡가 페이지에 가면 있는 곡 수"다 */}
                    <span className="composer-match-count">{`등록된 곡 ${composer.workCount}개 모두 보기`}</span>
                  </span>
                  <span className="material-icons" aria-hidden="true">
                    chevron_right
                  </span>
                </Link>
              ))}
              {moreComposers > 0 ? (
                <Link className="btn btn-text composer-match-more" to={sectionPath("/composers")}>
                  {`작곡가 ${moreComposers}명 더 — 작곡가 목록에서 찾기`}
                </Link>
              ) : null}
            </div>
          ) : null}

          {search.loading && !data ? (
            <div className="skeleton-row search-count-skeleton" aria-hidden="true" />
          ) : data ? (
            <p className="search-count">
              <span className="search-count-q">{`'${shownQ}'`}</span>{" "}
              {`검색 결과 ${data.unfilteredTotal}곡`}
              {filters.hasFilter ? ` 중 ${works?.totalElements ?? 0}곡` : ""}
            </p>
          ) : null}

          {showFilterBar ? (
            <FilterBar
              levels={filters.levels}
              pages={filters.pages}
              downloadable={filters.downloadable}
              onChange={(next) => push(applyWorkFilters(searchParams, next))}
            />
          ) : null}

          {search.loading ? (
            // 08 §4-4 — 필터를 바꾸면 목록 자리만 스켈레톤. 검색창·필터 바는 다시 그리지 않는다
            <div className="skeleton-list" aria-hidden="true">
              {[0, 1, 2, 3, 4].map((index) => (
                <div key={index} className="skeleton-row" />
              ))}
            </div>
          ) : !data ? null : emptyKind === "OUT_OF_RANGE" ? (
            <EmptyState icon="search_off" title="이 페이지에는 곡이 없어요">
              <button className="btn btn-text" type="button" onClick={() => push(withPage(searchParams, 0))}>
                첫 페이지로
              </button>
            </EmptyState>
          ) : emptyKind === EMPTY.FILTER ? (
            /* [A] 필터 때문에 0건 — 기존 3줄·인기곡·작곡가 목록 링크는 하나도 나오지 않는다.
               "필터 해제" 는 위에 남아 있는 필터 바(FilterBar)가 이미 갖고 있다 */
            <EmptyState icon="filter_alt_off" title="이 조건에 맞는 곡이 없어요">
              {exitComposer ? (
                <Link className="btn btn-text" to={sectionPath(`/composers/${exitComposer.id}`)}>
                  {`${exitComposer.nameKo || exitComposer.nameOriginal}의 곡은 ${exitComposer.workCount}개 등록돼 있어요 — 조건 없이 모두 보기`}
                  <span className="material-icons" aria-hidden="true">
                    arrow_forward
                  </span>
                </Link>
              ) : null}
            </EmptyState>
          ) : emptyKind === EMPTY.NONE ? (
            /* [B] 그 외 — 기존 0건 안내 + 인기곡 5개. 좁히는 방향의 안내는 어느 경우에도 만들지 않는다(기획 04 §4-4) */
            <div className="search-no-match">
              <EmptyState icon="search_off" title={`'${shownQ}'에 맞는 곡을 찾지 못했어요`}>
                <p>다른 이름으로 불리기도 해요 — 예: 월광 / Moonlight / Op.27 No.2</p>
                <p>작곡가 이름으로 찾아보세요</p>
                <p>지금은 피아노 악보만 있어요 (바이올린·오케스트라는 준비 중)</p>
                {/* 기획 §10-7 — 0건이 "없어요" 가 아니라 "우리가 일부러 뺐어요" 인 경우가 많다. 원본으로 안내한다 */}
                {imslpSearchUrl(shownQ) ? (
                  <a className="btn btn-outline" href={imslpSearchUrl(shownQ)} target="_blank" rel="noreferrer">
                    IMSLP 에서 직접 찾아보기
                    <span className="material-icons" aria-hidden="true">
                      open_in_new
                    </span>
                  </a>
                ) : null}
                <Link className="btn btn-outline" to={sectionPath("/composers")}>
                  작곡가 목록 보기
                </Link>
              </EmptyState>
              {popular.data?.length ? (
                <section className="search-no-match-popular">
                  <h2 className="section-title">인기곡</h2>
                  <div className="post-list">
                    {popular.data.map((work, index) => (
                      <WorkCard key={work.id} work={work} variant="compact" rank={index + 1} />
                    ))}
                  </div>
                </section>
              ) : null}
            </div>
          ) : (
            <>
              <div className="post-list">
                {works.content.map((work) => (
                  <WorkCard key={work.id} work={work} />
                ))}
              </div>
              <Pagination
                page={works.page}
                totalPages={works.totalPages}
                onChange={(page) => {
                  push(withPage(searchParams, page));
                  window.scrollTo(0, 0);
                }}
              />
            </>
          )}
        </>
      )}
    </div>
  );
}
