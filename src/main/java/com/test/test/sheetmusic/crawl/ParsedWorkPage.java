package com.test.test.sheetmusic.crawl;

import com.test.test.sheetmusic.work.Section;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 작품 페이지 파싱 결과 (00 조사 §1). */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParsedWorkPage {

    /**
     * 건반 독주로 인정하는 악기 (02 §6-11). {@code organ} 은 넣지 않는다 —
     * 페달 성부가 별도 보표라 손만으로 그대로 칠 수 없다.
     */
    private static final Set<String> KEYBOARD_SOLO = Set.of(
            "piano", "pianoforte", "fortepiano", "harpsichord", "clavichord", "cembalo", "keyboard");

    /**
     * 구분별 편성 판정 규칙 (02 §6-11-1, 2026-09-23 일반화). PIANO 는 §6-11 그대로(회귀 없음), VIOLIN 은
     * senior-dev 1단계 제안 — "바이올린 독주 + 바이올린·피아노 반주"만. ORCHESTRA 는 아직 규칙이 없다(1차 범위 밖,
     * §6-2 가 작업 생성 자체를 막는다).
     */
    private static final Map<Section, SectionInstrumentRule> SECTION_RULES = Map.of(
            Section.PIANO, new SectionInstrumentRule(KEYBOARD_SOLO, KEYBOARD_SOLO, KEYBOARD_SOLO),
            Section.VIOLIN, new SectionInstrumentRule(
                    Set.of("violin"), Set.of("violin", "piano", "pianoforte"), Set.of("violin")));

    /**
     * 구분 하나의 편성 판정 규칙 (02 §6-11-1).
     *
     * @param exactCategoryInstruments      카테고리가 {@code For {X}} 와 정확히 일치하면 1단계에서 즉시 통과하는 X 집합
     * @param allowedInstrumentationTokens  {@code Instrumentation} 토큰이 전부 이 집합 안에 있어야 2단계 통과
     * @param requiredAnyTokens             2단계 통과 조건에 더해, 이 집합의 토큰이 최소 하나는 있어야 한다
     */
    private record SectionInstrumentRule(Set<String> exactCategoryInstruments,
                                         Set<String> allowedInstrumentationTokens,
                                         Set<String> requiredAnyTokens) {
    }

    private String canonicalUrl;
    private String titleOriginal;
    private String composerNameOriginal;
    private String composerImslpUrl;
    private List<String> catalogNumbers;
    private List<String> aliases;
    private String musicalKey;
    private String compositionYear;
    private String movements;
    private String instrumentation;
    private List<ParsedEdition> editions;

    public List<String> getCatalogNumbers() {
        return catalogNumbers == null ? new ArrayList<>() : catalogNumbers;
    }

    public List<String> getAliases() {
        return aliases == null ? new ArrayList<>() : aliases;
    }

    public List<ParsedEdition> getEditions() {
        return editions == null ? new ArrayList<>() : editions;
    }

    /**
     * 구분별 편성 판정 (02 §6-11-1, 2026-09-23 일반화). {@link #isPianoSolo(List)} 는 이 메서드에
     * {@link Section#PIANO} 를 위임한 것과 같은 값을 낸다 — PIANO 규칙(§6-11)은 동작이 바뀌지 않는다.
     *
     * <ol>
     *   <li><b>카테고리 정확 일치</b> — {@code For {X}} 와 정확히 같은 카테고리가 하나라도 있으면(X 가 그 구분의
     *       {@code exactCategoryInstruments} 원소) 즉시 통과. 악기가 여럿이면 카테고리 이름 자체가 길어지므로
     *       ({@code For violin, piano}) 정확 일치가 곧 그 악기 하나로 연주하는 곡이라는 신호다.</li>
     *   <li><b>Instrumentation 토큰 일치</b> — 카테고리가 말이 없으면 편성을 본다. 토큰이 하나 이상이고
     *       전부 {@code allowedInstrumentationTokens} 안에 있어야 하며, 그중 최소 하나는 {@code requiredAnyTokens}
     *       에 속해야 한다(반주 악기만 있는 페이지를 걸러낸다).</li>
     * </ol>
     */
    public boolean matchesSection(Section target, List<String> categories) {
        SectionInstrumentRule rule = SECTION_RULES.get(target);
        if (rule == null) {
            return false;
        }
        return hasExactCategoryMatch(categories, rule.exactCategoryInstruments())
                || instrumentationMatches(rule);
    }

    /**
     * 건반 독주 판정 (02 §6-11). {@link #matchesSection(Section, List)} 에 {@link Section#PIANO} 를
     * 위임한 것과 같은 값이다 — 이름은 그대로 두되 판정 대상은 건반악기 전반이다
     * (바흐 건반곡이 harpsichord/keyboard 로 분류돼 숨겨지던 문제).
     */
    public boolean isPianoSolo(List<String> categories) {
        return matchesSection(Section.PIANO, categories);
    }

    /** 1단계 — {@code For_harpsichord} → {@code for harpsichord} 로 눌러 정확 일치를 본다. */
    private boolean hasExactCategoryMatch(List<String> categories, Set<String> instruments) {
        if (categories == null) {
            return false;
        }
        for (String category : categories) {
            if (category == null) {
                continue;
            }
            String normalized = squeeze(category.replace('_', ' '));
            for (String instrument : instruments) {
                if (normalized.equals("for " + instrument)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 2단계 — {@code ,} {@code ;} {@code /} 로 나눈 토큰이 하나 이상이고 전부 허용 집합 안이며, 필수 집합에도 하나는 걸리는가. */
    private boolean instrumentationMatches(SectionInstrumentRule rule) {
        if (instrumentation == null || instrumentation.isBlank()) {
            return false;
        }
        boolean anyToken = false;
        boolean anyRequired = false;
        for (String rawToken : instrumentation.split("[,;/]")) {
            String token = keyboardToken(rawToken);
            if (token.isEmpty()) {
                continue;
            }
            if (!rule.allowedInstrumentationTokens().contains(token)) {
                return false;
            }
            anyToken = true;
            if (rule.requiredAnyTokens().contains(token)) {
                anyRequired = true;
            }
        }
        return anyToken && anyRequired;
    }

    /** 괄호 부분과 {@code or …} 뒤를 떼어낸다: {@code harpsichord (or piano)} → {@code harpsichord}. */
    private String keyboardToken(String rawToken) {
        String token = rawToken.replaceAll("\\([^)]*\\)", " ");
        token = token.replaceAll("(?i)\\bor\\b.*$", " ");
        return squeeze(token);
    }

    /** 소문자 + 앞뒤 공백 제거 + 연속 공백 하나로. */
    private static String squeeze(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
