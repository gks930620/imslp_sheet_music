import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { ErrorState } from "../../common/ErrorState.jsx";
import { InlineAlert } from "../../common/InlineAlert.jsx";
import { NatureBadge } from "../NatureBadge.jsx";
import { callApi } from "../../../lib/http.js";
import { formatClockTime, formatCount, formatEstimatedTime } from "../../../lib/format.js";

const PLAN_URL = "/api/admin/reselect/file-plan";
const FETCH_URL = "/api/admin/reselect/fetch-files";
/** 진행은 file-plan 을 다시 불러 fileCount 가 줄어드는 것으로 본다(02 §13-8) — 파일 1개에 약 17초라 10초면 충분하다 */
const POLL_MS = 10_000;
const POLL_HIDDEN_MS = 30_000;
const START_FAIL = "받기를 시작하지 못했어요. 잠시 후 다시 시도해 주세요";
const STOP_NOTICE = "받는 동안 서버를 끄거나 다시 시작하거나 빌드하지 마세요 — 받기가 끊겨요";

const STATUS_LABELS = {
  QUEUED: { text: "줄 서는 중", icon: "schedule", tone: "muted" },
  FETCHING: { text: "받는 중", icon: "sync", tone: "info" },
  FAILED: { text: "받기 실패", icon: "error", tone: "danger" },
};
const WAITING = { text: "대기", icon: "", tone: "muted" };

const LICENSE_LABELS = { PD: "퍼블릭 도메인", CC0: "CC0", "CC BY": "CC BY", "CC BY-SA": "CC BY-SA" };

/** "약 10분 이상" — 남은 파일 수 × 17초는 최소치라 항상 `이상`을 붙인다. 초 단위 숫자는 내지 않는다 */
function atLeast(seconds) {
  const text = formatEstimatedTime(seconds);
  if (!text) return "";
  return text.startsWith("약") ? `${text} 이상` : text;
}

function finishClock(seconds) {
  return `${formatClockTime(new Date(Date.now() + (seconds ?? 0) * 1000))}쯤 끝나요`;
}

function StatCard({ label, value, tone, wide = false, children }) {
  return (
    <div className={`stat-card${wide ? " stat-card-wide" : ""}`}>
      <span className="stat-card-label">{label}</span>
      <span className={`stat-card-value${tone ? ` stat-card-value-${tone}` : ""}`}>{value}</span>
      {children}
    </div>
  );
}

function PlanRow({ item }) {
  const status = STATUS_LABELS[item.fileFetchStatus] ?? WAITING;
  return (
    <div className="data-table-row file-plan-row" data-testid={`file-plan-row-${item.editionId}`}>
      <Link to={`/admin/works/${item.workId}`} target="_blank" rel="noreferrer">
        {item.titleKo}
      </Link>
      <span>
        <NatureBadge nature={item.editionNature} />
        {` ${item.publishYear ?? "연도 없음"} · ${LICENSE_LABELS[item.licenseCode] ?? item.licenseCode ?? "–"}`}
      </span>
      <span className={`file-plan-status file-plan-status-${status.tone}`}>
        {status.icon ? (
          <span className="material-icons" aria-hidden="true">
            {status.icon}
          </span>
        ) : null}
        {status.text}
      </span>
    </div>
  );
}

