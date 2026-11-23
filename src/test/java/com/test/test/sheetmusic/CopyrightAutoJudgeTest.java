package com.test.test.sheetmusic;

import com.test.test.sheetmusic.edition.CopyrightAutoJudge;
import com.test.test.sheetmusic.edition.EditionKind;
import com.test.test.sheetmusic.edition.LicenseCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 저작권 자동 판정 — {@code editor}/{@code arranger} 의 "First edition" 계열 정규화 (02_저작권_판정_지침 부록 B) — TDD Red.
 *
 * <p>컨트롤러를 거치지 않는 순수 판정 함수라 작은 단위테스트로 덮는다(컨벤션 §6 예외, {@code KeyboardSoloRuleTest} 와 같은 선례).
 * 대기함 표시(§5-8)와 실제 실행(§5-11)이 이 클래스 하나를 공유하므로, 여기서 검증하면 두 화면이 동시에 맞다.
 *
 * <p>기준 연도는 2026(오늘)으로 고정해 부록 B-1-2 의 실측 근거(어린이 차지·어린이 음악·사계)를 그대로 재현한다.
 */
class CopyrightAutoJudgeTest {

    private static final int CURRENT_YEAR = 2026;

    // ===== 부록 B-1: 4개 값은 정확히 일치하면 "편집자 없음"으로 열린다 =====

    @Test
    @DisplayName("\"First edition\" 4개 값 각각은 대소문자 무시 완전 일치로 PD_NO_EDITOR 를 태워 FREE 가 된다")
    void first_edition_family_opens_via_pd_no_editor() {
        // 드뷔시(1918 사망) + 1908년 출판 — 부록 B-1-2 "어린이 차지" 케이스와 같은 모양
        assertFree("First edition", null, 1908, 1918);
        assertFree("FIRST EDITION (REPRINT)", null, 1908, 1918);
        assertFree("first edition (reissue)", null, 1908, 1918);
        assertFree("First Edition (French)", null, 1908, 1918);
        // 앞뒤 공백은 파서가 clean() 으로 이미 정리하지만, 판정 함수도 trim 해 안전하게 대조한다
        assertFree("  First edition  ", null, 1908, 1918);
    }

    @Test
    @DisplayName("arranger 칸에 와도 같은 뜻이라 똑같이 편집자 없음으로 본다")
    void applies_to_arranger_column_too() {
        CopyrightAutoJudge.Verdict verdict = judge(null, "First edition (reprint)", 1908, 1918);
        assertThat(verdict.isFree()).isTrue();
        assertThat(verdict.getRule()).isEqualTo(CopyrightAutoJudge.Rule.PD_NO_EDITOR);
    }

    // ===== 부록 B-1: 부분 일치·사람 이름이 섞인 값은 대상이 아니다 =====

    @Test
    @DisplayName("\"First edition, revised by John Smith\" 처럼 사람 이름이 섞인 값은 편집자 표기 있음으로 계속 막힌다")
    void partial_match_with_a_real_name_stays_blocked() {
        // 출판 1908 + 120 = 2028 >= 2026 → 아직 EDITOR_UNVERIFIABLE (120년도 못 채움)
        CopyrightAutoJudge.Verdict verdict = judge("First edition, revised by John Smith", null, 1908, 1918);
        assertThat(verdict.isFree()).isFalse();
        assertThat(verdict.getSkipReason()).isEqualTo(CopyrightAutoJudge.SkipReason.EDITOR_UNVERIFIABLE);
    }

    @Test
    @DisplayName("실존 인물 편집자(사계 케이스)는 정규화 대상이 아니라 계속 막힌다 — 오분류 방지 핵심 검증")
    void real_editors_are_never_treated_as_no_editorial_work() {
        // 차이콥스키(1893 사망) 사계, 편집자 여러 명(파서가 \"; \" 로 잇는다), 1909년 출판
        // 1893+70=1963<2026(작곡가 통과) 이지만 1909+120=2029>=2026 이라 아직 못 연다 — 의도된 결과(부록 B-2 검증 대조)
        CopyrightAutoJudge.Verdict verdict = judge("Louis Oesterle; Anatoly Drozdov; Viktor Hruby", null, 1909, 1893);
        assertThat(verdict.isFree()).isFalse();
        assertThat(verdict.getSkipReason()).isEqualTo(CopyrightAutoJudge.SkipReason.EDITOR_UNVERIFIABLE);
    }

