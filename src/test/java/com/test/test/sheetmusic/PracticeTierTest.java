package com.test.test.sheetmusic;

import com.test.test.sheetmusic.edition.EditionNature;
import com.test.test.sheetmusic.edition.LicenseCode;
import com.test.test.sheetmusic.edition.PracticeTier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 초보자 연습용 순위 계층 — 순수 판정 함수 (기획 07 §1-3·§4, 설계 02 §5-11-1) — TDD Red.
 *
 * <p>컨트롤러를 거치지 않는 순수 함수라 작은 단위테스트로 덮는다(컨벤션 §6 예외, {@code CopyrightAutoJudgeTest}·
 * {@code KeyboardSoloRuleTest} 와 같은 선례). 계층 경계(2000 / 1850)는 기획 07 미결 11-3 이 "출발값"이라 부른 숫자라
 * <b>경계 양쪽을 모두</b> 못 박는다 — 값을 조정할 때 이 파일이 바뀌는 지점이 곧 영향 범위다.
 *
 * <p>자필 표기 사례 중 {@code Holograph manuscript, 1810 (March 3).} 는 실데이터 원문이다(elise 픽스처).
 * 나머지 표기는 IMSLP 의 관용 표기이며 실데이터 목록 확정 전의 <b>출발 집합</b>이다 — 02 §5-11-3 미결.
 */
class PracticeTierTest {

    private static PracticeTier tier(String publisher, String imageType, Integer year, LicenseCode license,
                                     String editor, String arranger) {
        return PracticeTier.of(publisher, imageType, year, license, editor, arranger);
    }

    // ===== 계층 1 — 현대 조판: 출판 2000년 이상 + CC0 / CC BY / CC BY-SA =====

    @Test
    @DisplayName("2000년 이상 + 재배포 CC 라이선스 셋(CC0·CC BY·CC BY-SA)은 현대 조판이다 — 경계 2000 포함")
    void modern_requires_year_2000_or_later_and_a_redistributable_cc_license() {
        for (LicenseCode cc : new LicenseCode[]{LicenseCode.CC0, LicenseCode.CC_BY, LicenseCode.CC_BY_SA}) {
            assertThat(tier("Typesetter, 2000.", null, 2000, cc, null, null)).as("2000 + " + cc).isEqualTo(PracticeTier.MODERN);
            assertThat(tier("Typesetter, 2024.", null, 2024, cc, "Some Editor", null)).as("2024 + " + cc).isEqualTo(PracticeTier.MODERN);
        }
    }

    @Test
    @DisplayName("1999년은 현대 조판이 아니다 — 경계 바로 아래")
    void year_1999_is_not_modern() {
        assertThat(tier("Typesetter, 1999.", null, 1999, LicenseCode.CC_BY, null, null)).isNotEqualTo(PracticeTier.MODERN);
    }

    @Test
    @DisplayName("PD 는 2000년 이후여도 현대 조판이 아니다 — '현대 조판' 정의에 CC 라이선스가 들어 있다")
    void public_domain_is_never_modern() {
        assertThat(tier("Some Press, 2015.", null, 2015, LicenseCode.PD, null, null)).isEqualTo(PracticeTier.FIRST_PRINT);
    }

    @Test
    @DisplayName("NC 계열·OTHER·표기 없음은 2020년 조판이어도 현대 조판이 아니다 (NC 는 계속 막는다)")
    void non_redistributable_licenses_are_never_modern() {
        for (LicenseCode blocked : new LicenseCode[]{LicenseCode.CC_BY_NC, LicenseCode.CC_BY_NC_SA,
                LicenseCode.CC_BY_NC_ND, LicenseCode.OTHER, null}) {
            assertThat(tier("Typesetter, 2020.", null, 2020, blocked, null, null)).as("2020 + " + blocked)
                    .isNotEqualTo(PracticeTier.MODERN);
        }
    }

    @Test
    @DisplayName("연도를 모르는 CC 판본은 현대 조판이 아니다 — 연도가 계층 경계라 모르면 올리지 않는다")
    void cc_license_without_year_is_not_modern() {
        assertThat(tier("Robert Lavigne", null, null, LicenseCode.CC_BY, null, null)).isEqualTo(PracticeTier.OLD_OR_UNDATED);
    }

    // ===== 계층 2 — 교정 인쇄본: 편집자 표기 있음 + 연도 있음 =====

