import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { ConfirmDialog } from "../../common/ConfirmDialog.jsx";
import { InlineAlert } from "../../common/InlineAlert.jsx";
import { useFocusTrap } from "../../../hooks/useFocusTrap.js";
import { useScrollLock } from "../../../hooks/useScrollLock.js";
import { callApi, uploadEditionFile } from "../../../lib/http.js";
import { NatureBadge } from "../NatureBadge.jsx";
import { formatFileSizeCompact, formatImslpImageType } from "../../../lib/format.js";

const MAX_UPLOAD_BYTES = 100 * 1024 * 1024;
const COPYRIGHT_TERM_YEARS = 70;

const KINDS = [
  { value: "COMPLETE_SCORE", label: "전체 악보" },
  { value: "PARTS", label: "파트보" },
  { value: "ARRANGEMENT", label: "편곡" },
];

const COPYRIGHTS = [
  { value: "FREE", label: "자유 이용 가능" },
  { value: "RESTRICTED", label: "이용 제한" },
  { value: "UNKNOWN", label: "확인 중" },
];

function initialForm(edition) {
  return {
    kind: edition?.kind ?? "COMPLETE_SCORE",
    scope: edition?.scope ?? "COMPLETE",
    movementNumber: edition?.movementNumber == null ? "" : String(edition.movementNumber),
    nonSolo: edition?.nonSolo === true,
    pageCount: edition?.pageCount == null ? "" : String(edition.pageCount),
    publisher: edition?.publisher ?? "",
    publishYear: edition?.publishYear == null ? "" : String(edition.publishYear),
    plateNumber: edition?.plateNumber ?? "",
    editor: edition?.editor ?? "",
    arranger: edition?.arranger ?? "",
    scanner: edition?.scanner ?? "",
    imslpFileUrl: edition?.imslpFileUrl ?? "",
    imslpCopyrightText: edition?.imslpCopyrightText ?? "",
    koreaCopyright: edition?.koreaCopyright ?? "UNKNOWN",
    copyrightNote: edition?.copyrightNote ?? "",
    ccLicenseName: edition?.ccLicenseName ?? "",
    ccAttribution: edition?.ccAttribution ?? "",
  };
}

function initialFile(edition) {
  if (!edition?.pdfFileId) return null;
  return {
    fileId: edition.pdfFileId,
    previewFileId: edition.previewFileId ?? null,
    fileName: edition.imslpOriginalFileName ?? "",
    fileSize: edition.fileSize ?? null,
    pageCount: edition.pageCount ?? null,
    previewUrl: edition.previewUrl ?? null,
  };
}

function numberOrNull(value) {
  const text = String(value ?? "").trim();
  return text === "" ? null : Number(text);
}

/** 제목을 모달 이름으로 가리킨다(`aria-labelledby`) — 같은 말을 `aria-label` 로 두 벌 적지 않는다(06 §B-1-1) */
const TITLE_ID = "edition-form-modal-title";

/**
 * 06_관리자_판본관리.md 화면 B — 판본 추가/수정 모달.
 *
 * 포커스·키보드·닫기는 `06` **§B-1**(열 때 제목에 / Esc 는 `취소` 와 같은 길 / 닫은 뒤 3단 / `✕`),
 * 공통 규칙은 `00` §5-1, 트랩·겹침 계약은 `03` §38-3 · §39.
 *
 * `onFocusFallback`: 연 요소가 사라졌을 때 되돌아갈 자리(§B-1-3 ② `+ 판본 추가`) — **어디인지는 섹션이 안다**.
 */
