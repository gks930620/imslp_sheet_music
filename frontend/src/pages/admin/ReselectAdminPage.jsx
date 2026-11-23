import { Link } from "react-router-dom";
import { FileFetchPanel } from "../../components/sheetmusic/admin/FileFetchPanel.jsx";
import { ReselectPanel } from "../../components/sheetmusic/admin/ReselectPanel.jsx";

/** 10_관리자_연습용_재선정.md — /admin/reselect. 위에서 아래로 ① 파일 받기 → ② 추천 다시 고르기 (운영 순서) */
export function ReselectAdminPage() {
  return (
    <div className="reselect-admin">
      <nav className="breadcrumb">
        <Link to="/admin">관리</Link>
        <span> › </span>
        <Link to="/admin/crawl">수집 관리</Link>
        <span> › </span>
        <span>판본 재선정</span>
      </nav>

      <div className="page-header">
        <h1>
          <span className="material-icons" aria-hidden="true">
            tune
          </span>
          판본 재선정
        </h1>
      </div>
      <p className="form-help">
        현대 조판 같은 읽기 쉬운 판본을 받아 와서, 곡마다 추천 판본을 초보자가 바로 칠 수 있는 것으로 바꿔요. 파일을 받는 데 시간이
        오래 걸려요.
      </p>

      <section className="panel" data-testid="file-fetch-panel">
        <FileFetchPanel />
      </section>

      <section className="panel" data-testid="reselect-panel">
        <ReselectPanel />
      </section>
    </div>
  );
}
