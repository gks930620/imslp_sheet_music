package com.test.test.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * CORS 설정 — Spring Security 의 {@code cors(Customizer.withDefaults())} 가 이 Bean 을 쓴다.
 *
 * <p><b>2026-11-24: 환경별로 갈라진다.</b> 전에는 출처가 <b>환경과 무관한 상수</b>(localhost 3종)였고
 * {@code allowCredentials=true} 였다 — 운영에서도 localhost 에서 쿠키를 실어 보낼 수 있었다는 뜻이다.
 * {@code app.websocket.allowed-origins} 가 이미 환경별이므로 CORS 도 같은 방식으로 맞췄다.
 *
 * <p>계약: {@code app.cors.allowed-origins}(콤마 구분)가 있으면 <b>그것만</b> 허용하고,
 * 없으면 로컬 개발 기본값을 쓴다 — <b>기본값은 로컬이 안전하게 도는 값</b>이라는 원칙(03 §32)이다.
 */
@Configuration
public class CorsConfig {

    /** 설정이 없을 때의 로컬 개발 출처. 운영은 {@code app.cors.allowed-origins} 를 반드시 준다. */
    private static final List<String> LOCAL_DEV_ORIGINS = List.of(
            "http://localhost:3000",   // React 개발 서버
            "http://localhost:5104",   // Vite 개발 서버 (frontend/vite.config.js 의 port 와 같아야 한다)
            "http://localhost:8104");  // 로컬 개발 (application.yml 의 server.port)

    private final List<String> allowedOrigins;

    public CorsConfig(@Value("${app.cors.allowed-origins:}") String configured) {
        List<String> parsed = Arrays.stream(configured.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        this.allowedOrigins = parsed.isEmpty() ? LOCAL_DEV_ORIGINS : parsed;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOrigins(allowedOrigins);

        // 허용할 HTTP 메서드
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));

        // 허용할 헤더
        configuration.setAllowedHeaders(List.of("*"));

        // 노출할 헤더 (쿠키 관련)
        configuration.setExposedHeaders(Arrays.asList("Set-Cookie", "Authorization"));

        // 쿠키 허용 (JWT 쿠키용)
        configuration.setAllowCredentials(true);

        // preflight 캐시 1시간
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // 모든 경로에 CORS 설정 적용 (Security 필터가 처리)
        source.registerCorsConfiguration("/**", configuration);

        return source;
    }
}
