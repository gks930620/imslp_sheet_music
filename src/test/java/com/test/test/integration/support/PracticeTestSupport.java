package com.test.test.integration.support;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 초보자 연습용 판본 기준(기획 07) 통합테스트의 공통 픽스처.
 *
 * <p>모든 판본은 <b>관리자 API 계약(02 §5-2)</b> 만으로 만든다(SheetMusicFixtureSupport 와 같은 원칙 — SQL 픽스처로
 * 스키마에 결합하지 않는다). 계층을 가르는 값은 {@code publisher}(자필 표기 포함)·{@code publishYear}·{@code editor}·
 * {@code imslpCopyrightText}(→ 라이선스 코드)이고, IMSLP 다운로드 수는 저장 API 에 경로가 없어
 * {@link #setImslpDownloadCount} 로 심는다.
 */
public abstract class PracticeTestSupport extends AdminApiTestSupport {

    protected static final String AUTO_JUDGE_URL = "/api/admin/copyright/auto-judge";

    protected static final String CC_BY = "Creative Commons Attribution 4.0";
    protected static final String CC_BY_SA = "Creative Commons Attribution-ShareAlike 4.0";
    protected static final String CC_BY_NC = "Creative Commons Attribution-NonCommercial 4.0";
    protected static final String PD = "Public Domain";

    // ===== 판본 모양 (계층별) =====

    /** 현대 조판 — 계층 1 (2015년 + CC BY). */
    protected Map<String, Object> modernSpec() {
        return json("publisher", "Typesetter, 2015.", "publishYear", 2015, "editor", null,
                "imslpCopyrightText", CC_BY);
    }

    /** 교정 인쇄본 — 계층 2 (편집자 있음 + 1900). */
    protected Map<String, Object> editedSpec() {
        return json("publisher", "Stuttgart: Cotta, 1900.", "publishYear", 1900, "editor", "Sigmund Lebert",
                "imslpCopyrightText", PD);
    }

    /** 초판 인쇄본 — 계층 3 (편집자 없음 + 1870). */
    protected Map<String, Object> firstPrintSpec() {
        return json("publisher", "Leipzig: Breitkopf und Haertel, 1870.", "publishYear", 1870, "editor", null,
                "imslpCopyrightText", PD);
    }

    /** 자필 원고 — 문턱 밖. 실데이터 원문 표기. */
    protected Map<String, Object> manuscriptSpec() {
        return json("publisher", "Holograph manuscript, 1810 (March 3).", "publishYear", 1810, "editor", null,
                "imslpCopyrightText", PD);
    }

    // ===== 판본 만들기 =====

    /** 샘플 PDF 가 붙은 판본. 기본 판정 FREE(파일 있는 FREE 판본 = 추천 후보). {@code spec} 이 기본 본문을 덮는다. */
    protected long fileEdition(Tokens admin, long workId, Map<String, Object> spec) throws Exception {
        JsonNode upload = uploadSamplePdf(admin);
        Map<String, Object> body = editionBody(upload.path("fileId").asLong(), upload.path("previewFileId").asLong(),
                upload.path("pageCount").asInt(), "FREE", "테스트 판정 근거");
        body.putAll(spec);
        return createEdition(admin, workId, body);
    }

    /** 파일 없는 판본. 기본 판정 UNKNOWN. */
    protected long infoEdition(Tokens admin, long workId, Map<String, Object> spec) throws Exception {
        Map<String, Object> body = editionBody(null, null, null, "UNKNOWN", null);
        body.putAll(spec);
        return createEdition(admin, workId, body);
    }

    /** 파일 있는 판정 UNKNOWN 판본 — "열려면 판정이 필요해요" 시나리오. */
    protected long unjudgedFileEdition(Tokens admin, long workId, Map<String, Object> spec) throws Exception {
        JsonNode upload = uploadSamplePdf(admin);
        Map<String, Object> body = editionBody(upload.path("fileId").asLong(), upload.path("previewFileId").asLong(),
                upload.path("pageCount").asInt(), "UNKNOWN", null);
        body.putAll(spec);
        return createEdition(admin, workId, body);
    }

    protected long newWork(Tokens admin) throws Exception {
        return createWork(admin, createComposer(admin));
    }

    protected long newWork(Tokens admin, long composerId) throws Exception {
        return createWork(admin, composerId);
    }

    /** 자동 판정 + 추천 자동 지정 (§5-11). */
    protected JsonNode autoJudge(Tokens admin) throws Exception {
        return data(adminPost(admin, AUTO_JUDGE_URL, json("dryRun", false, "assignRecommended", true))
                .andExpect(status().isOk()));
    }

    protected long recommendedIdOf(Tokens admin, long workId) throws Exception {
        JsonNode id = getWork(admin, workId).path("recommendedEditionId");
        return id.isNull() ? -1L : id.asLong();
    }
}
