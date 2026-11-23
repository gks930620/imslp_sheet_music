# 런북 — 로컬 데이터를 `data/` 한 곳으로 모으기

> 설정(`application.yml`·`logback-spring.xml`·`.gitignore`)은 이미 새 경로를 기본값으로 쓰도록 바뀌어 있다.
> **폴더 이동만 남았다.** 서버가 DB·업로드·로그를 쥐고 있으므로 **반드시 서버(8104)를 내린 뒤** 실행한다.

## 이동 표

| 지금 (루트) | 이동 후 | 설정 키 |
|---|---|---|
| `data/devdb.mv.db`, `data/devdb.trace.db` | `data/h2/devdb.mv.db` … | `LOCAL_DB_PATH` (기본 `./data/h2/devdb`) |
| `uploads/` | `data/uploads/` | `FILE_UPLOAD_DIR` (기본 `./data/uploads`) |
| `logs/` | `data/logs/` | `LOG_DIR` (비-prod 기본 `data/logs`) |
| `data_backup_*/` | `data/backups/` | 설정 없음 (`.gitignore` 는 이미 `/data/` 로 무시) |

운영(prod)은 영향 없다: `application-prod.yml` 의 `/app/uploads` 와 logback prod 의 `logs/` 는 그대로다.

## 절차 (Git Bash 기준, 저장소 루트에서)

```bash
# 0. 서버 종료 확인 — 8104 가 닫혀 있어야 한다. H2 는 파일을 쥐고 있어 켜진 채 옮기면 DB 가 깨진다.
# 1. 목적지 만들기 (data/h2/devdb.mv.db 가 이미 있다면 설정 변경 직후 테스트·기동이 만든 빈 DB 다 — 아래 mv 가 덮어쓰므로 진짜 DB 가 data/devdb.mv.db 인지 크기로 먼저 확인)
mkdir -p data/h2 data/backups
# 2. 이동 (삭제가 아니라 mv — 같은 드라이브라 즉시 끝난다)
mv data/devdb.mv.db data/h2/
mv data/devdb.trace.db data/h2/ 2>/dev/null || true
mv uploads data/uploads
mv logs data/logs
mv data_backup_* data/backups/
# 3. 서버 기동 (평소 방식)
```

## 검증

1. 기동 로그에 H2 오류가 없고 `http://localhost:8104/` 가 뜬다.
2. 곡 수·판본 수가 이동 전과 같다 (관리자 대시보드).
3. 판본 PDF 하나를 내려받아 열린다 → `data/uploads` 를 읽고 있다는 뜻.
4. `data/logs/application.log` 가 새로 쌓이고 루트에 `logs/` 가 다시 생기지 않는다.
5. 루트에 `uploads/`·`logs/`·`data/devdb*` 가 다시 생겼다면 설정이 안 먹은 것이다 — `.env` 에 옛 경로(`LOCAL_DB_PATH`·`FILE_UPLOAD_DIR`)가 남아 있는지 확인한다.
6. 문제가 생기면 위 `mv` 를 거꾸로 하면 원상복구된다 (설정을 되돌릴 필요 없이 `.env` 로 옛 경로를 주면 된다).

## 이후 정리 (이동이 끝나고 확인된 뒤)

- `.gitignore` 의 옛 규칙 `/uploads/`·`logs/` 는 더 이상 필요 없어지므로 지워도 된다 (`/data/` 가 덮는다. 단 `*.log` 규칙은 남겨 둔다).

## 로그가 커질 때 (SQL 로그)

기본은 SQL 로그가 꺼져 있다. 쿼리를 봐야 할 때만 `sql` 프로파일을 켠다.

```bash
SPRING_PROFILES_ACTIVE=sql ./gradlew bootRun     # 또는 --spring.profiles.active=sql
```

수집을 돌리는 동안에는 켜지 않는다(하루치 수백 MB). 정의: `src/main/resources/application-sql.yml`.