    @Test
    @DisplayName("편집자 표기가 있고 연도가 있으면 교정 인쇄본이다")
    void editor_present_with_year_is_edited_print() {
        assertThat(tier("Stuttgart: Cotta, 1900.", null, 1900, LicenseCode.PD, "Sigmund Lebert", null))
                .isEqualTo(PracticeTier.EDITED_PRINT);
    }

    @Test
    @DisplayName("편곡자 칸만 차 있어도 편집 작업이 있는 판으로 본다 (자동 판정 규칙 5 의 '편집자·편곡자'와 같은 기준)")
    void arranger_alone_counts_as_editorial_work() {
        assertThat(tier("Paris: Durand, 1908.", null, 1908, LicenseCode.PD, null, "Some Arranger"))
                .isEqualTo(PracticeTier.EDITED_PRINT);
    }

    @Test
    @DisplayName("편집자 표기가 있어도 연도가 없으면 교정 인쇄본이 아니라 옛 판본·연도 불명이다")
    void editor_present_without_year_falls_to_the_last_tier() {
        assertThat(tier("Berlin: Simrock, n.d.", null, null, LicenseCode.PD, "Sigmund Lebert", null))
                .isEqualTo(PracticeTier.OLD_OR_UNDATED);
    }

    @Test
    @DisplayName("First edition 계열은 편집자가 아니다 — 부록 B-1 과 같은 4개 값, 대소문자 무시 전체 일치")
    void first_edition_notation_is_not_an_editor() {
        assertThat(tier("Leipzig: Breitkopf, 1862.", null, 1862, LicenseCode.PD, "First edition", null))
                .isEqualTo(PracticeTier.FIRST_PRINT);
        assertThat(tier("Leipzig: Breitkopf, 1862.", null, 1862, LicenseCode.PD, "FIRST EDITION (REPRINT)", null))
                .isEqualTo(PracticeTier.FIRST_PRINT);
    }

    @Test
    @DisplayName("실존 편집자가 First edition 과 섞인 값은 편집자 있음이다 — 조각 일치로 풀지 않는다")
    void real_editor_mixed_with_first_edition_is_still_an_editor() {
        assertThat(tier("Stuttgart: Cotta, 1867.", null, 1867, LicenseCode.PD, "Ludwig Nohl; First edition", null))
                .isEqualTo(PracticeTier.EDITED_PRINT);
    }

    // ===== 계층 3 — 초판 인쇄본: 편집자 없음 + 1850년 이후 =====

    @Test
    @DisplayName("편집자 없음 + 1850년은 초판 인쇄본, 1849년은 옛 판본 — 경계 1850 포함")
    void first_print_boundary_is_1850() {
        assertThat(tier("Leipzig: Breitkopf, 1850.", null, 1850, LicenseCode.PD, null, null)).isEqualTo(PracticeTier.FIRST_PRINT);
        assertThat(tier("Leipzig: Breitkopf, 1849.", null, 1849, LicenseCode.PD, null, null)).isEqualTo(PracticeTier.OLD_OR_UNDATED);
    }

    // ===== 계층 4 — 옛 판본·연도 불명 =====

