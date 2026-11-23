package com.test.test.file.strategy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 어느 저장 전략이 뜨는가는 <b>{@code app.bucket.endpoint} 설정 한 가지로만</b> 정해진다 (03_기술결정 §32-4).
 *
 * <p>비즈니스 코드는 {@link FileStorageStrategy} 만 알고, 로컬 개발은 {@code LocalFileStorage}, 운영은 {@code BucketStorage}.
 * 이 선택이 깨지면(양쪽이 다 뜨거나 아무도 안 뜨면) 앱은 기동 실패한다 - 하지만 <b>운영에서 틀린 쪽이 조용히 뜨는 것</b>이 더 나쁘다
 * (endpoint 가 비면 로컬 디스크로 폴백 -> 재배포 때 업로드 유실). 그 가드는 {@code RailwayDeploymentValidator}(prod 에서 BUCKET_* 필수).
 * 여기서는 선택 규칙 자체를 스프링 컨텍스트 없이 컨디션만으로 확인한다.
 */
class FileStorageStrategySelectionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LocalFileStorage.class, BucketStorage.class);

    @Test
    @DisplayName("endpoint 가 비어 있으면 LocalFileStorage 하나만 뜬다 (로컬 개발·통합테스트)")
    void blank_endpoint_selects_local() {
        runner.withPropertyValues("app.bucket.endpoint=")
                .run(context -> {
                    assertThat(context).hasSingleBean(FileStorageStrategy.class);
                    assertThat(context).hasSingleBean(LocalFileStorage.class);
                    assertThat(context).doesNotHaveBean(BucketStorage.class);
                });
    }

    @Test
    @DisplayName("endpoint 속성이 아예 없어도 LocalFileStorage (기본값 = 로컬이 안전하게 돈다)")
    void missing_endpoint_selects_local() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(FileStorageStrategy.class);
            assertThat(context).hasSingleBean(LocalFileStorage.class);
        });
    }

    @Test
    @DisplayName("endpoint 가 있으면 BucketStorage 하나만 뜬다 (운영) - 초기화가 네트워크 호출 없이 끝난다")
    void endpoint_selects_bucket() {
        runner.withPropertyValues(
                        "app.bucket.endpoint=https://storage.example.com",
                        "app.bucket.access-key-id=key",
                        "app.bucket.secret-access-key=secret",
                        "app.bucket.name=bucket",
                        "app.bucket.region=us-east-1")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(FileStorageStrategy.class);
                    assertThat(context).hasSingleBean(BucketStorage.class);
                    assertThat(context).doesNotHaveBean(LocalFileStorage.class);
                });
    }
}
