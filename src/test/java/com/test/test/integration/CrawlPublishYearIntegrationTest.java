package com.test.test.integration;

import com.test.test.sheetmusic.crawl.ImslpWorkPage;
import com.test.test.sheetmusic.crawl.ImslpWorkPageParser;
import com.test.test.sheetmusic.crawl.ParsedEdition;
import com.test.test.sheetmusic.crawl.ParsedWorkPage;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실데이터 사고 — 출판 연도가 권·카탈로그 번호로 읽히던 것 (01_ERD §9-9, 02_API_명세서 §6-13) — TDD Red.
 *
 * <p>규칙 자체의 경계값(범위·시간 주입·모호한 후보)은 {@code PublishYearExtractorTest}(순수 함수)가 덮는다.
 * 여기서는 <b>작품 페이지 HTML 의 {@code Pub. Info.} 칸이 실제로 {@code edition.publishYear} 에 이르는 배선</b>만 본다:
 * <ul>
 *   <li>파서가 {@code PublishYearExtractor} 를 쓰는가 (옛 {@code YEAR} 정규식이 남아 있지 않은가).</li>
 *   <li>{@code plateNumber} 추출이 연도 규칙과 충돌하지 않는가 — 연도를 못 읽어도(null) 판 번호는 그대로 나온다.</li>
 *   <li>{@code publisher} 원문은 한 글자도 바뀌지 않는다(연도 규칙은 원문을 자르거나 고치지 않는다).</li>
 * </ul>
 * 11개 사례는 전부 실데이터 원문이다(오류 8 + 정상 3). 기대값은 {@code null} 이 정답인 것을 포함한다.
 */
class CrawlPublishYearIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ImslpWorkPageParser parser;

    /** 사례 1건 = 파일 1개: fileId → (Pub. Info. 원문, 기대 연도, 기대 판 번호). */
    private record Case(String publisher, Integer expectedYear, String expectedPlate) {
    }

    @Test
    void publish_year_skips_catalog_numbers_and_plate_numbers_for_all_real_cases() {
        Map<String, Case> cases = new LinkedHashMap<>();
        // --- 오류 8건: 옛 규칙의 결과를 괄호에 적는다 ---
        cases.put("900001", new Case("Braunschweig: H. Litolff, No. 1088, n.d.[1880].", 1880, null));           // 1088
        cases.put("900002", new Case("Schirmer's Library of Musical Classics, Vol.1127 New York: G. Schirmer, "
                + "1897. Plate 23913.", 1897, "23913"));                                                         // 1127
        cases.put("900003", new Case("London: Ernst Eulenburg Ltd., No. 1376, 1980. Plate EE 6695. URTEXT EDITION "
                + "This is an urtext/critical/ scholarly/scientific edition ... Any commentary or critical "
                + "apparatus, if protected by copyright, should not be included in the scan(s) available here.",
                1980, null));                                                                                    // 1376
        cases.put("900004", new Case("Madrid: Unión Musical Española, n.d. Plate 20336-II.", null, "20336-II")); // 2033
        cases.put("900005", new Case("Berlin: Bote & Bock, n.d. Plate 11410.", null, "11410"));                  // 1141
        cases.put("900006", new Case("Complete Works for the Piano, Vol.6: Impromptus (LMC 1039) (pp.3-9) "
                + "New York: G. Schirmer, 1915. Plate 25405.", 1915, "25405"));                                  // 1039
        cases.put("900007", new Case("Lepizig: Edition Peters, No. 1407f, n.d. Plate 9982.", null, "9982"));     // 1407
        cases.put("900008", new Case("Carl Fischer's Theatre Orchestra Edition, No.1671 New York: Carl Fischer, "
                + "1913. Plate 17036-33.", 1913, "17036-33"));                                                   // 1671
        // --- 정상 3건: 깨뜨리지 않는다 ---
        cases.put("900009", new Case("Leipzig: Breitkopf & Härtel, n.d.(ca.1839). Plate 6088.", 1839, "6088"));
        cases.put("900010", new Case("Vienna: Artaria, n.d.[1796]. Plate 614.", 1796, "614"));
        cases.put("900011", new Case("Paris: Durand & Fils, 1908. Plate D. & F. 7188.", 1908, "D. & F. 7188"));

        ParsedWorkPage parsed = parser.parse(ImslpWorkPage.builder()
                .canonicalUrl("https://imslp.org/wiki/Test_(Composer)")
                .html(workPageHtml(cases))
                .build());

        assertThat(parsed.getEditions()).hasSameSizeAs(cases.values());
        for (ParsedEdition edition : parsed.getEditions()) {
            Case expected = cases.get(edition.getImslpFileId());
            assertThat(expected).as("파일 %s 는 사례에 있어야 한다", edition.getImslpFileId()).isNotNull();
            String label = edition.getImslpFileId() + " / " + expected.publisher();

            assertThat(edition.getPublishYear()).as("출판 연도 — " + label).isEqualTo(expected.expectedYear());
            // 연도 규칙이 판 번호 추출과 충돌하지 않는다.
            if (!expected.publisher().contains("URTEXT EDITION")) { // 아래 주석 — 기존 PLATE 동작, 이번 범위 밖
                assertThat(edition.getPlateNumber()).as("판 번호 — " + label).isEqualTo(expected.expectedPlate());
            }
            // 원문은 연도 규칙의 영향을 받지 않는다(300자 컬럼 길이로만 잘린다).
            String publisher = expected.publisher();
            assertThat(edition.getPublisher()).as("출판사 원문 — " + label)
                    .isEqualTo(publisher.length() <= 300 ? publisher : publisher.substring(0, 300));
        }
    }

    // 우르텍스트 사례(900003)의 판 번호는 검증하지 않는다: PLATE 정규식(Plate\s+(.+?)\.\s*$)이 안내문 끝 마침표까지
    // 먹어 긴 문장이 판 번호가 되는 기존 동작이 있다 — 이번 결함의 범위가 아니라 02 §6-13 미결로 남겼다.

    // ===== HTML 조립 — 실제 IMSLP 마크업의 필요한 뼈대만 (we_edition_info 표 + 파일 블록) =====

    private static String workPageHtml(Map<String, Case> cases) {
        StringBuilder blocks = new StringBuilder();
        cases.forEach((fileId, c) -> blocks.append(editionBlock(fileId, c.publisher())));
        return "<html><head><title>Test Piece (Composer, Some) - IMSLP</title></head><body>"
                + "<div class=\"jq-ui-tabs\" id=\"tabScore1\"><span class=\"na-marker\" data-name=\"Scores\"></span>"
                + blocks
                + "</div></body></html>";
    }

    private static String editionBlock(String fileId, String publisher) {
        return "<div class=\"we\"><div id=\"IMSLP" + fileId + "\" class=\"we_file_first\">"
                + "<div class=\"we_file_download plainlinks\"><p><b>"
                + "<a rel=\"nofollow\" class=\"external text\" href=\"https://imslp.org/wiki/Special:ImagefromIndex/"
                + fileId + "\"><span title=\"Download this file\">Complete Score</span></a></b><br>"
                + "<span class=\"we_file_info2\"><span class=\"hidden\"><a href=\"/images/a/a1/Test_" + fileId
                + ".pdf\" class=\"internal\" title=\"Test " + fileId + ".pdf\">*</a></span>#" + fileId
                + " - 1.00MB, 10 pp.</span></p></div></div>"
                + "<table class=\"we_edition_info gainlayout\"><tbody><tr><td><table><tbody>"
                + "<tr><th>Pub<span class=\"mh555\">lisher</span><span class=\"ms555\">.</span> Info.</th><td>"
                + escape(publisher) + "</td></tr>"
                + "<tr><th>Copyright</th><td><a href=\"/wiki/IMSLP:Public_Domain\" title=\"IMSLP:Public Domain\">"
                + "Public Domain</a></td></tr>"
                + "</tbody></table></td></tr></tbody></table></div>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
