package com.test.test.sheetmusic.edition;

import com.test.test.common.security.AdminAuthority;
import com.test.test.sheetmusic.common.PdfPageRenderer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 판본 쪽 이미지 (02 §14, 03 §33) — 요청 시 PDF 의 그 쪽만 JPEG 로 렌더한다.
 *
 * <p>순서가 계약이다: <b>게이트·DB 메타(짧은 읽기 트랜잭션) → 쪽 범위 → ETag(304) → 캐시 → 렌더(트랜잭션 밖)</b>.
 * 게이트와 DB 조회는 ETag·캐시 확인보다 먼저다 — 판정이 뒤집힌 판본이 304 로 새면 안 된다.
 *
 * <p>클래스에 {@code @Transactional} 을 걸지 않는다 — PDF 바이트 읽기·렌더는 외부 I/O 와 CPU 작업이라
 * 트랜잭션 안에서 돌면 DB 커넥션을 붙잡는다(컨벤션 §1). DB 는 {@link EditionPageMetaReader} 가 맡는다.
 * 오류는 본문 없는 상태코드({@link Status})로 돌려주고 컨트롤러가 헤더만 붙인다(02 §14-1, {@code <img onerror>}).
 */
@Service
@Slf4j
public class EditionPageService {

    /** 02 §14-1 — <b>맞추는 폭</b>이다("1200 이하" 가 아니다, 03 §33-2a). 세로로 긴 쪽만 높이 상한에 먼저 걸린다. */
    private static final int TARGET_WIDTH = 1200;
    private static final int MAX_HEIGHT = 2400;
    private static final float JPEG_QUALITY = 0.80f;
    private static final long PERMIT_WAIT_SECONDS = 5;
    private static final long FLIGHT_WAIT_SECONDS = 30;

    /** 컨트롤러가 상태코드로 옮기는 결과 종류. */
    public enum Status { OK, NOT_MODIFIED, NOT_FOUND, BUSY, UNAVAILABLE }

    /** 컨트롤러가 응답을 만드는 데 필요한 것 — {@code OK} 일 때만 {@code body}·{@code pageCount} 가 있다. */
    @Getter
    public static final class PageResult {
        private final Status status;
        private final byte[] body;
        private final int pageCount;
        private final String etag;

        private PageResult(Status status, byte[] body, int pageCount, String etag) {
            this.status = status;
            this.body = body;
            this.pageCount = pageCount;
            this.etag = etag;
        }

        static PageResult of(Status status) {
            return new PageResult(status, null, 0, null);
        }
    }

    private final EditionPageMetaReader metaReader;
    private final RenderedPageCache pageCache;
    private final PdfTempCopyCache tempCopies;
    private final Semaphore renderPermits;
    private final ConcurrentHashMap<String, CompletableFuture<RenderedPageCache.Entry>> inFlight =
            new ConcurrentHashMap<>();

    public EditionPageService(EditionPageMetaReader metaReader, RenderedPageCache pageCache,
                              PdfTempCopyCache tempCopies,
                              @Value("${app.edition.page-render-concurrency:3}") int concurrency) {
        this.metaReader = metaReader;
        this.pageCache = pageCache;
        this.tempCopies = tempCopies;
        this.renderPermits = new Semaphore(Math.max(1, concurrency));
    }

    /**
     * @param page        1부터
     * @param ifNoneMatch 요청의 {@code If-None-Match} 헤더 값(없으면 null)
     */
    public PageResult getPage(Long editionId, long page, String ifNoneMatch) {
        // 1) 게이트·메타 — 캐시·ETag 보다 항상 먼저
        Optional<EditionPageMetaReader.PageMeta> found;
        try {
            found = metaReader.read(editionId, AdminAuthority.isAdmin());
        } catch (RuntimeException e) {
            log.warn("쪽 이미지 메타를 읽지 못했습니다 - editionId: {}", editionId, e);
            return PageResult.of(Status.UNAVAILABLE);
        }
        if (found.isEmpty()) {
            return PageResult.of(Status.NOT_FOUND);
        }
        EditionPageMetaReader.PageMeta meta = found.get();

        // 2) 조기 거절 — PDF 를 열지 않는다
        if (page < 1 || (meta.getPageCount() != null && page > meta.getPageCount())) {
            return PageResult.of(Status.NOT_FOUND);
        }

        // 3) 조건부 요청 — 렌더·바이트 없이 304
        String etag = etagOf(meta.getPdfFileId(), page);
        if (matches(ifNoneMatch, etag)) {
            return PageResult.of(Status.NOT_MODIFIED);
        }

        // 4) 캐시 → 렌더
        String key = RenderedPageCache.key(meta.getPdfFileId(), page);
        try {
            RenderedPageCache.Entry entry = pageCache.get(key);
            if (entry == null) {
                entry = renderOnce(key, meta, (int) page);
            }
            // 실제 PDF 쪽수보다 큰 쪽은 렌더 단계에서 OutOfRange 로 끝난다.
            // pageCount 가 PDF 보다 작게 적힌 경우의 상한은 2) 에서 이미 지켰다.
            return new PageResult(Status.OK, entry.jpeg(), entry.pdfPageCount(), etag);
        } catch (PageOutOfRangeException e) {
            return PageResult.of(Status.NOT_FOUND);
        } catch (RenderBusyException e) {
            return PageResult.of(Status.BUSY);
        } catch (RuntimeException e) {
            log.warn("쪽 렌더에 실패했습니다 - editionId: {}, page: {}", editionId, page, e);
            return PageResult.of(Status.UNAVAILABLE);
        }
    }