export function EditionFormModal({
  mode = "create",
  workId,
  edition = null,
  composer = null,
  onClose,
  onSaved,
  onFocusFallback,
}) {
  const [form, setForm] = useState(() => initialForm(edition));
  const [file, setFile] = useState(() => initialFile(edition));
  const [dirty, setDirty] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [uploadError, setUploadError] = useState("");
  const [fieldErrors, setFieldErrors] = useState({});
  const [formError, setFormError] = useState("");
  const [saving, setSaving] = useState(false);
  const [confirmClose, setConfirmClose] = useState(false);
  const fileInputRef = useRef(null);
  const titleRef = useRef(null);
  const openerRef = useRef(null);
  /** 00 §5 — Tab 은 모달 안을 돈다. 컨테이너는 `.modal`(라이트박스와 달리 닫기 버튼이 그 안에 있다) */
  const modalRef = useRef(null);
  useFocusTrap(modalRef);
  /**
   * 00 §5-1 · 06 §B-1-6 — 열려 있는 동안 뒤 화면(곡 편집)은 스크롤되지 않는다.
   * 🚨 **본문이 자체 스크롤이라** 끝에 닿은 뒤 한 번 더 굴리면 뒤 화면이 밀린다(스크롤 체이닝) —
   * 20여 칸 폼에서 닫고 보니 다른 자리에 있는 손해가 라이트박스보다 더 자주 난다(03 §39-4 ①).
   */
  useScrollLock();
  /** 닫는 순간의 최신 폴백을 쓰되 마운트 효과를 다시 돌리지 않는다(돌리면 포커스가 다시 제목으로 튄다) */
  const fallbackRef = useRef(onFocusFallback);
  useEffect(() => {
    fallbackRef.current = onFocusFallback;
  }, [onFocusFallback]);

  /**
   * 열 때 포커스는 **제목**(06 §B-1-1) — 입력이 20여 개라 "첫 칸" 이 진입 경로마다 달라지고,
   * 첫 조작은 PDF 파일 선택이라 열자마자 Space/Enter 가 OS 선택창을 열어서는 안 된다.
   * 닫을 때는 연 요소로, **문서에 아직 붙어 있을 때만**(§B-1-3 ①·§39-2) — 아니면 폴백에 넘긴다.
   */
  useEffect(() => {
    openerRef.current = document.activeElement;
    titleRef.current?.focus();
    const opener = openerRef.current;
    return () => {
      if (opener?.isConnected && typeof opener.focus === "function") opener.focus();
      else fallbackRef.current?.();
    };
  }, []);

  const setField = (name, value) => {
    setDirty(true);
    setForm((prev) => ({ ...prev, [name]: value }));
    setFieldErrors((prev) => ({ ...prev, [name]: undefined }));
  };

  const pickFile = async (picked) => {
    if (!picked) return;
    setUploadError("");
    const isPdf = picked.type === "application/pdf" || picked.name.toLowerCase().endsWith(".pdf");
    if (!isPdf) {
      setUploadError("PDF 파일만 올릴 수 있어요");
      return;
    }
    if (picked.size > MAX_UPLOAD_BYTES) {
      setUploadError(`100MB 이하만 올릴 수 있어요 (현재 ${formatFileSizeCompact(picked.size)})`);
      return;
    }

    setUploading(true);
    setDirty(true);
    try {
      const uploaded = await uploadEditionFile(picked);
      setFile(uploaded);
      if (uploaded?.pageCount) setForm((prev) => ({ ...prev, pageCount: String(uploaded.pageCount) }));
    } catch (error) {
      setUploadError(error?.message ?? "파일을 올리지 못했어요");
    } finally {
      setUploading(false);
    }
  };

  const validate = () => {
    const errors = {};
    if (form.scope === "MOVEMENT" && !numberOrNull(form.movementNumber)) {
      errors.movementNumber = "악장 번호를 입력해 주세요";
    }
    if ((form.koreaCopyright === "FREE" || form.koreaCopyright === "RESTRICTED") && !form.copyrightNote.trim()) {
      errors.copyrightNote = "판정 근거를 적어 주세요";
    }
    return errors;
  };

  const save = async () => {
    const errors = validate();
    setFieldErrors(errors);
    if (Object.keys(errors).length) {
      setFormError("입력을 확인해 주세요");
      return;
    }

    setFormError("");
    setSaving(true);
    const payload = {
      fileId: file?.fileId ?? null,
      previewFileId: file?.previewFileId ?? null,
      kind: form.kind,
      scope: form.scope,
      movementNumber: form.scope === "MOVEMENT" ? numberOrNull(form.movementNumber) : null,
      // 키가 없으면 서버가 기존 값을 유지한다 — 항상 boolean 으로 보낸다(§13-4)
      nonSolo: Boolean(form.nonSolo),
      pageCount: numberOrNull(form.pageCount),
      publisher: form.publisher || null,
      publishYear: numberOrNull(form.publishYear),
      plateNumber: form.plateNumber || null,
      editor: form.editor || null,
      arranger: form.arranger || null,
      scanner: form.scanner || null,
      imslpFileUrl: form.imslpFileUrl || null,
      imslpCopyrightText: form.imslpCopyrightText || null,
      koreaCopyright: form.koreaCopyright,
      copyrightNote: form.copyrightNote || null,
      ccLicenseName: form.ccLicenseName || null,
      ccAttribution: form.ccAttribution || null,
    };

    try {
      const url = mode === "edit" ? `/api/admin/editions/${edition.id}` : `/api/admin/works/${workId}/editions`;
      const result = await callApi(url, {
        method: mode === "edit" ? "PUT" : "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      onSaved?.(result.data);
    } catch (error) {
      if (error?.errorCode === "VALIDATION_ERROR" && error.errors?.length) {
        const next = {};
        error.errors.forEach((item) => {
          next[item.field] = item.message;
        });
        setFieldErrors(next);
        setFormError("입력을 확인해 주세요");
      } else {
        setFormError("저장하지 못했어요. 잠시 후 다시 시도해 주세요");
      }
    } finally {
      setSaving(false);
    }
  };

  /** 닫기 수단 셋(`✕`·`취소`·Esc)이 **한 길**이다 — 06 §B-1-2 표 그대로 */
  const requestClose = useCallback(() => {
    // 저장 중에는 무반응 — 결과를 모르는 채 닫으면 "저장이 됐나" 를 알 길이 없다(실패는 모달 안 InlineAlert).
    if (saving) return;
    if (dirty) setConfirmClose(true);
    else onClose?.();
  }, [saving, dirty, onClose]);

  useEffect(() => {
    const onKeyDown = (event) => {
      if (event.key !== "Escape") return;
      // 🚨 확인창이 떠 있는 동안 **그 Esc 는 확인창의 것**이고 결과는 [계속 작성] 이다(§B-1-2 · 03 §39-1).
      // 세 모달의 Esc 가 모두 `document` 에 달려 있고 등록 순서는 바깥이 먼저라, 여기서 끄지 않으면
      // Esc 한 번에 확인창이 떴다 사라진다. **확인창을 띄운 쪽이 자기 Esc 를 끈다.**
      if (confirmClose) return;
      requestClose();
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [confirmClose, requestClose]);

  const deathYear = composer?.deathYear ?? null;
  const publicDomainYear = deathYear ? deathYear + COPYRIGHT_TERM_YEARS : null;
  const passed = publicDomainYear ? publicDomainYear <= new Date().getFullYear() : false;

  return (
    <div className="modal-overlay">
      <div ref={modalRef} className="modal edition-form-modal" role="dialog" aria-modal="true" aria-labelledby={TITLE_ID}>
        {/* 제목 → `✕` → 본문 순서 그대로 둔다(06 §B-1-4): Tab 순환의 첫 칸이 닫기다. 양수 tabindex 를 쓰지 않는다 */}
        <div className="modal-head">
          <h2 ref={titleRef} id={TITLE_ID} className="modal-title" tabIndex={-1}>
            {mode === "edit" ? "판본 수정" : "판본 추가"}
          </h2>
          <button className="modal-close" type="button" aria-label="닫기" onClick={requestClose}>
            <span className="material-icons" aria-hidden="true">
              close
            </span>
          </button>
        </div>

        <div className="modal-body">
          {formError ? <InlineAlert variant="danger">{formError}</InlineAlert> : null}

          <div className="form-group file-upload-area">
            {file ? (
              <div className="edition-file">
                {file.previewUrl ? (
                  <img className="edition-file-preview" src={file.previewUrl} alt="첫 페이지 미리보기" />
                ) : (
                  <p className="edition-file-no-preview">미리보기 준비 중</p>
                )}
                {file.fileName ? <p className="edition-file-name">{file.fileName}</p> : null}
                <p className="edition-file-size">
                  {`${file.pageCount ?? form.pageCount}쪽 · ${formatFileSizeCompact(file.fileSize)}`}
                </p>
                <button className="btn btn-outline" type="button" onClick={() => fileInputRef.current?.click()}>
                  교체
                </button>
              </div>
            ) : (
              /*
               * 06 §B-2 — 점선 상자 **하나**가 누르는 버튼이다. `label` 이 아니라 진짜 `<button>` 인 이유는
               * 🚨 **이게 아니면 키보드로 올릴 수 없기** 때문이다(§B-2-2 · 03 §40-1a): `label` 도, `hidden` 입력도
               * 포커스를 받지 않아 둘을 묶으면 마우스 전용 업로드가 된다. `div onClick`·`role="button"` 도 쓰지 않는다 —
               * 진짜 버튼이어야 Enter·Space 활성화와 포커스 링이 공짜로 따라온다.
               * 패턴은 아래 `교체` 와 같다(숨은 입력을 `click()`). 보조 줄을 버튼 **안**에 두어 스크린리더가
               * 제약(PDF만·100MB)을 이름으로 함께 읽는다 — 누르기 전에 알아야 하는 정보다(§B-2-1).
               * ⚠️ 끌어다 놓기는 **만들지 않는다**(§40 "하지 않는 것") — 그래서 문구에 `끌어다 놓` 이 한 글자도 없다.
               */
              <button
                className="file-upload-label"
                type="button"
                onClick={() => fileInputRef.current?.click()}
              >
                <span className="material-icons" aria-hidden="true">
                  cloud_upload
                </span>
                <span>PDF 파일을 눌러서 선택</span>
                <span className="form-help">PDF만, 100MB 이하</span>
              </button>
            )}
            {/*
             * 🚨 네이티브 입력은 **`hidden` 속성**으로 감춘다(CSS 아님) — 트랩의 포커스 목록은 속성만 보므로
             * (jsdom 에 레이아웃이 없다, 03 §38-3) CSS 로만 감추면 브라우저 19칸 / 테스트 20칸으로 조용히 어긋난다.
             * `ref.click()` 은 숨은 입력에도 그대로 동작한다(§40-1 · 06 §B-1-5-1).
             */}
            <input
              ref={fileInputRef}
              type="file"
              accept="application/pdf"
              hidden
              onChange={(event) => pickFile(event.target.files?.[0])}
            />
            {uploading ? <p className="form-help">파일을 올리는 중이에요</p> : null}
            {uploadError ? <InlineAlert variant="danger">{uploadError}</InlineAlert> : null}
          </div>

          <fieldset className="form-group">
            <legend className="form-label required">판본 종류</legend>
            {KINDS.map((kind) => (
              <label key={kind.value} className="radio-item">
                <input
                  type="radio"
                  name="kind"
                  value={kind.value}
                  checked={form.kind === kind.value}
                  onChange={() => setField("kind", kind.value)}
                />
                <span>{kind.label}</span>
              </label>
            ))}
          </fieldset>

          <fieldset className="form-group">
            <legend className="form-label required">포함 범위</legend>
            <label className="radio-item">
              <input
                type="radio"
                name="scope"
                value="COMPLETE"
                checked={form.scope === "COMPLETE"}
                onChange={() => setField("scope", "COMPLETE")}
              />
              <span>전곡</span>
            </label>
            <label className="radio-item">
              <input
                type="radio"
                name="scope"
                value="MOVEMENT"
                checked={form.scope === "MOVEMENT"}
                onChange={() => setField("scope", "MOVEMENT")}
              />
              <span>특정 악장</span>
            </label>
            {form.scope === "MOVEMENT" ? (
              <span className="movement-number-field">
                <label className="form-label" htmlFor="movementNumber">
                  악장 번호
                </label>
                <input
                  id="movementNumber"
                  className="form-input"
                  type="number"
                  min="1"
                  value={form.movementNumber}
                  onChange={(event) => setField("movementNumber", event.target.value)}
                />
                {fieldErrors.movementNumber ? <span className="form-error">{fieldErrors.movementNumber}</span> : null}
              </span>
            ) : null}
          </fieldset>

          <div className="form-group">
            <label className="radio-item">
              <input
                type="checkbox"
                checked={form.nonSolo}
                onChange={(event) => setField("nonSolo", event.target.checked)}
              />
              <span>혼자 칠 수 없는 악보예요 (두 사람이 함께 치는 곡)</span>
            </label>
            <span className="form-help">
              피아노 한 대를 두 사람이 나눠 치는 &apos;네 손&apos;(4手·연탄) 악보, 두 대 피아노용, 반주보가 해당해요. 체크하면 이 판본은
              추천으로 지정할 수 없고, 사용자 화면 어디에도 나오지 않아요. 파일은 지워지지 않아요.
            </span>
          </div>

          {mode === "edit" ? (
            <div className="form-group">
              <p className="form-help">
                {"판본 성격 "}
                {edition?.editionNature ? <NatureBadge nature={edition.editionNature} /> : "–"}
              </p>
              <p className="form-help">{`이미지 유형 ${formatImslpImageType(edition?.imslpImageType)}`}</p>
            </div>
          ) : null}

          <div className="form-group">
            <label className="form-label" htmlFor="pageCount">
              쪽수
            </label>
            <input
              id="pageCount"
              className="form-input"
              type="number"
              min="1"
              value={form.pageCount}
              onChange={(event) => setField("pageCount", event.target.value)}
            />
            <span className="form-help">PDF에서 자동으로 채워요. 고칠 수 있어요</span>
          </div>

          <div className="form-group form-row">
            <span className="form-field">
              <label className="form-label" htmlFor="publisher">
                출판사
              </label>
              <input
                id="publisher"
                className="form-input"
                value={form.publisher}
                onChange={(event) => setField("publisher", event.target.value)}
              />
            </span>
            <span className="form-field">
              <label className="form-label" htmlFor="publishYear">
                출판 연도
              </label>
              <input
                id="publishYear"
                className="form-input"
                type="number"
                value={form.publishYear}
                onChange={(event) => setField("publishYear", event.target.value)}
              />
            </span>
          </div>

          <div className="form-group">
            <label className="form-label" htmlFor="plateNumber">
              플레이트 번호
            </label>
            <input
              id="plateNumber"
              className="form-input"
              value={form.plateNumber}
              onChange={(event) => setField("plateNumber", event.target.value)}
            />
          </div>

          <div className="form-group">
            <label className="form-label" htmlFor="editor">
              편집자
            </label>
            <input
              id="editor"
              className="form-input"
              value={form.editor}
              onChange={(event) => setField("editor", event.target.value)}
            />
          </div>

          <div className="form-group">
            <label className="form-label" htmlFor="scanner">
              스캔 제공자
            </label>
            <input
              id="scanner"
              className="form-input"
              value={form.scanner}
              onChange={(event) => setField("scanner", event.target.value)}
            />
          </div>

          <div className="form-group">
            <label className="form-label" htmlFor="imslpFileUrl">
              IMSLP 파일 페이지
            </label>
            <input
              id="imslpFileUrl"
              className="form-input"
              value={form.imslpFileUrl}
              onChange={(event) => setField("imslpFileUrl", event.target.value)}
            />
            {fieldErrors.imslpFileUrl ? <span className="form-error">{fieldErrors.imslpFileUrl}</span> : null}
          </div>

          <div className="form-group">
            <label className="form-label" htmlFor="imslpCopyrightText">
              IMSLP 저작권 표기
            </label>
            <input
              id="imslpCopyrightText"
              className="form-input"
              value={form.imslpCopyrightText}
              onChange={(event) => setField("imslpCopyrightText", event.target.value)}
            />
          </div>

          <fieldset className="form-group copyright-group">
            <legend className="form-label required">한국 기준 저작권 판정</legend>
            {composer ? (
              <p className="copyright-composer">
                {deathYear ? (
                  `작곡가 ${composer.nameKo || composer.nameOriginal} · ${deathYear} 사망 (사후 70년: ${publicDomainYear} ${passed ? "경과" : "— 아직"})`
                ) : (
                  <>
                    {"작곡가 몰년이 없어요 → "}
                    <Link to={`/admin/composers/${composer.id}`}>작곡가 편집</Link>
                  </>
                )}
              </p>
            ) : null}

            {COPYRIGHTS.map((item) => (
              <label key={item.value} className="radio-item">
                <input
                  type="radio"
                  name="koreaCopyright"
                  value={item.value}
                  checked={form.koreaCopyright === item.value}
                  onChange={() => setField("koreaCopyright", item.value)}
                />
                <span>{item.label}</span>
              </label>
            ))}
            <p className="form-help">
              작곡가와 편집자·편곡자 모두 사후 70년이 지나야 자유 이용 가능이에요. 불명확하면 &apos;확인 중&apos;으로
              두세요
            </p>

            <label className="form-label" htmlFor="copyrightNote">
              판정 메모
            </label>
            <textarea
              id="copyrightNote"
              className="form-textarea"
              rows={2}
              placeholder="예: 작곡가 1827 사망, 편집자 1913 사망 → 사후 70년 경과"
              value={form.copyrightNote}
              onChange={(event) => setField("copyrightNote", event.target.value)}
            />
            {fieldErrors.copyrightNote ? <span className="form-error">{fieldErrors.copyrightNote}</span> : null}
          </fieldset>

          <div className="form-group form-row">
            <span className="form-field">
              <label className="form-label" htmlFor="ccLicenseName">
                CC 라이선스
              </label>
              <input
                id="ccLicenseName"
                className="form-input"
                value={form.ccLicenseName}
                onChange={(event) => setField("ccLicenseName", event.target.value)}
              />
            </span>
            <span className="form-field">
              <label className="form-label" htmlFor="ccAttribution">
                저작자
              </label>
              <input
                id="ccAttribution"
                className="form-input"
                value={form.ccAttribution}
                onChange={(event) => setField("ccAttribution", event.target.value)}
              />
            </span>
          </div>
          <p className="form-help">사용자 화면에 &quot;CC BY-SA 4.0 · 편집: ○○○&quot;로 보여요</p>
        </div>

        <div className="modal-actions">
          <button className="btn btn-secondary" type="button" disabled={saving} onClick={requestClose}>
            취소
          </button>
          <button className="btn btn-primary" type="button" disabled={uploading || saving} onClick={save}>
            {saving ? "저장 중…" : "저장"}
          </button>
        </div>
      </div>

      {confirmClose ? (
        <ConfirmDialog
          title="작성 중인 내용이 사라져요"
          cancelLabel="계속 작성"
          confirmLabel="나가기"
          danger
          onCancel={() => setConfirmClose(false)}
          onConfirm={() => {
            setConfirmClose(false);
            onClose?.();
          }}
        />
      ) : null}
    </div>
  );
}
