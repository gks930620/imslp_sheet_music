package com.test.test.sheetmusic.edition;

import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 초보자 연습용 순위 계층 (기획 07 §1-3, 02 §13-1·§13-3). <b>순수 함수</b> — 저장소·시계·스프링에 의존하지 않는다
 * ({@code CopyrightAutoJudge}·{@code KeyboardSoloRule} 선례). 선언 순서가 곧 순위다(앞이 위).
 *
 * <p>규칙의 원본은 02 §13 이고 {@code PracticeTierTest} 가 경계를 못 박는다.
 */
public enum PracticeTier {

    /** 현대 조판 — 출판 {@value #MODERN_FROM_YEAR}년 이상 + CC0/CC BY/CC BY-SA. */
    MODERN,

    /** 교정 인쇄본 — 편집자(또는 편곡자) 표기 있음 + 출판 연도 있음. */
    EDITED_PRINT,

    /** 초판 인쇄본 — 편집자 표기 없음 + 출판 {@value #FIRST_PRINT_FROM_YEAR}년 이상. */
    FIRST_PRINT,

    /** 옛 판본·연도 불명 — 위 어디에도 못 든 인쇄본. 더 나은 계층이 후보에 없을 때만 선택된다. */
    OLD_OR_UNDATED,

    /** 자필 원고·필사본 — <b>순위가 아니라 문턱 밖</b>이다(후보가 되지 못한다). 마지막에 선언한 것은 정렬 안전용. */
    MANUSCRIPT;

    public static final int MODERN_FROM_YEAR = 2000;
    public static final int FIRST_PRINT_FROM_YEAR = 1850;

    private static final String MANUSCRIPT_IMAGE_TYPE = "manuscript scan";

    /**
     * {@code EnumSet} 이다 — {@code Set.of(...)} 는 {@code contains(null)} 에서 <b>NPE 를 던진다</b>.
     * 라이선스 표기가 없는 판본({@code license == null}) 이 실데이터에 있어서 그대로 터졌다.
     * {@code EnumSet.contains(null)} 은 규약상 {@code false} 를 돌려준다. 이웃 {@link LicenseCode#REDISTRIBUTABLE} 도
     * 같은 이유로 {@code EnumSet} 이다 — 여기만 {@code Set.of} 를 쓰면 다음 사람이 같은 함정을 복사한다.
     */
    private static final Set<LicenseCode> MODERN_LICENSES =
            EnumSet.of(LicenseCode.CC0, LicenseCode.CC_BY, LicenseCode.CC_BY_SA);

    /** 자필·필사본 표기 문구 (02 §13-3 — 실데이터 조회로 확정할 출발 집합). */
    private static final Pattern MANUSCRIPT_WORDS = Pattern.compile(
            "\\b(holograph\\w*|autograph\\w*|manuscript|copyist\\w*|sketch(es)?)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** 인쇄 출판 표기 꼴 = {@code Plate} 포함 또는 {@code City: Publisher} 시작 — 이런 표기에는 문구 신호를 쓰지 않는다. */
    private static final Pattern PLATE_WORD = Pattern.compile("\\bPlate\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMPRINT_FORM = Pattern.compile("^\\p{L}[\\p{L} .'’&-]{1,40}:\\s*\\S");
    /** 콜론 뒤(출판사 자리)에 자필 단어가 들어온 꼴 — {@code Russia: Manuscript, …} 는 인쇄 출판 표기가 아니라 필사본이다 (02 §13-11). */
    private static final Pattern MANUSCRIPT_AFTER_COLON = Pattern.compile(
            "^[^:]*:\\s*(holograph|autograph|manuscript|copyist|sketch)\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * @param publisher   IMSLP {@code Pub. Info.} 원문({@code null} 가능) — 자필 표기 탐지에 쓴다
     * @param imageType   IMSLP 위키텍스트 {@code Image Type} 원문({@code null} 가능 — 예: {@code "Manuscript Scan"})
     * @param publishYear 출판 연도({@code null} 가능)
     * @param license     정규화된 라이선스 코드({@code null} 가능)
     * @param editor      편집자 표기
     * @param arranger    편곡자 표기
     */
    public static PracticeTier of(String publisher, String imageType, Integer publishYear, LicenseCode license,
                                  String editor, String arranger) {
        if (isManuscript(publisher, imageType)) {
            return MANUSCRIPT;
        }
        // license 가 null 일 수 있다 — Set.of(...) 는 contains(null) 에서 NPE 를 던지므로 먼저 막는다.
        if (publishYear != null && publishYear >= MODERN_FROM_YEAR
                && license != null && MODERN_LICENSES.contains(license)) {
            return MODERN;
        }
        boolean hasEditorialWork = !CopyrightAutoJudge.isEditorClear(editor)
                || !CopyrightAutoJudge.isEditorClear(arranger);
        if (hasEditorialWork) {
            return publishYear != null ? EDITED_PRINT : OLD_OR_UNDATED;
        }
        return publishYear != null && publishYear >= FIRST_PRINT_FROM_YEAR ? FIRST_PRINT : OLD_OR_UNDATED;
    }

    /** 사용자 화면의 성격 배지로 접는다: MODERN → MODERN, MANUSCRIPT → MANUSCRIPT, 나머지 셋 → PRINTED. */
    public EditionNature nature() {
        return switch (this) {
            case MODERN -> EditionNature.MODERN;
            case MANUSCRIPT -> EditionNature.MANUSCRIPT;
            default -> EditionNature.PRINTED;
        };
    }

    private static boolean isManuscript(String publisher, String imageType) {
        if (imageType != null && MANUSCRIPT_IMAGE_TYPE.equalsIgnoreCase(imageType.trim())) {
            return true;
        }
        if (publisher == null || publisher.isBlank()) {
            return false;
        }
        String text = publisher.trim();
        if ((PLATE_WORD.matcher(text).find() || IMPRINT_FORM.matcher(text).find())
                && !MANUSCRIPT_AFTER_COLON.matcher(text).find()) {
            return false;
        }
        return MANUSCRIPT_WORDS.matcher(text).find();
    }
}
