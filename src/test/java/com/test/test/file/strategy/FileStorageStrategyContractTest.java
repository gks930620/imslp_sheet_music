package com.test.test.file.strategy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 파일 저장 전략의 <b>공통 계약</b> (03_기술결정 §32-4) — 로컬 구현과 버킷 구현이 같은 시험을 통과해야 한다.
 *
 * <p><b>왜 필요한가.</b> 환경 차이를 전략 구현에만 둔다는 원칙은 "두 구현이 같은 계약을 지킨다" 가 증명돼야 성립한다.
 * 지금까지 통합테스트는 {@code app.bucket.endpoint} 가 빈 값이라 {@code LocalFileStorage} 만 밟았고,
 * 운영에서 쓰이는 {@code BucketStorage} 는 <b>어떤 테스트에도 등장하지 않았다.</b>
 * 외부 S3 를 부르지 않기 위해 버킷 쪽은 메모리 가짜 {@code S3Client} 로 돌린다(새 라이브러리 없음 - Mockito 는 이미 있다).
 *
 * <p>이 테스트가 못 보는 것(실제 Railway 버킷의 인증·네트워크·path-style 호환)은 운영에서만 확인 가능하다 - 03 §32-6 배포 체크리스트.
 */
abstract class FileStorageStrategyContractTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake".getBytes(StandardCharsets.UTF_8);

    /** 테스트마다 새로 만든 전략(저장소는 비어 있다). */
    abstract FileStorageStrategy strategy(Path workDir);

    @TempDir
    Path workDir;

    @Test
    @DisplayName("임시 파일 store -> 확장자 유지·크기 일치·웹 경로 /uploads/{저장명}, 읽으면 같은 바이트와 길이")
    void store_then_load_roundtrip() throws IOException {
        FileStorageStrategy storage = strategy(workDir);
        Path source = Files.write(workDir.resolve("source.pdf"), PDF_BYTES);

        FileStorageStrategy.FileUploadResult result = storage.store("Moonlight.pdf", "application/pdf", source);

        assertThat(result.getStoredFilename()).endsWith(".pdf").isNotEqualTo("Moonlight.pdf");
        assertThat(result.getOriginalFilename()).isEqualTo("Moonlight.pdf");
        assertThat(result.getFileSize()).isEqualTo(PDF_BYTES.length);
        assertThat(result.getContentType()).isEqualTo("application/pdf");
        assertThat(result.getWebPath()).isEqualTo("/uploads/" + result.getStoredFilename());

        Resource loaded = storage.loadAsResource(result.getStoredFilename());
        assertThat(loaded).isNotNull();
        assertThat(loaded.contentLength()).as("Content-Length 계약(02 §3-4) - 스트리밍이어도 길이를 안다").isEqualTo(PDF_BYTES.length);
        try (var in = loaded.getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(PDF_BYTES);
        }
    }

    @Test
    @DisplayName("MultipartFile 업로드도 같은 결과 모양이다")
    void upload_multipart_roundtrip() throws IOException {
        FileStorageStrategy storage = strategy(workDir);
        MockMultipartFile file = new MockMultipartFile("file", "score.pdf", "application/pdf", PDF_BYTES);

        FileStorageStrategy.FileUploadResult result = storage.uploadFile(file);

        assertThat(result.getStoredFilename()).endsWith(".pdf");
        assertThat(result.getFileSize()).isEqualTo(PDF_BYTES.length);
        assertThat(result.getWebPath()).startsWith("/uploads/");
        try (var in = storage.loadAsResource(result.getStoredFilename()).getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(PDF_BYTES);
        }
    }

    @Test
    @DisplayName("빈 파일 업로드는 IllegalArgumentException")
    void empty_upload_is_rejected() {
        FileStorageStrategy storage = strategy(workDir);

        assertThatThrownBy(() -> storage.uploadFile(new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[0])))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.uploadFile(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("없는 파일은 예외가 아니라 null - 서빙 프록시가 404 로 바꾼다")
    void missing_file_loads_as_null() {
        assertThat(strategy(workDir).loadAsResource("does-not-exist.pdf")).isNull();
    }

    @Test
    @DisplayName("deleteFile 은 DB 에 저장된 웹 경로(/uploads/{저장명})를 받는다 - 지운 뒤에는 읽히지 않는다")
    void delete_by_web_path() throws IOException {
        FileStorageStrategy storage = strategy(workDir);
        Path source = Files.write(workDir.resolve("source.pdf"), PDF_BYTES);
        FileStorageStrategy.FileUploadResult result = storage.store("a.pdf", "application/pdf", source);

        storage.deleteFile(result.getWebPath());

        assertThat(storage.loadAsResource(result.getStoredFilename())).isNull();
    }

    @Test
    @DisplayName("deleteFile 은 null·빈 값·없는 파일에도 예외를 던지지 않는다 - orphan 정리가 한 건에 멈추지 않게")
    void delete_is_forgiving() {
        FileStorageStrategy storage = strategy(workDir);

        storage.deleteFile(null);
        storage.deleteFile("  ");
        storage.deleteFile("/uploads/never-existed.pdf");
    }

    @Test
    @DisplayName("확장자 없는 원본명도 저장된다")
    void file_without_extension() throws IOException {
        FileStorageStrategy storage = strategy(workDir);
        Path source = Files.write(workDir.resolve("source.bin"), PDF_BYTES);

        FileStorageStrategy.FileUploadResult result = storage.store("noextension", "application/octet-stream", source);

        assertThat(result.getStoredFilename()).doesNotContain(".");
        assertThat(storage.loadAsResource(result.getStoredFilename())).isNotNull();
    }
}
