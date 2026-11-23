import { RecommendChangePanel } from "./RecommendChangePanel.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch } from "../../../test/apiMock.js";
import { adminEdition, adminEditionRecommended, autoRecommendationLog } from "../../../test/fixtures.js";
import { bodyText, findText } from "../../../test/text.js";

/** 지금 추천이 재선정 되돌림 줄(PRACTICE_TIER_UNDO)이어도 후보 수·순위(null)가 새지 않는다 */
describe("RecommendChangePanel — 지금 추천이 PRACTICE_TIER_UNDO 줄일 때", () => {
  it("'후보 null개 / NaN위' 로 그리지 않는다", async () => {
    mockFetch([{ url: /recommended-edition\/preview/, data: { workId: 21, editionId: 302, warnings: [] } }]);
    renderWithProviders(
      <RecommendChangePanel
        workId={21}
        edition={adminEdition({ id: 302, isRecommended: false })}
        currentEdition={adminEditionRecommended}
        currentReason={autoRecommendationLog({
          auto: { rule: "PRACTICE_TIER_UNDO", imslpDownloadCount: null, candidateCount: null, rank: null },
        })}
        onCancel={vi.fn()}
        onDone={vi.fn()}
      />,
      { route: "/admin/works/21", path: "/admin/works/:id", auth: "admin" },
    );
    await findText("지금 추천");
    expect(bodyText()).not.toMatch(/후보|NaN|null|undefined/);
  });
});
