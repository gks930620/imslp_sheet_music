package com.test.test.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.test.test.integration.support.AdminApiTestSupport;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.withinPercentage;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 판본 쪽 이미지 계약 — 02_API_명세서 §14 (2026-11-27 신설, senior-dev. <b>Red</b>).
 *
 * <p>{@code GET /api/editions/{id}/pages/{page}} — 받기 전에 악보를 <b>쪽마다</b> 넘겨 보는 경로.
 * 요청 시 서버가 PDF 의 그 쪽만 JPEG 로 렌더한다(03 §33). 판본 PDF 바이트는 여전히 §3-4 한 문으로만 나가고,
 * 이 경로는 <b>렌더된 이미지</b>만 준다 — 그래도 악보 내용 자체가 나가므로 같은 저작권 게이트
 * (FREE AND 숨김 아님 AND 독주곡, ADMIN 통과)를 건다.
 *
 * <p>샘플 PDF 는 2쪽이다({@code FakeImslpClient.SAMPLE_PDF_PAGE_COUNT}). 컨벤션 §6 대로 컨트롤러 통합테스트만 둔다 —
 * 캐시·동시성 상한은 외부에서 관찰되는 계약(304, 헤더)으로만 검증하고 내부 구조는 건드리지 않는다.
 */
class EditionPageImageApiIntegrationTest extends AdminApiTestSupport {

    private static final String PAGE_URL = "/api/editions/{id}/pages/{page}";
    /** 02 §14-1 — 목표 폭. "상한" 이 아니라 <b>맞추는 값</b>이다(세로로 긴 쪽만 높이 상한에 먼저 걸린다). */
    private static final int TARGET_WIDTH = 1200;
    private static final int MAX_HEIGHT = 2400;

    @PersistenceContext
    private EntityManager em;

    // ===== 정상 =====