    static String etagOf(long pdfFileId, long page) {
        return "\"p" + pdfFileId + "-" + page + "-v1\"";
    }

    private static boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        for (String candidate : ifNoneMatch.split(",")) {
            String value = candidate.trim();
            if (value.startsWith("W/")) {
                value = value.substring(2);
            }
            if (value.equals(etag) || value.equals("*")) {
                return true;
            }
        }
        return false;
    }

    /** 같은 쪽의 동시 렌더를 하나로 합친다(single-flight). */
    private RenderedPageCache.Entry renderOnce(String key, EditionPageMetaReader.PageMeta meta, int page) {
        CompletableFuture<RenderedPageCache.Entry> mine = new CompletableFuture<>();
        CompletableFuture<RenderedPageCache.Entry> running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            return await(running);
        }
        try {
            RenderedPageCache.Entry entry = pageCache.get(key);   // 직전 렌더가 막 끝났을 수 있다
            if (entry == null) {
                entry = renderWithPermit(meta, page);
                pageCache.put(key, entry);
            }
            mine.complete(entry);
            return entry;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(key);
        }
    }

    private static RenderedPageCache.Entry await(CompletableFuture<RenderedPageCache.Entry> running) {
        try {
            return running.get(FLIGHT_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new RenderFailedException(e.getCause());
        } catch (TimeoutException e) {
            throw new RenderBusyException();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RenderFailedException(e);
        }
    }

    /** 동시 렌더 상한 안에서 렌더한다. 5초 안에 자리를 못 얻으면 {@link RenderBusyException}. */
    private RenderedPageCache.Entry renderWithPermit(EditionPageMetaReader.PageMeta meta, int page) {
        boolean acquired;
        try {
            acquired = renderPermits.tryAcquire(PERMIT_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RenderFailedException(e);
        }
        if (!acquired) {
            throw new RenderBusyException();
        }
        try (PdfTempCopyCache.Lease lease = tempCopies.lease(meta.getPdfFileId(), meta.getStoredFileName());
             PDDocument document = PdfPageRenderer.open(lease.path())) {
            int pdfPages = document.getNumberOfPages();
            if (page > pdfPages) {
                throw new PageOutOfRangeException();
            }
            long start = System.nanoTime();
            BufferedImage image = PdfPageRenderer.renderFit(document, page - 1, TARGET_WIDTH, MAX_HEIGHT);
            byte[] jpeg = PdfPageRenderer.toJpeg(image, JPEG_QUALITY);
            log.debug("쪽 렌더 - fileId: {}, page: {}/{}, {}x{}, {}바이트, {}ms", meta.getPdfFileId(), page, pdfPages,
                    image.getWidth(), image.getHeight(), jpeg.length, (System.nanoTime() - start) / 1_000_000);
            return new RenderedPageCache.Entry(jpeg, pdfPages);
        } catch (IOException e) {
            throw new RenderFailedException(e);
        } finally {
            renderPermits.release();
        }
    }

    private static final class PageOutOfRangeException extends RuntimeException {
        PageOutOfRangeException() {
            super(null, null, false, false);
        }
    }

    private static final class RenderBusyException extends RuntimeException {
        RenderBusyException() {
            super(null, null, false, false);
        }
    }

    private static final class RenderFailedException extends RuntimeException {
        RenderFailedException(Throwable cause) {
            super("쪽 렌더 실패", cause);
        }
    }
}