/** 10_관리자_연습용_재선정.md §2 — 1단계 "새 기준에 맞는 판본의 PDF 받기" (02 §13-8) */
export function FileFetchPanel() {
  const [plan, setPlan] = useState(null);
  const [loadError, setLoadError] = useState(false);
  const [pollError, setPollError] = useState(false);
  const [started, setStarted] = useState(false);
  const [done, setDone] = useState(false);
  const [baseline, setBaseline] = useState(null);
  const [starting, setStarting] = useState(false);
  const [startError, setStartError] = useState(false);
  const [notice, setNotice] = useState("");
  const [updatedAt, setUpdatedAt] = useState(null);
  const alive = useRef(true);
  const busy = useRef(false);

  const load = useCallback(async ({ poll = false } = {}) => {
    if (busy.current) return; // 이전 응답이 오기 전에는 다음 요청을 보내지 않는다
    busy.current = true;
    try {
      const result = await callApi(PLAN_URL);
      if (!alive.current) return;
      const data = result.data;
      setPlan(data);
      setLoadError(false);
      setPollError(false);
      setUpdatedAt(new Date());
      if (poll && data.inProgress === 0) {
        setStarted(false);
        if (data.fileCount === 0) setDone(true);
      }
    } catch {
      if (!alive.current) return;
      if (poll) setPollError(true);
      else {
        setPlan(null);
        setLoadError(true);
      }
    } finally {
      busy.current = false;
    }
  }, []);

  useEffect(() => {
    alive.current = true;
    load();
    return () => {
      alive.current = false;
    };
  }, [load]);

  const polling = started || (plan?.inProgress ?? 0) > 0;
  useEffect(() => {
    if (!polling) return undefined;
    let timer;
    let cancelled = false;
    const schedule = (delay) => {
      timer = setTimeout(async () => {
        await load({ poll: true });
        if (!cancelled) schedule(document.hidden ? POLL_HIDDEN_MS : POLL_MS);
      }, delay);
    };
    schedule(POLL_MS);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [polling, load]);

  const start = async () => {
    setStarting(true);
    setStartError(false);
    setNotice("");
    try {
      const result = await callApi(FETCH_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({}),
      });
      const { queued = 0, alreadyInProgress = 0 } = result.data ?? {};
      const parts = [];
      if (queued > 0) parts.push(`파일 ${queued}개를 받기 시작했어요 — ${atLeast(plan.estimatedSeconds)} 걸려요`);
      if (alreadyInProgress > 0) parts.push(`이미 받는 중인 파일 ${alreadyInProgress}개는 건너뛰었어요`);
      if (parts.length === 0) parts.push("받을 파일이 없어요");
      setNotice(parts.join(" · "));
      if (queued > 0 || alreadyInProgress > 0) {
        setBaseline((prev) => prev ?? plan.fileCount);
        setStarted(true);
        setDone(false);
      }
    } catch {
      setStartError(true);
    } finally {
      setStarting(false);
    }
  };

  const header = (
    <div className="reselect-panel-head">
      <h2 className="panel-title">
        <span className={`step-number${done ? " step-number-done" : ""}`}>{done ? "✓" : "1"}</span>
        파일 받기
      </h2>
      <button className="btn btn-outline" type="button" onClick={() => load()} disabled={starting}>
        <span className="material-icons" aria-hidden="true">
          refresh
        </span>
        새로고침
      </button>
    </div>
  );

  const intro = (
    <p className="form-help">
      새 기준에 맞는 판본의 PDF 를 IMSLP 에서 받아 와요. 재배포가 허용된 라이선스(PD · CC0 · CC BY · CC BY-SA)인 판본만 받아요.
    </p>
  );

  if (loadError) {
    return (
      <div className="file-fetch-panel">
        {header}
        {intro}
        <ErrorState onRetry={() => load()} />
      </div>
    );
  }

  if (!plan) {
    return (
      <div className="file-fetch-panel">
        {header}
        {intro}
        <div className="skeleton-list" aria-hidden="true">
          <div className="skeleton-row" />
        </div>
      </div>
    );
  }

  const receiving = polling;
  const remaining = plan.fileCount;
  const estimate = atLeast(plan.estimatedSeconds);
  const failedOnly = !receiving && plan.failed > 0;
  const finished = remaining === 0 && plan.inProgress === 0;
  const received = baseline != null ? Math.max(0, baseline - remaining) : null;

  let buttonLabel = `파일 ${formatCount(remaining)}개 받기 시작`;
  if (starting) buttonLabel = "받기 요청하는 중…";
  else if (receiving) buttonLabel = "파일 받기 진행 중…";
  else if (plan.failed > 0) buttonLabel = `못 받은 ${formatCount(plan.failed)}개 다시 받기`;

  return (
    <div className="file-fetch-panel">
      {header}
      {intro}

      <div className="stat-card-grid">
        <StatCard label="대상 곡" value={`${formatCount(plan.workCount)}곡`} />
        <StatCard label="받을 파일" value={`${formatCount(remaining)}개`} />
        <StatCard label="예상 소요 시간" value={estimate || "–"} wide>
          {remaining > 0 ? <span className="form-help">{finishClock(plan.estimatedSeconds)}</span> : null}
        </StatCard>
        <StatCard label="받는 중" value={`${formatCount(plan.inProgress)}개`} />
        <StatCard label="실패" value={`${formatCount(plan.failed)}개`} tone={plan.failed > 0 ? "danger" : undefined} />
      </div>

      {finished ? (
        <div role="status">
          {done ? (
            <>
              <h3>다 받았어요</h3>
              <p className="form-help">파일을 모두 받았어요 — 아래 ② 에서 추천을 다시 골라 주세요</p>
            </>
          ) : (
            <>
              <h3>받을 파일이 없어요</h3>
              <p className="form-help">새 기준에 맞는 판본의 파일을 이미 모두 갖고 있어요</p>
            </>
          )}
        </div>
      ) : null}

      {receiving ? (
        <div className="file-fetch-progress">
          <p className="file-fetch-progress-state">받는 중</p>
          {baseline != null ? (
            <div className="progress-row">
              <div
                className="progress-bar"
                role="progressbar"
                aria-valuemin={0}
                aria-valuemax={baseline}
                aria-valuenow={received}
                aria-label="파일 받기 진행"
              >
                <span className="progress-bar-fill" style={{ width: `${baseline ? (received / baseline) * 100 : 0}%` }} />
              </div>
              <span className="progress-count">{`${formatCount(received)} / ${formatCount(baseline)} 받음`}</span>
            </div>
          ) : null}
          <p className="file-fetch-progress-remaining">
            {`남은 파일 ${formatCount(remaining)}개 · ${estimate} · ${finishClock(plan.estimatedSeconds)}`}
          </p>
          <p className="form-help">
            {`10초마다 자동으로 갱신돼요${updatedAt ? ` · 마지막 갱신 ${formatClockTime(updatedAt, { seconds: true })}` : ""}`}
          </p>
          <InlineAlert variant="warning">
            끝날 때까지 서버를 다시 시작하거나 빌드하지 마세요 — 받기가 끊겨요. 이 화면을 닫아도 받기는 계속돼요. 중간에 멈추는 버튼은 없어요.
          </InlineAlert>
          {pollError ? <InlineAlert variant="danger">현황을 못 가져왔어요 — 새로고침</InlineAlert> : null}
        </div>
      ) : remaining > 0 ? (
        <>
          <InlineAlert variant="info" icon="schedule">
            <strong>시간이 오래 걸려요</strong>
            <br />
            {`IMSLP 규칙상 파일 1개를 받을 때마다 15초를 쉬고 요청 사이에도 2초를 쉬어야 해서, 파일 1개에 약 17초가 걸려요. ${formatCount(remaining)}개면 ${estimate} 이에요. 줄일 수 없어요. ${STOP_NOTICE}.`}
          </InlineAlert>
          {failedOnly ? (
            <InlineAlert variant="warning">{`실패 ${formatCount(plan.failed)}개 — 받지 못한 곡은 지금 추천 그대로 남아요`}</InlineAlert>
          ) : null}
        </>
      ) : null}

      {notice ? <InlineAlert variant="info">{notice}</InlineAlert> : null}
      {startError ? <InlineAlert variant="danger">{START_FAIL}</InlineAlert> : null}

      {plan.items.length > 0 ? (
        <details className="file-plan-list" open={failedOnly}>
          <summary className="collapsible-header">{`받을 파일 ${formatCount(plan.items.length)}개 보기`}</summary>
          <div className="data-table">
            <div className="data-table-head" aria-hidden="true">
              <span>곡</span>
              <span>판본</span>
              <span>상태</span>
            </div>
            {plan.items.map((item) => (
              <PlanRow key={item.editionId} item={item} />
            ))}
          </div>
        </details>
      ) : null}

      {remaining > 0 ? (
        <div className="crawl-start-actions">
          <button className="btn btn-primary btn-lg" type="button" disabled={starting || receiving} onClick={start}>
            {buttonLabel}
          </button>
        </div>
      ) : null}
    </div>
  );
}
