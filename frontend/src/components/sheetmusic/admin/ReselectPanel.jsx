import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { EmptyState } from "../../common/EmptyState.jsx";
import { ErrorState } from "../../common/ErrorState.jsx";
import { InlineAlert } from "../../common/InlineAlert.jsx";
import { NatureBadge } from "../NatureBadge.jsx";
import { useApiResource } from "../../../hooks/useApiResource.js";
import { callApi } from "../../../lib/http.js";
import { formatAdminDateTime, formatCount } from "../../../lib/format.js";

const PREVIEW_URL = "/api/admin/reselect/preview";
const APPLY_URL = "/api/admin/reselect/apply";
const UNDO_URL = "/api/admin/reselect/undo";
/** 마지막 실행 1건만 보관한다 — 되돌리기는 실행 직후가 아니라 한참 뒤에도 필요하다(10 §4-1) */
const STORAGE_KEY = "reselect.lastBatch";

const APPLY_FAIL = "바꾸지 못했어요. 잠시 후 다시 시도해 주세요";
const UNDO_FAIL = "되돌리지 못했어요. 잠시 후 다시 시도해 주세요";
const UNDO_NOTICE = "되돌린 곡은 사람이 고른 곡처럼 보호돼요 — 이후 자동 재선정에서 빠지고 자동으로 다시 바뀌지 않아요";

/** 건너뜀 이유 — 모르는 코드는 코드 그대로 보여 준다(삼키면 곡이 설명 없이 사라진다) */
const SKIP_REASONS = {
  HUMAN_CHOSEN: "사람이 고른 곡이에요",
  NO_CHANGE: "이미 바뀌었거나 바꿀 것이 없던 곡이에요",
  NOT_ELIGIBLE: "숨겼거나 추천이 없는 곡이에요",
};

function readLastBatch() {
  try {
    const parsed = JSON.parse(window.localStorage.getItem(STORAGE_KEY));
    return parsed && typeof parsed === "object" && parsed.batchId != null ? parsed : null;
  } catch {
    return null; // 깨진 보관값은 무시한다
  }
}

function writeLastBatch(value) {
  try {
    if (value) window.localStorage.setItem(STORAGE_KEY, JSON.stringify(value));
    else window.localStorage.removeItem(STORAGE_KEY);
  } catch {
    /* 저장이 막힌 환경 — 이 화면을 닫기 전까지만 되돌릴 수 있다 */
  }
}

function SideCell({ label, side }) {
  return (
    <div className="reselect-side">
      <span className="reselect-side-label">{label}</span>
      <span>
        <NatureBadge nature={side.editionNature} />
        {` ${side.publishYear ?? "연도 없음"} · ${side.publisher || "–"} · 편집 ${side.editor || "–"}`}
      </span>
      <span className="form-help">
        {side.imslpDownloadCount == null ? "다운로드 수 없음" : `IMSLP 다운로드 ${formatCount(side.imslpDownloadCount)}회`}
      </span>
    </div>
  );
}

function ReselectRow({ item, checked, disabled, onToggle }) {
  const clear = item.action === "CLEAR";
  return (
    <li className={`reselect-row${checked ? " reselect-row-checked" : ""}`} data-testid={`reselect-row-${item.workId}`}>
      <input
        type="checkbox"
        aria-label={`${item.titleKo} 선택`}
        checked={checked}
        disabled={disabled}
        onChange={() => onToggle(item.workId)}
      />
      <div>
        <div className="reselect-row-head">
          <Link to={`/admin/works/${item.workId}`} target="_blank" rel="noreferrer">
            {item.titleKo}
          </Link>
          <span className="reselect-chip">{clear ? "추천 해제" : "추천 교체"}</span>
          {item.group === "NO_RECORD" ? <span className="reselect-chip">기록 없음</span> : null}
          {item.hasDownloadHistory ? (
            <span className="reselect-chip" title="바뀌면 그 사람들의 '받은 악보'에 '지금 추천과 달라요' 표시가 생겨요">
              받아 간 사람이 있어요
            </span>
          ) : null}
          {item.reviewed ? (
            <span className="reselect-chip reselect-chip-success" title="미리보기를 확인한 추천이에요 — 바뀌면 다시 미확인이 돼요">
              확인한 곡
            </span>
          ) : null}
        </div>
        <div className="reselect-row-sides">
          <SideCell label="지금" side={item.current} />
          <span className="material-icons" aria-hidden="true">
            arrow_forward
          </span>
          {clear || !item.next ? (
            <div className="reselect-side">
              <span className="reselect-side-label">새 판본</span>
              <span className="reselect-side-clear">추천을 내려요 — 사용자에게는 &apos;준비 중&apos;으로 보여요</span>
              <span className="form-help">읽을 수 있는 판본이 없어서 추천을 내려요. 파일은 지워지지 않아요</span>
            </div>
          ) : (
            <SideCell label="새 판본" side={item.next} />
          )}
        </div>
      </div>
    </li>
  );
}

