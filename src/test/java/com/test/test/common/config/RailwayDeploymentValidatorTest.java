package com.test.test.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 배포 설정 검증기 (03_기술결정 §32-2) — 지금까지 테스트가 없었다. TDD Red 일부.
 *
 * <p>프로파일이 prod 일 때만 도는 검증이라 통합테스트(프로파일 없음)는 한 번도 밟지 못한다.
 * 스프링 컨텍스트 없이 {@link ApplicationContextRunner} 로 빈 하나만 올려 기동 성공/실패를 본다.
 *
 * <p>새로 요구하는 것: <b>운영(prod)인데 데이터소스가 {@code jdbc:mysql:} 이 아니면 기동 실패.</b>
 * 공용 yml 의 로컬 H2 URL 이 운영에서 쓰이는 사고(prod yml 의 url 줄 삭제·프로파일 누락)를 코드로 막는다.
 * 시드 가드({@code LocalDbInitModePostProcessor})가 "H2 가 아니면 시드를 안 돌린다" 라면
 * 이 검증은 반대쪽 — "운영이 H2 로 뜨지 않는다" — 이다.
 */
class RailwayDeploymentValidatorTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RailwayDeploymentValidator.class);

    private ApplicationContextRunner prod() {
        return runner.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"));
    }

    private static final String[] VALID = {
            "spring.datasource.url=jdbc:mysql://db.internal:3306/app",
            "app.bucket.endpoint=https://storage.example.com",
            "app.bucket.access-key-id=key",
            "app.bucket.secret-access-key=secret",
            "app.bucket.name=bucket"
    };

    @Test
    @DisplayName("prod + MySQL + 버킷 설정 완비 -> 기동 성공")
    void valid_prod_config_starts() {
        prod().withPropertyValues(VALID).run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("prod 에서 버킷 설정이 하나라도 비면 기동 실패 - 메시지에 빠진 변수명이 있다")
    void missing_bucket_setting_fails_fast() {
        prod().withPropertyValues(
                        "spring.datasource.url=jdbc:mysql://db.internal:3306/app",
                        "app.bucket.endpoint=https://storage.example.com",
                        "app.bucket.access-key-id=key",
                        "app.bucket.secret-access-key=secret")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(rootMessage(context.getStartupFailure())).contains("BUCKET_NAME");
                });
    }

    @Test
    @DisplayName("prod 인데 데이터소스가 H2 면 기동 실패 - 운영이 로컬 DB 로 뜨는 사고를 막는다 (Red)")
    void h2_datasource_in_prod_fails_fast() {
        prod().withPropertyValues(
                        "spring.datasource.url=jdbc:h2:mem:devdb;MODE=MySQL",
                        "app.bucket.endpoint=https://storage.example.com",
                        "app.bucket.access-key-id=key",
                        "app.bucket.secret-access-key=secret",
                        "app.bucket.name=bucket")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(rootMessage(context.getStartupFailure())).contains("SPRING_DATASOURCE_URL");
                });
    }

    @Test
    @DisplayName("prod 인데 데이터소스 URL 이 비어 있어도 기동 실패 (Red)")
    void blank_datasource_in_prod_fails_fast() {
        prod().withPropertyValues(
                        "app.bucket.endpoint=https://storage.example.com",
                        "app.bucket.access-key-id=key",
                        "app.bucket.secret-access-key=secret",
                        "app.bucket.name=bucket")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("prod 가 아니면 검증기 자체가 없다 - 로컬(H2·버킷 없음)은 그대로 뜬다")
    void not_created_without_prod_profile() {
        runner.withPropertyValues("spring.datasource.url=jdbc:h2:mem:devdb")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(RailwayDeploymentValidator.class);
                });
    }

    private static String rootMessage(Throwable failure) {
        Throwable cause = failure;
        StringBuilder all = new StringBuilder();
        while (cause != null) {
            all.append(cause.getMessage()).append('\n');
            cause = cause.getCause();
        }
        return all.toString();
    }
}
