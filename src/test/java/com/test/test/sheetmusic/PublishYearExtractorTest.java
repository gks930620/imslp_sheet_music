package com.test.test.sheetmusic;

import com.test.test.sheetmusic.crawl.PublishYearExtractor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 출판 연도 파싱 규칙 (01_ERD §9-9, 02_API_명세서 §6-13) — TDD Red.
 *
 * <p>컨트롤러를 거치지 않는 순수 함수라 작은 단위테스트로 덮는다(컨벤션 §6 예외, {@code KeyboardSoloRuleTest} 선례).
 * 통합 경로(작품 페이지 HTML → {@code edition.publishYear})는 {@code CrawlPublishYearIntegrationTest} 가 본다.
 *
 * <p>배경: 옛 규칙은 문자열의 "첫 4자리 숫자"를 연도로 집어, 연도보다 앞에 오는 권·카탈로그 번호
 * ({@code No. 1376}, {@code Vol.1127})를 연도로 읽었다. 틀린 값은 거의 항상 실제보다 작아
 * {@code CopyrightAutoJudge} 규칙 7(출판 + 120년 &lt; 올해)이 1980년 판을 1376년 판으로 읽고 열어 버렸다.
 * 실데이터 6,405판본 중 178개가 비정상 연도였다. 사례는 전부 그 실데이터 원문이다.
 *
 * <p>기준 연도는 2026 으로 고정해 넘긴다 — 시계에 기대지 않는다(컨벤션 §6).
 */
class PublishYearExtractorTest {

    private static final int NOW = 2026;

    // ===== 실데이터 오류 8건 — 번호를 연도로 읽던 것 =====

    @Test
    @DisplayName("No. 1088 은 연도가 아니다 — n.d.[1880] 의 괄호 안 숫자가 연도다")
    void catalog_number_before_bracketed_year() {
        assertThat(year("Braunschweig: H. Litolff, No. 1088, n.d.[1880].")).isEqualTo(1880);
    }

    @Test
    @DisplayName("Vol.1127 은 연도가 아니다 — 뒤의 1897 이 연도다 (Plate 23913 도 아니다)")
    void volume_number_without_space_before_year() {
        assertThat(year("Schirmer's Library of Musical Classics, Vol.1127 New York: G. Schirmer, 1897. Plate 23913."))
                .isEqualTo(1897);
    }

    @Test
    @DisplayName("No. 1376 은 연도가 아니다 — 1980 이 연도다. Plate 뒤 우르텍스트 안내문은 보지 않는다")
    void urtext_edition_reads_1980_not_1376() {
        // 이 사례가 짐노페디 ed 546 — 1980년 판을 1376년 출판으로 읽어 공개 판정한 최악의 예.
        assertThat(year("London: Ernst Eulenburg Ltd., No. 1376, 1980. Plate EE 6695. URTEXT EDITION This is an "
                + "urtext/critical/ scholarly/scientific edition ... Any commentary or critical apparatus, if "
                + "protected by copyright, should not be included in the scan(s) available here.")).isEqualTo(1980);
    }

    @Test
    @DisplayName("n.d. 뒤의 Plate 20336-II 는 연도가 아니다 — 연도 없음(null)")
    void plate_number_after_nd_is_not_a_year_roman_suffix() {
        assertThat(year("Madrid: Unión Musical Española, n.d. Plate 20336-II.")).isNull();
    }

    @Test
    @DisplayName("n.d. 뒤의 Plate 11410 은 연도가 아니다 — 연도 없음(null)")
    void plate_number_after_nd_is_not_a_year() {
        assertThat(year("Berlin: Bote & Bock, n.d. Plate 11410.")).isNull();
    }

    @Test
    @DisplayName("Vol.6 · (LMC 1039) · (pp.3-9) 는 연도가 아니다 — 1915 가 연도다")
    void lmc_and_pages_in_parentheses_are_not_years() {
        assertThat(year("Complete Works for the Piano, Vol.6: Impromptus (LMC 1039) (pp.3-9) "
                + "New York: G. Schirmer, 1915. Plate 25405.")).isEqualTo(1915);
    }

    @Test
    @DisplayName("No. 1407f(글자가 붙은 번호) · Plate 9982 는 연도가 아니다 — 연도 없음(null)")
    void catalog_number_with_letter_suffix_is_not_a_year() {
        assertThat(year("Lepizig: Edition Peters, No. 1407f, n.d. Plate 9982.")).isNull();
    }

    @Test
    @DisplayName("No.1671(공백 없음) 은 연도가 아니다 — 1913 이 연도다 (Plate 17036-33 도 아니다)")
    void catalog_number_without_space_before_year() {
        assertThat(year("Carl Fischer's Theatre Orchestra Edition, No.1671 New York: Carl Fischer, 1913. "
                + "Plate 17036-33.")).isEqualTo(1913);
    }

    // ===== 정상 3건 — 깨뜨리지 않는다 =====

