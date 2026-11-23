package com.test.test.common.config;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CORS 허용 출처는 설정으로 정한다 (03_기술결정 §32-3) - TDD Red.
 *
 * <p>지금 {@code CorsConfig} 는 {@code localhost:3000/5104/8104} 를 <b>코드에 박아 둔다</b>.
 * 운영에서도 같은 목록이라 {@code allowCredentials=true} 인 채로 로컬 출처가 허용된다(운영 도메인은 어디에도 없다 - 같은 출처라 필요 없었을 뿐).
 * WebSocket 은 이미 {@code app.websocket.allowed-origins} 로 환경별이라, CORS 도 같은 방식으로 맞춘다.
 *
 * <p>계약: {@code app.cors.allowed-origins}(콤마 구분)가 있으면 <b>그것만</b>, 없으면 로컬 개발 기본값(현재 목록).
 * 운영 yml 은 {@code ${APP_BASE_URL}} 를 이 키에 넣는다(기본값 없이 - fail-fast).
 */
class CorsConfigAllowedOriginsTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(CorsConfig.class);

    @Test
    @DisplayName("app.cors.allowed-origins 가 있으면 그 출처만 허용한다 - 로컬 출처는 빠진다 (Red)")
    void configured_origins_replace_the_local_defaults() {
        runner.withPropertyValues("app.cors.allowed-origins=https://sheet.example.com")
                .run(context -> assertThat(allowedOrigins(context.getBean(CorsConfigurationSource.class)))
                        .containsExactly("https://sheet.example.com"));
    }

    @Test
    @DisplayName("콤마로 여러 출처를 줄 수 있다 (Red)")
    void comma_separated_origins() {
        runner.withPropertyValues("app.cors.allowed-origins=https://a.example.com,https://b.example.com")
                .run(context -> assertThat(allowedOrigins(context.getBean(CorsConfigurationSource.class)))
                        .containsExactlyInAnyOrder("https://a.example.com", "https://b.example.com"));
    }

    @Test
    @DisplayName("설정이 없으면 로컬 개발 기본값 - 기본값은 로컬이 안전하게 돈다 (회귀 가드)")
    void defaults_to_local_dev_origins() {
        runner.run(context -> assertThat(allowedOrigins(context.getBean(CorsConfigurationSource.class)))
                .containsExactlyInAnyOrder("http://localhost:3000", "http://localhost:5104", "http://localhost:8104"));
    }

    private java.util.List<String> allowedOrigins(CorsConfigurationSource source) {
        HttpServletRequest request = new MockHttpServletRequest("GET", "/api/works");
        CorsConfiguration configuration = source.getCorsConfiguration(request);
        assertThat(configuration).isNotNull();
        return configuration.getAllowedOrigins();
    }
}
