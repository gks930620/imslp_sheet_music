package com.test.test.sheetmusic.recommendation.dto;

import com.test.test.sheetmusic.edition.EditionNature;
import com.test.test.sheetmusic.edition.FileFetchStatus;
import com.test.test.sheetmusic.edition.LicenseCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 연습용 기준 재선정 DTO (02 §13-8·§13-9). */
public final class ReselectDTOs {

    private ReselectDTOs() {
    }

    // ===== 파일 계획 · 파일 받기 =====

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FilePlan {
        private int workCount;
        private int fileCount;
        private int estimatedSeconds;
        private int inProgress;
        private int failed;
        private List<FilePlanItem> items;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FilePlanItem {
        private Long workId;
        private String titleKo;
        private Long editionId;
        private String imslpFileId;
        private EditionNature editionNature;
        private Integer publishYear;
        private LicenseCode licenseCode;
        private FileFetchStatus fileFetchStatus;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FetchFilesResult {
        private int queued;
        private int alreadyInProgress;
    }

    // ===== 미리보기 =====

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Preview {
        private int changeCount;
        private int autoCount;
        private int noRecordCount;
        private int excludedHumanCount;
        private int needsJudgmentCount;
        private List<PreviewItem> items;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PreviewItem {
        private Long workId;
        private String titleKo;
        /** REPLACE | CLEAR */
        private String action;
        /** AUTO | NO_RECORD (HUMAN 은 목록에 나오지 않는다) */
        private String group;
        private boolean defaultChecked;
        private boolean reviewed;
        private boolean hasDownloadHistory;
        private EditionBrief current;
        private EditionBrief next;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EditionBrief {
        private Long editionId;
        private EditionNature editionNature;
        private Integer publishYear;
        private String publisher;
        private String editor;
        private Integer imslpDownloadCount;
    }

    // ===== 실행 · 되돌리기 =====

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ApplyRequest {
        @NotEmpty(message = "재선정할 곡을 골라 주세요")
        @Size(max = 500, message = "한 번에 500곡까지 처리할 수 있어요")
        private List<@NotNull(message = "곡 번호가 비어 있어요") Long> workIds;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ApplyResult {
        private String batchId;
        private int changed;
        private List<Skipped> skipped;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Skipped {
        private Long workId;
        /** HUMAN_CHOSEN | NO_CHANGE | NOT_ELIGIBLE */
        private String reason;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UndoRequest {
        @NotBlank(message = "되돌릴 실행 번호가 필요해요")
        @Size(max = 36, message = "36자를 넘을 수 없어요")
        private String batchId;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UndoResult {
        private int reverted;
        private int skippedChangedByHuman;
        private int skippedUnavailable;
    }
}
