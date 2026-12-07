import { useNavigate } from "react-router-dom";
import { SearchBar } from "../components/sheetmusic/SearchBar.jsx";
import { useSection, useSectionPath } from "../hooks/useSection.js";
import { useDocumentTitle } from "../hooks/useDocumentTitle.js";
import { linkSection } from "../lib/sections.js";

/**
 * 01_홈 — **검색창 하나뿐인 홈** (기획 `01` §18-1, 주인 2026-11-27 "구글처럼 그냥 검색만").
 *
 * 2026-11-27 에 셋이 빠졌다: 인기곡 10 · 작곡가 8 · 최근 본 곡. 그래서 이 화면의 계약은 한 줄이다 —
 * **홈은 API 를 하나도 부르지 않는다.** (인기곡은 0건 안내에, 작곡가는 목록 화면·헤더 메뉴에 그대로 산다.)
 */

/** `01` §18-1 2번 — 서로 다른 입력 방식 4가지. 고정 목록이고 순서도 고정이다(전부 시드에서 1건 이상 걸린다) */
const EXAMPLES = ["월광", "쇼팽", "체르니 100번", "K.545"];

export function HomePage() {
  const navigate = useNavigate();
  const section = linkSection(useSection());
  const sectionPath = useSectionPath();
  useDocumentTitle(`쉬운악보 — ${section.label}`);

  return (
    <div className="home">
      <section className="home-intro">
        <h1 className="home-title">쉬운악보</h1>
        <p className="home-subtitle">한국어로 검색하고 바로 받는 피아노 악보</p>
        <div className="home-search">
          <SearchBar variant="large" autoFocus />
        </div>
        <div className="home-examples">
          <span className="home-examples-label">예:</span>
          {/* 검색 기준이 없어졌으므로 칩은 그 검색어로 **바로 검색**하는 것 외에 아무 부수 동작이 없다 */}
          {EXAMPLES.map((example) => (
            <button
              key={example}
              className="example-chip"
              type="button"
              onClick={() => navigate(`${sectionPath("/search")}?q=${encodeURIComponent(example)}`)}
            >
              {example}
            </button>
          ))}
        </div>
      </section>
    </div>
  );
}