    @Test
    @DisplayName("n.d.(ca.1839) — 괄호 안 추정 연도는 연도다")
    void parenthesized_circa_year_is_a_year() {
        assertThat(year("Leipzig: Breitkopf & Härtel, n.d.(ca.1839). Plate 6088.")).isEqualTo(1839);
    }

    @Test
    @DisplayName("n.d.[1796] — 대괄호 안 연도는 연도다")
    void bracketed_year_is_a_year() {
        assertThat(year("Vienna: Artaria, n.d.[1796]. Plate 614.")).isEqualTo(1796);
    }

    @Test
    @DisplayName("1908 — 맨 연도는 연도다")
    void plain_year_is_a_year() {
        assertThat(year("Paris: Durand & Fils, 1908. Plate D. & F. 7188.")).isEqualTo(1908);
    }

    // ===== 실데이터에서 더 나올 오탐의 모양 =====

    @Test
    @DisplayName("No. 1880 처럼 번호가 그럴듯한 연도 범위여도 번호다 — 1920 이 연도다")
    void catalog_number_that_looks_like_a_valid_year_is_still_a_number() {
        // 타당 범위(1500~올해) 필터만으로는 못 거르는 오탐. 이 모양이 규칙의 핵심이다.
        assertThat(year("Leipzig: C.F. Peters, No. 1880, 1920")).isEqualTo(1920);
    }

    @Test
    @DisplayName("대괄호 안이 범위(1933–70)면 앞의 연도를 쓴다")
    void bracketed_year_range_uses_first_year() {
        assertThat(year("New York: E.F. Kalmus, n.d.[1933–70]. - #419635")).isEqualTo(1933);
    }

    @Test
    @DisplayName("출판사 이름 뒤의 연도(Mutopia Project, 2015.)는 그대로 읽는다")
    void year_after_publisher_name() {
        assertThat(year("Mutopia Project, 2015.")).isEqualTo(2015);
    }

    @Test
    @DisplayName("연도 없이 Plate 뒤에만 숫자가 있으면 null — 못 읽으면 null 이 정답이다")
    void unreadable_year_is_null_not_a_guess() {
        assertThat(year("New York: Albert E. Wier, n.d.  Plate 1918.")).isNull();
    }

    @Test
    @DisplayName("연도 후보가 둘이면(접두어 없는 1950 과 1890) 큰 쪽 — 틀려도 보수적인 방향")
    void ambiguous_candidates_take_the_later_year() {
        // 작게 읽으면 규칙 5·7 을 관대하게 통과시킨다. 크게 읽으면 막힐 뿐이다 → 큰 쪽(02 §6-13 안전 방향).
        assertThat(year("Edition 1950 Leipzig: Peters, 1890.")).isEqualTo(1950);
    }

    @Test
    @DisplayName("괄호 연도와 맨 숫자가 같이 있으면 괄호 연도가 우선한다")
    void bracketed_year_wins_over_plain_numbers() {
        assertThat(year("Vienna: Cappi, No. 879, n.d.[1802].")).isEqualTo(1802);
    }

    // ===== 타당 범위 (시간은 주입한다) =====

    @Test
    @DisplayName("1500 미만은 연도가 아니다 / 1500 은 연도다")
    void lower_bound_is_1500() {
        assertThat(PublishYearExtractor.extract("Venice: Petrucci, 1499.", NOW)).isNull();
        assertThat(PublishYearExtractor.extract("Venice: Petrucci, 1500.", NOW)).isEqualTo(1500);
    }

    @Test
    @DisplayName("올해를 넘는 값은 연도가 아니다 / 올해는 연도다 — 상한은 주입된 currentYear 다")
    void upper_bound_is_the_injected_current_year() {
        assertThat(PublishYearExtractor.extract("New York: Dover, 2026.", 2026)).isEqualTo(2026);
        assertThat(PublishYearExtractor.extract("New York: Dover, 2027.", 2026)).isNull();
        // 같은 문자열도 기준 연도가 바뀌면 결과가 바뀐다 — 상수로 박혀 있지 않다는 증거.
        assertThat(PublishYearExtractor.extract("New York: Dover, 2027.", 2027)).isEqualTo(2027);
        assertThat(PublishYearExtractor.extract("Leipzig: Peters, 2000.", 1999)).isNull();
    }

    @Test
    @DisplayName("범위 밖 숫자만 있으면 null — 억지로 채우지 않는다")
    void out_of_range_numbers_only_is_null() {
        assertThat(year("Leipzig: Peters, 2999.")).isNull();
        assertThat(year("Leipzig: Peters, 1250.")).isNull();
    }

    @Test
    @DisplayName("null · 빈 문자열 · 숫자 없음은 null")
    void blank_or_numberless_is_null() {
        assertThat(year(null)).isNull();
        assertThat(year("")).isNull();
        assertThat(year("   ")).isNull();
        assertThat(year("Leipzig: Breitkopf & Härtel, n.d.")).isNull();
    }

    private static Integer year(String publisher) {
        return PublishYearExtractor.extract(publisher, NOW);
    }
}
