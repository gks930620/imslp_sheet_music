package com.test.test.sheetmusic.edition;

/**
 * 판본 성격 — 사용자 화면의 한 단어 배지 (기획 07 §1-4, 02 §2-3 {@code editionNature}).
 *
 * <p><b>계산값이다</b> — DB 컬럼이 아니고 요청 DTO 에도 없다. {@link PracticeTier#nature()} 가 유일한 출처다.
 * 그래서 이 enum 은 영속되지 않고, 상수를 더해도 마이그레이션이 필요 없다(01_ERD §9-5 와 무관).
 */
public enum EditionNature {

    /** 새로 조판한 깨끗한 악보 — 출판 2000년 이상 + CC0/CC BY/CC BY-SA. 화면 문구 "현대 조판". */
    MODERN,

    /** 옛 출판물을 스캔한 악보. 화면 문구 "인쇄본". */
    PRINTED,

    /** 작곡가·필사자가 손으로 쓴 원고. 화면 문구 "자필 원고". */
    MANUSCRIPT
}
