---
name: railway-deploy
description: 이 프로젝트를 Railway에 배포하는 단계별 절차. "Railway에 배포해줘" 또는 "배포해줘" 요청 시 이 절차를 따른다.
---

# Railway 배포 절차

> 상태(2026-12-07): **운영 서버가 아직 없다.** Railway 프로젝트·서비스·도메인·DB 가 모두 미정이라
> 아래 `<미정>` 자리는 첫 배포 때 주인이 채운다. **배포는 주인이 명시적으로 요청할 때만 실행한다.**

| 항목 | 값 |
|---|---|
| Railway 프로젝트 / 서비스 | `<미정>` |
| 운영 도메인(`APP_BASE_URL`) | `<미정>` |
| DB | Railway MySQL (`SPRING_DATASOURCE_*`) — `<미정>` |
| 파일 저장소 | Railway Storage Buckets (S3 호환, `BUCKET_*`) — `<미정>` |
| 빌드 | 저장소 루트 `Dockerfile` (멀티스테이지: gradle bootJar → temurin 17 JRE) |
| 헬스체크 경로 | `/healthz` (Railway 서비스 설정의 healthcheckPath 에 넣는다) |

---

## 0. 사전 확인 (Prerequisites)

- [ ] `railway whoami` — CLI 로그인 상태. 서비스 연결은 `railway status`
- [ ] 배포 대상 브랜치가 `main` 이고, 배포할 커밋이 **커밋된 상태**인지 (`git status` 깨끗한지)
- [ ] 아래 1~6 체크리스트를 **전부** 통과했는지

---

## 1. 테스트 통과 (배포의 전제)

- [ ] 백엔드 — `./gradlew test -x frontendInstall -x frontendBuild -x copyFrontendBuild`
- [ ] 웹 — `frontend/` 에서 `npm test`
- [ ] 앱 — Flutter 미도입(해당 없음)

> 🚨 **로컬 서버(8104 `bootRun` / 5104 `npm run dev`)가 떠 있으면 `./gradlew build`·`bootJar`·`npm ci`·
> `npm run build` 를 돌리지 않는다** — 실행 중인 jar·`node_modules` 를 덮어써 서버가 깨진다(CLAUDE.md).
> 운영 빌드는 컨테이너 안에서 하므로 로컬 빌드는 필요 없다.

## 2. QA 판정

- [ ] qa 판정이 **통과**인지 확인. 실패 항목이 남아 있으면 배포하지 않고 주인에게 사실을 알리고 확인을 받는다.

## 3. 환경변수 등록 (Railway 서비스 변수 — **이름만** 적는다. 값은 주인이 콘솔에서 넣는다)

**없으면 기동이 실패한다(fail-fast — 의도된 설계):**

- [ ] `SPRING_DATASOURCE_URL` (`jdbc:mysql://...` 이어야 한다. `RailwayDeploymentValidator` 가 MySQL 아니면 기동 중단)
- [ ] `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD`
- [ ] `BUCKET_ENDPOINT` / `BUCKET_ACCESS_KEY_ID` / `BUCKET_SECRET_ACCESS_KEY` / `BUCKET_NAME`
- [ ] `JWT_SECRET_KEY`
- [ ] `KAKAO_CLIENT_ID` / `KAKAO_CLIENT_SECRET` / `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET`
- [ ] `APP_BASE_URL` — OAuth redirect-uri · CORS 허용 출처 · IMSLP User-Agent 가 전부 이 값을 쓴다
      *(2026-12-08: "WebSocket 허용 출처" 를 뺐다 — 게시판·채팅과 함께 websocket 을 걷어내 그 용도가 없어졌다)*
- [ ] `APP_CONTACT_EMAIL` — IMSLP User-Agent 문구에 들어간다. `application-prod.yml` 에 기본값이 없어
      **미설정이면 placeholder 해석 실패로 기동이 깨진다**(수집 클라이언트 빈 생성 시점)