    @Test
    @DisplayName("1741년 원판·연도 없는 판은 가장 아래 계층이다")
    void very_old_or_undated_is_the_last_tier() {
        assertThat(tier("Nuremberg: Balthasar Schmid, 1741.", null, 1741, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.OLD_OR_UNDATED);
        assertThat(tier("Berlin: N. Simrock, n.d.", null, null, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.OLD_OR_UNDATED);
    }

    // ===== 자필 원고·필사본 — 순위가 아니라 문턱 밖 =====

    @Test
    @DisplayName("실데이터 원문 Holograph manuscript, 1810 (March 3). 는 자필 원고다")
    void real_holograph_notation_is_manuscript() {
        assertThat(tier("Holograph manuscript, 1810 (March 3).", null, 1810, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.MANUSCRIPT);
    }

    @Test
    @DisplayName("Autograph / Manuscript copy / Copyist / Sketch 표기도 자필·필사본이다 — 대소문자 무시")
    void common_handwritten_notations_are_manuscript() {
        for (String publisher : new String[]{"Autograph manuscript, 1801", "Autograph, 1801", "HOLOGRAPH MANUSCRIPT",
                "Manuscript copy by an unknown copyist", "Copyist's manuscript, ca.1830", "Sketches, 1808"}) {
            assertThat(tier(publisher, null, 1801, LicenseCode.PD, null, null)).as(publisher).isEqualTo(PracticeTier.MANUSCRIPT);
        }
    }

    @Test
    @DisplayName("IMSLP Image Type = Manuscript Scan 은 표기 문구가 달라도 자필 원고다 — 구조화된 신호가 이긴다")
    void image_type_manuscript_scan_is_manuscript_regardless_of_publisher_text() {
        assertThat(tier("Bonn: Beethoven-Haus, 1810.", "Manuscript Scan", 1810, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.MANUSCRIPT);
        assertThat(tier("Bonn: Beethoven-Haus, 1810.", "  manuscript scan ", 1810, LicenseCode.PD, null, null))
                .as("앞뒤 공백·대소문자 무시").isEqualTo(PracticeTier.MANUSCRIPT);
    }

    @Test
    @DisplayName("자필이면 라이선스·연도·편집자가 무엇이든 자필이다 — 현대 조판 조건을 채워도 문턱 밖")
    void manuscript_wins_over_every_other_signal() {
        assertThat(tier("Typesetter, 2024.", "Manuscript Scan", 2024, LicenseCode.CC_BY, "Some Editor", null))
                .isEqualTo(PracticeTier.MANUSCRIPT);
    }

    @Test
    @DisplayName("오탐 방지: 출판사·판 번호가 있는 인쇄 표기는 본문에 autograph/manuscript 가 나와도 자필이 아니다")
    void printed_imprints_that_merely_mention_the_autograph_are_not_manuscript() {
        // City: Publisher 꼴 또는 Plate 번호가 있으면 인쇄본의 출판 표기다 — 문구 탐지는 이런 표기에 적용하지 않는다.
        assertThat(tier("Vienna: Universal Edition, 1921. Plate U.E. 7000. Based on the autograph manuscript.",
                null, 1921, LicenseCode.PD, "Heinrich Schenker", null)).isEqualTo(PracticeTier.EDITED_PRINT);
        assertThat(tier("Bonn: Beethoven-Haus, 1965. Facsimile of the autograph.", "Normal Scan", 1965,
                LicenseCode.PD, null, null)).isEqualTo(PracticeTier.FIRST_PRINT);
        assertThat(tier("Berlin: N. Simrock, n.d.[1869/1880]", "Normal Scan", 1869, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.FIRST_PRINT);
    }

    @Test
    @DisplayName("Image Type 이 Normal Scan / Typeset 이거나 비어 있으면 그것만으로 자필이 되지 않는다")
    void other_image_types_are_not_manuscript() {
        assertThat(tier("Leipzig: Breitkopf, 1862.", "Normal Scan", 1862, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.FIRST_PRINT);
        assertThat(tier("Typesetter, 2015.", "Typeset", 2015, LicenseCode.CC_BY, null, null)).isEqualTo(PracticeTier.MODERN);
        assertThat(tier(null, null, null, null, null, null)).isEqualTo(PracticeTier.OLD_OR_UNDATED);
    }

    // ===== 성격 배지 =====

    @Test
    @DisplayName("성격 3값: 계층 1 → MODERN, 계층 2·3·4 → PRINTED, 자필 → MANUSCRIPT")
    void nature_folds_the_four_tiers_into_three_badges() {
        assertThat(PracticeTier.MODERN.nature()).isEqualTo(EditionNature.MODERN);
        assertThat(PracticeTier.EDITED_PRINT.nature()).isEqualTo(EditionNature.PRINTED);
        assertThat(PracticeTier.FIRST_PRINT.nature()).isEqualTo(EditionNature.PRINTED);
        assertThat(PracticeTier.OLD_OR_UNDATED.nature()).isEqualTo(EditionNature.PRINTED);
        assertThat(PracticeTier.MANUSCRIPT.nature()).isEqualTo(EditionNature.MANUSCRIPT);
    }

    @Test
    @DisplayName("선언 순서가 곧 순위다 — 위 계층이 앞에 선언돼 있다")
    void declaration_order_is_the_rank_order() {
        assertThat(PracticeTier.values()).containsExactly(PracticeTier.MODERN, PracticeTier.EDITED_PRINT,
                PracticeTier.FIRST_PRINT, PracticeTier.OLD_OR_UNDATED, PracticeTier.MANUSCRIPT);
    }

    @Test
    @DisplayName("출판사 자리에 Manuscript 가 들어온 City: Manuscript 꼴은 인쇄 출판 표기가 아니라 필사본이다 (실데이터 9개)")
    void city_colon_manuscript_is_still_manuscript() {
        assertThat(tier("Russia: Manuscript, n.d.(20th century).", null, null, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.MANUSCRIPT);
        assertThat(tier("London: Manuscript, 1916. (March)", null, 1916, LicenseCode.PD, null, null))
                .isEqualTo(PracticeTier.MANUSCRIPT);
    }
}
