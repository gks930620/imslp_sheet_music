package com.test.test.sheetmusic.edition;

import com.test.test.common.exception.FileUnavailableException;
import com.test.test.file.entity.FileEntity;
import com.test.test.file.repository.FileRepository;
import com.test.test.sheetmusic.edition.repository.EditionRepository;
import com.test.test.sheetmusic.work.WorkEntity;
import java.util.Optional;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 쪽 이미지의 게이트·메타 읽기 (02 §14-1) — <b>DB 작업만</b> 하는 짧은 읽기 트랜잭션.
 *
 * <p>PDF 바이트 읽기·렌더는 여기 들어오지 않는다(컨벤션 §1 — {@link DownloadMetaReader} 와 같은 분리).
 * 게이트 순서: 판본 없음 → PDF 없음 → ADMIN 통과 → 그 외 {@code FREE ∧ ¬hidden ∧ ¬nonSolo}.
 * 게이트에 걸린 것은 이유를 구분하지 않고 모두 빈 값이다(404 — 판정이 안 끝났다는 사실도 알리지 않는다).
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
class EditionPageMetaReader {

    private final EditionRepository editionRepository;
    private final FileRepository fileRepository;

    /** 쪽 렌더에 필요한 메타 — 바이트는 담지 않는다. {@code pageCount} 는 null 일 수 있다. */
    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    static class PageMeta {
        private Long pdfFileId;
        private String storedFileName;
        private Integer pageCount;
    }

    /**
     * @return 열려 있으면 메타, 닫혀 있으면(없음·PDF 없음·게이트) 빈 값
     * @throws FileUnavailableException 판본은 PDF 를 가리키는데 files 행이 없을 때(서버 문제 — 503)
     */
    Optional<PageMeta> read(Long editionId, boolean admin) {
        EditionEntity edition = editionRepository.findById(editionId).orElse(null);
        if (edition == null || edition.getPdfFileId() == null) {
            return Optional.empty();
        }
        if (!admin) {
            WorkEntity work = edition.getWork();
            boolean open = edition.getKoreaCopyright() == KoreaCopyright.FREE
                    && !work.isHidden()
                    && !edition.isNonSolo();
            if (!open) {
                return Optional.empty();
            }
        }
        FileEntity file = fileRepository.findById(edition.getPdfFileId())
                .orElseThrow(() -> new FileUnavailableException("파일을 찾을 수 없어요"));
        return Optional.of(PageMeta.builder()
                .pdfFileId(file.getId())
                .storedFileName(file.getStoredFileName())
                .pageCount(edition.getPageCount())
                .build());
    }
}
