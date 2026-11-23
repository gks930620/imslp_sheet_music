import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/**
 * 로컬 H2 파일 DB → data-local.sql (INSERT 전용). 스키마는 ddl-auto 가 만든다.
 * 컬럼명을 명시해서 뽑는다 — VALUES 위치만 맞추는 덤프는 엔티티 필드 순서가 바뀌면 조용히 틀린다.
 */
public class Dump {
    public static void main(String[] args) throws Exception {
        String db = System.getProperty("db", "./copy");
        String out = System.getProperty("out", "data-local.sql");
        try (Connection c = DriverManager.getConnection("jdbc:h2:file:" + db + ";MODE=MySQL", "sa", "");
             PrintWriter w = new PrintWriter(new OutputStreamWriter(
                     new FileOutputStream(out), StandardCharsets.UTF_8))) {

            // 공개 저장소에 올라가면 안 되는 테이블 — 리프레시 토큰은 살아있는 자격증명이다.
            Set<String> excluded = Set.of("REFRESH_ENTITY");
            List<String> tables = new ArrayList<>();
            try (ResultSet r = c.createStatement().executeQuery(
                    "select table_name from information_schema.tables where table_schema='PUBLIC' order by table_name")) {
                while (r.next()) { String t = r.getString(1); if (!excluded.contains(t)) tables.add(t); }
            }

            w.println("-- 로컬 개발용 데이터 (자동 생성 — 손으로 고치지 않는다).");
            w.println("-- 다시 뽑는 방법: docs/작업자_문서/런북_로컬데이터_덤프.md");
            w.println("-- 스키마는 ddl-auto 가 만든다. 이 파일은 INSERT 만 담는다.");
            w.println("-- 제외한 테이블: " + excluded + " (리프레시 토큰 = 살아있는 자격증명, 공개 저장소에 올리지 않는다).");
            w.println("-- 외래키 순서를 신경 쓰지 않도록 적재 동안만 참조 검사를 끈다(H2 전용, 로컬 전용).");
            w.println("SET REFERENTIAL_INTEGRITY FALSE;");
            w.println();

            long total = 0;
            StringBuilder resets = new StringBuilder();
            for (String t : tables) {
                List<String> cols = new ArrayList<>();
                try (ResultSet r = c.getMetaData().getColumns(null, "PUBLIC", t, null)) {
                    while (r.next()) cols.add(r.getString("COLUMN_NAME"));
                }
                String colList = String.join(", ", cols.stream().map(x -> "\"" + x + "\"").toList());
                long n = 0;
                try (Statement s = c.createStatement();
                     ResultSet r = s.executeQuery("select " + colList + " from \"" + t + "\"")) {
                    while (r.next()) {
                        if (n == 0) w.println("-- " + t);
                        StringBuilder v = new StringBuilder();
                        for (int i = 1; i <= cols.size(); i++) {
                            if (i > 1) v.append(", ");
                            v.append(literal(r, i));
                        }
                        w.println("INSERT INTO \"" + t + "\" (" + colList + ") VALUES (" + v + ");");
                        n++;
                    }
                }
                if (n > 0) w.println();
                total += n;
                // 명시 ID 로 넣으면 IDENTITY 가 안 올라가 다음 INSERT 가 PK 충돌한다 — 최대값 위로 올린다.
                if (cols.contains("ID")) {
                    try (ResultSet r = c.createStatement().executeQuery(
                            "select coalesce(max(\"ID\"), 0) from \"" + t + "\"")) {
                        if (r.next()) {
                            long next = r.getLong(1) + 1000;
                            resets.append("ALTER TABLE \"").append(t)
                                  .append("\" ALTER COLUMN \"ID\" RESTART WITH ").append(next).append(";\n");
                        }
                    }
                }
            }
            w.println("SET REFERENTIAL_INTEGRITY TRUE;");
            w.println();
            w.println("-- IDENTITY 시퀀스를 시드 최대값 + 1000 위로 올린다(회원가입·수집 등 신규 INSERT 의 PK 충돌 방지).");
            w.print(resets);
            System.out.println("생성 완료: " + out + " — INSERT " + total + "행 / 테이블 " + tables.size() + "개");
        }
    }

    private static String literal(ResultSet r, int i) throws SQLException {
        Object o = r.getObject(i);
        if (o == null) return "NULL";
        if (o instanceof Boolean b) return b ? "TRUE" : "FALSE";
        if (o instanceof Number) return o.toString();
        if (o instanceof byte[] bytes) {
            StringBuilder h = new StringBuilder("X'");
            for (byte b : bytes) h.append(String.format("%02x", b));
            return h.append("'").toString();
        }
        return "'" + o.toString().replace("'", "''") + "'";
    }
}
