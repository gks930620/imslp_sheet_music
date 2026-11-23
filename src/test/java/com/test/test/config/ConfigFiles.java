package com.test.test.config;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.UrlResource;

/**
 * 운영 코드의 yml(= {@code build/resources/main})을 <b>placeholder 를 풀지 않고</b> 읽는 테스트 보조 (03_기술결정 §32).
 *
 * <p>테스트 리소스에도 {@code application.yml} 이 있고 그쪽이 클래스패스 앞이라 이름만으로 찾으면 테스트용을 읽는다 —
 * {@code LocalFileDbConfigTest} 와 같은 방식으로 main 쪽만 고른다. 값을 {@code Environment} 로 해석하지 않고
 * 원문 그대로 보는 이유: "기본값이 있는가"({@code ${APP_BASE_URL:...}})가 곧 검증 대상이기 때문이다.
 */
final class ConfigFiles {

    private ConfigFiles() {
    }

    /** 공용 application.yml (모든 프로파일이 읽는다). */
    static List<PropertySource<?>> main() {
        return load("application.yml");
    }

    /** prod 프로파일 yml. */
    static List<PropertySource<?>> prod() {
        return load("application-prod.yml");
    }

    /** prod 로 기동했을 때 실제로 적용되는 원문 값 — prod 가 있으면 prod, 없으면 공용 yml 에서 상속된 값. */
    static String prodEffectiveRaw(String key) {
        String value = rawOf(prod(), key);
        return value != null ? value : rawOf(main(), key);
    }

    static String rawOf(List<PropertySource<?>> sources, String key) {
        for (PropertySource<?> source : sources) {
            Object value = source.getProperty(key);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }

    private static List<PropertySource<?>> load(String name) {
        try {
            Enumeration<URL> candidates = ConfigFiles.class.getClassLoader().getResources(name);
            while (candidates.hasMoreElements()) {
                URL candidate = candidates.nextElement();
                if (!candidate.getPath().contains("/resources/test/")) {
                    return new ArrayList<>(new YamlPropertySourceLoader().load(name, new UrlResource(candidate)));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(name + " 을 읽지 못했다", e);
        }
        throw new IllegalStateException("운영 " + name + " 을 클래스패스에서 찾지 못했다");
    }
}