**선택(기본값이 있다):** `PORT`(Railway 자동 주입) · `BUCKET_REGION` · `SEED_ENABLED` ·
`IMSLP_REQUEST_INTERVAL_MS` · `IMSLP_FILE_WAIT_MS` · `ORPHAN_GRACE_HOURS` · `FILE_UPLOAD_DIR` ·
`JAVA_OPTS` · `EDITION_PAGE_RENDER_CONCURRENCY` · `EDITION_PAGE_CACHE_BYTES`

> 🚨 운영 DB 주소·계정은 **환경변수로만** 받는다. yml 에 가짜 기본값을 넣지 않는다(전에 가짜 기본값 4개를 걷어냈다).
> 시크릿 값은 로그·커밋·보고서에 쓰지 않는다 — 이름만 쓴다.

## 4. DB 스키마 / 마이그레이션

- [ ] 운영은 **MySQL + `ddl-auto: update`** 다 → 엔티티에 **새로 생긴 컬럼·테이블은 기동 때 자동 추가**된다.
      (예: `work.description VARCHAR(200)` — 2026-11-27 신설, 자동 생성됨)
- [ ] `update` 가 **하지 않는 것**을 직접 확인한다: 기존 컬럼의 **타입·길이 변경**, 컬럼/테이블 **삭제**,
      제약·인덱스 변경. 길이를 늘린 변경이 이번 라운드에 있으면 운영에 수동 `ALTER` 가 필요한지 적어 둔다.
- [ ] 운영에서 `data-local.sql` 은 **절대 실행되지 않는다** — `spring.sql.init.mode: never` +
      `LocalDbInitModePostProcessor` 가 비(非)H2 URL 이면 환경변수로도 못 켜게 `never` 로 고정한다.
      운영 데이터는 **시드 CSV 로더**(`app.seed.enabled`)로만 들어온다.

## 5. 시드 개인정보 정리 (배포 전 합의 항목)

- [ ] `src/main/resources/seed/composers.csv` · `works.csv` — 운영에 **실제로 적재되는** 유일한 시드다.
      개인정보가 아닌 작품·작곡가 데이터만 들어 있는지 확인한다.
- [ ] `src/main/resources/data-local.sql`(9.2MB, 로컬 덤프) — **운영에서 실행되지는 않지만 jar 안에 함께 실려 간다.**
      `USERS` 111행 등 로컬 계정 데이터가 포함된다. 운영 이미지에서 빼는 쪽이 기본값이고,
      `.dockerignore` 의 `src/main/resources/data-local.sql` 줄이 그 역할을 한다(이미지 9MB 축소 + 운영 산출물에서 제거).
      ⚠️ 이 줄을 지우려면 "왜 운영 이미지에 로컬 계정 덤프가 필요한지" 를 먼저 적는다.
- [ ] `src/test/resources/data-users.sql` — 테스트 전용. `.dockerignore` 의 `src/test/` 로 이미지에 들어가지 않는다.
- [ ] 첫 배포 뒤 운영 DB 에 **로컬 계정이 하나도 없는지** 확인(시드 로더는 사용자 계정을 만들지 않는다).

## 6. 메모리 / 쪽 이미지 렌더 (03 §33-5)

- [ ] `Dockerfile` 의 `JAVA_OPTS` 가 들어 있는지 — `-XX:MaxRAMPercentage=60.0`(기본 25% → 60%),
      `-XX:+ExitOnOutOfMemoryError`, `-Xlog:gc+init=info:stdout`
- [ ] `app.edition.page-render-concurrency` 운영 기본 **2** (`EDITION_PAGE_RENDER_CONCURRENCY` 로 조절)
- [ ] 배포 로그에서 **실제 Heap Max Capacity** 를 읽고 아래 표로 판단한다
      (운영 프로파일은 actuator `metrics` 를 닫아 뒀으므로 로그가 유일한 확인 경로다)

