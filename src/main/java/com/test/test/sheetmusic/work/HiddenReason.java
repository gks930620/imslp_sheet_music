package com.test.test.sheetmusic.work;

/**
 * 곡 숨김 사유 (01_ERD §4). 관리자가 직접 숨기면 NULL.
 *
 * <p>{@code NOT_PIANO_SOLO} 는 리네임하지 않는다(02 §12-2) — 기존 실데이터·회귀 테스트 기대값이 그대로 깨지지 않는다.
 * 구분이 늘어나면 이렇게 상수를 더한다.
 */
public enum HiddenReason {
    NOT_PIANO_SOLO,
    /** 바이올린 대상 수집이 편성 불일치로 자동 숨김 (01_ERD §9-5, 02 §6-10, 2026-09-23 신설). */
    NOT_VIOLIN_ENSEMBLE;

    /**
     * 그 구분을 대상으로 한 수집이 편성 불일치로 숨길 때 붙이는 사유 (02 §6-10). {@code ORCHESTRA} 는 1차 범위 밖이라
     * 작업 생성 자체가 400 으로 막히므로(02 §6-2) 여기 닿을 일이 없다 — 닿으면 호출부가 계약을 어긴 것이다.
     */
    public static HiddenReason forCrawlMismatch(Section targetSection) {
        return switch (targetSection) {
            case PIANO -> NOT_PIANO_SOLO;
            case VIOLIN -> NOT_VIOLIN_ENSEMBLE;
            case ORCHESTRA -> throw new IllegalStateException("ORCHESTRA 대상 수집은 아직 지원하지 않아요 — §6-2 가 이미 막았어야 합니다");
        };
    }
}