    @Test
    @DisplayName("FREE 판본의 1·2쪽: 비로그인 200, image/jpeg, 디코딩되는 이미지, 폭이 정확히 1200px, X-Page-Count 와 ETag")
    void servesEachPageAsJpegToAnonymous() throws Exception {
        long editionId = freeEdition();

        for (int page = 1; page <= 2; page++) {
            byte[] body = mockMvc.perform(get(PAGE_URL, editionId, page))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                    .andExpect(header().string("X-Page-Count", "2"))
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andReturn().getResponse().getContentAsByteArray();

            assertThat(body.length).as("%d쪽 본문".formatted(page)).isGreaterThan(2);
            assertThat(body[0] & 0xff).as("JPEG 매직 FF D8").isEqualTo(0xff);
            assertThat(body[1] & 0xff).isEqualTo(0xd8);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(body));
            assertThat(image).as("디코딩되는 이미지").isNotNull();
            // 샘플 PDF 는 A4(595x842pt). 쪽 크기(pt)는 래스터 해상도가 아니므로 1200px 로 맞춘다(02 §14-1, 03 §33-2a).
            // "1200 이하" 로 느슨하게 두면 595px(= 72dpi 고정, 썸네일과 같은 크기)이 통과해 버린다.
            assertThat(image.getWidth()).as("%d쪽 폭".formatted(page)).isEqualTo(TARGET_WIDTH);
            assertThat(image.getHeight()).as("%d쪽 높이".formatted(page)).isLessThanOrEqualTo(MAX_HEIGHT);
            assertThat(image.getHeight() / (double) image.getWidth())
                    .as("쪽 비율(842/595)을 지킨다").isCloseTo(842.0 / 595.0, withinPercentage(1));
        }
    }

    @Test
    @DisplayName("쪽 이미지는 1쪽 PNG 썸네일보다 2배 이상 크다 — 이 기능의 목적이 '크게 보기' 다")
    void pageImageIsBiggerThanThumbnail() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createFileEdition(admin, workId, "FREE", "테스트 판정 근거");
        setRecommended(admin, workId, editionId);

        String previewUrl = data(mockMvc.perform(get("/api/works/{id}", workId)).andExpect(status().isOk()))
                .path("recommendedEdition").path("previewUrl").asText();
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(
                mockMvc.perform(get(previewUrl)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsByteArray()));
        BufferedImage pageImage = ImageIO.read(new ByteArrayInputStream(
                mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsByteArray()));

        assertThat(pageImage.getWidth())
                .as("쪽 이미지 폭(%d)은 썸네일 폭(%d)의 2배 이상이어야 한다 — 같으면 키워도 뭉개진다"
                        .formatted(pageImage.getWidth(), thumbnail.getWidth()))
                .isGreaterThanOrEqualTo(thumbnail.getWidth() * 2);
    }

    @Test
    @DisplayName("세로로 긴 쪽(200x2000pt)은 높이 2400px 에서 막힌다 — 폭은 1200px 에 못 미치고 비율은 유지")
    void tallPageIsBoundedByHeight() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        JsonNode upload = data(uploadEditionFile(admin, pdfPart("tall.pdf", tallPdfBytes()))
                .andExpect(status().isCreated()));
        long editionId = createEdition(admin, workId, editionBody(
                upload.path("fileId").asLong(), upload.path("previewFileId").asLong(), 1,
                "FREE", "테스트 판정 근거"));

        byte[] body = mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(body));
        assertThat(image.getHeight()).as("높이 상한").isEqualTo(MAX_HEIGHT);
        assertThat(image.getWidth()).as("200/2000 비율 × 2400").isEqualTo(240);
    }

    @Test
    @DisplayName("Cache-Control 은 private + no-cache(매번 게이트 재확인) — public·max-age 로 판정 뒤집힘을 가리지 않는다")
    void cacheControlRevalidatesEveryTime() throws Exception {
        long editionId = freeEdition();

        String cacheControl = mockMvc.perform(get(PAGE_URL, editionId, 1))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.CACHE_CONTROL);

        assertThat(cacheControl).contains("private").contains("no-cache").doesNotContain("public");
    }

    @Test
    @DisplayName("같은 ETag 로 다시 물으면 304 — 렌더 없이 게이트만 통과한다. 쪽마다 ETag 가 다르다")
    void conditionalGetReturns304() throws Exception {
        long editionId = freeEdition();

        String etag1 = mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        String etag2 = mockMvc.perform(get(PAGE_URL, editionId, 2)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(etag1).isNotNull().isNotEqualTo(etag2);

        mockMvc.perform(get(PAGE_URL, editionId, 1).header(HttpHeaders.IF_NONE_MATCH, etag1))
                .andExpect(status().isNotModified());
        mockMvc.perform(get(PAGE_URL, editionId, 1).header(HttpHeaders.IF_NONE_MATCH, etag2))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("USER 로그인 상태에서도 200 — 공개 경로다")
    void servesToLoggedInUser() throws Exception {
        long editionId = freeEdition();
        Tokens user = loginUser();

        mockMvc.perform(get(PAGE_URL, editionId, 1).header(HttpHeaders.AUTHORIZATION, bearer(user.accessToken())))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("쪽 조회는 다운로드 수를 올리지 않는다 — 미리보기는 '받음'이 아니다")
    void viewingDoesNotCountAsDownload() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createFileEdition(admin, workId, "FREE", "테스트 판정 근거");

        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk());
        mockMvc.perform(get(PAGE_URL, editionId, 2)).andExpect(status().isOk());

        JsonNode edition = data(adminGet(admin, "/api/admin/editions/{id}", editionId).andExpect(status().isOk()));
        assertThat(edition.path("downloadCount").asLong()).isZero();
    }

    // ===== 범위 밖 · 형식 =====

    @Test
    @DisplayName("범위 밖 쪽(0, 음수, pageCount+1, 아주 큰 수)은 404 — 본문 없이")
    void outOfRangePagesAre404WithoutBody() throws Exception {
        long editionId = freeEdition();

        for (String page : new String[] {"0", "-1", "3", "9999999999"}) {
            byte[] body = mockMvc.perform(get(PAGE_URL, editionId, page))
                    .andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsByteArray();
            assertThat(body)
                    .as("page=%s 의 404 는 본문이 없다(<img> 가 무는 바이트 엔드포인트, §0-4)".formatted(page))
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("숫자가 아닌 쪽 번호는 400 (기존 §0-2 TYPE_MISMATCH)")
    void nonNumericPageIs400() throws Exception {
        long editionId = freeEdition();

        mockMvc.perform(get(PAGE_URL, editionId, "abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("없는 판본은 404 — 본문 없이")
    void unknownEditionIs404() throws Exception {
        byte[] body = mockMvc.perform(get(PAGE_URL, 999_999_999L, 1))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(body).isEmpty();
    }

    @Test
    @DisplayName("파일 없는(정보만) 판본은 FREE 여도 404")
    void editionWithoutFileIs404() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createEdition(admin, workId, editionBody(null, null, null, "FREE", "테스트 판정 근거"));

        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isNotFound());
    }

    // ===== pageCount =====

    @Test
    @DisplayName("edition.pageCount 가 null 이어도 실제 PDF 쪽수 안이면 200, X-Page-Count 는 실제 쪽수, 그 밖은 404")
    void nullPageCountFallsBackToActualPdf() throws Exception {
        long editionId = freeEdition();
        setPageCount(editionId, null);

        mockMvc.perform(get(PAGE_URL, editionId, 2))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Page-Count", "2"));
        mockMvc.perform(get(PAGE_URL, editionId, 3)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("edition.pageCount 가 PDF 보다 작게 적혀 있으면 그 값이 상한이다 — 화면의 'n/총 쪽' 과 어긋나지 않게")
    void storedPageCountIsTheUpperBound() throws Exception {
        long editionId = freeEdition();
        setPageCount(editionId, 1);

        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk());
        mockMvc.perform(get(PAGE_URL, editionId, 2)).andExpect(status().isNotFound());
    }

    // ===== 저작권·숨김 게이트 (§0-4 와 같은 규칙) =====

    @Test
    @DisplayName("비 FREE(UNKNOWN·RESTRICTED) 판본: 비로그인·USER 는 모든 쪽이 404, ADMIN 만 200")
    void nonFreeEditionsAreClosedExceptToAdmin() throws Exception {
        Tokens admin = loginAdmin();
        Tokens user = loginUser();
        long workId = createWork(admin, createComposer(admin));
        long unknown = createFileEdition(admin, workId, "UNKNOWN", null);
        long restricted = createFileEdition(admin, workId, "RESTRICTED", "테스트 판정 근거");

        for (long editionId : new long[] {unknown, restricted}) {
            for (int page = 1; page <= 2; page++) {
                mockMvc.perform(get(PAGE_URL, editionId, page)).andExpect(status().isNotFound());
                mockMvc.perform(get(PAGE_URL, editionId, page).header(HttpHeaders.AUTHORIZATION, bearer(user.accessToken())))
                        .andExpect(status().isNotFound());
            }
            mockMvc.perform(get(PAGE_URL, editionId, 2).header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("숨긴 곡: 비로그인·USER 404, ADMIN 200, 숨김을 풀면 즉시 200")
    void hiddenWorkIsClosedExceptToAdmin() throws Exception {
        Tokens admin = loginAdmin();
        Tokens user = loginUser();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createFileEdition(admin, workId, "FREE", "테스트 판정 근거");
        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk());

        setWorkHidden(admin, workId, true);

        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isNotFound());
        mockMvc.perform(get(PAGE_URL, editionId, 1).header(HttpHeaders.AUTHORIZATION, bearer(user.accessToken())))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(PAGE_URL, editionId, 1).header(HttpHeaders.AUTHORIZATION, bearer(admin.accessToken())))
                .andExpect(status().isOk());

        setWorkHidden(admin, workId, false);
        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("독주곡이 아닌 판본(nonSolo)은 FREE 여도 404 — 다운로드(§13-4)와 같다")
    void nonSoloEditionIsClosed() throws Exception {
        long editionId = freeEdition();
        em.createQuery("update EditionEntity e set e.nonSolo = true where e.id = :id")
                .setParameter("id", editionId).executeUpdate();
        em.clear();

        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("판정이 FREE 에서 되돌려지면 이미 받은 ETag 로 물어도 304 가 아니라 404 — 캐시 검증이 게이트를 우회하지 않는다")
    void revokedJudgementBeatsConditionalGet() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createFileEdition(admin, workId, "FREE", "테스트 판정 근거");
        String etag = mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);

        adminPut(admin, "/api/admin/editions/{id}/copyright",
                json("koreaCopyright", "UNKNOWN", "copyrightNote", null), editionId)
                .andExpect(status().isOk());

        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isNotFound());
        mockMvc.perform(get(PAGE_URL, editionId, 1).header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotFound());
    }

    // ===== 기존 previewUrl 회귀 =====

    @Test
    @DisplayName("회귀: previewUrl(1쪽 PNG, /uploads)은 그대로 — image/png 200, 그리고 previewUrl 이 있으면 쪽 API 1쪽도 열려 있다")
    void previewUrlUnchangedAndImpliesPageApiIsOpen() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createFileEdition(admin, workId, "FREE", "테스트 판정 근거");
        setRecommended(admin, workId, editionId);

        String previewUrl = data(mockMvc.perform(get("/api/works/{id}", workId)).andExpect(status().isOk()))
                .path("recommendedEdition").path("previewUrl").asText();

        assertThat(previewUrl).startsWith("/uploads/").endsWith(".png");
        mockMvc.perform(get(previewUrl))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"));
        // 화면 규칙: previewUrl != null 이면 쪽 넘기기를 켠다 — 같은 게이트라 1쪽은 반드시 열려 있어야 한다.
        mockMvc.perform(get(PAGE_URL, editionId, 1)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("회귀: 판본 응답(EditionDTO)에 id·pageCount 가 있다 — 화면이 쪽 주소와 총 쪽수를 만드는 재료")
    void editionDtoCarriesIdAndPageCount() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        long editionId = createFileEdition(admin, workId, "FREE", "테스트 판정 근거");
        setRecommended(admin, workId, editionId);

        JsonNode recommended = data(mockMvc.perform(get("/api/works/{id}", workId)).andExpect(status().isOk()))
                .path("recommendedEdition");

        assertThat(recommended.path("id").asLong()).isEqualTo(editionId);
        assertThat(recommended.path("pageCount").asInt()).isEqualTo(2);
    }

    // ===== 픽스처 =====

    /** 샘플 PDF(2쪽)를 가진 FREE 판본 1개. */
    private long freeEdition() throws Exception {
        Tokens admin = loginAdmin();
        long workId = createWork(admin, createComposer(admin));
        return createFileEdition(admin, workId, "FREE", "테스트 판정 근거");
    }

    /** 세로로 극단적으로 긴 1쪽 PDF(200x2000pt) — 높이 상한을 거는 쪽. */
    private byte[] tallPdfBytes() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage(new PDRectangle(200, 2000)));
            document.save(out);
            return out.toByteArray();
        }
    }

    private void setPageCount(long editionId, Integer pageCount) {
        em.createQuery("update EditionEntity e set e.pageCount = :count where e.id = :id")
                .setParameter("count", pageCount)
                .setParameter("id", editionId)
                .executeUpdate();
        em.clear();
    }
}
