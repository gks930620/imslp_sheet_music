import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/**
 * 로컬 H2 devdb 마이그레이션 (01_ERD §9 대장). 기본은 진단만 — 실제 변경은 --apply.
 *
 * 전부 멱등이다: 이미 반영된 항목은 건너뛴다. 서버가 떠 있으면 H2 파일 잠금 때문에
 * 접속 자체가 실패하므로, 실행 중인 서버를 덮어쓸 위험이 없다.
 */
public class Migrate {

    record Check(String table, String column, String why) {}

    /** Hibernate 가 enum 컬럼에 만든 CHECK 제약 — 상수를 추가하면 이게 막는다. */
    static final List<Check> CHECKS = List.of(
        new Check("WORK",      "HIDDEN_REASON", "HiddenReason.NOT_VIOLIN_ENSEMBLE 추가 (ERD §9-5)"),
        new Check("SEED_LOAD", "SEED_TYPE",     "SeedType.WORK_METADATA 추가 — 없으면 기동 실패"),
        new Check("WORK_RECOMMENDATION_LOG", "AUTO_RULE",
                "RecommendationAutoRule.PRACTICE_TIER / PRACTICE_TIER_UNDO 추가 (ERD §9-10)"),
        new Check("WORK_RECOMMENDATION_LOG", "CLEARED_REASON",
                "RecommendationClearedReason.NOT_PRACTICE_READY 추가 (ERD §9-10)")
    );

    public static void main(String[] args) throws Exception {
        // 윈도우 콘솔 기본 인코딩에서 한글이 깨진다 — 출력만 UTF-8 로 고정한다.
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));
        boolean apply = Arrays.asList(args).contains("--apply");
        String url = "jdbc:h2:file:" + System.getProperty("db", "./data/devdb") + ";MODE=MySQL";
        System.out.println((apply ? "== 적용 ==" : "== 진단만 (--apply 로 실제 적용) ==") + "  " + url + "\n");

        try (Connection c = DriverManager.getConnection(url, "sa", "")) {
            int todo = 0;
            todo += musicalKey(c, apply);
            todo += addColumn(c, apply, "CRAWL_JOB", "TARGET_SECTION",
                    "ALTER TABLE crawl_job ADD COLUMN target_section VARCHAR(30) DEFAULT 'PIANO' NOT NULL",
                    "바이올린 수집 대상 구분 (ERD §9-4)");
            for (Check ck : CHECKS) todo += dropCheck(c, ck, apply);
            System.out.println("\n남은 작업 " + todo + "건" + (apply ? " (적용 후 재확인 값)" : ""));
        }
    }

    /** work.musical_key VARCHAR(50) → VARCHAR(300) (ERD §9-6). ddl-auto 는 길이 '확장'을 안 한다. */
    static int musicalKey(Connection c, boolean apply) throws SQLException {
        Long len = null;
        try (PreparedStatement p = c.prepareStatement(
                "select character_maximum_length from information_schema.columns "
                + "where table_name='WORK' and column_name='MUSICAL_KEY'")) {
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) { Object v = r.getObject(1); len = v == null ? null : ((Number) v).longValue(); }
            }
        }
        if (len == null) { System.out.println("[건너뜀] work.musical_key 컬럼 없음"); return 0; }
        if (len >= 300)  { System.out.println("[이미 반영] work.musical_key = VARCHAR(" + len + ")"); return 0; }
        System.out.println("[필요] work.musical_key = VARCHAR(" + len + ") → 300  (ERD §9-6, 수집 실패 원인)");
        if (!apply) return 1;
        try (Statement s = c.createStatement()) {
            s.execute("ALTER TABLE work ALTER COLUMN musical_key VARCHAR(300)");
        }
        System.out.println("   → 적용 완료");
        return 0;
    }

    /** 컬럼이 없으면 만든다 (ERD §9-4). 기존 행이 있는 NOT NULL 컬럼이라 DEFAULT 가 반드시 붙어야 한다. */
    static int addColumn(Connection c, boolean apply, String table, String column, String ddl, String why)
            throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "select count(*) from information_schema.columns where table_name=? and column_name=?")) {
            p.setString(1, table);
            p.setString(2, column);
            try (ResultSet r = p.executeQuery()) {
                if (r.next() && r.getInt(1) > 0) {
                    System.out.println("[이미 반영] " + table + "." + column + " 컬럼 있음");
                    return 0;
                }
            }
        }
        System.out.println("[필요] " + table + "." + column + " 컬럼 추가 — " + why);
        if (!apply) return 1;
        try (Statement s = c.createStatement()) { s.execute(ddl); }
        System.out.println("   → 적용 완료");
        return 0;
    }

    /** 해당 컬럼을 참조하는 CHECK 제약을 찾아 DROP 한다. 이름은 DB 마다 달라 조회해서 쓴다. */
    static int dropCheck(Connection c, Check ck, boolean apply) throws SQLException {
        List<String> names = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(
                "select tc.constraint_name, cc.check_clause "
                + "from information_schema.table_constraints tc "
                + "join information_schema.check_constraints cc "
                + "  on cc.constraint_name = tc.constraint_name "
                + "where tc.table_name = ? and tc.constraint_type = 'CHECK'")) {
            p.setString(1, ck.table());
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    String clause = String.valueOf(r.getString(2)).toUpperCase(Locale.ROOT);
                    if (clause.contains(ck.column())) names.add(r.getString(1));
                }
            }
        }
        if (names.isEmpty()) {
            System.out.println("[이미 반영] " + ck.table() + "." + ck.column() + " CHECK 제약 없음");
            return 0;
        }
        System.out.println("[필요] " + ck.table() + "." + ck.column() + " CHECK 제약 " + names + " DROP — " + ck.why());
        if (!apply) return 1;
        try (Statement s = c.createStatement()) {
            for (String n : names) s.execute("ALTER TABLE " + ck.table() + " DROP CONSTRAINT \"" + n + "\"");
        }
        System.out.println("   → 적용 완료 (재기동 시 Hibernate 가 새 값 포함해 다시 만든다)");
        return 0;
    }
}
