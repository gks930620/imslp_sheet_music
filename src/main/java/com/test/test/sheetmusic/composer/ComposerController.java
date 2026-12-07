package com.test.test.sheetmusic.composer;

import com.test.test.common.dto.ApiResponse;
import com.test.test.sheetmusic.composer.dto.ComposerDetailDTO;
import com.test.test.sheetmusic.composer.dto.ComposerListDTO;
import com.test.test.sheetmusic.work.WorkQueryService;
import com.test.test.sheetmusic.work.dto.ComposerWorksResponseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 공개 작곡가 API (02 §3-5 · §3-7 · §3-8). 셋 모두 악기 구분 {@code section} 을 받는다(02 §0-7, 생략 시 PIANO).
 *
 * <p>{@code GET /api/composers/featured}(§3-6) 는 2026-12-07 폐기됐다 — 쓰는 화면이 0개이고
 * "작곡가 둘러보기" 는 {@code GET /api/composers}(§3-5) 로 이미 산다(중복 창구였다). 공개 표면적은 줄이는 게 기본값이다.
 */
@RestController
@RequestMapping("/api/composers")
@RequiredArgsConstructor
public class ComposerController {

    private final ComposerQueryService composerQueryService;
    private final WorkQueryService workQueryService;

    @GetMapping
    public ResponseEntity<ApiResponse<ComposerListDTO>> list(@RequestParam(required = false) String section) {
        return ResponseEntity.ok(ApiResponse.success(composerQueryService.list(section)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ComposerDetailDTO>> detail(
            @PathVariable Long id,
            @RequestParam(required = false) String section) {
        return ResponseEntity.ok(ApiResponse.success(composerQueryService.detail(id, section)));
    }

    @GetMapping("/{id}/works")
    public ResponseEntity<ApiResponse<ComposerWorksResponseDTO>> works(
            @PathVariable Long id,
            @RequestParam(required = false) String section,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String pages,
            @RequestParam(required = false) Boolean downloadable,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.success(
                workQueryService.composerWorks(id, section, sort, level, pages, downloadable, pageable)));
    }
}
