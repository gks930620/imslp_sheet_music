package com.test.test.sheetmusic;

import com.test.test.sheetmusic.crawl.ParsedWorkPage;
import com.test.test.sheetmusic.work.Section;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 바이올린 구분 편성 판정 — TDD Red (02_API_명세서 §6-11-1, 2026-09-23 senior-dev, 1단계 제안).
 *
 * <p>컨트롤러를 거치지 않는 순수 판정 함수라 작은 단위테스트로 덮는다(컨벤션 §6 예외, {@code KeyboardSoloRuleTest} 와 같은 성격).
 * 통합 경로(수집 → work.section·hidden 배정)는 {@code CrawlTargetSectionIntegrationTest} 가 본다.
 *
 * <p><b>{@code ParsedWorkPage.matchesSection(Section, List&lt;String&gt;)}</b> 가 이 테스트가 요구하는 신규 계약이다 —
 * 기존 {@code isPianoSolo(categories)} 를 대체하거나 그 위임으로 남겨도 되지만(구현은 backend-dev 재량),
 * {@code matchesSection(Section.PIANO, categories)} 는 {@code isPianoSolo(categories)} 와 <b>같은 값</b>을 내야 한다
 * ({@code KeyboardSoloRuleTest} 가 그 회귀를 계속 지킨다 — 이 파일은 건드리지 않는다).
 *
 * <p>규칙(02 §6-11-1): 카테고리 중 {@code For violin} 과 정확히 일치하면 1단계 통과. 아니면 {@code Instrumentation} 토큰이
 * 전부 {@code {violin, piano, pianoforte}} 안에 있고 그중 최소 하나가 {@code violin} 이어야 2단계 통과.
 */
class ViolinInstrumentRuleTest {

    // ===== 카테고리 신호 (1단계) =====

    @Test
    @DisplayName("단일 'For violin' 카테고리와 정확히 일치하면 바이올린 구분이다")
    void single_violin_category_matches() {
        assertThat(page(null).matchesSection(Section.VIOLIN, List.of("For_violin"))).isTrue();
        assertThat(page(null).matchesSection(Section.VIOLIN, List.of("Testcomposer,_Fake", "For_violin"))).isTrue();
        // 밑줄 없는 표기도 같은 값이다
        assertThat(page(null).matchesSection(Section.VIOLIN, List.of("For violin"))).isTrue();
    }

    @Test
    @DisplayName("악기가 둘 이상인 카테고리(예: 'For violin, piano')는 1단계에서 정확히 일치하지 않는다")
    void multi_instrument_category_is_not_exact_match() {
        // 카테고리만으로는 걸리지 않고, Instrumentation 이 비어 있으면 결국 false 다
        assertThat(page(null).matchesSection(Section.VIOLIN, List.of("For_violin,_piano"))).isFalse();
    }

    // ===== Instrumentation 신호 (2단계) =====

    @Test
    @DisplayName("바이올린 하나만 있으면(카테고리 없이도) 바이올린 구분이다")
    void violin_alone_in_instrumentation_matches() {
        assertThat(page("violin").matchesSection(Section.VIOLIN, null)).isTrue();
        assertThat(page("violin").matchesSection(Section.VIOLIN, List.of())).isTrue();
        assertThat(page("Violin").matchesSection(Section.VIOLIN, List.of())).isTrue();
        assertThat(page("  violin  ").matchesSection(Section.VIOLIN, List.of())).isTrue();
    }

    @Test
    @DisplayName("바이올린 + 피아노(반주)는 바이올린 구분이다 — 표준 바이올린 소나타 편성")
    void violin_with_piano_accompaniment_matches() {
        assertThat(page("violin, piano").matchesSection(Section.VIOLIN, List.of())).isTrue();
        assertThat(page("violin, pianoforte").matchesSection(Section.VIOLIN, List.of())).isTrue();
        // 카테고리가 다악기라 1단계에 안 걸려도 2단계로 통과한다 — violin_piano_sonata 픽스처와 같은 모양
        assertThat(page("violin, piano").matchesSection(Section.VIOLIN, List.of("For_violin,_piano"))).isTrue();
    }

    @Test
    @DisplayName("피아노만 있고 바이올린이 없으면 바이올린 구분이 아니다")
    void piano_alone_does_not_match_violin() {
        assertThat(page("piano").matchesSection(Section.VIOLIN, List.of())).isFalse();
    }

    @Test
    @DisplayName("허용 밖 악기(비올라·첼로·오케스트라)가 섞이면 바이올린 구분이 아니다 — 1단계 제안 범위")
    void other_instruments_disqualify() {
        assertThat(page("violin, viola").matchesSection(Section.VIOLIN, List.of())).isFalse();
        assertThat(page("violin, cello, piano").matchesSection(Section.VIOLIN, List.of())).isFalse();
        assertThat(page("violin, harpsichord").matchesSection(Section.VIOLIN, List.of())).isFalse();
        assertThat(page("orchestra").matchesSection(Section.VIOLIN, List.of("For_orchestra"))).isFalse();
    }

    @Test
    @DisplayName("편성 정보가 아예 없으면 판정하지 않는다")
    void empty_signals_are_not_matched() {
        assertThat(page(null).matchesSection(Section.VIOLIN, null)).isFalse();
        assertThat(page("").matchesSection(Section.VIOLIN, List.of())).isFalse();
        assertThat(page("   ").matchesSection(Section.VIOLIN, List.of())).isFalse();
    }

    // ===== 피아노 구분은 이번 일반화로 동작이 바뀌지 않는다 (대표 케이스 교차 확인) =====

    @Test
    @DisplayName("matchesSection(PIANO, …) 은 기존 isPianoSolo(…) 와 같은 값이다 — 대표 케이스")
    void matchesSection_piano_agrees_with_isPianoSolo() {
        ParsedWorkPage pianoWork = page("piano");
        assertThat(pianoWork.matchesSection(Section.PIANO, List.of("For_piano")))
                .isEqualTo(pianoWork.isPianoSolo(List.of("For_piano")))
                .isTrue();

        ParsedWorkPage violinWork = page("violin, piano");
        assertThat(violinWork.matchesSection(Section.PIANO, List.of("For_violin,_piano")))
                .isEqualTo(violinWork.isPianoSolo(List.of("For_violin,_piano")))
                .isFalse();
    }

    private ParsedWorkPage page(String instrumentation) {
        ParsedWorkPage page = new ParsedWorkPage();
        page.setInstrumentation(instrumentation);
        return page;
    }
}