    @Test
    @DisplayName("\"; \" 로 이어진 조각 중 하나만 First edition 과 일치해도 열지 않는다 — 전체 문자열 단위로만 대조한다")
    void one_matching_segment_among_several_does_not_open_it() {
        // 실제 IMSLP 마크업(elise.html, IMSLP103834): "Ludwig Nohl (1831–1885)<br>First edition"
        // 파서가 생몰년을 지우고 "; " 로 이으면 "Ludwig Nohl; First edition" — 실존 편집자가 있으므로 열면 안 된다.
        //
        // 출판연도를 1930으로 골라 규칙 5(편집자 없음)와 규칙 7(출판+120)의 결과가 갈리게 한다:
        // 1930+70=2000<2026 이므로 "조각 일치"로 잘못 편집자 없음 취급하면 규칙 5로 즉시 FREE 가 돼버린다.
        // 반대로 전체 문자열 대조(의도된 동작)면 편집자 있음으로 남아 규칙 7: 1930+120=2050>=2026 → 아직 못 연다.
        CopyrightAutoJudge.Verdict verdict = judge("Ludwig Nohl; First edition", null, 1930, 1827);
        assertThat(verdict.isFree()).isFalse();
        assertThat(verdict.getSkipReason()).isEqualTo(CopyrightAutoJudge.SkipReason.EDITOR_UNVERIFIABLE);

        // 순서가 바뀌어도(판 표기가 앞) 마찬가지다
        CopyrightAutoJudge.Verdict reversed = judge("First edition; Ludwig Nohl", null, 1930, 1827);
        assertThat(reversed.isFree()).isFalse();
        assertThat(reversed.getSkipReason()).isEqualTo(CopyrightAutoJudge.SkipReason.EDITOR_UNVERIFIABLE);
    }

    // ===== 부록 B-1-1: 목록에서 뺀 값들은 계속 막힌다 =====

    @Test
    @DisplayName("Reprint 단독·Urtext·Critical edition·Unknown·Composer Nth edition 은 목록에 없어 계속 막힌다")
    void values_excluded_from_the_list_stay_blocked() {
        assertBlocked("Reprint", 1908, 1918);
        assertBlocked("Urtext", 1908, 1918);
        assertBlocked("Critical edition", 1908, 1918);
        assertBlocked("Unknown", 1908, 1918);
        assertBlocked("Composer 5th edition", 1908, 1918);
        assertBlocked("\"Nouvelle edition\"", 1908, 1918);
    }

    // ===== ARRANGEMENT 는 여전히 예외 — 정규화와 무관하게 규칙 5 를 타지 않는다 =====

    @Test
    @DisplayName("편곡(ARRANGEMENT) 판본은 editor 가 First edition 이어도 규칙 5(PD_NO_EDITOR) 를 타지 않는다 — 기존 규칙 불변")
    void arrangement_kind_never_uses_rule_five_even_with_normalized_editor() {
        // 1908+120=2028>=2026 이라 규칙 7 도 아직 못 열어 EDITOR_UNVERIFIABLE 로 남아야 한다(회귀 확인)
        CopyrightAutoJudge.Verdict verdict = CopyrightAutoJudge.judge(LicenseCode.PD, 1918, "First edition", null,
                EditionKind.ARRANGEMENT, 1908, CURRENT_YEAR);
        assertThat(verdict.isFree()).isFalse();
        assertThat(verdict.getSkipReason()).isEqualTo(CopyrightAutoJudge.SkipReason.EDITOR_UNVERIFIABLE);
    }

    // ===== 부록 B-1-2 실측 검증 — 실제로 열려야 하는 두 곡 =====

    @Test
    @DisplayName("어린이 차지(드뷔시, work 32) — editor=First edition, 1908년 출판 → 재판정 후 FREE")
    void debussy_childrens_corner_becomes_free() {
        assertFree("First edition", null, 1908, 1918);
    }

    @Test
    @DisplayName("어린이 음악(프로코피예프, work 112) — editor=First edition, 1935년 출판 → 재판정 후 FREE")
    void prokofiev_childrens_music_becomes_free() {
        // 1953+70=2023<2026(작곡가 통과), 편집자 없음 취급이면 1935+70=2005<2026 → FREE
        assertFree("First edition", null, 1935, 1953);
    }

    // ===== 도우미 =====

    private static CopyrightAutoJudge.Verdict judge(String editor, String arranger, int publishYear,
                                                     int composerDeathYear) {
        return CopyrightAutoJudge.judge(LicenseCode.PD, composerDeathYear, editor, arranger,
                EditionKind.COMPLETE_SCORE, publishYear, CURRENT_YEAR);
    }

    private static void assertFree(String editor, String arranger, int publishYear, int composerDeathYear) {
        CopyrightAutoJudge.Verdict verdict = judge(editor, arranger, publishYear, composerDeathYear);
        assertThat(verdict.isFree())
                .as("editor=%s, arranger=%s 는 FREE 여야 한다", editor, arranger)
                .isTrue();
        assertThat(verdict.getRule()).isEqualTo(CopyrightAutoJudge.Rule.PD_NO_EDITOR);
    }

    private static void assertBlocked(String editor, int publishYear, int composerDeathYear) {
        CopyrightAutoJudge.Verdict verdict = judge(editor, null, publishYear, composerDeathYear);
        assertThat(verdict.isFree())
                .as("editor=%s 는 목록에 없어 계속 막혀야 한다", editor)
                .isFalse();
        assertThat(verdict.getSkipReason()).isEqualTo(CopyrightAutoJudge.SkipReason.EDITOR_UNVERIFIABLE);
    }
}
