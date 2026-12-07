package com.test.test.sheetmusic.work.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 곡 등록·수정 요청 (02 §4-8). 검증은 컨트롤러의 {@code @Valid} + 서비스 규칙.
 *
 * <p>문자열 상한은 02 §0-6 표 = 01_ERD 의 컬럼 길이. 넘으면 400 VALIDATION_ERROR 로 막는다
 * (검증이 없으면 DB 컬럼 길이 초과로 500 이 된다).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkSaveDTO {

    @NotNull(message = "작곡가를 선택해 주세요")
    private Long composerId;

    /** 비어 있어도 허용 — 보완 필요가 된다(02 §4-8). */
    @Size(max = 300, message = "300자를 넘을 수 없어요")
    private String titleKo;

    @Size(max = 300, message = "300자를 넘을 수 없어요")
    private String titleOriginal;

    /** 항목 하나하나에 상한이 걸린다 — 위반 시 field 는 {@code catalogNumbers[0]} 형태(02 §0-6). */
    private List<@Size(max = 100, message = "100자를 넘을 수 없어요") String> catalogNumbers;

    /** 항목 하나하나에 상한이 걸린다 — 위반 시 field 는 {@code aliases[0]} 형태(02 §0-6). */
    private List<@Size(max = 200, message = "200자를 넘을 수 없어요") String> aliases;

    private String level;

    @Size(max = 20, message = "20자를 넘을 수 없어요")
    private String compositionYear;

    /** 2026-09-23 — 50 → 300 확장(01_ERD §9-6). 엔티티 컬럼(`work.musical_key`)과 반드시 같은 값이어야 한다. */
    @Size(max = 300, message = "300자를 넘을 수 없어요")
    private String musicalKey;

    @Size(max = 500, message = "500자를 넘을 수 없어요")
    private String movements;

    @Size(max = 500, message = "500자를 넘을 수 없어요")
    private String movementPageGuide;

    /**
     * 곡 설명 (02 §4-8, 2026-11-27 추가). 시드가 103곡을 채우지만 <b>고치는 유일한 경로가 여기</b>다 —
     * 백필은 비어 있을 때만 채우므로 CSV 를 고쳐도 이미 들어간 설명은 바뀌지 않는다(01_ERD §6).
     * 공백·누락은 허용(null 로 저장, 앞뒤 공백 제거). 상한 200 은 {@code work.description} 컬럼 길이와 같다(§0-6).
     */
    @Size(max = 200, message = "200자를 넘을 수 없어요")
    private String description;

    /**
     * 수록곡 안내 (02 §4-8, 2026-09-08 추가). 시드가 채우는 값이지만 수집으로 들어온 곡·오타 수정을 위해
     * 관리자도 편집할 수 있다. 공백·누락은 허용(null 로 저장).
     */
    @Size(max = 500, message = "500자를 넘을 수 없어요")
    private String collectionGuide;

    @Size(max = 500, message = "500자를 넘을 수 없어요")
    private String imslpUrl;

    private boolean hidden;

    /**
     * 악기 구분 (02 §4-8-1, 2026-09-23 신설) — 관리자가 구분을 정하는 유일한 경로. 생략·공백은 허용(PIANO 로 정규화,
     * {@code Section.from} 이 파싱). PUT 은 전체 교체라 이 필드를 빼고 저장하면 PIANO 로 돌아간다(§4-8-1).
     */
    private String section;
}
