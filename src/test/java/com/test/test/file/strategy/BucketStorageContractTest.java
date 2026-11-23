package com.test.test.file.strategy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 버킷 구현(= 운영이 쓰는 쪽)이 공통 계약을 지킨다 - 메모리 가짜 S3 로 (03_기술결정 §32-4).
 *
 * <p>가짜 S3 는 "버킷 이름이 맞는 요청만 받는다"까지 흉내 낸다 - 버킷 이름을 엉뚱한 필드로 보내는 회귀를 잡는다.
 */
class BucketStorageContractTest extends FileStorageStrategyContractTest {

    private static final String BUCKET = "test-bucket";

    @Override
    FileStorageStrategy strategy(Path workDir) {
        BucketStorage storage = new BucketStorage();
        ReflectionTestUtils.setField(storage, "bucketName", BUCKET);
        ReflectionTestUtils.setField(storage, "s3", fakeS3(new ConcurrentHashMap<>()));
        return storage;
    }

    @Test
    @DisplayName("S3 key 는 저장 파일명 그대로다 - DB 의 /uploads/{key} 와 버킷 key 가 어긋나지 않는다")
    void key_equals_stored_filename() throws Exception {
        Map<String, byte[]> objects = new ConcurrentHashMap<>();
        BucketStorage storage = new BucketStorage();
        ReflectionTestUtils.setField(storage, "bucketName", BUCKET);
        ReflectionTestUtils.setField(storage, "s3", fakeS3(objects));
        Path source = java.nio.file.Files.write(workDir.resolve("s.pdf"), new byte[] {1, 2, 3});

        FileStorageStrategy.FileUploadResult result = storage.store("a.pdf", "application/pdf", source);

        assertThat(objects).containsOnlyKeys(result.getStoredFilename());
        assertThat(result.getFilePath()).isEqualTo(result.getStoredFilename());
    }

    private S3Client fakeS3(Map<String, byte[]> objects) {
        S3Client s3 = mock(S3Client.class);

        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(invocation -> {
            PutObjectRequest request = invocation.getArgument(0);
            RequestBody body = invocation.getArgument(1);
            assertThat(request.bucket()).isEqualTo(BUCKET);
            try (InputStream in = body.contentStreamProvider().newStream()) {
                objects.put(request.key(), in.readAllBytes());
            }
            return PutObjectResponse.builder().build();
        });

        when(s3.getObject(any(GetObjectRequest.class))).thenAnswer(invocation -> {
            GetObjectRequest request = invocation.getArgument(0);
            assertThat(request.bucket()).isEqualTo(BUCKET);
            byte[] data = objects.get(request.key());
            if (data == null) {
                throw NoSuchKeyException.builder().message("no such key").build();
            }
            return new ResponseInputStream<>(
                    GetObjectResponse.builder().contentLength((long) data.length).build(),
                    AbortableInputStream.create(new ByteArrayInputStream(data)));
        });

        when(s3.deleteObject(any(DeleteObjectRequest.class))).thenAnswer(invocation -> {
            DeleteObjectRequest request = invocation.getArgument(0);
            assertThat(request.bucket()).isEqualTo(BUCKET);
            objects.remove(request.key());
            return DeleteObjectResponse.builder().build();
        });
        return s3;
    }
}
