package com.test.test.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영(prod) 설정의 <b>구조 가드</b> (03_기술결정 §32-2·§32-3) — TDD Red 일부.
 *
 * <p>원칙: 환경 차이는 설정에만 두되, <b>기본값은 로컬이 안전하게 돌아가는 값</b>이고 <b>운영은 없으면 기동 실패</b>다.
 * 운영 yml 에 {@code ${X:그럴듯한 가짜값}} 이 있으면 설정 누락이 기동 실패가 아니라 <b>런타임의 조용한 오동작</b>
 * (OAuth redirect mismatch, WebSocket 핸드셰이크 거부)이 된다 — 03 §32-3 표. 값을 해석하지 않고 yml 원문을 본다
 * (placeholder 를 풀면 "기본값이 있었는지" 가 사라진다).
 *
 * <p>MySQL 에 접속하지 않는다. 이 테스트가 닿지 못하는 "운영에서만 확인 가능" 목록은 03 §32-6 의 배포 체크리스트에 있다.
 */
class ProdProfileConfigTest {

    @Test
    @DisplayName("운영 DB 접속정보는 기본값이 없다 - 없으면 기동 실패(fail-fast)")
    void datasource_has_no_defaults() {
        assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), "spring.datasource.url")).isEqualTo("${SPRING_DATASOURCE_URL}");
        assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), "spring.datasource.username")).isEqualTo("${SPRING_DATASOURCE_USERNAME}");
        assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), "spring.datasource.password")).isEqualTo("${SPRING_DATASOURCE_PASSWORD}");
        assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), "spring.datasource.driver-class-name"))
                .as("공용 yml 의 org.h2.Driver 가 상속되면 안 된다").isEqualTo("com.mysql.cj.jdbc.Driver");
    }

    @Test
    @DisplayName("운영에서 SQL 시드 초기화는 꺼져 있다 (이 한 줄에만 기대지 않도록 LocalDbInitModePostProcessor 가 이중으로 막는다)")
    void sql_init_is_never_in_prod() {
        assertThat(ConfigFiles.prodEffectiveRaw("spring.sql.init.mode")).isEqualTo("never");
    }

    @Test
    @DisplayName("운영에서 H2 콘솔이 꺼져 있다 - 공용 yml 의 enabled: true 가 상속돼 /h2-console 이 permitAll 로 열리면 안 된다")
    void h2_console_is_disabled_in_prod() {
        assertThat(ConfigFiles.prodEffectiveRaw("spring.h2.console.enabled"))
                .as("공용 yml 은 로컬 편의로 true. prod 가 명시적으로 false 로 덮어야 한다 "
                        + "(SecurityConfig 가 /h2-console/** 를 permitAll 하고, h2 는 runtimeOnly 라 운영 jar 에도 들어 있다)")
                .isEqualTo("false");
    }

    @Test
    @DisplayName("운영 yml 에 APP_BASE_URL 의 가짜 기본값이 없다 - redirect-uri·WebSocket 출처·User-Agent 모두 없으면 기동 실패")
    void app_base_url_has_no_fake_default_in_prod() {
        List<String> keys = List.of(
                "spring.security.oauth2.client.registration.kakao.redirect-uri",
                "spring.security.oauth2.client.registration.google.redirect-uri",
                "app.websocket.allowed-origins",
                "app.imslp.user-agent");
        for (String key : keys) {
            assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), key))
                    .as(key + " - ${APP_BASE_URL:...} 형태의 기본값은 설정 누락을 숨긴다(localhost / your-domain.com)")
                    .doesNotContain("${APP_BASE_URL:");
        }
    }

    @Test
    @DisplayName("IMSLP User-Agent 의 연락처에도 빈 기본값이 없다 - 연락처 없는 크롤러 UA 가 운영에서 나가지 않게")
    void imslp_contact_has_no_empty_default_in_prod() {
        assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), "app.imslp.user-agent")).doesNotContain("${APP_CONTACT_EMAIL:");
    }

    @Test
    @DisplayName("운영 쿠키는 secure, 로컬은 secure 아님 - 같은 코드가 설정으로만 갈린다")
    void cookie_secure_differs_by_configuration_only() {
        assertThat(ConfigFiles.rawOf(ConfigFiles.prod(), "app.cookie.secure")).isEqualTo("true");
        assertThat(ConfigFiles.rawOf(ConfigFiles.main(), "app.cookie.secure")).isEqualTo("false");
    }

    @Test
    @DisplayName("Dockerfile 이 prod 프로파일로 띄운다 - 이 줄이 빠지면 운영이 로컬 설정(H2·로컬 URL)으로 뜬다")
    void dockerfile_activates_prod_profile() throws IOException {
        String dockerfile = Files.readString(Path.of("Dockerfile"));

        assertThat(dockerfile).contains("-Dspring.profiles.active=prod");
    }
}
