# tools — 단발성 운영 도구 (빌드에 포함되지 않는다)

`src/` 밖의 단일 파일 자바 도구다. `build.gradle` 의 소스셋에 들어가지 않으므로
애플리케이션 빌드·테스트에 영향이 없다. 필요할 때만 손으로 컴파일해 쓴다.

```bash
H2=~/.gradle/caches/modules-2/files-2.1/com.h2database/h2/2.2.224/*/h2-2.2.224.jar
javac -encoding UTF-8 -cp "$H2" -d /tmp/tools tools/Dump.java    # ⚠️ -encoding UTF-8 필수(한글 메시지)
java -cp "$H2;/tmp/tools" -Ddb=<DB경로> -Dout=data-local.sql Dump
```

| 파일 | 무엇 | 언제 |
|---|---|---|
| `Dump.java` | 로컬 H2 → `data-local.sql`(INSERT 전용, 컬럼명 명시, 토큰 테이블 제외) | 수집 후 덤프 갱신 — `docs/작업자_문서/런북_로컬데이터_덤프.md` |
| `Migrate.java` | 파일 H2 의 컬럼 폭·CHECK 제약 점검·적용(멱등, 진단이 기본) | **옛 파일 DB(`data/h2/devdb`)를 쓸 때만.** 인메모리는 매 기동 스키마를 새로 만들어 불필요 |

⚠️ 둘 다 **서버가 꺼져 있어야** 한다 — H2 파일 DB 는 실행 중 JVM 이 잠근다.
