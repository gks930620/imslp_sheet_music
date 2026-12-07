package com.test.test.sheetmusic.work;

import com.test.test.common.dto.ApiResponse;
import com.test.test.jwt.model.CustomUserAccount;
import com.test.test.sheetmusic.common.CurrentUser;
import com.test.test.sheetmusic.work.dto.WorkDetailDTO;
import com.test.test.sheetmusic.work.dto.WorkSearchResponseDTO;
import com.test.test.sheetmusic.work.dto.WorkSummaryDTO;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 공개 곡 API (02 §3-1 ~ §3-3). */
@RestController
@RequestMapping("/api/works")
@RequiredArgsConstructor
public class WorkController {

    private final WorkQueryService workQueryService;

    /**
     * 검색 (02 §3-1).
     *
     * <p><b>검색 기준 {@code in} 은 2026-11-27 철회됐다</b>(기획 04 §0-5·§4-A, 03 §34-3). 통합 검색 하나뿐이라
     * 받을 파라미터도 없지만, 이미 공유된 {@code ?in=TITLE} 링크가 살아 있어야 하므로 <b>400 을 내지 않는다</b> —
     * 선언하지 않은 쿼리 파라미터는 Spring 이 그냥 버리므로 옛 링크가 그대로 통합 결과로 열린다(04 §4-A-5).
     */
    @GetMapping("/search")
    public ResponseEntity<ApiResponse<WorkSearchResponseDTO>> search(
            @RequestParam String q,
            @RequestParam(required = false) String section,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String pages,
            @RequestParam(required = false) Boolean downloadable,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.success(
                workQueryService.search(q, section, level, pages, downloadable, pageable)));
    }

    @GetMapping("/popular")
    public ResponseEntity<ApiResponse<List<WorkSummaryDTO>>> popular(
            @RequestParam(required = false) String section,
            @RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(ApiResponse.success(workQueryService.popular(section, limit)));
    }

    // 최근 본 곡(GET /api/works/recent)은 2026-11-27 폐기됐다 — 02 §3-9, 기획 01 §18-1·§18-2.

    /** 곡 상세는 {@code section} 을 받지 않는다 — 곡이 스스로 구분을 알고 응답에 싣는다(02 §0-7). */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<WorkDetailDTO>> detail(@PathVariable Long id,
                                                             @AuthenticationPrincipal CustomUserAccount account) {
        return ResponseEntity.ok(ApiResponse.success(
                workQueryService.detail(id, CurrentUser.idOrNull(account))));
    }
}
