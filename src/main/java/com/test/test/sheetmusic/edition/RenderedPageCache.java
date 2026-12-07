package com.test.test.sheetmusic.edition;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 렌더된 쪽(JPEG)의 프로세스 내 LRU (03 §33-3 ③). 키 = (pdfFileId, page), 합계 바이트 상한.
 *
 * <p>게이트·DB 조회는 이 캐시 <b>앞에서</b> 항상 한다 — 캐시가 게이트를 우회하지 않는다.
 */
@Component
class RenderedPageCache {

    /** 캐시 값 — JPEG 와 그 PDF 의 실제 쪽수(X-Page-Count). */
    record Entry(byte[] jpeg, int pdfPageCount) {
    }

    private final long maxBytes;
    private final LinkedHashMap<String, Entry> map = new LinkedHashMap<>(16, 0.75f, true);
    private long totalBytes;

    RenderedPageCache(@Value("${app.edition.page-cache-bytes:67108864}") long maxBytes) {
        this.maxBytes = maxBytes;
    }

    static String key(long pdfFileId, long page) {
        return pdfFileId + ":" + page;
    }

    synchronized Entry get(String key) {
        return map.get(key);
    }

    synchronized void put(String key, Entry entry) {
        if (entry.jpeg().length > maxBytes) {
            return;
        }
        Entry old = map.put(key, entry);
        if (old != null) {
            totalBytes -= old.jpeg().length;
        }
        totalBytes += entry.jpeg().length;
        Iterator<Map.Entry<String, Entry>> it = map.entrySet().iterator();
        while (totalBytes > maxBytes && it.hasNext()) {
            Map.Entry<String, Entry> eldest = it.next();
            totalBytes -= eldest.getValue().jpeg().length;
            it.remove();
        }
    }
}
