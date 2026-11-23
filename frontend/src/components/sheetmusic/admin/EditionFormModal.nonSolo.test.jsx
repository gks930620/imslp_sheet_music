import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { EditionFormModal } from "./EditionFormModal.jsx";
import { renderWithProviders } from "../../../test/renderWithProviders.jsx";
import { mockFetch, findCall } from "../../../test/apiMock.js";
import { adminEdition } from "../../../test/fixtures.js";
import { expectText } from "../../../test/text.js";

/**
 * 4手(혼자 칠 수 없는 악보) 표시 — 02_API_명세서 §13-4 `EditionSaveDTO.nonSolo` (2026-11-24 senior-dev).
 *
 * <p><b>왕복 가드 — 이 저장소가 세 번째로 겪는 함정이다</b>(collectionGuide·section 과 같다).
 * 서버 계약: 수정(PUT) 본문에 <b>nonSolo 키가 없으면 기존 값을 유지</b>한다. 그런데 반대 방향 사고가 난다 —
 * 폼이 상세 응답의 nonSolo 를 읽어 두지 않고 상태 기본값(false)으로 내보내면, 관리자가 쪽수만 고쳐 저장해도
 * <b>4手 표시가 조용히 꺼지고</b> 4手 곡이 독주 추천으로 공개될 수 있다(§13-5 공개 가드의 전제가 무너진다).
 * 그래서 폼은 <b>값을 항상, boolean 으로</b> 보낸다 — 건드리지 않았다면 응답에서 읽은 값 그대로.
 *
 * <p>`editionNature`·`imslpImageType` 은 <b>읽기 전용 표시</b>다 — 보여 주되 저장 본문에 넣지 않는다.
 *
 * <p>체크박스 라벨 문구는 designer 확정 대기 — 아래 {@code NON_SOLO_LABEL} 정규식 한 곳만 맞춘다.
 */
const NON_SOLO_LABEL = /혼자 칠 수 없/;
const UPDATE = /\/api\/admin\/editions\/301$/;
const CREATE = /\/api\/admin\/works\/21\/editions$/;
const composer = { id: 4, nameKo: "베토벤", nameOriginal: "Beethoven, Ludwig van", deathYear: 1827 };

function renderModal(props = {}) {
  const onSaved = vi.fn();
  renderWithProviders(
    <EditionFormModal mode="edit" workId={21} edition={adminEdition()} composer={composer} onClose={vi.fn()} onSaved={onSaved} {...props} />,
    { auth: "admin" },
  );
  return { onSaved };
}

function mockSave(url = UPDATE, method = "PUT") {
  mockFetch([{ url, method, data: { ...adminEdition(), workStatus: "READY" }, status: method === "POST" ? 201 : 200 }]);
}

describe("EditionFormModal — nonSolo 체크박스", () => {
  it("수정: nonSolo=true 인 판본은 체크 상태로 채워진다", () => {
    mockFetch([]);
    renderModal({ edition: adminEdition({ nonSolo: true }) });
    expect(screen.getByRole("checkbox", { name: NON_SOLO_LABEL })).toBeChecked();
  });

  it("수정: nonSolo=false 인 판본은 해제 상태", () => {
    mockFetch([]);
    renderModal({ edition: adminEdition({ nonSolo: false }) });
    expect(screen.getByRole("checkbox", { name: NON_SOLO_LABEL })).not.toBeChecked();
  });

  it("추가 모드: 기본은 해제", () => {
    mockFetch([]);
    renderModal({ mode: "create", edition: null });
    expect(screen.getByRole("checkbox", { name: NON_SOLO_LABEL })).not.toBeChecked();
  });
});

describe("EditionFormModal — nonSolo 왕복 (키가 없으면 기존 값 유지라서, 폼이 항상 보낸다)", () => {
  it("nonSolo=true 인 판본의 쪽수만 고쳐 저장해도 PUT 본문 nonSolo 는 true 그대로다", async () => {
    const user = userEvent.setup();
    mockSave();
    const { onSaved } = renderModal({ edition: adminEdition({ nonSolo: true }) });
    await user.clear(screen.getByLabelText("쪽수"));
    await user.type(screen.getByLabelText("쪽수"), "13");
    await user.click(screen.getByRole("button", { name: "저장" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());

    expect(findCall(UPDATE).body.pageCount).toBe(13);
    expect(findCall(UPDATE).body).toHaveProperty("nonSolo", true);
  });

  it("nonSolo=false 인 판본을 아무것도 안 건드리고 저장해도 키가 있고 false 다 (null·undefined·키 없음 아님)", async () => {
    const user = userEvent.setup();
    mockSave();
    const { onSaved } = renderModal({ edition: adminEdition({ nonSolo: false }) });
    await user.click(screen.getByRole("button", { name: "저장" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());

    expect(findCall(UPDATE).body).toHaveProperty("nonSolo", false);
  });

  it("체크하면 true, 해제하면 false 로 간다", async () => {
    const user = userEvent.setup();
    mockSave();
    const { onSaved } = renderModal({ edition: adminEdition({ nonSolo: false }) });
    await user.click(screen.getByRole("checkbox", { name: NON_SOLO_LABEL }));
    await user.click(screen.getByRole("button", { name: "저장" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(findCall(UPDATE).body.nonSolo).toBe(true);
  });

  it("켜 둔 표시를 끄면 false 가 간다 (끄는 길이 있다)", async () => {
    const user = userEvent.setup();
    mockSave();
    const { onSaved } = renderModal({ edition: adminEdition({ nonSolo: true }) });
    await user.click(screen.getByRole("checkbox", { name: NON_SOLO_LABEL }));
    await user.click(screen.getByRole("button", { name: "저장" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(findCall(UPDATE).body.nonSolo).toBe(false);
  });

  it("추가(POST) 본문에도 nonSolo 키가 있다 — 미체크면 false", async () => {
    const user = userEvent.setup();
    mockSave(CREATE, "POST");
    const { onSaved } = renderModal({ mode: "create", edition: null });
    await user.click(screen.getByRole("button", { name: "저장" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(findCall(CREATE).body).toHaveProperty("nonSolo", false);
  });
});

describe("EditionFormModal — editionNature · imslpImageType 은 읽기 전용", () => {
  it("계산된 성격과 IMSLP 이미지 종류를 보여 주되, 입력칸은 없다", () => {
    mockFetch([]);
    renderModal({ edition: adminEdition({ editionNature: "MANUSCRIPT", imslpImageType: "Manuscript scan" }) });
    expectText("자필 원고");
    expectText("Manuscript scan");
    expect(screen.queryByDisplayValue("Manuscript scan")).not.toBeInTheDocument();
    expect(screen.queryByDisplayValue("MANUSCRIPT")).not.toBeInTheDocument();
  });

  it("저장 본문에 editionNature·imslpImageType 이 없다 (서버가 무시하더라도 보내지 않는다)", async () => {
    const user = userEvent.setup();
    mockSave();
    const { onSaved } = renderModal({ edition: adminEdition({ editionNature: "MANUSCRIPT", imslpImageType: "Manuscript scan" }) });
    await user.click(screen.getByRole("button", { name: "저장" }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    const body = findCall(UPDATE).body;
    expect(body).not.toHaveProperty("editionNature");
    expect(body).not.toHaveProperty("imslpImageType");
  });

  it("imslpImageType 이 null 이면 그 줄은 없고 'null' 글자도 없다", () => {
    mockFetch([]);
    renderModal({ edition: adminEdition({ imslpImageType: null }) });
    expect(document.body.textContent).not.toContain("null");
  });
});
