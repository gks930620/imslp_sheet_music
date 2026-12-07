package com.test.test.sheetmusic.edition;

import com.test.test.file.strategy.FileStorageStrategy;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 판본 PDF 를 <b>파일 경로로</b> 빌려 주는 곳 (03 §33-3 ①②).
 *
 * <ul>
 *   <li>로컬 저장소 — {@code Resource.getFile()} 의 원본 경로를 그대로 빌려 준다. 복사가 없다.</li>
 *   <li>버킷 — S3 는 PDFBox 가 임의 접근할 수 없으므로 임시 파일로 받아 둔다. 같은 PDF 의 다음 쪽은 복사본에서 연다.
 *       복사본은 작은 LRU(최대 4개·합계 400MB, 마지막 사용 10분 뒤 삭제)로만 잡는다.</li>
 * </ul>
 * 쓰는 중인 복사본은 지우지 않는다(사용 수 계수) — 끝나는 순간에 지운다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class PdfTempCopyCache {

    private static final int MAX_FILES = 4;
    private static final long MAX_BYTES = 400L * 1024 * 1024;
    private static final long IDLE_MILLIS = 10L * 60 * 1000;

    private final FileStorageStrategy fileStorageStrategy;

    private final Map<Long, Copy> copies = new LinkedHashMap<>(8, 0.75f, true);
    private final ConcurrentHashMap<Long, Object> copyLocks = new ConcurrentHashMap<>();

    private static final class Copy {
        private final Path path;
        private final long size;
        private int inUse;
        private long lastUsed = System.currentTimeMillis();
        private boolean evicted;

        private Copy(Path path, long size) {
            this.path = path;
            this.size = size;
        }
    }

    /** 빌린 PDF 경로. {@link #close()} 로 돌려준다. */
    static final class Lease implements AutoCloseable {
        private final Path path;
        private final Runnable release;

        private Lease(Path path, Runnable release) {
            this.path = path;
            this.release = release;
        }

        Path path() {
            return path;
        }

        @Override
        public void close() {
            release.run();
        }
    }

    /** 읽지 못하면 {@link IOException}. */
    Lease lease(long pdfFileId, String storedFileName) throws IOException {
        Lease hit = leaseExisting(pdfFileId);
        if (hit != null) {
            return hit;
        }
        Resource resource = fileStorageStrategy.loadAsResource(storedFileName);
        if (resource == null || !resource.exists() || !resource.isReadable()) {
            throw new IOException("PDF 를 읽을 수 없어요 - fileId " + pdfFileId);
        }
        Path local = localFileOf(resource);
        if (local != null) {
            return new Lease(local, () -> { });
        }
        // 버킷 — 같은 PDF 의 동시 복사를 한 번으로 합친다
        synchronized (copyLocks.computeIfAbsent(pdfFileId, id -> new Object())) {
            hit = leaseExisting(pdfFileId);
            if (hit != null) {
                closeQuietly(resource);
                return hit;
            }
            Path temp = Files.createTempFile("edition-page-src-", ".pdf");
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                Copy copy = new Copy(temp, Files.size(temp));
                copy.inUse = 1;
                synchronized (this) {
                    copies.put(pdfFileId, copy);
                    evictOverflow(copy);
                }
                return leaseOf(copy);
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(temp);
                throw e;
            }
        }
    }

    private static Path localFileOf(Resource resource) {
        try {
            return resource.getFile().toPath();
        } catch (IOException | UnsupportedOperationException e) {
            return null;   // 파일이 아닌 리소스(버킷 스트림)
        }
    }

    private static void closeQuietly(Resource resource) {
        try (InputStream ignored = resource.getInputStream()) {
            // 열린 S3 스트림을 닫는다
        } catch (IOException | RuntimeException ignored) {
            // 무시
        }
    }

    private synchronized Lease leaseExisting(long pdfFileId) {
        Copy copy = copies.get(pdfFileId);
        if (copy == null || !Files.exists(copy.path)) {
            return null;
        }
        copy.inUse++;
        return leaseOf(copy);
    }

    private Lease leaseOf(Copy copy) {
        return new Lease(copy.path, () -> release(copy));
    }

    private synchronized void release(Copy copy) {
        copy.inUse--;
        copy.lastUsed = System.currentTimeMillis();
        if (copy.inUse == 0 && copy.evicted) {
            deleteQuietly(copy.path);
        }
    }

    /** 개수·합계 바이트가 넘치면 오래된 것부터(방금 넣은 것 제외) 뺀다. 호출자가 락을 쥐고 있다. */
    private void evictOverflow(Copy keep) {
        while (copies.size() > MAX_FILES || totalBytes() > MAX_BYTES) {
            Iterator<Map.Entry<Long, Copy>> it = copies.entrySet().iterator();
            boolean removed = false;
            while (it.hasNext()) {
                Copy copy = it.next().getValue();
                if (copy == keep) {
                    continue;
                }
                it.remove();
                evict(copy);
                removed = true;
                break;
            }
            if (!removed) {
                return;
            }
        }
    }

    private long totalBytes() {
        long total = 0;
        for (Copy copy : copies.values()) {
            total += copy.size;
        }
        return total;
    }

    /** 쓰는 중이면 표시만 하고, 쓰기가 끝나는 순간({@link #release})에 지운다. */
    private void evict(Copy copy) {
        copy.evicted = true;
        if (copy.inUse == 0) {
            deleteQuietly(copy.path);
        }
    }

    /** 마지막 사용 10분이 지난 복사본을 지운다. */
    @Scheduled(fixedDelay = 60_000L)
    synchronized void sweepIdle() {
        long now = System.currentTimeMillis();
        List<Long> expired = new ArrayList<>();
        for (Map.Entry<Long, Copy> e : copies.entrySet()) {
            Copy copy = e.getValue();
            if (copy.inUse == 0 && now - copy.lastUsed > IDLE_MILLIS) {
                expired.add(e.getKey());
            }
        }
        for (Long id : expired) {
            evict(copies.remove(id));
            copyLocks.remove(id);
        }
    }

    @PreDestroy
    synchronized void clear() {
        for (Copy copy : copies.values()) {
            deleteQuietly(copy.path);
        }
        copies.clear();
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("임시 PDF 복사본을 지우지 못했습니다 - {}", path);
        }
    }
}
