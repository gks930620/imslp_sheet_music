package com.test.test.sheetmusic.recommendation;

import com.test.test.common.dto.ApiResponse;
import com.test.test.jwt.model.CustomUserAccount;
import com.test.test.sheetmusic.recommendation.dto.ReselectDTOs;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 연습용 기준 재선정 API (02 §13-8·§13-9). 인가는 {@code /api/admin/**} 의 ADMIN 규칙이 한다. */
@RestController
@RequestMapping("/api/admin/reselect")
@RequiredArgsConstructor
public class AdminReselectController {

    private final AdminReselectService adminReselectService;

    @GetMapping("/file-plan")
    public ResponseEntity<ApiResponse<ReselectDTOs.FilePlan>> filePlan() {
        return ResponseEntity.ok(ApiResponse.success(adminReselectService.filePlan()));
    }

    @PostMapping("/fetch-files")
    public ResponseEntity<ApiResponse<ReselectDTOs.FetchFilesResult>> fetchFiles() {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.success(adminReselectService.fetchFiles()));
    }

    @GetMapping("/preview")
    public ResponseEntity<ApiResponse<ReselectDTOs.Preview>> preview() {
        return ResponseEntity.ok(ApiResponse.success(adminReselectService.preview()));
    }

    @PostMapping("/apply")
    public ResponseEntity<ApiResponse<ReselectDTOs.ApplyResult>> apply(
            @Valid @RequestBody ReselectDTOs.ApplyRequest request,
            @AuthenticationPrincipal CustomUserAccount account) {
        return ResponseEntity.ok(ApiResponse.success(adminReselectService.apply(request, account)));
    }

    @PostMapping("/undo")
    public ResponseEntity<ApiResponse<ReselectDTOs.UndoResult>> undo(
            @Valid @RequestBody ReselectDTOs.UndoRequest request) {
        return ResponseEntity.ok(ApiResponse.success(adminReselectService.undo(request)));
    }
}
