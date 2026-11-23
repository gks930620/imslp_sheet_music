package com.test.test.sheetmusic.crawl;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IMSLP {@code Publisher Info} 문자열에서 출판 연도를 뽑는 순수 함수 (01_ERD §9-9, 02_API_명세서 §6-13-1).
 *
 * <p>옛 규칙("첫 4자리 숫자")은 권·카탈로그·판 번호를 연도로 읽었다. 규칙 번호는 02 §6-13-1 과 같다.
 */
public final class PublishYearExtractor {

    private static final int MIN_YEAR = 1500;

    /** 규칙 1 — 단어 Plate/Plates 가 처음 나오는 곳부터 끝까지. */
    private static final Pattern PLATE_TAIL = Pattern.compile("\\bPlates?\\b.*$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** 규칙 2 — 번호 접두어 + 선택적 '.' + 선택적 짧은 글자 접두어(EE, U.E.) + 숫자열(-, –, / 연결, 끝 글자 1개). */
    private static final Pattern NUMBER_PREFIX = Pattern.compile(
            "\\b(?:Nos?|Nr|Vols?|Band|Bd|Series?|Serie|Heft|Book|Opp?|LMC|Cat|pp?|Pl)\\b\\.?\\s*"
                    + "(?:(?:[A-Za-z]\\.?){1,4}\\s*)?"
                    + "\\d+(?:[-\\u2013/]\\d+)*[A-Za-z]?",
            Pattern.CASE_INSENSITIVE);

    /** 규칙 3 — '[' 또는 '(' 바로 뒤의 (ca./c./circa 선택) 4자리. */
    private static final Pattern BRACKET_YEAR = Pattern.compile(
            "[\\[(]\\s*(?:(?:ca\\.|c\\.|circa)\\s*)?(?<!\\d)(\\d{4})(?!\\d)", Pattern.CASE_INSENSITIVE);

    /** 규칙 4 — 앞뒤가 숫자가 아닌 독립 4자리. */
    private static final Pattern PLAIN_YEAR = Pattern.compile("(?<!\\d)(\\d{4})(?!\\d)");

    private PublishYearExtractor() {
    }

    /**
     * @param publisher   {@code Publisher Info} 칸 원문(자르지 않은 것). {@code null}/공백이면 {@code null}
     * @param currentYear 기준 연도 — 호출자가 {@code app.timezone} 기준으로 구해 넘긴다(시간 주입 컨벤션)
     * @return 출판 연도, 못 읽으면 {@code null}(= n.d.)
     */
    public static Integer extract(String publisher, int currentYear) {
        // 규칙 7
        if (publisher == null || publisher.isBlank()) {
            return null;
        }
        String text = PLATE_TAIL.matcher(publisher).replaceFirst("");
        text = NUMBER_PREFIX.matcher(text).replaceAll(" ");

        // 규칙 3 — 괄호 후보가 하나라도 있으면 맨 숫자는 보지 않는다.
        boolean bracketFound = BRACKET_YEAR.matcher(text).find();
        Matcher matcher = (bracketFound ? BRACKET_YEAR : PLAIN_YEAR).matcher(text);

        Integer best = null;
        while (matcher.find()) {
            int year = Integer.parseInt(matcher.group(1));
            // 규칙 5 — 범위 밖은 버린다. 규칙 6 — 여럿이면 큰 값.
            if (year >= MIN_YEAR && year <= currentYear && (best == null || year > best)) {
                best = year;
            }
        }
        return best;
    }
}