| 로그의 Heap Max Capacity | 판단 | 할 일 |
|---|---|---|
| ≥ 900MB | 동시 3 가능 | `EDITION_PAGE_RENDER_CONCURRENCY=3` 으로 올려도 된다 |
| 500~900MB | 동시 2 유지 | 그대로 둔다 (상주 ~150MB + 캐시 64MB + 126MB×2 ≈ 466MB) |
| < 500MB | 동시 1 로 내린다 | `EDITION_PAGE_RENDER_CONCURRENCY=1`, 필요하면 `EDITION_PAGE_CACHE_BYTES=33554432` |
| < 350MB | 컨테이너가 너무 작다 | 플랜/메모리를 올리거나 §33-5 ③(거대 스캔 서브샘플링)을 senior-dev 에게 올린다 |

- [ ] 디스크도 본다 — 운영은 버킷의 PDF 를 쪽 렌더용으로 **임시 복사**한다(`PdfTempCopyCache`: 최대 4파일·합 400MB).
      컨테이너 임시 디스크에 400MB + 여유가 있어야 한다.

---

## 7. 배포 (Steps)

1. 주인의 **명시적 배포 요청**을 확인한다.
2. 배포할 커밋을 확정한다 — `git log -1` 의 해시를 기록(되돌릴 기준점).
3. `main` 푸시(GitHub 연동 자동 배포) 또는 `railway up` / 콘솔 Redeploy.
4. `railway logs` 를 **끝까지** 지켜본다. 기동 로그에서 확인할 네 줄:
   - `Heap ... Maximum Capacity` (gc+init) → §6 표로 판단
   - `Railway 배포 설정 검증 통과 - bucket: ...` (`RailwayDeploymentValidator`)
   - `시드 적재 완료 - 새 작곡가 N명, 새 곡 N곡, 수록곡 안내 N건 채움, 곡 메타데이터 N건 채움, 곡 설명 N건 채움`
   - `Tomcat started on port ...` 가 Railway 주입 `PORT` 와 같은지

## 8. 배포 후 확인 (Verify)

- [ ] `GET <도메인>/healthz` 200
- [ ] 홈 화면 로딩 · 검색 1건 · 곡 상세 1건
- [ ] 다운로드 1건 (버킷 경로가 살아 있는지)
- [ ] **쪽 이미지 2종** — `GET /api/editions/{id}/pages/1` 을 조판본 1건 + 고해상도 스캔 1건으로 받아 본다.
      200 과 JPEG 가 오는지, 로그에 OOM·503 이 없는지. 스캔은 2~4초가 **정상**이다(디코딩 비용, §33-5).
- [ ] 로그인(카카오·구글) 리다이렉트가 `APP_BASE_URL` 로 돌아오는지
- [ ] **수록곡 안내 7건 재점검 — 아래 §9**

## 9. 🚨 수록곡 안내 7건 — 운영 DB 에서 한 번 더 고쳐야 한다

**왜**: 2026-12 라운드에서 수록곡 안내 사실 오류를 `seed/works.csv` 와 로컬 덤프에서 고쳤다. 그런데 시드 백필
(`SeedType.COLLECTION_GUIDE`)은 **값이 비어 있을 때만** 채우고, 한 번 처리한 곡은 `seed_load` 기록 때문에
다시 돌지 않는다. 즉 **CSV 를 고쳐도 이미 적재된 DB 에는 반영되지 않는다.**

- **운영 DB 를 새로 만드는 첫 배포라면** → CSV 값이 그대로 들어가므로 손댈 것이 없다. 화면에서 1~2건만 눈으로 확인한다.
- **이미 곡이 적재된 DB 에 재배포하는 경우라면** → 아래 6곡을 **관리 화면(곡 수정)에서 직접** 고친다.

| 곡(제목으로 찾는다) | 비고 |
|---|---|
| **월광 소나타** | 🚨 **가장 급하다** — 틀린 안내문이 주인이 승인한 **곡 설명과 한 화면에서 정면으로 모순**된다 |
| 서정 소품집 3권 Op.43 | |
| 그노시엔느 | |
| 안나 막달레나 바흐를 위한 음악 수첩 | |
| 체르니 리틀 피아니스트 | |
| 뒤베르누아 초급 연습곡 | |
| (스페인 모음곡 1번) | **무변경 확정** — 고치지 않는다. 값이 맞는지만 눈으로 확인 |

