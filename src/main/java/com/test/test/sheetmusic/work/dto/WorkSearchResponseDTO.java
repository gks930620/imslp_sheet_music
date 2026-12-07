package com.test.test.sheetmusic.work.dto;

import com.test.test.common.dto.PageResponse;
import com.test.test.sheetmusic.composer.dto.ComposerCardDTO;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 검색 응답 (02 §3-1). */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkSearchResponseDTO {

    // 2026-11-27 — 검색 기준 in 철회(02 §3-1, 03 §34-3)로 `in`·`totalInAll` 두 필드가 응답에서 빠졌다.
    // 그릴 기준도, 0건의 "전체로 찾기" 출구도 없다(기획 04 §4-A-4).

    private String q;
    private List<ComposerCardDTO> composers;
    private long composerMatchCount;
    private long unfilteredTotal;
    private PageResponse<WorkSummaryDTO> works;
}
