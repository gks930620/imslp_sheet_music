import { formatEditionNature } from "../../lib/format.js";

const BADGE = {
  MODERN: { className: "nature-badge-modern", title: "새로 조판한 깨끗한 악보예요", icon: null },
  PRINTED: { className: "nature-badge-printed", title: "옛 출판물을 스캔한 악보예요", icon: null },
  MANUSCRIPT: { className: "nature-badge-manuscript", title: "작곡가가 손으로 쓴 원고예요", icon: "history_edu" },
};

/** 00_공통 §3-4-1 판본 성격 배지 — 글자가 뜻이고 색은 보조. 모르는 값·null 은 그리지 않는다 */
export function NatureBadge({ nature }) {
  const label = formatEditionNature(nature);
  if (!label) return null;
  const badge = BADGE[nature];
  return (
    <span className={`nature-badge ${badge.className}`} title={badge.title}>
      {badge.icon ? (
        <span className="material-icons" aria-hidden="true">
          {badge.icon}
        </span>
      ) : null}
      {label}
    </span>
  );
}