> ⚠️ **id 로 찾지 마라.** 로컬 DB id(21·30·34·6·108·111·96)와 `works.csv` 의 `seq`(21·30·34·6·51·107·96),
> 운영 DB id 는 **서로 다르다**. 제목 또는 IMSLP 주소로 찾는다. 고칠 문구의 정답은 `seed/works.csv` 의
> `collection_guide` 칸이다 — 거기서 복사한다.

> 🚨 **관리 화면 저장은 전체 교체(PUT)다.** `WorkSaveDTO` 의 칸을 **안 실어 보내면 그 값이 조용히 지워진다.**
> 특히:
> - **`description`(곡 설명)** — 이번에 들어간 주인 승인 문구다. 수록곡 안내만 고치려고 설명 칸을 비워 보내면 **사라진다.**
> - **`section`(악기 구분)** — 생략하면 `PIANO` 로 되돌아간다.
> - 그 외 `composerId`·`titleKo`·`titleOriginal`·`catalogNumbers`·`aliases`·`level`·`compositionYear`·
>   `musicalKey`·`movements`·`movementPageGuide`·`imslpUrl`·`hidden` 도 같다.
>
> → **저장 전**에 폼이 기존 값을 전부 담고 있는지 확인하고, **저장 후** 곡 상세에서 **설명과 수록곡 안내가 둘 다
> 남아 있는지** 눈으로 확인한다. 한 곡 고치고 확인, 그다음 곡으로 간다(6곡을 몰아서 저장하지 않는다).

## 10. 되돌리기 (Rollback — 배포 전에 읽는다)

1. Railway 콘솔 → 서비스 → **Deployments** → 직전 성공 배포 → **Redeploy**
   (CLI: `railway redeploy`. 이전 이미지를 다시 띄우는 것이라 수십 초면 돌아온다)
2. 되돌릴 기준 커밋은 §7-2 에서 기록해 둔 해시다.
3. **스키마는 되돌아가지 않는다** — `ddl-auto: update` 가 추가한 컬럼(`work.description` 등)은 그대로 남는다.
   추가된 컬럼은 nullable 이라 **이전 버전 코드도 정상 동작**한다(Hibernate 는 모르는 컬럼을 무시한다). 손대지 않는다.
4. 관리 화면으로 고친 데이터(§9)는 코드 롤백으로 되돌아가지 않는다 — 데이터는 데이터로 고친다.

## 11. 트러블슈팅

| 증상 | 원인 / 해결 |
|---|---|
| 기동 즉시 `운영(prod) 데이터소스가 MySQL 이 아닙니다` | `SPRING_DATASOURCE_URL` 누락/오타 — `jdbc:mysql://` 로 시작해야 한다 |
| 기동 즉시 `필수 버킷 설정이 누락되었습니다: [...]` | 메시지에 찍힌 `BUCKET_*` 변수를 등록 |
| `Could not resolve placeholder 'APP_CONTACT_EMAIL'` / `'APP_BASE_URL'` | 그 변수를 등록(§3). prod yml 에 기본값이 없다 |
| 헬스체크 실패인데 앱 로그는 정상 | Railway healthcheckPath 가 `/healthz` 인지, 앱이 주입된 `PORT` 로 리슨하는지 |
| 쪽 이미지에서 컨테이너 재시작 반복 | 힙 부족(OOM → `ExitOnOutOfMemoryError`). `EDITION_PAGE_RENDER_CONCURRENCY=1` + `JAVA_OPTS` 조정(§6) |
| 쪽 이미지 503 `Retry-After: 2` 가 자주 난다 | 동시 렌더 상한에 걸린 것. 힙에 여유가 있으면 상한을 올린다(§6 표) |
| 브라우저 콘솔에 CORS 오류 | `APP_BASE_URL` 이 실제 접속 도메인과 다르다(`app.cors.allowed-origins` 가 이 값을 쓴다) |
| 곡은 보이는데 다운로드가 404 | 버킷에 파일이 없다. 로컬 `data/uploads/` 는 git 에 없다(남의 저작물) — 업로드 경로를 따로 옮긴다 |