/** 10_관리자_연습용_재선정.md §3·§4 — 2단계 "추천 다시 고르기" (02 §13-9) */
export function ReselectPanel() {
  const preview = useApiResource(() => callApi(PREVIEW_URL).then((result) => result.data), { deps: [] });
  // 사용자가 직접 바꾼 체크만 담는다 — 나머지는 서버의 defaultChecked. workId 기준이라 다시 불러와도 남는다
  const [overrides, setOverrides] = useState({});
  const [lastBatch, setLastBatch] = useState(readLastBatch);
  const [applying, setApplying] = useState(false);
  const [applyError, setApplyError] = useState(false);
  const [applyResult, setApplyResult] = useState(null);
  const [undoing, setUndoing] = useState(false);
  const [undoError, setUndoError] = useState(false);
  const [undoResult, setUndoResult] = useState(null);
  const selectAllRef = useRef(null);

  const items = preview.data?.items ?? [];
  const isChecked = (item) => overrides[item.workId] ?? item.defaultChecked;
  const checkedItems = items.filter(isChecked);
  const allChecked = items.length > 0 && checkedItems.length === items.length;
  const someChecked = checkedItems.length > 0 && !allChecked;
  const busy = applying || undoing;
  const noRecordChecked = checkedItems.filter((item) => item.group === "NO_RECORD").length;

  useEffect(() => {
    if (selectAllRef.current) selectAllRef.current.indeterminate = someChecked;
  }, [someChecked, items.length]);

  const toggle = (workId) => {
    const item = items.find((candidate) => candidate.workId === workId);
    setOverrides((prev) => ({ ...prev, [workId]: !(prev[workId] ?? item.defaultChecked) }));
  };

  const toggleAll = () => {
    const next = !allChecked;
    setOverrides(Object.fromEntries(items.map((item) => [item.workId, next])));
  };

  const apply = async () => {
    const snapshot = items;
    const workIds = checkedItems.map((item) => item.workId); // 목록 순서 그대로
    setApplying(true);
    setApplyError(false);
    try {
      const result = await callApi(APPLY_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ workIds }),
      });
      const { batchId, changed = 0, skipped = [] } = result.data;
      if (changed > 0) {
        const saved = { batchId, changed, appliedAt: new Date().toISOString() };
        writeLastBatch(saved);
        setLastBatch(saved);
        setUndoResult(null);
      }
      setApplyResult({ changed, skipped, names: Object.fromEntries(snapshot.map((item) => [item.workId, item.titleKo])) });
      preview.reload();
    } catch {
      setApplyError(true); // 체크는 그대로 남는다
    } finally {
      setApplying(false);
    }
  };

  const undo = async () => {
    setUndoing(true);
    setUndoError(false);
    try {
      const result = await callApi(UNDO_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ batchId: lastBatch.batchId }),
      });
      writeLastBatch(null);
      setLastBatch(null);
      setApplyResult(null);
      setUndoResult(result.data);
      preview.reload();
    } catch (error) {
      if (error?.status === 404) {
        writeLastBatch(null);
        setLastBatch(null);
      }
      setUndoError(true); // 보관한 batchId 는 남는다 — 다시 눌러 볼 수 있다
    } finally {
      setUndoing(false);
    }
  };

  const data = preview.data;

  return (
    <div className="reselect-panel">
      <div className="reselect-panel-head">
        <h2 className="panel-title">
          <span className="step-number">2</span>
          추천 다시 고르기
        </h2>
        <button className="btn btn-outline" type="button" onClick={preview.reload} disabled={busy || preview.loading}>
          <span className="material-icons" aria-hidden="true">
            refresh
          </span>
          다시 계산
        </button>
      </div>

      {lastBatch ? (
        <div className="reselect-last-batch">
          <p>
            {`마지막 실행 · ${formatAdminDateTime(lastBatch.appliedAt)} · ${formatCount(lastBatch.changed)}곡을 바꿨어요`}
          </p>
          <button className="btn btn-outline" type="button" disabled={busy} onClick={undo}>
            {undoing ? "되돌리는 중…" : "이 실행 되돌리기"}
          </button>
          <p className="form-help">{UNDO_NOTICE}</p>
        </div>
      ) : null}

      {undoError ? <InlineAlert variant="danger">{UNDO_FAIL}</InlineAlert> : null}
      {undoResult ? (
        <div data-testid="reselect-undo-result">
          <InlineAlert variant={undoResult.reverted > 0 ? "success" : "info"}>
            <p>{undoResult.reverted > 0 ? `${formatCount(undoResult.reverted)}곡을 되돌렸어요` : "되돌릴 곡이 없어요 — 이미 되돌렸거나, 모두 직접 바꾼 곡이에요"}</p>
            {undoResult.skippedChangedByHuman > 0 ? (
              <p className="form-help">{`사람이 그 사이에 직접 바꿔서 그대로 둔 곡 ${formatCount(undoResult.skippedChangedByHuman)}곡`}</p>
            ) : null}
            {undoResult.skippedUnavailable > 0 ? (
              <p className="form-help">{`되돌리지 못한 곡 ${formatCount(undoResult.skippedUnavailable)}곡 — 이전 판본이 지워졌거나 파일이 없어요`}</p>
            ) : null}
          </InlineAlert>
        </div>
      ) : null}

      {applyResult ? (
        <div>
          <InlineAlert variant={applyResult.changed > 0 ? "success" : "info"}>
            {applyResult.changed > 0
              ? `${formatCount(applyResult.changed)}곡을 바꿨어요`
              : "바뀐 곡이 없어요 — 이미 바뀌었거나 바꿀 것이 없던 곡이에요"}
          </InlineAlert>
          {applyResult.skipped.length > 0 ? (
            <div data-testid="reselect-skipped">
              <p className="form-help">{`건너뛴 곡 ${formatCount(applyResult.skipped.length)}곡`}</p>
              <ul>
                {applyResult.skipped.map((entry) => (
                  <li key={entry.workId}>
                    {`${applyResult.names[entry.workId] ?? `곡 ${entry.workId}`} — ${SKIP_REASONS[entry.reason] ?? entry.reason}`}
                  </li>
                ))}
              </ul>
            </div>
          ) : null}
        </div>
      ) : null}

      {preview.error ? (
        <ErrorState onRetry={preview.reload} />
      ) : !data ? (
        <div className="skeleton-list" aria-hidden="true">
          {[0, 1, 2].map((index) => (
            <div key={index} className="skeleton-row" />
          ))}
        </div>
      ) : (
        <>
          <div data-testid="reselect-summary">
            <p className="reselect-summary-main">
              {`바뀔 곡 ${formatCount(data.changeCount)}곡 · 자동으로 골랐던 곡 ${formatCount(data.autoCount)} · 기록 없는 곡 ${formatCount(data.noRecordCount)}`}
            </p>
            {data.excludedHumanCount > 0 ? (
              <p className="form-help">{`사람이 고른 곡 ${formatCount(data.excludedHumanCount)}곡은 목록에 없어요 — 건드리지 않아요`}</p>
            ) : null}
            {data.needsJudgmentCount > 0 ? (
              <p className="form-help">
                {`열려면 판정이 필요한 곡 ${formatCount(data.needsJudgmentCount)}곡이 더 있어요 → `}
                <Link to="/admin/copyright">저작권 판정 대기함</Link>
              </p>
            ) : null}
            <p className="form-help">아래 목록은 실행 전까지 아무것도 바꾸지 않아요</p>
          </div>

          {items.length === 0 ? (
            <EmptyState icon="task_alt" title="바꿀 곡이 없어요" description="모든 추천이 연습용 기준에 맞아요" />
          ) : (
            <>
              <label className="reselect-select-all">
                <input
                  ref={selectAllRef}
                  type="checkbox"
                  aria-label="전체 선택"
                  checked={allChecked}
                  disabled={busy}
                  onChange={toggleAll}
                />
                <span>전체 선택</span>
              </label>
              <ul className="reselect-list">
                {items.map((item) => (
                  <ReselectRow key={item.workId} item={item} checked={isChecked(item)} disabled={busy} onToggle={toggle} />
                ))}
              </ul>

              {noRecordChecked > 0 ? (
                <p className="form-help">
                  {`기록 없는 곡 ${formatCount(noRecordChecked)}곡이 선택돼 있어요 — 사람이 골랐던 곡이 섞여 있을 수 있어요. '지금 → 새 판본'을 한 번 훑어 주세요`}
                </p>
              ) : null}
              {applyError ? <InlineAlert variant="danger">{APPLY_FAIL}</InlineAlert> : null}
              <div className="reselect-apply-bar">
                <span>
                  {checkedItems.length === 0
                    ? "선택한 곡이 없어요"
                    : `선택 ${formatCount(checkedItems.length)}곡 (교체 ${checkedItems.filter((item) => item.action !== "CLEAR").length} · 해제 ${checkedItems.filter((item) => item.action === "CLEAR").length})`}
                </span>
                <button className="btn btn-primary" type="button" disabled={busy || checkedItems.length === 0} onClick={apply}>
                  {applying ? "바꾸는 중…" : `선택한 ${formatCount(checkedItems.length)}곡 바꾸기`}
                </button>
              </div>
            </>
          )}
        </>
      )}
    </div>
  );
}
