package com.test.test.sheetmusic.crawl;

import com.test.test.sheetmusic.work.Section;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 워커가 트랜잭션 밖에서 보는 작업 상태 스냅샷 (지연 로딩 없는 값만). */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CrawlJobState {

    private Long id;
    private CrawlJobStatus status;
    private boolean stopRequested;
    private boolean fetchFiles;
    /** 이 작업이 찾는 대상 구분 (01_ERD §9-4, 02 §6-2·§6-10, 2026-09-23 신설). */
    private Section targetSection;
    private Instant pausedUntil;
    private int pauseCount;
    private int consecutiveUnavailable;

    public static CrawlJobState from(CrawlJobEntity job) {
        return CrawlJobState.builder()
                .id(job.getId())
                .status(job.getStatus())
                .stopRequested(job.isStopRequested())
                .fetchFiles(job.isFetchFiles())
                .targetSection(job.getTargetSection())
                .pausedUntil(job.getPausedUntil())
                .pauseCount(job.getPauseCount())
                .consecutiveUnavailable(job.getConsecutiveUnavailable())
                .build();
    }
}
