package com.test.test.config;

import com.test.test.common.config.LocalDbInitModePostProcessor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 로컬 시드(H2 전용 구문)가 <b>H2 가 아닌 DB 에는 어떤 설정으로도 실행되지 않는다</b> (03_기술결정 §32-1) — TDD Red.
 *
 * <p><b>사고 구조.</b> 공용 {@code application.yml} 이 {@code data-locations: data-local.sql} 을 갖고 있어 운영도 그 파일을 읽는다.
 * 지금까지 운영을 지킨 것은 {@code application-prod.yml} 의 {@code sql.init.mode: never} <b>한 줄</b>이었다.
 * 그 줄이 지워지거나 {@code SPRING_SQL_INIT_MODE=always} 가 들어오면 {@code SET REFERENTIAL_INTEGRITY FALSE}(H2 전용)가 MySQL 에서 실행된다.
 * 그래서 가드를 <b>설정 파일이 아니라 데이터소스 URL 로 계산하는 코드</b>에 두고, 설정·환경변수·커맨드라인이 무엇이든 못 이기게 한다.
 *
 * <p>컨트롤러를 거치지 않는 기동 설정이라 작은 단위테스트로 덮는다(컨벤션 §6 예외 — {@code LocalFileDbConfigTest} 와 같은 이유).
 * MySQL 을 띄우지 않는다: 이 가드는 "URL 문자열 → 설정" 계산이라 URL 만 있으면 검증된다.
 */
class LocalDbInitModePostProcessorTest {

    private static final String URL = "spring.datasource.url";
    private static final String MODE = "spring.sql.init.mode";

    // ---------- 가드: H2 가 아니면 never ----------

    @Test
    @DisplayName("MySQL URL 이면 yml 이 always 여도 never 로 덮는다 - 운영 DB 에 시드 적재 불가")
    void mysql_url_forces_never_even_if_yml_says_always() {
        StandardEnvironment env = environment(Map.of(URL, "jdbc:mysql://db.internal:3306/app", MODE, "always"));

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("never");
    }

    @Test
    @DisplayName("SPRING_SQL_INIT_MODE=always 같은 더 높은 우선순위 소스로도 못 뚫는다")
    void higher_precedence_sources_cannot_override_the_guard() {
        StandardEnvironment env = environment(Map.of(URL, "jdbc:mysql://db.internal:3306/app"));
        // 환경변수·커맨드라인은 yml 보다 앞선 소스다. 가드는 그보다도 앞에 서야 한다.
        env.getPropertySources().addFirst(new MapPropertySource("commandLineArgs", Map.of(MODE, "always")));

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("never");
    }

    @Test
    @DisplayName("MariaDB 등 H2 가 아닌 어떤 JDBC URL 도 막는다 - 'MySQL 이면' 이 아니라 'H2 가 아니면' 이 규칙이다")
    void any_non_h2_url_forces_never() {
        for (String url : List.of(
                "jdbc:mariadb://localhost:3306/app",
                "jdbc:postgresql://localhost:5432/app")) {
            StandardEnvironment env = environment(Map.of(URL, url, MODE, "always"));

            process(env);

            assertThat(env.getProperty(MODE)).as(url).isEqualTo("never");
        }
    }

    // ---------- 개입하지 않아야 하는 곳 ----------

    @Test
    @DisplayName("인메모리 H2 면 아무것도 바꾸지 않는다 - 로컬 기본·통합테스트 경로")
    void in_memory_h2_is_left_alone() {
        StandardEnvironment env =
                environment(Map.of(URL, "jdbc:h2:mem:devdb;MODE=MySQL;DB_CLOSE_DELAY=-1", MODE, "always"));

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("always");
    }

    @Test
    @DisplayName("URL 이 없으면 아무것도 바꾸지 않는다")
    void missing_url_is_left_alone() {
        StandardEnvironment env = environment(Map.of(MODE, "always"));

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("always");
    }

    // ---------- 기존 동작(파일 H2) 회귀 - 지금까지 단위 테스트가 없었다 ----------

    @Test
    @DisplayName("파일 H2: DB 파일이 아직 없으면 always (새 DB 에 시드)")
    void file_h2_without_data_file_seeds(@TempDir Path dir) {
        String url = "jdbc:h2:file:" + slash(dir.resolve("devdb")) + ";MODE=MySQL";
        StandardEnvironment env = environment(Map.of(URL, url, MODE, "always"));

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("always");
    }

    @Test
    @DisplayName("파일 H2: DB 파일이 이미 있으면 never (시드 재실행 = PK 충돌·중복 누적)")
    void file_h2_with_data_file_does_not_reseed(@TempDir Path dir) throws IOException {
        Files.createFile(dir.resolve("devdb.mv.db"));
        String url = "jdbc:h2:file:" + slash(dir.resolve("devdb")) + ";MODE=MySQL";
        StandardEnvironment env = environment(Map.of(URL, url, MODE, "always"));

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("never");
    }

    // ---------- 등록 ----------

    @Test
    @DisplayName("META-INF/spring.factories 에 등록돼 있다 - 한 줄 지우면 가드가 조용히 사라진다")
    void is_registered_in_spring_factories() {
        List<String> registered =
                SpringFactoriesLoader.loadFactoryNames(EnvironmentPostProcessor.class, getClass().getClassLoader());

        assertThat(registered).contains(LocalDbInitModePostProcessor.class.getName());
    }

    // ---------- 실제 공용 yml 과 맞물린 확인 ----------

    @Test
    @DisplayName("공용 yml 은 data-local.sql 을 가리키지만(=가드가 필요한 이유), 운영 URL 이면 그 적재가 never 로 막힌다")
    void shared_yml_points_at_local_seed_and_guard_blocks_it_for_mysql() {
        // 공용 yml 을 그대로 읽고(placeholder 는 풀지 않는다), 운영 URL 만 얹어 가드를 돌린다.
        StandardEnvironment env = new StandardEnvironment();
        ConfigFiles.main().forEach(env.getPropertySources()::addLast);
        env.getPropertySources().addFirst(
                new MapPropertySource("prodLike", Map.of(URL, "jdbc:mysql://db.internal:3306/app")));
        assertThat(env.getProperty("spring.sql.init.data-locations[0]")).isEqualTo("classpath:data-local.sql");
        assertThat(env.getProperty(MODE)).isEqualTo("always");   // 가드 없이는 이 상태로 MySQL 에 간다

        process(env);

        assertThat(env.getProperty(MODE)).isEqualTo("never");
    }

    private StandardEnvironment environment(Map<String, Object> properties) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("application", properties));
        return env;
    }

    private void process(StandardEnvironment env) {
        new LocalDbInitModePostProcessor().postProcessEnvironment(env, new SpringApplication());
    }

    private String slash(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }
}
