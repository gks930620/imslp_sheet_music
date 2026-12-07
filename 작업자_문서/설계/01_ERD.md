# 01. ERD / DB 스키마 — 쉬운악보 1차 (피아노 독주)

> 작성일: 2026-09-06 / 작성: senior-dev
> 기준: `docs/기획/01_MVP_피아노_기획서.md` (§0-3 용어·상태, §2·§3 흐름, §9·§9-1), `02_저작권_판정_지침.md`, `03_1차_큐레이션_곡목록.md` (§0 표 규칙, §9 시드 가정), `docs/설계/00_IMSLP_수집_조사.md`, 화면 정의서 00~07, `code-convention` 스킬(§4-1 PK Long, §5-2 로컬 H2 휘발/운영 MySQL, §5-3 파일 버킷)
> 짝 문서: `02_API_명세서.md`(응답 DTO), `03_기술결정.md`(구현 방식)
> 대상 DB: 로컬/테스트 **H2(MySQL 모드, ddl-auto create)**, 운영 **MySQL 8(ddl-auto update)**. 스키마는 JPA 엔티티 어노테이션이 원본이며, 이 문서는 그 엔티티가 만들어야 할 결과를 적은 것이다.

---

## 0. 한눈에 보는 관계

```
composer 1 ──< composer_alias
composer 1 ──< work 1 ──< work_alias
                  │  1 ──< work_catalog_number
                  │  1 ──< edition >── 0..1 files (pdf_file_id)
                  │         │      >── 0..1 files (preview_file_id)
                  │         │  1 ──< download_log
                  │  0..1 ─── edition (work.recommended_edition_id)   ← 곡당 추천 판본 1개
                  └──< download_log
crawl_job 1 ──< crawl_item >── 0..1 work
work      1 ──< work_recommendation_log >── 0..1 edition   ← 추천 근거·이력 (2026-09-21, §3-13)
users (기존) 1 ──< work_favorite      >── work          ← 즐겨찾기 (2026-09-20, §3-11)
users (기존) 1 ──< user_work_download >── work          ← 받은 악보 (곡 단위 한 줄, §3-12)
                              └──────── 0..1 edition (last_edition_id)
users (기존)  — user_roles 에 'ADMIN' 역할 추가(시드)
files (기존)  — ref_type 에 EDITION 추가, file_usage 는 ATTACHMENT(PDF)/THUMBNAIL(미리보기) 재사용
```

- 신규 테이블 12개: `composer`, `composer_alias`, `work`, `work_alias`, `work_catalog_number`, `edition`, `download_log`, `crawl_job`, `crawl_item`, **`work_favorite`**, **`user_work_download`**, **`work_recommendation_log`**
- 기존 테이블 변경 2개: `files`(enum 값 추가만, 컬럼 변경 없음), `user_roles`(시드에 ADMIN 1건)
- 커뮤니티·채팅 테이블은 손대지 않는다(01 §9 8-2).

---

## 1. 공통 규칙

| 항목 | 규칙 |
|---|---|
| PK | 전부 `id BIGINT` + `IDENTITY` (컨벤션 §4-1). 외부 노출 id 도 Long — 공개 리소스(곡·작곡가·판본)는 열거돼도 무해하고, 관리 API 는 ADMIN 인가로 막는다 |
| FK | JPA `@ManyToOne(fetch = LAZY)` + DB FK 제약. 삭제 순서는 서비스가 책임진다(cascade 는 `work → work_alias / work_catalog_number` 만 JPA cascade, 나머지는 명시 삭제) |
| 시각 | 새 테이블은 전부 `Instant`(UTC) — 컬럼 `TIMESTAMP(6)`(MySQL `DATETIME(6)`). `spring.jpa.properties.hibernate.jdbc.time_zone=UTC` 로 H2/MySQL 동일하게 저장. 기존 모듈의 `LocalDateTime` 은 손대지 않는다 |
| 문자열 | `VARCHAR(n)` 만 쓴다(`@Column(length = n)`). `TEXT`/`@Lob` 없음 — 1,000자 이내로 전부 충분하다 |
| enum | 전부 `@Enumerated(EnumType.STRING)` + `VARCHAR(30)` |
| 예약어 회피 | `value`(H2 예약어) → `catalog_value`, `key` → `musical_key`, `mode` → `item_mode`, `usage` → 기존과 같이 `file_usage` |
| 인덱스 이름 | `idx_{테이블}_{컬럼}`, 유니크 `uk_{테이블}_{컬럼}` (`@Table(indexes=…, uniqueConstraints=…)`) |
| 정규화 컬럼 | 검색 대상 문자열마다 `*_normalized` 짝 컬럼을 둔다(§2). 엔티티가 원문을 바꿀 때 항상 함께 갱신(엔티티 도메인 메서드 안에서 `SearchNormalizer` 호출) |
| 생성/수정 시각 | `created_at`, `updated_at` — `@PrePersist/@PreUpdate` (기존 패턴). **예외 하나: `user_work_download.created_at`** — 넣기가 네이티브 문장(03 §26)이라 `@PrePersist` 가 돌지 않는다. 그래서 그 표만 **엔티티 생성자**가 채운다(03 §26-4) |

---

## 2. 검색 정규화 규칙 (`SearchNormalizer.normalize`)

기획 F2-4(대소문자·공백·구두점 무시)와 03 §9 가정(악센트 무시)을 한 함수로 고정한다. **저장할 때와 검색할 때 같은 함수**를 쓴다.

```
normalize(s):
  1. null/blank → ""
  2. 유니코드 NFD 분해 → 결합 문자(\p{M}) 제거   → "Für" → "Fur", "Frédéric" → "Frederic"
     (한글 음절은 NFD 로 자모 분해되므로) 3. NFC 재결합       → "월광" 이 다시 음절로
  4. NFD 로 분해되지 않는 문자 치환표: ß→ss, ø→o, Ø→o, ł→l, Ł→l, æ→ae, œ→oe, đ→d, ð→d, þ→th, ı→i
  5. 소문자(Locale.ROOT)
  6. 문자(\p{L})·숫자(\p{N}) 이외 전부 제거   → 공백, 마침표, 쉼표, 하이픈, 아포스트로피, 슬래시, ♯♭#, 괄호 삭제
```

예: `Op. 27, No. 2` → `op27no2` / `BWV 846` → `bwv846` / `K.545` → `k545` / `Beethoven, Ludwig van` → `beethovenludwigvan` / `엘리제를 위하여` → `엘리제를위하여` / `Fantaisie-impromptu` → `fantaisieimpromptu` / `C-sharp minor` → `csharpminor`

검색어도 같은 함수로 **단어별** 정규화한다(공백으로 나눈 뒤 각 단어 normalize, 빈 단어 제거). 매칭 규칙은 `02_API_명세서.md` §3-1.

초성 검색은 2차(01 §9 8-4) — 정규화 컬럼에 초성 컬럼을 추가하면 되도록 구조는 열어 둔다.

---

## 3. 테이블 정의

### 3-1. `composer` — 작곡가

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| name_ko | VARCHAR(100) | Y | 한글 표기. **수집이 만든 작곡가는 비어 있을 수 있다**(관리자가 채움). 관리자 등록/수정 API 에서는 필수(검증은 API 계층) |
| name_ko_normalized | VARCHAR(100) | Y | |
| name_original | VARCHAR(200) | N | IMSLP 원어 표기 "성, 이름" (`Beethoven, Ludwig van`) |
| name_original_normalized | VARCHAR(200) | N | **UNIQUE** — 중복 등록 판정 키(`Chopin, Frederic` 과 `Chopin, Frédéric` 을 같은 작곡가로) |
| birth_year | INT | Y | |
| death_year | INT | Y | 저작권 판정 근거(02 규칙 1) |
| nationality | VARCHAR(100) | Y | |
| imslp_url | VARCHAR(500) | Y | `https://imslp.org/wiki/Category:성,_이름` |
| created_at / updated_at | TIMESTAMP(6) | N | |

인덱스: `uk_composer_name_original_normalized`, `idx_composer_name_ko`(가나다 정렬), `idx_composer_name_ko_normalized`.

### 3-2. `composer_alias` — 작곡가 검색용 별칭

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| composer_id | BIGINT FK→composer | N | |
| alias | VARCHAR(200) | N | 원문 표기 (`차이코프스키`, `Tchaikovski`) |
| alias_normalized | VARCHAR(200) | N | |
| created_at | TIMESTAMP(6) | N | |

인덱스: `uk_composer_alias(composer_id, alias_normalized)` — 같은 작곡가 안 중복 금지, `idx_composer_alias_normalized`.

### 3-3. `work` — 곡

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| composer_id | BIGINT FK→composer | N | |
| section | VARCHAR(30) | N | **2026-09-10 추가, 2026-09-23 값 변경 경로 신설(§9-4).** enum `Section`: `PIANO / VIOLIN / ORCHESTRA`. **곡은 정확히 하나의 구분에 속한다**(기획 04 §5). 기본값 `PIANO`(`@ColumnDefault("'PIANO'")`). **값을 바꾸는 경로 둘**(2026-09-23, 기획 04 §9 8-7 "구분을 여는 시점"): ① **새 곡 생성** — 관리 저장(§4-8)에서 관리자가 직접 고르거나, 수집이 그 수집 작업의 대상 구분(`crawl_job.target_section`, §3-8)으로 배정한다(기본 `PIANO`, 생략 시 옛 동작과 동일) ② **관리자가 기존 곡을 §4-8 로 수정**할 때(주로 `NOT_PIANO_SOLO` 숨김 곡을 사람이 보고 구분을 정하는 8-7 절차). **수집은 이미 있는 곡(ATTACH/REFRESH)의 section 을 절대 바꾸지 않는다** — 새로 만들 때만 정한다. `hidden_reason = NOT_PIANO_SOLO` 로 숨긴 **기존** 곡은 여전히 `PIANO` 그대로다: 그 값을 자동으로 바꾸는 배치는 없다(기획 04 §2-2, "곡마다 사람이 본다"). 계약은 02 §0-7·§4-8 |
| title_ko | VARCHAR(300) | Y | 한국어 대표 제목. 비면 "보완 필요" |
| title_ko_normalized | VARCHAR(300) | Y | |
| title_original | VARCHAR(300) | N | 원어 제목(IMSLP Work Title) |
| title_original_normalized | VARCHAR(300) | N | |
| level | VARCHAR(30) | Y | enum `Level`: `BEGINNER / ELEMENTARY / INTERMEDIATE / ADVANCED`. **NULL = 난이도 미정** |
| composition_year | VARCHAR(20) | Y | IMSLP 원문이 `1830-31` 같은 범위라 문자열 |
| musical_key | VARCHAR(300) | Y | 조성. **2026-09-23 — 50 → 300 확장(§9-6, 실데이터 사고)**: IMSLP `Key` 필드가 "C major" 처럼 짧지 않고 라흐마니노프 Op.23 처럼 문장형일 때가 있어 옛 50자 컬럼이 곡 전체의 수집 트랜잭션을 롤백시켰다 |
| movements | VARCHAR(500) | Y | 악장 구성(자유 문장) |
| movement_page_guide | VARCHAR(500) | Y | 악장 페이지 안내(관리자 입력) |
| collection_guide | VARCHAR(500) | Y | **2026-09-08 추가.** 수록곡 안내(01 §0-3, §2 F3-2). 곡 번호 기준 완성 문장이며 시드(`works.csv`)로 들어온다 — 출처는 `03_1차_큐레이션_곡목록.md` §10. **값이 비어 있지 않으면 그 곡은 "묶음 악보"** 다(03 §10-1) — 검색 항목의 `scopeNote`(02 §2-2)와 곡 상세의 수록곡 안내가 이 값 하나로 갈린다. `movement_page_guide`(쪽수 기준·추천 판본이 바뀌면 틀려짐)와 **별개 필드**다 |
| description | VARCHAR(200) | Y | **2026-11-27 추가.** 곡 설명 — 우리가 직접 쓴 한국어 1~2문장(기획 `01` §18-4). 곡 상세에서 별칭 줄 아래·추천 판본 카드 위에 한 단락으로 보인다(02 §3-3). **길이 200 은 곧 API 상한**이다(02 §0-6) — 실제 원고 103곡은 52~126자(평균 90)라 1.6배 여유다. 더 길게 잡지 않는 이유는 화면에서 **받기 버튼을 밀어내지 않는 것**이 이 값의 조건이기 때문이다(기획 §18-4-2). 줄바꿈·링크·서식 없음. 시드(`works.csv`)로 들어오고 관리자가 §4-8 로 고친다. `collection_guide`(그 악보에 무엇이 들어 있나)와 **다른 칸**이다 — 이쪽은 곡 자체의 성격·난이도다 |
| imslp_url | VARCHAR(500) | Y | **정규 형태 UNIQUE**(NULL 허용 — MySQL/H2 모두 NULL 중복 허용). 수집·시드 동일성 키. 정규 형태 = `https://imslp.org/wiki/` + 퍼센트 디코딩한 제목(공백→`_`) — `02_API_명세서.md` §6-1 |
| hidden | BOOLEAN | N | 기본 false. 숨김이면 사용자 화면 어디에도 안 나옴 |
| hidden_reason | VARCHAR(30) | Y | enum `HiddenReason`: `NOT_PIANO_SOLO`(피아노 대상 수집이 편성 불일치로 자동 숨김) / **`NOT_VIOLIN_ENSEMBLE`**(2026-09-23 신설 — 바이올린 대상 수집이 편성 불일치로 자동 숨김, §9-5). 관리자가 직접 숨기면 NULL. **null 이 아닌 값은 전부 "수집이 붙인 사유"라는 뜻**이다 — `reopenIfCrawlerHid` 가 이 성질(관리자 숨김은 항상 NULL)에 기대어 "수집이 숨긴 것만 수집이 푼다"를 판정한다(02 §6-11·§6-12) |
| recommended_edition_id | BIGINT FK→edition | Y | **추천 판본(곡당 0~1)**. 순환 FK 지만 Hibernate 가 테이블 생성 후 ALTER 로 제약을 건다. 곡 삭제 시 서비스가 먼저 NULL 로 만든 뒤 판본 삭제 |
| recommended_edition_reviewed | BOOLEAN | N | **2026-09-08 추가.** 기본 false. **지금 추천 판본이 사람 눈을 통과했는가**(기획 §F6-4 "확인함", 공개 기준 §8-17). `recommended_edition_id` 가 **바뀌거나 NULL 이 되면 false 로 초기화**한다 — 확인한 것은 "그 판본"이 아니라 "지금 추천"이다. "누가·언제"는 남기지 않는다: 답이 추천 변경으로 곧바로 무효가 되므로 이력이 아니라 상태다. 계약은 02 §5-6-1 |
| download_count | BIGINT | N | 기본 0. 곡 누적 다운로드(판본 합계를 비정규화). 정렬용. 원본은 `download_log` |
| created_at / updated_at | TIMESTAMP(6) | N | |

인덱스: `idx_work_composer(composer_id)`, `uk_work_imslp_url(imslp_url)`, `idx_work_title_ko_normalized`, `idx_work_title_original_normalized`, `idx_work_download_count`, `idx_work_updated_at`(관리 목록 정렬), `idx_work_hidden`.

> `LIKE '%…%'` 는 B-tree 인덱스를 못 타지만 1차 규모(수백 곡)에서는 풀스캔이 밀리초다. 정규화 컬럼 인덱스는 정확·전방 일치(일치도 정렬)와 유니크용이다.
>
> **2026-09-07 재확인(senior-dev).** 실제 수집으로 드러난 규모는 **곡 수백 · 판본 수만**이다(곡 1개당 판본 70개, 20곡 1,792개 → 300곡이면 25,000개).
> 이 비대칭이 중요하다: 검색·목록의 `LIKE` 풀스캔은 여전히 `work`(수백 행) 위에서만 돌고 `edition` 은 검색 경로에 없으므로 **문제가 아니다**.
> 규모가 깨뜨리는 것은 **판본을 곡 단위로 통째로 읽는 자리**뿐이다 — 곡 상세 `otherEditions`(02 §3-3 에서 잘라 냄),
> 관리 곡 목록의 `editionCount`(판본 전량 로드 금지, `count(*) group by work_id` 프로젝션으로), 자동 판정 §5-11(트랜잭션 청크, 03 §16).

**추천 후보(candidate)** 는 컬럼이 아니라 계산값이다 (2026-11-24 개정): `kind = COMPLETE_SCORE AND scope = COMPLETE AND pdf_file_id IS NOT NULL` 이고 **자필 원고 아님 · `non_solo = false` · 설명 문턱 통과**(= `PracticeRanking.isPracticeCandidate`) 인 판본 중 **`PracticeRanking.order()` 첫 번째**(계층 → `imslp_download_count` 내림차순 → id). `recommended_edition_id` 가 있으면 후보를 표시하지 않는다. (컬럼으로 두면 "파일 받아오기" 뒤 갱신 누락이 생긴다.)

> **~~`imslp_download_count` 최대(동률이면 id 최소)~~ 는 폐기됐다 (2026-11-24, 02 §13-14).** 다운로드 수는 **같은 계층 안의 동점 처리로만** 쓴다. 옛 규칙은 월광에서 배지로 #32718(77,476회 교정 인쇄본)을 가리키고 자동 지정은 #926972(2024년 CC BY-SA 조판)을 골라 **같은 화면이 두 답을 보여 줬다.** 규칙은 `EditionDtoAssembler.candidateOf` **한 곳**에 있고 곡 상세(02 §4-7)·판본 단건(02 §5-4)이 그 함수를 공유한다. 검증: `RecommendCandidateBadgeIntegrationTest`.

> **추천 자동 지정(02 §5-11)** 은 이 후보 규칙에 `korea_copyright = FREE` 를 **더한** 것으로 고른다. 화면의 후보 표시(§4-7 `candidateEditionId`)는 판정 전에도 관리자에게 "이걸 추천으로 세우면 된다"를 보여줘야 하므로 판정 조건이 없지만, 자동 지정은 곡을 `READY` 로 만들어 **다운로드를 여는 행위**라 판정된 판본만 고른다.

> **2026-11-24 계약 변경 (senior-dev, 02 §13-14) — 배지·자동 지정이 같은 순위를 쓴다.**
> 위 문단의 "후보 규칙 + FREE" 라는 설명이 그대로 다시 맞다. 셋은 **같은 비교자(`PracticeRanking.order()`)와 같은 성질 문턱을 공유하고 문턱 하나씩만 다르다**:
> 공개 `imslpCandidateEdition`(02 §3-3-2) = 성질 문턱만(파일 유무 무관, 준비 중 곡에는 파일이 없다) → **관리자 배지 `candidateEditionId`** = + 파일 있음("지금 세울 수 있는 것")
> → **추천 자동 지정**(02 §5-11) = + `korea_copyright = FREE`(곡을 `READY` 로 만들어 다운로드를 여는 행위라 판정된 판본만).
> 그래서 배지와 자동 지정이 **갈라지는 경우는 순위 1위가 아직 판정 전일 때 하나뿐**이고, 그건 사고가 아니라 배지의 목적이다 —
> 판정 전에도 관리자에게 "이걸 판정해서 세우면 된다"를 가리킨다. 배지에 `FREE` 문턱을 더하면 그 안내가 사라진다
> (`RecommendCandidateBadgeIntegrationTest#badge_keeps_the_unjudged_rank_one_while_auto_assignment_skips_it` 가 이 한 가지를 명시적으로 못 박아
> 뒷사람이 버그로 오해해 문턱을 더하지 않게 한다).

> **큐레이션 노출 순서 열은 두지 않는다 — 두 번째 확인 (2026-12-07 senior-dev, 02 §3-1 정렬 4-b).**
> 검색에서 "작곡가가 걸린 곡" 의 2순위 정렬이 기획 04 §4-A-3 의 **"큐레이션 노출 순서(입문 → 고급)"** 로 요구됐다.
> 2026-09-08 에 인기곡 tie-breaker 로 같은 질문이 왔고 **`level` 로 대신한다**고 결정했다(03 §18, 근거 5개).
> 그 근거는 이번에도 한 글자도 바뀌지 않았고 **오히려 세졌다**: ⑴ `seq` 는 `works.csv`(시드 103곡)에만 있고
> **수집으로 들어온 수천 곡에는 영원히 없다** — 검색 결과의 모집단은 시드가 아니다. ⑵ 기획 문장 자신이 그 키를
> "입문 → 고급" 으로 풀어 썼다. ⑶ 열을 만들면 엔티티가 바뀌어 Q클래스가 재생성된다(03 §17-5 의 드리프트 위험).
> **그래서 `work` 에 새 컬럼이 없다 — 이번 변경의 스키마 영향은 0 이다.**

### 3-4. `work_alias` — 곡 별칭

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| work_id | BIGINT FK→work | N | |
| alias | VARCHAR(200) | N | 원문 (`월광`, `Moonlight Sonata`) |
| alias_normalized | VARCHAR(200) | N | |
| source | VARCHAR(30) | N | enum `AliasSource`: `ADMIN / SEED / IMSLP`(수집이 Alternative Title·Name Aliases·`span[title=ko]` 에서 가져온 것) |
| created_at | TIMESTAMP(6) | N | |

인덱스: `uk_work_alias(work_id, alias_normalized)` — 같은 곡 안 중복은 DB 가 막고(→409), **다른 곡과의 겹침은 허용**(01 F5-2). `idx_work_alias_normalized`.

### 3-5. `work_catalog_number` — 작품번호

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| work_id | BIGINT FK→work | N | |
| catalog_value | VARCHAR(100) | N | 표시 원문 (`Op.27 No.2`, `WoO 59`, `K.331/300i`) — `value` 는 H2 예약어라 이 이름 |
| catalog_value_normalized | VARCHAR(100) | N | `op27no2` |
| sort_key | VARCHAR(600) | N | 작품번호 순 정렬용: normalized 값의 숫자 구간을 6자리 0-패딩 (`op000027no000002`, `bwv000846`). 문자열 정렬로 `Op.9 < Op.10` 이 되게. **길이는 원문(100)이 아니라 팽창 후 기준**(2026-09-08 개정 — 아래) |
| sort_order | INT | N | 곡 안 표시 순서(0부터). 0번이 대표 작품번호(다운로드 파일명·정렬에 사용) |
| created_at | TIMESTAMP(6) | N | |

인덱스: `uk_work_catalog(work_id, catalog_value_normalized)`, `idx_work_catalog_normalized`.

> **`sort_key` 는 파생값이라 저장을 깨뜨리면 안 된다 (2026-09-08, senior-dev — 결함 6 테스트 중 발견).**
> `catalog_value` 상한은 100자(02 §0-6)인데 `sort_key` 는 숫자 구간을 **6자리로 0-패딩**하므로 값이 **길어진다**.
> `"Op.1 Op.1 …"`(99자, 숫자 20개)면 `op000001` 20개 = 160자로 부풀어 `VARCHAR(120)` 을 넘고,
> **검증을 통과한 정상 입력이 500**(`DataIntegrityViolationException`)이 된다 — qa 결함 D3 와 같은 모양이다.
> 최대 팽창은 100자 원문이 350자(`a1a1…` 처럼 1자리 숫자 50개 → 각 6자)라 **컬럼을 `VARCHAR(600)`** 으로 두고,
> 계산 결과가 그보다 길면 **잘라서 쓴다**(잘린 정렬 키는 정렬이 뭉개질 뿐 데이터를 잃지 않는다).
> 반대로 사용자에게 보이는 원문 상한을 내부 정렬 구현에 맞춰 줄이는 방향은 버린다 — 설명할 수 없는 제약이 된다.
> 계약 검증: `AdminSaveLengthValidationIntegrationTest#work_catalogNumber_maxLength_andDerivedSortKeyDoesNotOverflow`.

### 3-6. `edition` — 판본 (= IMSLP 파일 1개 = PDF 1개)

> **2026-11-23 추가 컬럼(§9-10, 02 §13-6)**: `non_solo BOOLEAN NOT NULL DEFAULT FALSE`(혼자 칠 수 없는 판본 표시) · `imslp_image_type VARCHAR(50) NULL`(IMSLP `Image Type` 거울 필드). `work_recommendation_log` 에는 `batch_id VARCHAR(36) NULL`(재선정 실행 단위, §3-13).

IMSLP 의 `div.we` 블록 하나에 파일이 여러 개면 파일마다 행을 만든다(01 §0-3: 판본 = PDF 파일 하나). 편집자·출판사 정보는 행마다 복사한다.

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| work_id | BIGINT FK→work | N | |
| kind | VARCHAR(30) | N | enum `EditionKind`: `COMPLETE_SCORE`(전체 악보) / `PARTS`(파트보) / `ARRANGEMENT`(편곡). 수집 매핑: `tabScore1`→COMPLETE_SCORE, `tabScore3`(Parts)→PARTS, `tabArrTrans`→ARRANGEMENT |
| scope | VARCHAR(30) | N | enum `EditionScope`: `COMPLETE`(전곡) / `MOVEMENT`(특정 악장·발췌). 수집: `h4` 가 없거나 `"Complete"` 완전 일치(대소문자 무시)거나 **`version`/`versions` 단어 포함**(2026-09-23, §9-7 — IMSLP 가 전곡을 판(版)별 탭으로 묶는 관례, 예: "2nd version, S.172")이면 COMPLETE, 그 외 MOVEMENT |
| movement_number | INT | Y | scope=MOVEMENT 일 때 악장 번호. **관리자 입력은 필수**, 수집은 헤딩에서 `(No.N)`/`N.` 을 못 읽으면 NULL |
| section_label | VARCHAR(200) | Y | 수집이 읽은 IMSLP 섹션 헤딩 원문(`Adagio sostenuto (No.1)`, `Selections`). movement_number 가 없을 때 표시 폴백 |
| imslp_description | VARCHAR(300) | Y | 파일 설명 원문(`Complete Score`, `1. Adagio sostenuto`) |
| publisher | VARCHAR(300) | Y | 출판사 정보(수집은 Pub. Info 원문 전체) |
| publish_year | INT | Y | |
| plate_number | VARCHAR(100) | Y | |
| editor | VARCHAR(200) | Y | 편집자. IMSLP 원문에서 `<br>` 로 나뉜 공동 편집자·판 표기는 `"; "` 로 이어 저장한다(2026-09-23, §9-8) |
| arranger | VARCHAR(200) | Y | 편곡자(02 규칙 2 — 판정 근거). 편곡 판본에서 수집. `<br>` 처리는 `editor` 와 같다(§9-8) |
| scanner | VARCHAR(200) | Y | 스캔 제공자(`scanned by X` / `typeset by editor`) |
| imslp_file_id | VARCHAR(20) | Y | IMSLP 파일 번호 원문(`00014`, 앞자리 0 포함). **UNIQUE(NULL 허용)** — "파일당 평생 1회" 키. 관리자 직접 등록 판본은 NULL |
| imslp_original_file_name | VARCHAR(300) | Y | `Beethoven, L.v. - Piano Sonata 14.pdf` — HTML↔위키텍스트 조인 키 |
| imslp_file_url | VARCHAR(500) | Y | 사용자에게 보여줄 IMSLP 파일 페이지 = `https://imslp.org/wiki/Special:ImagefromIndex/{id}` (IMSLP 가 파일명에 거는 링크와 동일) |
| imslp_copyright_text | VARCHAR(200) | Y | IMSLP 표기 원문 (`Public Domain`, `Creative Commons Attribution-ShareAlike 4.0`) |
| imslp_license_code | VARCHAR(30) | Y | enum `LicenseCode`: `PD / CC0 / CC_BY / CC_BY_SA / CC_BY_NC / CC_BY_NC_SA / CC_BY_NC_ND / OTHER` (00 조사 §1-4 정규화). 수집 파일 수신 허용 = `PD, CC0, CC_BY, CC_BY_SA` |
| imslp_download_count | INT | Y | IMSLP 누적 다운로드 수(수집값). **추천 후보 산정에서는 같은 계층 안의 동점 처리로만 쓴다**(2026-11-24, §3-3 · 02 §13-1 — 이 값만으로 1위를 고르지 않는다) · 다른 판본 정렬 |
| page_count | INT | Y | 쪽수. 업로드 시 PDFBox 로 자동, 수집 시 HTML `N pp.`, 관리자 수정 가능 |
| pdf_file_id | BIGINT FK→files | Y | PDF 바이트 메타(기존 `files`, ref_type=EDITION, file_usage=ATTACHMENT). NULL = 파일 없음 |
| preview_file_id | BIGINT FK→files | Y | 첫 페이지 PNG(ref_type=EDITION, file_usage=THUMBNAIL). NULL = 미리보기 준비 중 |
| korea_copyright | VARCHAR(30) | N | enum `KoreaCopyright`: `FREE / RESTRICTED / UNKNOWN`. 기본 **UNKNOWN** |
| copyright_note | VARCHAR(1000) | Y | 판정 메모. FREE/RESTRICTED 일 때 필수(API 검증) |
| copyright_judged_at | TIMESTAMP(6) | Y | 마지막 판정 시각 |
| copyright_judged_by | VARCHAR(100) | Y | 판정한 관리자 username. **자동 판정(02 §5-11)은 고정 센티널 `system:auto`** — username 에는 `:` 가 못 들어가므로 사람 판정과 절대 겹치지 않고, 되돌리기(§5-12) 대상을 이 값 하나로 고를 수 있다 |
| cc_license_name | VARCHAR(100) | Y | 사용자 표시용 (`CC BY-SA 4.0`) |
| cc_attribution | VARCHAR(200) | Y | 표기할 저작자 |
| file_fetch_status | VARCHAR(30) | Y | enum `FileFetchStatus`: `QUEUED / FETCHING / FAILED`. NULL = 요청 없음/완료 |
| file_fetch_error | VARCHAR(300) | Y | 마지막 받아오기 실패 사유 |
| file_fetched_at | TIMESTAMP(6) | Y | 수집/받아오기로 파일을 얻은 시각 |
| admin_edited_at | TIMESTAMP(6) | Y | **2026-09-07 추가.** 관리자가 §5-3 으로 이 판본을 저장한 마지막 시각. NULL = 아직 사람이 손대지 않음(수집이 만든 그대로). **재수집이 관리자 편집 필드를 덮을지 판단하는 유일한 근거**(02 §6-12). §5-9 저작권 판정으로는 찍지 않는다 — 판정은 편집이 아니고, 표기 원문은 계속 IMSLP 를 따라가야 라이선스 강등 회수(02 §6-12 (2))가 작동한다 |
| download_count | BIGINT | N | 기본 0. 우리 서비스 다운로드 수 |
| created_at / updated_at | TIMESTAMP(6) | N | |

인덱스: `idx_edition_work(work_id)`, `uk_edition_imslp_file_id(imslp_file_id)`, `idx_edition_korea_copyright(korea_copyright)`(대기함), `idx_edition_pdf_file(pdf_file_id)`.

`files` 와의 관계: **재사용한다**(별도 파일 테이블을 만들지 않음). 이유는 `03_기술결정.md` §2. 정합성 규칙: `pdf_file_id`/`preview_file_id` 가 가리키는 `files` 행은 `ref_type = EDITION`, `ref_id = edition.id`. 업로드 직후(판본 저장 전)에는 `ref_id = 0` 임시 상태이며 판본 저장 시 연결한다(컨벤션 §5-3-1 ①). 판본 삭제·파일 교체 시 `files` 행과 바이트를 함께 지운다(②). 24시간 지난 `ref_id = 0` 파일은 기존 orphan 배치가 정리한다(③).

### 3-7. `download_log` — 다운로드 기록

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| edition_id | BIGINT FK→edition | **Y** | **2026-09-08 개정**: 판본 삭제 시 로그를 지우지 않고 이 값만 `NULL` 로 만든다 |
| work_id | BIGINT FK→work | N | 비정규화. **로그의 주인은 곡이다** — 판본 삭제 후에도 곡 단위 집계를 유지하기 위한 것이며(조회 편의가 아니다), 곡 삭제 시에만 로그를 지운다 |
| downloaded_at | TIMESTAMP(6) | N | |

> **`download_log` 가 원장이고 `work.download_count` 는 그 합계 캐시다 (2026-09-08 확정, senior-dev — qa 3차 결함 8).**
> 4번 받은 판본을 지우면 `work.download_count` 는 4인데 로그는 0행이 되어, **인기곡 정렬(02 §3-2)** 과
> **대시보드 `monthlyDownloads`(02 §4-1)** 가 같은 사건을 다르게 셌다(실측 13 → 9).
> 다운로드는 **곡 단위 사건**이다 — 사용자가 받은 것은 "월광 소나타" 이지 "판본 #301" 이 아니고,
> 판본은 우리가 운영상 교체하는 파일일 뿐이다. 그래서 **판본 삭제로는 로그도 `work.download_count` 도 줄지 않는다**.
> 곡 삭제는 로그도 지운다(`work_id` 가 NOT NULL 이라 가리킬 곳이 없어진다).

> **기존 DB 마이그레이션이 필요하다 (2026-09-08, senior-dev — backend-dev 재현 보고).**
> `edition_id` 의 `NOT NULL` **해제는 비추가형 변경**이라 `ddl-auto: update` 가 반영하지 않는다.
> 이미 스키마가 만들어진 로컬 파일 H2·운영 MySQL 에서는 컬럼이 그대로 `NOT NULL` 이므로, 위 규칙대로 구현해도
> **판본 삭제가 500(`NULL not allowed for column "EDITION_ID"`)** 으로 실패한다. 테스트는 `create-drop` 이라 못 잡는다(03 §17-5).
> 한 줄 적용:
> ```sql
> -- H2 (로컬 파일 DB: data/devdb)
> ALTER TABLE download_log ALTER COLUMN edition_id SET NULL;
> -- MySQL 8 (운영)
> ALTER TABLE download_log MODIFY edition_id BIGINT NULL;
> ```
> 새로 만드는 DB(테스트·초기화 후 로컬)는 엔티티대로 생성되므로 실행할 필요가 없다. 대장은 §9.

인덱스: `idx_download_log_downloaded_at`, `idx_download_log_work`. 개인정보(IP·UA)는 저장하지 않는다. "이번 달 다운로드 수" = `downloaded_at >= Asia/Seoul 이번 달 1일 00:00 (UTC 환산)`.

### 3-8. `crawl_job` — 수집 작업

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | 화면의 "수집 작업 #12" |
| status | VARCHAR(30) | N | enum `CrawlJobStatus`: `RUNNING / PAUSED / STOPPED / COMPLETED / FAILED` |
| stop_requested | BOOLEAN | N | 중지 요청됨(처리 중 항목 마친 뒤 STOPPED 로). 화면의 "중지하는 중…" |
| stopped_by_restart | BOOLEAN | N | 서비스 재시작으로 STOPPED 된 작업(화면 안내용) |
| fetch_files | BOOLEAN | N | "파일도 함께 받기"(01 §9-1 스위치) 작업 생성 시 스냅샷 |
| target_section | VARCHAR(30) | N | **2026-09-23 추가.** enum `Section`. 이 작업이 수집하는 대상 구분 — 신규 곡의 `work.section` 을 여기서 정하고, 편성 판정(`ParsedWorkPage.matchesSection`)도 이 값을 기준으로 한다(02 §6-10·§6-11). 기본값 `PIANO`(`@ColumnDefault("'PIANO'")`, §9-4) — 생략하면 옛 동작(피아노 수집)과 완전히 같다. **`ORCHESTRA` 는 1차 범위 밖이라 작업 생성 시 400 으로 막는다**(02 §6-2, 2단계에서 편성 규칙을 정하며 연다) |
| total_count | INT | N | 항목 수 |
| success_count / fail_count / skip_count / hidden_count | INT | N | 항목 상태별 집계(워커만 갱신) |
| current_item_id | BIGINT | Y | 지금 처리 중 항목 |
| current_stage | VARCHAR(30) | Y | enum `CrawlStage`: `READING_METADATA / DOWNLOADING_FILE / MAKING_PREVIEW` |
| current_file_index / current_file_total | INT | Y | "파일 받는 중 (2/2)" |
| consecutive_unavailable | INT | N | IMSLP 무응답 연속 횟수(3 → PAUSED) |
| paused_until | TIMESTAMP(6) | Y | 자동 재시도 시각(PAUSED 일 때) |
| pause_count | INT | N | 자동 재시도 횟수. 2번째 PAUSED 도 실패하면 STOPPED |
| failure_reason | VARCHAR(300) | Y | 작업 자체 실패/중지 사유 문구 |
| retry_of_job_id | BIGINT | Y | "실패한 것만 다시 시도"로 만든 작업의 원본 작업 id |
| created_by | VARCHAR(100) | N | 관리자 username |
| started_at / finished_at | TIMESTAMP(6) | Y | |
| created_at / updated_at | TIMESTAMP(6) | N | |

인덱스: `idx_crawl_job_status`, `idx_crawl_job_created_at`. **동시에 RUNNING/PAUSED 인 작업은 1개** — 서비스가 생성·재개 시 검사(409). DB 제약은 두지 않는다(MySQL 부분 유니크 불가).

### 3-9. `crawl_item` — 수집 항목

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| job_id | BIGINT FK→crawl_job | N | |
| seq | INT | N | 입력 순서(1부터). `uk_crawl_item(job_id, seq)` |
| imslp_url | VARCHAR(500) | N | 정규 형태 URL |
| item_mode | VARCHAR(30) | N | enum `CrawlItemMode`: `CREATE`(새 곡) / `ATTACH`(시드·직접 등록된 곡에 판본 붙임) / `REFRESH`(정보만 갱신, 파일 재요청 없음) / `SKIP`(이미 있음·갱신 안 함) |
| status | VARCHAR(30) | N | enum `CrawlItemStatus`: `PENDING / PROCESSING / SUCCESS / FAILED / SKIPPED / HIDDEN`(비피아노로 등록되되 숨김) |
| fail_reason | VARCHAR(30) | Y | enum `CrawlFailReason`: `PAGE_NOT_FOUND / NO_PDF_EDITION / FILE_DOWNLOAD_FAILED / IMSLP_UNAVAILABLE / INTERRUPTED / INTERNAL_ERROR`(메타 읽기 중 예상 밖 오류 = 우리 쪽 버그, 2026-09-07 추가) |
| message | VARCHAR(500) | Y | 사람이 읽을 결과 문구(성공: "판본 14개, 파일 2개 받음") |
| work_id | BIGINT FK→work | Y | 만들었거나 붙인 곡 |
| edition_count / file_count | INT | Y | 결과 요약. **FAILED 라도 곡·판본이 이미 저장됐다면 채운다** — 파일 단계 실패(`FILE_DOWNLOAD_FAILED`)와 파일 단계 무응답(`IMSLP_UNAVAILABLE`) 모두 해당(2026-09-07 명확화, 02 §6-10) |
| started_at / finished_at | TIMESTAMP(6) | Y | |

인덱스: `idx_crawl_item_job_status(job_id, status)`.

### 3-11. `work_favorite` — 즐겨찾기 (2026-09-20 신설, 기획 05 §1)

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| user_id | BIGINT FK→users | N | 계정. **토큰 주체로만 채운다** — 클라이언트가 준 userId 를 쓰지 않는다(컨벤션 §4-1) |
| work_id | BIGINT FK→work | N | **곡 단위**(판본 아님 — 기획 05 §1-4). 준비 중·이용 제한·확인 중 곡도 들어온다 |
| created_at | TIMESTAMP(6) | N | **정렬 키** — 즐겨찾기 탭은 "최근에 넣은 순"(02 §10-2) |

인덱스: `uk_work_favorite(user_id, work_id)`, `idx_work_favorite_user_created(user_id, created_at)`, `idx_work_favorite_work(work_id)`(곡 삭제 시 정리).

- **유니크가 곧 멱등의 근거다.** 켜기는 `PUT`(02 §10-1)이고 이미 있으면 **아무것도 하지 않는다 — `created_at` 을 갱신하지 않는다.** 두 번 눌러 순서가 바뀌면 "최근에 넣은 순"이 거짓말이 되고, 로그인 복귀 완성(03 §22)이 두 번 실행돼도 목록이 흔들리지 않아야 한다.
- **개수 상한은 두지 않는다**(기획 05 §10 8-5 — senior-dev 몫). 1인 수백 행이어도 `uk_work_favorite` 인덱스 하나로 조회가 끝나고, 상한을 두면 "가득 찼어요" 문구·해제 유도 화면이 1차 범위에 새로 생긴다. 남용이 실제로 보이면 그때 연다.
- 숨김 곡은 **행을 지우지 않는다** — 목록·숫자에서만 빠진다(기획 05 §1-4 "즐겨찾기가 지워진 게 아니라 곡이 잠시 안 보이는 것"). 곡이 **삭제**되면 함께 사라진다(§7).

### 3-12. `user_work_download` — 받은 악보 (2026-09-20 신설, 기획 05 §3)

**"곡 단위 한 줄"(기획 05 §3-2)이 그대로 테이블이다.** `download_log` 는 **집계 원장 그대로 두고**(비로그인 기록 포함, 손대지 않는다), "누가 무엇을 받았나"는 이 표가 따로 든다. 근거는 `03_기술결정.md` §24.

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| user_id | BIGINT FK→users | N | 토큰 주체. **비로그인 다운로드는 이 표에 행을 만들지 않는다**(기획 05 §3-1) |
| work_id | BIGINT FK→work | N | |
| last_downloaded_at | TIMESTAMP(6) | N | **정렬 키이자 화면의 "9월 12일 받음"**. 같은 곡을 다시 받으면 갱신된다(행은 늘지 않는다) |
| last_edition_id | BIGINT FK→edition | **Y** | 가장 최근에 받은 판본. **판본이 지워지면 NULL**(`download_log.edition_id` 와 같은 규칙, §7) |
| edition_kind | VARCHAR(30) | Y | **스냅샷** — 받은 순간의 판본 설명. enum `EditionKind`. **`@JdbcTypeCode(SqlTypes.VARCHAR)` 필수**(§9-1) |
| edition_scope | VARCHAR(30) | Y | 스냅샷. enum `EditionScope`. 〃 |
| edition_movement_number | INT | Y | 스냅샷 |
| edition_page_count | INT | Y | 스냅샷 |
| edition_file_size | BIGINT | Y | 스냅샷 |
| created_at | TIMESTAMP(6) | N | 그 사람이 이 곡을 **처음** 받은 시각(표시에는 쓰지 않는다). 값은 **그 다운로드 시각**이고 다시 받아도 갱신되지 않는다 — 규칙은 엔티티 생성자 한 곳에만 있다(03 §26-4) |

인덱스: `uk_user_work_download(user_id, work_id)`, `idx_user_work_download_user_time(user_id, last_downloaded_at)`, `idx_user_work_download_work(work_id)`.

- **왜 판본 설명을 스냅샷하나.** 화면은 "다시 받기"를 누르기 전에 **무엇을 받는지**를 보여야 하고(화면정의 09 §1-2 "받은 판본: 전체 악보 · 전곡 · 5쪽 · 1.1MB"), 판본이 **삭제된 뒤에도** 그 줄을 남기라고 요구한다(09 §6 S4). `last_edition_id` 가 NULL 이 되면 "그때 받은 판본을 못 준다"는 **판정**은 가능하지만 **무엇을 못 주는지**는 말할 수 없다. 그러면 사용자는 "지금 추천 판본 받기"가 무엇의 대체인지 모른 채 누르게 된다.
- **스냅샷은 5개뿐이다** — 화면이 그 줄을 만드는 데 쓰는 값만. 출판사·편집자·저작권 표기는 스냅샷하지 않는다(그 줄에 없고, 남기면 "지금 판본"과 어긋난 옛 값을 우리가 보관하게 된다).
- 갱신 시점: 다운로드 성공 1건마다 **upsert** — `last_downloaded_at`·`last_edition_id`·스냅샷 5개를 **그 다운로드의 값으로 덮는다**(기획 05 §3-2 "마지막 판본" 기준). `HEAD` 는 아무것도 쓰지 않는다(02 §3-4 그대로).
- ⚠️ **2026-09-21 — 이 표의 upsert 는 네이티브 한 문장이다**(`INSERT … ON DUPLICATE KEY UPDATE`, 03 §26). "있나 보고 없으면 넣기" 가 같은 계정의 동시 다운로드에서 `uk_user_work_download` 를 위반해 **다운로드 응답을 500 으로 만들고 집계까지 롤백시켰기 때문**이다(qa 8차 결함 1). **여기 컬럼을 더하거나 이름을 바꾸면 그 SQL 도 같이 고쳐야 한다** — 네이티브 문장이라 컴파일 타임에 걸리지 않는다(§9 드리프트 규칙의 같은 갈래).
- **과거 기록은 소급하지 않는다** — 이 표는 기능이 들어온 뒤부터 쌓인다(기획 05 §3-1, 인수 조건 8-D 4). 그래서 마이그레이션에 백필이 없다.
- 숨김 곡은 목록·숫자에서만 빠지고 행은 남는다. 곡이 삭제되면 함께 사라진다(§7).

### 3-13. `work_recommendation_log` — 추천이 정해진 순간의 기록 (2026-09-21 신설, 기획 06 §1·§5)

**"고른 이유" 와 "바뀐 이력" 은 같은 표다.** 맨 위 한 줄이 지금의 "고른 이유"이고, 쌓인 전체가 "바뀐 이력"이다(기획 06 §1-5).
두 표로 나누면 둘이 어긋나는 날이 오고, 그러면 화면이 어느 쪽을 믿어야 하는지 아무도 답하지 못한다.

**이 표는 append-only 다.** 어떤 경로도 기존 행을 고치거나 지우지 않는다(곡 삭제 §7 · 판본 삭제의 참조 끊기 제외).
추천이 정해지는 순간은 셋뿐이고(기획 06 §1-2), **셋 전부가 한 줄을 만든다**: 자동 지정 · 관리자 지정 · 추천이 빠짐.

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| work_id | BIGINT FK→work | N | 곡 삭제 시 함께 삭제(§7) |
| decided_at | TIMESTAMP(6) | N | **그 판단을 내린 시각이자 정렬 키.** 화면의 `2026-09-20 11:02`(02 §4-7-1) |
| source | VARCHAR(30) | N | enum `RecommendationSource`: `AUTO`(시스템) / `ADMIN`(사람). **`@JdbcTypeCode(VARCHAR)` 필수**(§9-1) |
| action | VARCHAR(30) | N | enum `RecommendationAction`: `ASSIGNED`(추천이 정해짐) / `CLEARED`(추천이 빠짐). 〃 |
| decided_by_user_id | BIGINT FK→users | Y | `source=ADMIN` 일 때만. 토큰 주체로만 채운다(컨벤션 §4-1) |
| decided_by_nickname | VARCHAR(100) | Y | **그때의 닉네임 스냅샷.** 화면이 쓰는 이름(화면정의 06 A-1 "관리자 이름 표기" — 로그인 아이디는 화면에 흘리지 않는다). 닉네임이 비어 있었으면 NULL(화면 `관리자`) |
| edition_id | BIGINT FK→edition | Y | 이 순간 추천이 된 판본. `action=CLEARED` 면 NULL. **판본이 지워지면 NULL**(§7) |
| edition_kind | VARCHAR(30) | Y | **스냅샷** — enum `EditionKind`. 〃 `@JdbcTypeCode(VARCHAR)` |
| edition_scope | VARCHAR(30) | Y | 스냅샷 — enum `EditionScope`. 〃 |
| edition_movement_number | INT | Y | 스냅샷 |
| edition_publisher | VARCHAR(300) | Y | 스냅샷 |
| edition_editor | VARCHAR(200) | Y | 스냅샷 |
| edition_publish_year | INT | Y | 스냅샷 |
| previous_edition_id | BIGINT FK→edition | Y | 직전 추천. NULL = **처음 지정**. 판본이 지워지면 NULL(§7) |
| previous_kind / previous_scope / previous_movement_number / previous_publisher / previous_editor / previous_publish_year | 위와 같은 타입 | Y | 직전 추천의 **스냅샷** (같은 6개) |
| auto_rule | VARCHAR(30) | Y | `source=AUTO` 일 때만. enum `RecommendationAutoRule`: `MOST_IMSLP_DOWNLOADS`. 〃 `@JdbcTypeCode(VARCHAR)` |
| auto_imslp_download_count | INT | Y | **그때의** IMSLP 다운로드 수. **NULL = "IMSLP 다운로드 수가 적혀 있지 않은 판본"**(화면정의 06 A-1 셋째 줄 둘째 갈래) |
| auto_candidate_count | INT | Y | **그때의** 후보 수. `1` 이면 화면이 "고를 수 있는 판본이 이것 하나뿐이었어요"(8-A 3) |
| auto_rank | INT | Y | **그때의** 순위. 지금 규칙은 언제나 1이지만 계약이 값으로 말한다(8-A 2 가 "후보 수와 순위"를 함께 요구한다) |
| reason | VARCHAR(30) | Y | `source=ADMIN` + `action=ASSIGNED` 일 때만. enum `RecommendationReason` 6개(§4). 〃 `@JdbcTypeCode(VARCHAR)` |
| note | VARCHAR(300) | Y | 메모. `reason=OTHER` 면 필수(검증은 API 계층 — 02 §5-6) |
| cleared_reason | VARCHAR(30) | Y | `action=CLEARED` 일 때만. enum `RecommendationClearedReason`: `EDITION_DELETED` / `EDITION_FILE_REMOVED`. 〃 |

인덱스: `idx_work_recommendation_log_work(work_id, decided_at, id)` — 곡별 최신순 조회 하나뿐이다. 다른 축으로 읽는 화면이 없다.

**불변식 (서비스가 지킨다 — DB 제약으로 표현할 수 없는 조합 규칙)**

| 조건 | 반드시 |
|---|---|
| `action = ASSIGNED` | `edition_id != NULL`(기록 당시) · `cleared_reason = NULL` |
| `action = CLEARED` | `edition_id = NULL` · `cleared_reason != NULL` · `reason = NULL` (삭제에는 사유를 묻지 않는다 — 화면정의 06 A-2) |
| `source = AUTO` | `action = ASSIGNED` · `auto_rule != NULL` · `reason`·`note`·`decided_by_*` 전부 NULL |
| `source = ADMIN` | `decided_by_user_id != NULL` · `auto_* ` 전부 NULL |
| `source = ADMIN` + `ASSIGNED` | `reason != NULL`, `reason = OTHER` 면 `note != NULL` |

**왜 판본 표기를 양쪽 다 스냅샷하나.** `user_work_download`(§3-12)와 같은 이유다 — 화면이 이력 한 줄에
`{이전 판본} → {새 판본}` 을 그리는데(화면정의 06 A-1 "바뀐 이력"), **추천 판본을 삭제해 추천이 빠진 곡**에서는
그 줄의 왼쪽이 곧 지워진 판본이다. 스냅샷이 없으면 8-B 7 이 요구하는 `추천을 뺐어요` 줄이 `? → 추천 없음` 이 되어
"어제까지 추천이 있었는데 왜 없지?" 라는 바로 그 질문에 답하지 못한다. 또 출판사·편집자·연도는 관리자가 고칠 수 있는
값이라, 살아 있는 판본에서 지금 읽으면 **그때의 판단이 아니라 오늘의 값**이 된다(기획 06 §1-3 과 같은 원칙).

**왜 `previous` 를 "앞 줄에서 읽기" 로 대신하지 않나.** 줄 N 의 이전 추천은 대개 줄 N-1 의 판본이지만,
**이력이 0줄인데 추천이 있는 곡**(실데이터 42곡 — §5 소급 없음)에서는 앞 줄이 없다. 그 곡을 관리자가 처음 다시 지정할 때
"이전 추천: Peters / Köhler / 1880" 을 말할 근거가 이 컬럼 말고 없다.

**왜 `edition` 쪽도 6필드 대칭인가.** 이력 한 줄의 두 판본은 화면에서 같은 함수로 그려진다. 한쪽만 3필드면
화면이 "왼쪽과 오른쪽이 다른 모양"이라는 것을 알아야 하고, designer 가 이력 줄에 종류를 더하는 순간 계약이 또 바뀐다.
컬럼 3개가 그 비용보다 싸다(이 표는 append-only 라 갱신 경로가 없고, 42곡 규모에서 행 수도 작다).

**`created_at`/`updated_at` 을 두지 않는다** — §1 공통 규칙의 명시적 예외다. 이 표는 사건 기록이라
행 생성 = 사건 발생이고, `decided_at` 과 `created_at` 을 둘 다 두면 "화면이 보여주는 시각이 어느 쪽인가" 를
매번 다시 판단하게 된다. 갱신 경로가 없으므로 `updated_at` 은 뜻 자체가 없다.

**백필이 없다 (기획 06 §5 확정).** 이 표는 기능이 들어온 뒤부터 쌓인다. 실데이터 42곡은 **행이 0개인 상태가 정상**이고,
그 상태가 화면의 "기록이 없어요"(화면정의 06 A-1 (C))다. 지금 데이터로 다시 계산해 채우면 그건 그때의 판단이 아니라
오늘 다시 낸 답이고, 무엇보다 자동인지 사람인지 구분할 수 없다.

---

## 4. 상태값(enum) 총정리

| enum | 값 | 사용처 |
|---|---|---|
| `Section` (2026-09-10 신설) | PIANO(피아노) / VIOLIN(바이올린) / ORCHESTRA(오케스트라) — **NULL 없음**, 기본 PIANO | work.section, crawl_job.target_section(2026-09-23), 공개 API 의 `section` 파라미터(02 §0-7), 관리 곡 저장 `section` 요청 필드(02 §4-8), 수집 작업 생성 `section` 요청 필드(02 §6-2) |
| `Level` | BEGINNER(입문) / ELEMENTARY(초급) / INTERMEDIATE(중급) / ADVANCED(고급) — NULL = 미정 | work.level, 필터 |
| `KoreaCopyright` | FREE / RESTRICTED / UNKNOWN | edition, 뱃지 |
| `LicenseCode` | PD / CC0 / CC_BY / CC_BY_SA / CC_BY_NC / CC_BY_NC_SA / CC_BY_NC_ND / OTHER | edition.imslp_license_code |
| `EditionKind` | COMPLETE_SCORE / PARTS / ARRANGEMENT | edition.kind |
| `EditionScope` | COMPLETE / MOVEMENT | edition.scope |
| `WorkStatus` (계산값, 컬럼 아님) | READY(바로 받기 가능) / PREPARING(준비 중) / RESTRICTED(이용 제한) / UNKNOWN(저작권 확인 중) | 검색·상세·관리 목록 |
| `WorkMissing` (계산값) | TITLE_KO / ALIAS / LEVEL / RECOMMENDED_EDITION / **COPYRIGHT_JUDGMENT** | 관리 "보완 필요" |
| `HiddenReason` | NOT_PIANO_SOLO / **NOT_VIOLIN_ENSEMBLE**(2026-09-23 신설, §9-5) | work.hidden_reason |
| `AliasSource` | ADMIN / SEED / IMSLP | work_alias.source |
| `FileFetchStatus` | QUEUED / FETCHING / FAILED | edition.file_fetch_status |
| `CrawlJobStatus` | RUNNING / PAUSED / STOPPED / COMPLETED / FAILED | crawl_job |
| `CrawlStage` | READING_METADATA / DOWNLOADING_FILE / MAKING_PREVIEW | crawl_job.current_stage |
| `CrawlItemMode` | CREATE / ATTACH / REFRESH / SKIP | crawl_item |
| `CrawlItemStatus` | PENDING / PROCESSING / SUCCESS / FAILED / SKIPPED / HIDDEN | crawl_item |
| `CrawlFailReason` | PAGE_NOT_FOUND / NO_PDF_EDITION / FILE_DOWNLOAD_FAILED / IMSLP_UNAVAILABLE / INTERRUPTED / INTERNAL_ERROR | crawl_item |
| `RecommendationSource` (2026-09-21 신설) | AUTO(시스템이 규칙으로) / ADMIN(사람이 손으로) | work_recommendation_log.source, 02 §4-6 `recommendationSource` |
| `RecommendationAction` (2026-09-21 신설) | ASSIGNED(추천이 정해짐) / CLEARED(추천이 빠짐) | work_recommendation_log.action |
| `RecommendationAutoRule` (2026-09-21 신설) | MOST_IMSLP_DOWNLOADS — "전체 악보 · 전곡 · 파일 있는 판본 중 IMSLP 다운로드가 가장 많은 것". **규칙이 바뀌면 상수를 더하고 옛 줄은 옛 상수를 유지한다**(그게 그때의 판단이다 — 기획 06 §4-2) | work_recommendation_log.auto_rule |
| `RecommendationReason` (2026-09-21 신설) | NOT_THIS_WORK / BETTER_READABILITY / BETTER_FOR_LEARNERS / PREVIOUS_UNAVAILABLE / COVERS_WHOLE_WORK / OTHER — **선언 순서가 곧 화면 나열 순서**(화면정의 06 A-3 ③). 문구는 서버가 갖지 않는다(§4 아래 주석) | work_recommendation_log.reason, 02 §5-6 요청 |
| `RecommendationClearedReason` (2026-09-21 신설) | EDITION_DELETED(추천 판본을 삭제) / EDITION_FILE_REMOVED(추천 판본에서 파일을 뗌 — 02 §5-3 이 이미 하던 해제) | work_recommendation_log.cleared_reason |
| `RefType` (기존, 값 추가) | COMMUNITY / USER / **EDITION** | files.ref_type |
| `Usage` (기존, 변경 없음) | THUMBNAIL(=미리보기 PNG) / IMAGES / ATTACHMENT(=악보 PDF) | files.file_usage |

### 곡 준비 상태 계산 (`WorkStatus`) — 검색·상세·관리·대시보드가 전부 같은 규칙

```
recommended = work.recommended_edition
if recommended == null or recommended.pdf_file_id == null  → PREPARING
else if recommended.korea_copyright == FREE                 → READY
else if recommended.korea_copyright == RESTRICTED           → RESTRICTED
else                                                        → UNKNOWN
```
"바로 받기 가능" 필터 = `READY`. 판본 단위 "바로 받기 가능" = `pdf_file_id IS NOT NULL AND korea_copyright = FREE`.

### 보완 필요 계산 (`needsWork`, 관리자 전용) — 2026-09-08 개정 (기획 §11-1)

`missing[]` 은 아래 다섯 가지를 **이 순서로** 담는다. 하나라도 있으면 `needsWork = true`.

| 값 | 조건 |
|---|---|
| `TITLE_KO` | `title_ko` 가 NULL/공백 |
| `ALIAS` | 별칭 0개 |
| `LEVEL` | `level` NULL(난이도 미정) |
| `RECOMMENDED_EDITION` | `recommended_edition_id` NULL |
| `COPYRIGHT_JUDGMENT` | 추천 판본이 **있고** 그 판본의 `korea_copyright = UNKNOWN` |

- `RECOMMENDED_EDITION` 과 `COPYRIGHT_JUDGMENT` 는 **동시에 나올 수 없다**(앞은 추천 없음, 뒤는 추천 있음).
- **`RESTRICTED` 는 세지 않는다** — 사람이 내린 결론이라 할 일이 아니라 끝난 일이다(기획 §11-1).
- **`recommended_edition_reviewed = false`(추천 판본 미검수)도 여기 넣지 않는다** (2026-09-08). 보완 필요가 답하는 질문은
  "이 곡을 사용자에게 **열어 주려면** 뭐가 남았나" 인데, 미검수 곡은 **이미 열려 있다**(바로 받기 가능). 두 목록을 섞으면
  공개 기준 §8-17 의 두 조건("35곡 이상 바로 받기 가능" + "미검수 0곡")이 한 숫자로 뭉개져 진척을 볼 수 없다.
  미검수는 별도 지표·별도 필터다(02 §4-1 `needsRecommendationReviewWorks`, §4-6 `status=NEEDS_RECOMMENDATION_REVIEW`).
- 이 규칙을 쓰는 곳은 **셋뿐이고 전부 같은 함수를 쓴다**: 관리 곡 목록 필터 `status=NEEDS_WORK`(02 §4-6) ·
  관리 홈 `needsWorkWorks`(02 §4-1) · 곡 상세 `missing[]`(02 §4-7). 한 곳에서 사라진 곡이 다른 곳에 남으면 결함이다.

> **왜 추가했나 (기획 §11-1).** '보완 필요'가 답하는 질문은 "필드가 비었나"가 아니라 **"이 곡을 사용자에게 열어 주려면 뭐가 남았나"** 다.
> 자동 판정 되돌리기(02 §5-12)는 추천을 유지한 채 판정만 `UNKNOWN` 으로 되돌리므로, 옛 규칙에서는 그 곡이
> `RECOMMENDED_EDITION` 도 아니어서 **일감 목록에서 사라졌다** — 되돌리기를 누른 이유(다시 보겠다)가 무효가 된다.
> 참고: 되돌리기 후 그 곡의 `WorkStatus` 는 `PREPARING` 이 아니라 `UNKNOWN` 이다(추천이 남아 있으므로).
> 그래서 대시보드의 `preparingWorks` 는 실행 전 값으로 돌아가지 않고, `readyWorks`·`needsWorkWorks`·`unknownCopyrightEditions` 가 돌아간다.

---

## 5. 기존 테이블 변경

| 테이블 | 변경 | 영향 |
|---|---|---|
| `files` | `RefType` 에 `EDITION` 추가. `Usage` 는 그대로(PDF=ATTACHMENT, 미리보기=THUMBNAIL) | enum STRING 저장이라 DDL 변화 없음. `FileService.verifyOwnership` 의 switch 에 EDITION 분기 추가(ADMIN 만 허용) |
| `user_roles` | 시드 `data-user-roles.sql` 에 `(3,'ADMIN')` 1건 추가(로컬·테스트용 관리자 = `gks930620`) | 운영은 시드가 안 돌므로 관리자 역할은 DB 에서 직접 1회 부여 |
| `data-h2-reset-identity.sql` | 변경 없음 — 새 테이블은 시드가 명시 id 를 쓰지 않는다(§6) | |

---

## 6. 시드 적재 — 03 문서 곡 50 + 작곡가 25

**결정: `data-*.sql` 이 아니라 CSV + 자바 로더(`SeedLoader`, `ApplicationRunner`)** 로 적재한다. 근거는 `03_기술결정.md` §8. 요약: 정규화 컬럼을 SQL 로 손으로 계산할 수 없고, 별칭 500여 건을 SQL 로 옮기면 오타를 잡을 수 없으며, 운영에도 같은 코드로 1회 적재(멱등)가 된다.

### 파일 (`src/main/resources/seed/`)

`composers.csv` — 03 §2 표 1:1 (헤더 고정, UTF-8, RFC 4180 큰따옴표 인용)

| 열 | 예 |
|---|---|
| name_ko | 쇼팽 |
| name_original | Chopin, Frédéric |
| birth_year | 1810 |
| death_year | 1849 |
| aliases | `프레데리크 쇼팽\|프레데릭 쇼팽\|쇼팡\|Chopin\|Fryderyk Chopin` — 구분자 `\|` |
| nationality | 폴란드 |

`works.csv` — 03 §1 표 1:1

| 열 | 예 |
|---|---|
| seq | 21 |
| composer_original | Beethoven, Ludwig van |
| title_ko | 월광 소나타 |
| title_original | Piano Sonata No.14, Op.27 No.2 |
| catalog_numbers | `Op.27 No.2` — 여러 개면 `\|`. 03 의 "(없음)" 은 빈 칸. `D.899 (Op.90)` 처럼 괄호 병기는 `D.899\|Op.90` 두 개로 |
| aliases | `월광\|월광 소나타\|Moonlight Sonata\|…` — 03 은 쉼표 구분이지만 CSV 에서는 `\|` 로 옮긴다(제목 열의 쉼표와 헷갈리지 않게). 띄어쓰기만 다른 변형은 로더가 정규화 중복으로 자동 제거(03 §5-1) |
| level | INTERMEDIATE |
| imslp_url | `https://imslp.org/wiki/Piano_Sonata_No.14,_Op.27_No.2_(Beethoven,_Ludwig_van)` — 로더가 정규화 |
| description | `세 악장을 모두 치면 15분쯤 되고, …` — **2026-11-27 추가**. 곡 설명 103곡(기획 `01` §18-4). 원고와 근거는 `곡설명_*.md`·`곡설명_전체.tsv`(작성 규칙 승인 2026-11-27). `work.description` 으로 적재하고, **이미 적재된 곡은 `DESCRIPTION` 1회 백필**이 채운다(아래 로더 규칙). CSV 행과 원고는 `imslp_url` 이 아니라 **곡 제목**으로 맞춘다 — TSV 의 `id` 는 로컬 DB 의 work id 이고 CSV 의 `seq` 와 다르다(예: 리틀 피아니스트 id 108 / seq 51). **제목 정규화 대조 결과(2026-11-27): 원고 103개가 CSV 행에 1:1 로 전부 맞고, 설명이 없는 행은 `seq 70 헝가리 무곡`(Brahms) 하나뿐이다** — 그 한 곡은 빈 칸으로 두고 planner 가 쓸지 정한다 |
| collection_guide | `이 악보에는 왈츠 3곡이 들어 있어요 — …` — **2026-09-08 추가**. 03 §10 표의 문구 그대로(38곡), 단일 곡 12곡은 빈 칸. `work.collection_guide` 로 적재 |

> **`seq`(큐레이션 노출 순서) 열은 읽지 않는다 — 컬럼으로도 두지 않는다 (2026-09-08 결정, senior-dev).**
> CSV 에 남겨 두는 것은 사람이 03 문서와 대조하기 위한 것이고, 엔티티·DB 에는 싣지 않는다.
> 인기곡 tie-breaker 로 쓰자는 요구(기획 §11-3)는 **난이도 오름차순 → 가나다**로 대신한다 — 근거는 `03_기술결정.md` §18.

무소르그스키(2차 후보)는 `composers.csv` 에서 제외한다(03 §2 각주).

### 3-10. `seed_load` — 시드 적재 기록 (2026-09-07 추가)

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| id | BIGINT PK | N | |
| seed_type | VARCHAR(30) | N | enum `SeedType`: `COMPOSER / WORK / COLLECTION_GUIDE`(2026-09-08 추가 — §6 백필) `/ WORK_METADATA`(2026-09-23 추가 — §6 백필, title_ko null 5곡 결함) `/ DESCRIPTION`(2026-11-27 추가 — §6 백필, 곡 설명 103곡) |
| natural_key | VARCHAR(500) | N | 작곡가 `name_original_normalized`, 곡 `imslp_url`(정규 형태) |
| loaded_at | TIMESTAMP(6) | N | |

인덱스: `uk_seed_load(seed_type, natural_key)`.

> **왜 필요한가.** 03 §17 로 로컬 DB 가 **파일 DB**(재시작을 넘어 살아남음)가 되면서, "없으면 INSERT" 만으로는
> **관리자가 §4-9 로 지운 시드 곡이 다음 기동에 새 id 로 되살아난다**. 삭제가 되돌려지고 그 곡에 붙은 작업도 다시 해야 한다.
> 운영(MySQL)도 같은 구조라 배포마다 반복된다. 적재 기록을 남기면 "지웠으니 다시 넣지 않는다" 와
> "CSV 에 새로 추가된 행은 다음 배포에 들어온다" 를 동시에 만족한다. 검증: `SeedDeletionIntegrationTest`.

### 로더 규칙
- 실행 시점: 매 기동. `app.seed.enabled`(기본 true) 로 끌 수 있다. 테스트 프로파일도 true — 검색 인수조건("월광" → 소나타 14번)을 실제 시드로 검증한다.
- **멱등·삽입 전용**: 작곡가는 `name_original_normalized`, 곡은 `imslp_url` 로 존재 여부를 보고 **없을 때만 INSERT**. 있으면 어떤 컬럼도 덮어쓰지 않는다(관리자 수정 보호). 별칭·작품번호는 정규화 값이 없을 때만 추가(`source = SEED`).
- **한 번 적재한 행은 다시 적재하지 않는다**(2026-09-07): CSV 행마다 `seed_load` 에 자연키가 있으면 **건너뛴다**. 없으면 (INSERT 했든, 이미 같은 자연키의 행이 DB 에 있어 건너뛰었든) `seed_load` 에 기록을 남긴다 — 기록이 없는 기존 DB 에서 첫 실행이 중복을 만들지 않게 하기 위해서다.
- 운영(MySQL, `sql.init.mode=never`)에서도 로더는 돈다 → 첫 배포에 1회 적재, 이후 기동은 no-op. 03 문서가 검수로 바뀌면 CSV 갱신 → 다음 배포에서 새 행만 추가된다. 삭제·수정은 관리자 화면에서.
- **`collection_guide` 1회 백필 (2026-09-08 추가)** — 위 "한 번 적재한 행은 다시 적재하지 않는다" 규칙 때문에, 컬럼을 새로 만들면 **이미 적재된 시드 곡 50개는 영원히 NULL** 이다(로컬 파일 DB·운영 모두). 그러면 묶음 악보 38곡의 곡 상세에서 사용자가 검색한 이름이 화면 어디에도 없다(기획 §10-3). 그래서 이 값만 별도 패스로 채운다.
  1. CSV 행의 `collection_guide` 가 비어 있지 않고, `seed_load(COLLECTION_GUIDE, imslp_url)` **기록이 없을 때만** 대상.
  2. `imslp_url` 로 곡을 찾아 **`collection_guide` 가 NULL/공백일 때만** 채운다(관리자가 이미 쓴 값은 덮지 않는다).
  3. 곡이 없든, 값이 이미 있든, 채웠든 — 결과와 무관하게 `seed_load(COLLECTION_GUIDE, …)` 기록을 남긴다. **그래서 다음 기동부터는 아무 일도 하지 않는다**(관리자가 지운 문구가 되살아나지 않는다).
  4. 이 예외는 **`collection_guide` 한 컬럼에만** 적용한다. 다른 컬럼을 같은 방식으로 백필하고 싶어지면 그때 이 절을 다시 연다 — "시드는 삽입 전용" 원칙에 구멍을 여러 개 뚫으면 시드가 관리자 입력을 언제 덮는지 아무도 설명하지 못하게 된다.
- **`title_ko`·`level`·별칭(SEED) 1회 백필 (2026-09-23 추가, `SeedType.WORK_METADATA`)** — 바로 위 절이 예고한 "다른 컬럼을 같은 방식으로 백필"이 실제로 필요해진 경우다. 시드 CSV 의 주소가 틀려 수집이 실패했다가 주소를 바로잡아 재수집하면, 수집기가 그 URL 의 곡을 못 찾아 **새 곡을 원어 제목만으로 만든다**. 다음 기동에서 `loadWorks()` 는 "이미 있는 URL" 이라며 기록만 남기고 건너뛰어(§6 위 표), CSV 의 한국어 제목·난이도·별칭이 영원히 반영되지 않는다. 실데이터 곡 5개(id 101·102·103·104·106 — 슈베르트 D.780, 브람스 WoO 1, 모차르트 K.310, 드뷔시 CD 125, 드보르작 Op.101)가 이 상태였다.
  1. CSV 행의 `imslp_url` 이 정규화되고, `seed_load(WORK_METADATA, imslp_url)` **기록이 없을 때만** 대상.
  2. `imslp_url` 로 곡을 찾아 **`title_ko`·`level` 이 NULL/공백일 때만** 채운다(`WorkEntity.fillTitleKoIfBlank`/`fillLevelIfBlank`) — 관리자가 이미 쓴 값은 덮지 않는다. 별칭은 `addAliases(…, AliasSource.SEED)`로 **정규화 값이 아직 없는 것만** 추가한다(기존 별칭 목록을 지우지 않는다 — `replaceAliases` 가 아니다).
  3. 곡이 없든, 값이 이미 있든, 채웠든 — 결과와 무관하게 `seed_load(WORK_METADATA, …)` 기록을 남긴다(collection_guide 백필과 같은 이유). **자연키가 `imslp_url` 이라, CSV 주소가 다시 한번 바로잡혀 아직 한 번도 못 본 새 URL 이 생기면 그 URL 은 다음 기동에 스스로 채워진다** — 다만 **같은 URL 아래서 CSV 값 자체가 나중에 정정되는 경우는 못 잡는다**(이미 기록됐으므로 건너뛴다). 근본 원인(재수집이 기존 곡을 못 찾아 새 곡을 만드는 것 자체)은 이번 백필의 범위 밖이다 — 미결로 남긴다.
  4. **`catalog_numbers`는 이 백필에 넣지 않는다** — 수집이 `upsertWork` 에서 매 재수집마다 `addAliases(…, AliasSource.IMSLP)`·`addCatalogNumbers(…)`를 이미 호출해 원어 별칭·작품번호는 갱신되고 있다(원문 그대로 남는 한국어 제목·난이도·SEED 별칭과 달리, 이 둘은 "영원히 고아"가 아니다). CSV 표기와 IMSLP 파싱 표기가 정규화 후에도 다르게 보이면 근접 중복 항목이 늘 위험이 있어 제외한다.
  5. **`collection_guide` 는 이 백필에 넣지 않는다** — 바로 위 절의 백필이 모든 곡(38곡뿐 아니라 앞으로 생기는 곡도)에 대해 이미 제너릭하게 돈다.
- **`description` 1회 백필 (2026-11-27 추가, `SeedType.DESCRIPTION`)** — `collection_guide`(2026-09-08) 와 **완전히 같은 상황**이다: 컬럼이 새로 생기는데 시드 곡 103개는 이미 적재돼 있어 `loadWorks()` 가 건너뛴다. 같은 패턴을 그대로 쓴다.
  1. CSV 행의 `description` 이 비어 있지 않고, `seed_load(DESCRIPTION, imslp_url)` **기록이 없을 때만** 대상.
  2. `imslp_url` 로 곡을 찾아 **`description` 이 NULL/공백일 때만** 채운다(`WorkEntity.fillDescriptionIfBlank`) — 관리자가 쓴 글은 덮지 않는다.
  3. 곡이 없든, 값이 이미 있든, 채웠든 — 결과와 무관하게 기록을 남긴다. 다음 기동부터 no-op 이고, **관리자가 지운 설명이 되살아나지 않는다.**
  4. ⚠️ **그래서 CSV 의 설명을 나중에 고쳐도 이미 채워진 곡에는 반영되지 않는다.** 문구 정정은 **관리 화면(§4-8)** 으로 한다 — 이 성질은 `collection_guide` 결함 정정(03 §35-2)에서도 그대로 문제가 된다.
- 시드 곡은 `recommended_edition_id = NULL`, 판본 0개

---

## 7. 삭제·정합성 규칙 (서비스 구현 계약)

| 동작 | 순서 |
|---|---|
| 작곡가 삭제 | 곡 1개라도 있으면 거부(400). 없으면 별칭 → 작곡가 |
| 곡 삭제 | `recommended_edition_id = NULL` → 판본마다(§아래 판본 삭제) → download_log(work) → **work_favorite(work) · user_work_download(work) 삭제**(2026-09-20 — 곡이 없으면 선반에 남길 것도 없다) → **work_recommendation_log(work) 삭제**(2026-09-21 — 곡이 없으면 설명할 대상이 없다. `work_id` 가 NOT NULL 이라 가리킬 곳도 없다) → 별칭·작품번호(cascade) → crawl_item.work_id NULL 처리 → 곡 |
| 판본 삭제 | 추천이면 **`work_recommendation_log` 에 CLEARED 한 줄을 먼저 쌓고**(`cleared_reason = EDITION_DELETED`, previous 스냅샷 = 지워질 판본 — §3-13) 곡의 `recommended_edition_id = NULL` → **`work_recommendation_log` 의 `edition_id`·`previous_edition_id` 를 NULL 로**(행과 스냅샷 6개는 남긴다 — 2026-09-21) → **download_log(edition) 의 `edition_id` 를 NULL 로**(행은 남긴다 — §3-7) → **user_work_download(edition) 의 `last_edition_id` 를 NULL 로**(스냅샷 5개는 남긴다 — §3-12, 그래야 "그때 받은 악보는 지금 받을 수 없어요" 아래에 무엇을 못 주는지 적을 수 있다) → `files` 행(pdf, preview) 삭제 + 바이트 삭제는 **커밋 후**(기존 `FileService.registerBytesDeletionAfterCommit` 패턴) → 판본 |
| 파일 교체 | 새 files 행 연결 후 옛 files 행 삭제(바이트는 커밋 후) |
| 추천 지정 | 대상 판본이 그 곡의 것이고 `pdf_file_id IS NOT NULL` 일 때만. 이전 추천은 자동 해제(컬럼 하나라 자연히). **2026-09-21 — 같은 트랜잭션에서 `work_recommendation_log` 에 ASSIGNED 한 줄을 쌓는다**(자동 지정·관리자 지정 둘 다). 추천이 실제로 바뀌지 않으면(같은 판본을 다시 지정) 줄도 쌓지 않는다 — 02 §5-6 |
| 다운로드 | 파일 Resource 확보 성공 후 짧은 트랜잭션에서 `edition.download_count+1`, `work.download_count+1`, `download_log` INSERT(원자적 UPDATE 문). 실패(파일 없음)면 아무것도 올리지 않는다. **2026-09-20 — 그 요청에 로그인 주체가 있으면 같은 트랜잭션에서 `user_work_download` 를 upsert 한다**(§3-12). 비로그인이면 여기까지가 전부다(집계만, 기획 05 §3-1). `HEAD` 는 이 트랜잭션 자체를 열지 않는다(02 §3-4) |
| 수집 upsert | `imslp_url` 로 곡 조회 → 없으면 생성(CREATE), 있으면 판본만 붙임(ATTACH/REFRESH). 판본은 `imslp_file_id` 로 조회 → 있으면 메타만 갱신(파일·판정·메모는 보존), 없으면 생성. **갱신 범위·라이선스 강등 회수는 02 §6-12.** **문자열 필드 길이 안전장치(2026-09-23, §9-6)**: `ImslpWorkPageParser` 가 컬럼 길이에 맞춰 자른 뒤 넘긴다 — IMSLP 원문 하나가 길다고 `upsertWork` 의 트랜잭션(이 표 전체)이 롤백돼 곡째로 사라지면 안 된다 |
| 수집 판본 조회 | `imslp_file_id` 는 전역 UNIQUE 라 조회도 전역이다. 찾은 판본의 `work_id` 가 **지금 수집 중인 곡이 아니면** 그 판본은 건드리지 않고 건너뛴다(경고 로그) — 다른 곡의 판본을 조용히 갱신하거나 곡 사이를 옮겨 다니면 판본 수 집계와 추천이 어긋난다 (2026-09-07 추가) |
| 파일 받아오기 결과 붙이기 | 대상 판본이 **그 사이에 파일을 갖게 되었으면 붙이지 않는다** — 받아온 `files` 행을 삭제하고 `file_fetch_status` 만 비운다. 덮어쓰면 밀려난 행이 `ref_id ≠ 0` 이라 orphan 배치가 못 지운다 (02 §5-7, 2026-09-07 추가) |
| 재시작 복구 | `file_fetch_status IN (QUEUED, FETCHING)` 인 판본은 `FAILED` + 사유로 되돌린다 — 비동기 작업은 프로세스와 함께 사라졌는데 상태만 남으면 §5-7 이 409 로 영구히 막는다 (2026-09-07 추가) |

---

## 8. H2(MySQL 모드) ↔ MySQL 8 호환 체크

- BOOLEAN: H2 `BOOLEAN`, MySQL `TINYINT(1)` — JPA `boolean` 으로 양쪽 자동.
- `Instant` → `TIMESTAMP(6)` / `DATETIME(6)`, `hibernate.jdbc.time_zone=UTC` 명시.
- 순환 FK(work ↔ edition): Hibernate `ddl-auto` 가 CREATE TABLE 후 ALTER TABLE ADD CONSTRAINT 로 처리 — 양쪽 OK. 곡 삭제 시 서비스가 먼저 NULL 처리(§7).
- NULL 허용 UNIQUE(`work.imslp_url`, `edition.imslp_file_id`): 양쪽 모두 NULL 여러 개 허용.
- 정렬 collation: 한글 가나다순은 utf8mb4 계열/H2 기본 모두 코드포인트 순 = 가나다 순. 대소문자 무시 비교는 collation 에 기대지 않고 정규화 컬럼으로 한다.
- 예약어: §1 표 참고. `@Column(name=…)` 으로 전부 명시해 Hibernate 네이밍 전략 차이에 기대지 않는다.

---

## 9. 마이그레이션 대장 (비추가형 스키마 변경 — 2026-09-08 신설)

`ddl-auto: update` 는 **추가만** 한다. 아래 표에 있는 변경은 이미 스키마가 만들어진 DB(로컬 `data/devdb`, 운영 MySQL)에
저절로 반영되지 않으므로 **손으로 한 번 실행**해야 한다. 규칙은 `03_기술결정.md` §17-5.

| 날짜 | 변경 | H2(로컬) | MySQL 8(운영) | 안 하면 |
|---|---|---|---|---|
| 2026-09-08 | `download_log.edition_id` **NOT NULL 해제**(§3-7) | `ALTER TABLE download_log ALTER COLUMN edition_id SET NULL;` | `ALTER TABLE download_log MODIFY edition_id BIGINT NULL;` | 판본 삭제가 500(`NULL not allowed for column "EDITION_ID"`) |
| 2026-09-08 | `seed_load.seed_type` 에 **enum 값 `COLLECTION_GUIDE` 추가**(§3-10·§6 백필) | `ALTER TABLE seed_load ALTER COLUMN seed_type ENUM('COMPOSER','WORK','COLLECTION_GUIDE') NOT NULL;` | `ALTER TABLE seed_load MODIFY seed_type ENUM('COMPOSER','WORK','COLLECTION_GUIDE') NOT NULL;` | **애플리케이션이 기동하지 못한다.** 기존 DB 의 컬럼은 `ENUM('COMPOSER','WORK')` 라 `SeedLoader` 의 조회가 `Value not permitted for column "('COMPOSER','WORK')": "COLLECTION_GUIDE" [22030-224]` 로 터진다(값을 쓰기 전에 **읽기부터** 깨진다) |
| 2026-09-08 | **enum 컬럼 16개를 네이티브 `ENUM(...)` → `VARCHAR` 로 고정**(§9-1, 근거 `03_기술결정.md` §17-6) | 아래 §9-1 문장 | 아래 §9-1 문장 | 다음에 enum 상수를 하나 추가할 때마다 위와 같은 기동 실패·조회 실패가 반복된다(테스트는 `create-drop` 이라 끝까지 초록) |
| 2026-09-10 | `work.section` **NOT NULL 컬럼 신설 + 기존 50행 백필**(§3-3·§9-2) | `ALTER TABLE work ADD COLUMN section VARCHAR(30) DEFAULT 'PIANO' NOT NULL;` | `ALTER TABLE work ADD COLUMN section VARCHAR(30) NOT NULL DEFAULT 'PIANO';` | 최악의 경우 **모든 곡 API 가 500** 이 된다 — `ddl-auto: update` 는 DDL 실패를 **삼키므로**(로그만), 컬럼 없이 기동한 뒤 첫 조회에서 `Column "SECTION" not found` 가 난다. 자세한 것은 §9-2 |
| 2026-09-23 | `crawl_job.target_section` **NOT NULL 컬럼 신설**(§3-8·§9-4, `work.section` 과 같은 패턴) | `ALTER TABLE crawl_job ADD COLUMN target_section VARCHAR(30) DEFAULT 'PIANO' NOT NULL;` | `ALTER TABLE crawl_job ADD COLUMN target_section VARCHAR(30) NOT NULL DEFAULT 'PIANO';` | `crawl_job` 조회(수집 관리 화면 전체)가 500. §9-2 와 같은 사고 패턴 — 자세한 것은 §9-4 |
| 2026-09-23 | `HiddenReason` 에 **enum 상수 `NOT_VIOLIN_ENSEMBLE` 추가**(§3-3·§9-5, 03_기술결정 §25-3 이 예고한 "enum 상수를 실제로 추가하는 첫 순간") | 아래 §9-5 문장(`CHECK` 제약 재생성) | 아래 §9-5 문장 | 바이올린 수집이 편성 불일치 곡을 `NOT_VIOLIN_ENSEMBLE` 로 숨기려는 순간 `INSERT`/`UPDATE` 가 **기존 `CHECK` 제약 위반으로 실패**(500) — §9-1 로 네이티브 `enum(...)` 타입은 없앴지만 Hibernate 가 별도로 만드는 `CHECK` 제약은 그대로 남아 있다(03_기술결정 §25-3) |
| 2026-09-23 | `work.musical_key` **VARCHAR(50) → VARCHAR(300) 확장**(§3-3·§9-6, 실데이터 사고) | `ALTER TABLE work ALTER COLUMN musical_key VARCHAR(300);` | `ALTER TABLE work MODIFY musical_key VARCHAR(300);` | **길이 확장은 `ddl-auto: update` 가 하지 않는다**(이 대장 서두 — update 는 "추가"만 한다, 컬럼 자체는 이미 있어서 "없는 컬럼 추가"에 해당하지 않는다). 손으로 안 하면 옛 50자 컬럼이 그대로 남아 §9-6 사고가 재현된다 — 라흐마니노프 Op.23 류 곡은 **파서를 고쳐도 여전히 수집 실패**(파서가 300자로 자른 값도 DB 컬럼이 50자면 넘친다) |
| 2026-09-23 | `SeedType` 에 **enum 상수 `WORK_METADATA` 추가**(§3-10·§6 백필, title_ko null 5곡 결함) | 아래 §9-5 문장과 같은 절차(`CHECK` 제약 재생성, 대상 테이블·컬럼만 `seed_load.seed_type`) | 〃 | **애플리케이션이 기동하지 못한다.** `SeedLoader`(`ApplicationRunner`)가 새 백필 패스에서 이 URL 을 `seed_load(WORK_METADATA, …)` 로 처음 기록하려는 순간 `INSERT` 가 **기존 `CHECK (seed_type in ('COMPOSER','WORK','COLLECTION_GUIDE'))` 위반으로 실패**하고, 이 예외가 기동 시퀀스 안에서 나므로 컨텍스트 초기화 자체가 실패한다(§6 줄의 옛 사고와 같은 모양·같은 결과). §9-1 로 `seed_load.seed_type` 컬럼 **타입**은 이미 `VARCHAR` 로 고정돼 있지만(`SeedLoadEntity`, `@JdbcTypeCode(VARCHAR)`), Hibernate 가 별도로 만드는 `CHECK` 제약은 `NOT_VIOLIN_ENSEMBLE` 때와 똑같이 그대로 남아 있다(§9-5 와 같은 사고 모양) — **이 마이그레이션을 먼저 실행하지 않고 새 코드로 재기동하면 곡 5개는커녕 기존 곡 100개의 시드 적재 전체가 멈춘다** |
| 2026-11-23 | **enum 상수 추가 3개** — `RecommendationAutoRule.PRACTICE_TIER`·`PRACTICE_TIER_UNDO`, `RecommendationClearedReason.NOT_PRACTICE_READY`(기획 07 재선정, 02 §13-6·§9-10) | 아래 §9-10 문장(`CHECK` 제약 재생성, 대상 `work_recommendation_log.auto_rule`·`cleared_reason`) | 〃 | 새 코드가 자동 지정(§5-11)·재선정(§13-9)으로 근거 줄을 쌓는 순간 **`INSERT` 가 기존 `CHECK` 위반으로 실패(500)** — 자동 판정 일괄 실행 자체가 깨진다. `ddl-auto: update` 는 CHECK 를 갱신하지 않는다(§9-5) |

살아 있는 로컬 DB(`data/devdb`)에는 위 두 건 중 **`seed_load` 건이 2026-09-08 에 적용됐다**(백업 후 실행, 기동 확인). §9-1 은 backend-dev 적용 대기.
새 DB(테스트 `create-drop`, 초기화 후 로컬, 첫 배포 MySQL)는 엔티티대로 생성되므로 실행할 필요가 없다.
**추가형 변경(nullable 컬럼·새 테이블·인덱스)은 이 표에 적지 않는다** — `update` 가 알아서 한다.
이번 함께 들어가는 `work.collection_guide`(§3-3)가 그 예다.

**2026-09-20 — 즐겨찾기·받은 악보(§3-11·§3-12)도 표에 넣지 않는다.** 둘 다 **새 테이블**이고 컬럼 변경이 하나도 없어 `ddl-auto: update` 가 그대로 만든다(순수 추가형). 백필도 없다 — 과거 다운로드 기록은 누구의 것도 아니기 때문이다(기획 05 §3-1, 인수 조건 8-D 4). **`download_log` 는 한 글자도 바뀌지 않는다**(그래서 이번 변경으로 인기곡 정렬·대시보드 `monthlyDownloads` 가 흔들릴 여지가 없다 — 회귀 가드 `MyLibraryDownloadApiIntegrationTest`).
다만 **`user_work_download.edition_kind`·`edition_scope` 에 `@JdbcTypeCode(SqlTypes.VARCHAR)` 를 빠뜨리면 §9-1 로 없앤 네이티브 `ENUM` 컬럼이 두 개 되살아난다** — 그러면 다음에 `EditionKind` 에 상수를 하나 더할 때 **서버가 기동하지 못한다**(위 표 2번째 줄과 같은 사고). 회귀 가드는 이미 있다: `SchemaEnumColumnTypeIntegrationTest`(생성 스키마에 `DATA_TYPE = 'ENUM'` 인 컬럼이 0개).

`work.recommended_edition_reviewed`(§3-3, 2026-09-08)도 **표에 넣지 않는다**(senior-dev 판단). `NOT NULL` 컬럼이라
"기존 행은 어쩌나" 가 걸릴 수 있지만, Hibernate `update` 가 `DEFAULT FALSE` 를 붙여 만들고 **실데이터 복사본으로 기동을
확인했다**(backend-dev: 곡 50건 전부 `false`, 추천이 있는 42곡이 미검수로 잡힘). 이 표는 **손으로 실행해야 하는 것**만
담는 목록이라, 실행할 것이 없는 변경을 적으면 표를 볼 때마다 매번 "이건 했나?" 를 다시 판단하게 된다 —
표의 모든 줄이 할 일이어야 표가 쓸모 있다. (기록만 남기면 되는 문장은 이 문단이 대신한다.)


**2026-09-21 — 추천 근거·이력(§3-13)도 표에 넣지 않는다.** `work_recommendation_log` 는 **새 테이블 하나뿐**이고 기존 테이블의 컬럼이 **한 개도 바뀌지 않는다**(순수 추가형 — `ddl-auto: update` 가 그대로 만든다). 백필도 없다(기획 06 §5: 실데이터 42곡은 **행 0개가 정상**이고 그 상태가 화면의 "기록이 없어요"다).
다만 이 표의 **enum 컬럼 9개**(`source`·`action`·`auto_rule`·`reason`·`cleared_reason`·`edition_kind`·`edition_scope`·`previous_kind`·`previous_scope`)에 **`@JdbcTypeCode(SqlTypes.VARCHAR)` 를 빠뜨리면 §9-1 로 없앤 네이티브 `ENUM` 컬럼이 아홉 개 되살아난다** — 그러면 다음에 `RecommendationReason` 에 상수를 하나 더할 때(기획 06 미결 6-2 가 "42곡을 훑어 본 뒤 라벨 표를 고칠 수 있다"고 열어 둔 바로 그 일) **서버가 기동하지 못한다.** 회귀 가드는 이미 있다: `SchemaEnumColumnTypeIntegrationTest`(생성 스키마에 `DATA_TYPE = 'ENUM'` 인 컬럼이 0개).
### 9-1. enum 컬럼 → VARCHAR 고정 (2026-09-08)

**무엇을 바꾸나.** 우리는 모든 상태값을 `@Enumerated(EnumType.STRING)` 으로 쓰는데, Hibernate 6 은 H2·MySQL 에서
그 컬럼의 **DDL 타입을 네이티브 `enum('A','B')` 로** 만든다(`H2Dialect.getEnumTypeDeclaration`, `EnumJavaType.getRecommendedJdbcType`
— `@Column(length=30)` 은 무시된다). 실제 생성 DDL 로 확인한 대상은 **16개 컬럼**이다:

| 테이블 | 컬럼 | 현재 DDL |
|---|---|---|
| work | level | `enum ('ADVANCED','BEGINNER','ELEMENTARY','INTERMEDIATE')` |
| work | hidden_reason | `enum ('NOT_PIANO_SOLO')` ← **값이 하나뿐이다** |
| work_alias | source | `enum ('ADMIN','IMSLP','SEED')` |
| edition | kind | `enum ('ARRANGEMENT','COMPLETE_SCORE','PARTS')` |
| edition | scope | `enum ('COMPLETE','MOVEMENT')` |
| edition | korea_copyright | `enum ('FREE','RESTRICTED','UNKNOWN')` |
| edition | imslp_license_code | `enum ('CC0','CC_BY','CC_BY_NC','CC_BY_NC_ND','CC_BY_NC_SA','CC_BY_SA','OTHER','PD')` |
| edition | file_fetch_status | `enum ('FAILED','FETCHING','QUEUED')` |
| crawl_job | status | `enum ('COMPLETED','FAILED','PAUSED','RUNNING','STOPPED')` |
| crawl_job | current_stage | `enum ('DOWNLOADING_FILE','MAKING_PREVIEW','READING_METADATA')` |
| crawl_item | item_mode | `enum ('ATTACH','CREATE','REFRESH','SKIP')` |
| crawl_item | status | `enum ('FAILED','HIDDEN','PENDING','PROCESSING','SKIPPED','SUCCESS')` |
| crawl_item | fail_reason | `enum ('FILE_DOWNLOAD_FAILED','IMSLP_UNAVAILABLE','INTERNAL_ERROR','INTERRUPTED','NO_PDF_EDITION','PAGE_NOT_FOUND')` |
| seed_load | seed_type | `enum ('COLLECTION_GUIDE','COMPOSER','WORK')` |
| files | ref_type | `enum ('COMMUNITY','EDITION','USER')` ← 새 도메인이 파일을 붙일 때마다 늘어난다 |
| files | file_usage | `enum ('ATTACHMENT','IMAGES','THUMBNAIL')` |

**엔티티 변경(backend-dev)** — 위 16개 필드에 `@JdbcTypeCode(SqlTypes.VARCHAR)`(`org.hibernate.annotations` / `org.hibernate.type`)를 붙인다.
`@Enumerated(EnumType.STRING)` 과 `@Column(length = 30)` 은 그대로 둔다(길이는 이제 실제로 DDL 에 쓰인다).
`files.ref_type` / `files.file_usage` 는 `length` 가 없으므로 `@Column(length = 30)` 을 함께 붙여 `varchar(255)` 가 되지 않게 한다.
전역 설정으로는 못 바꾼다 — `hibernate.type.prefer_native_enum_types` 는 `@Enumerated(STRING)` 경로를 타지 않는다(6.5 `EnumJavaType` 확인).

**기존 DB 마이그레이션** — 16개 컬럼 전부. `NOT NULL` 여부는 현재 정의를 그대로 유지한다.

```sql
-- H2 (로컬 data/devdb) : ALTER TABLE t ALTER COLUMN c VARCHAR(30) [NOT NULL];
ALTER TABLE work       ALTER COLUMN level              VARCHAR(30);
ALTER TABLE work       ALTER COLUMN hidden_reason      VARCHAR(30);
ALTER TABLE work_alias ALTER COLUMN source             VARCHAR(30) NOT NULL;
ALTER TABLE edition    ALTER COLUMN kind               VARCHAR(30) NOT NULL;
ALTER TABLE edition    ALTER COLUMN scope              VARCHAR(30) NOT NULL;
ALTER TABLE edition    ALTER COLUMN korea_copyright    VARCHAR(30) NOT NULL;
ALTER TABLE edition    ALTER COLUMN imslp_license_code VARCHAR(30);
ALTER TABLE edition    ALTER COLUMN file_fetch_status  VARCHAR(30);
ALTER TABLE crawl_job  ALTER COLUMN status             VARCHAR(30) NOT NULL;
ALTER TABLE crawl_job  ALTER COLUMN current_stage      VARCHAR(30);
ALTER TABLE crawl_item ALTER COLUMN item_mode          VARCHAR(30) NOT NULL;
ALTER TABLE crawl_item ALTER COLUMN status             VARCHAR(30) NOT NULL;
ALTER TABLE crawl_item ALTER COLUMN fail_reason        VARCHAR(30);
ALTER TABLE seed_load  ALTER COLUMN seed_type          VARCHAR(30) NOT NULL;
ALTER TABLE files      ALTER COLUMN ref_type           VARCHAR(30);
ALTER TABLE files      ALTER COLUMN file_usage         VARCHAR(30);

-- MySQL 8 (운영) : ALTER TABLE t MODIFY c VARCHAR(30) [NOT NULL];
ALTER TABLE work       MODIFY level              VARCHAR(30);
ALTER TABLE work       MODIFY hidden_reason      VARCHAR(30);
ALTER TABLE work_alias MODIFY source             VARCHAR(30) NOT NULL;
ALTER TABLE edition    MODIFY kind               VARCHAR(30) NOT NULL;
ALTER TABLE edition    MODIFY scope              VARCHAR(30) NOT NULL;
ALTER TABLE edition    MODIFY korea_copyright    VARCHAR(30) NOT NULL;
ALTER TABLE edition    MODIFY imslp_license_code VARCHAR(30);
ALTER TABLE edition    MODIFY file_fetch_status  VARCHAR(30);
ALTER TABLE crawl_job  MODIFY status             VARCHAR(30) NOT NULL;
ALTER TABLE crawl_job  MODIFY current_stage      VARCHAR(30);
ALTER TABLE crawl_item MODIFY item_mode          VARCHAR(30) NOT NULL;
ALTER TABLE crawl_item MODIFY status             VARCHAR(30) NOT NULL;
ALTER TABLE crawl_item MODIFY fail_reason        VARCHAR(30);
ALTER TABLE seed_load  MODIFY seed_type          VARCHAR(30) NOT NULL;
ALTER TABLE files      MODIFY ref_type           VARCHAR(30);
ALTER TABLE files      MODIFY file_usage         VARCHAR(30);
```

- **값은 그대로 보존된다** — 네이티브 ENUM 도 저장된 값은 문자열이고 Hibernate 는 이미 VARCHAR 로 바인딩한다(`EnumJdbcType.getJdbcTypeCode() == VARCHAR`).
  MySQL 은 이 ALTER 가 테이블 재작성이라 큰 테이블에서는 느리다 — **운영 DB 가 없는 지금이 가장 싼 시점**이다.
- 이 변경을 하고 나면 **앞으로 enum 상수 추가는 순수 추가형**이 되어 이 대장에 적을 일이 없다.
- 회귀 가드: `SchemaEnumColumnTypeIntegrationTest` — 생성된 스키마에 `DATA_TYPE = 'ENUM'` 인 컬럼이 하나도 없어야 한다.
  (`create-drop` 테스트가 이 사고를 못 잡는다는 §17-5 의 구멍을, "엔티티가 만드는 DDL 자체"를 보게 해서 메운다.)

### 9-2. `work.section` — NOT NULL 컬럼을 실데이터 50곡 위에 얹는 방법 (2026-09-10)

**문제 셋.**

1. `ddl-auto: update` 는 **NOT NULL 을 완화하지 못하고, 기존 행에 값을 채워 주지도 않는다.**
2. 그런데 `update` 는 **DDL 실패를 예외로 올리지 않는다** — 로그 한 줄만 남기고 기동을 계속한다. 그래서 컬럼이 없는 채로 서버가 뜨고, **첫 곡 조회부터 전부 500** 이 된다. `seed_load` 사고(위 표 2번째 줄)보다 나쁘다: 그때는 기동이 멈춰서 바로 알았다.
3. 로컬 `data/devdb` 에 **실데이터 곡 50건**이 이미 있다.

**대책 — 엔티티에 `@ColumnDefault("'PIANO'")` 를 붙이고, 그래도 대장에 등재한다.**

- `@ColumnDefault` 를 붙이면 Hibernate 가 만드는 DDL 이 `... varchar(30) default 'PIANO' not null` 이 되어 **기존 행이 있어도 ALTER 가 성공할 수 있다**(H2·MySQL 모두 DEFAULT 가 있으면 기존 행을 그 값으로 채운다). 새로 만드는 DB(테스트 `create-drop`·초기화 후 로컬·첫 배포 MySQL)와 마이그레이션한 DB의 **스키마가 한 글자도 안 달라진다**(`recommended_edition_reviewed` 의 `@ColumnDefault("false")` 와 같은 패턴).
- **그래도 대장에 넣는 이유**: 위 2번(조용한 실패) 때문이다. "될 것"에 서버 50곡을 걸지 않는다. 손으로 먼저 실행해 두면 Hibernate 가 할 일이 없어져 **어느 쪽이든 결과가 같아진다.**

**backend-dev 실행 절차 (이 순서를 지킨다 — 새 코드 기동이 마지막이다).**

```sql
-- 0) data/ 백업 (기존 data_backup_* 방식 그대로)
-- 1) 컬럼 추가 (H2, 서버를 내린 상태에서)
ALTER TABLE work ADD COLUMN section VARCHAR(30) DEFAULT 'PIANO' NOT NULL;
-- 2) 백필 확인 — DEFAULT 로 이미 채워졌어야 한다. 혹시 비었으면 채운다
UPDATE work SET section = 'PIANO' WHERE section IS NULL OR section = '';
-- 3) 확인: 50 (전부 PIANO 한 줄이어야 한다)
SELECT section, COUNT(*) FROM work GROUP BY section;
-- 4) 새 코드 기동 → GET /api/works/search?q=월광 이 200 인지 확인
```

- **인덱스를 만들지 않는다.** 1차에는 모든 행이 `PIANO` 라 카디널리티가 1이고, 옵티마이저가 쓰지 않는다. `work` 는 수백 행이고 검색은 이미 `LIKE '%…%'` 풀스캔이다(§3-3 주석). 구분이 실제로 둘 이상 열려 행이 갈릴 때 `idx_work_section` 을 그때 추가한다 — 그건 **추가형**이라 이 대장에 적을 일도 없다.
- **`works.csv` 에 `section` 열을 만들지 않는다.** 시드 곡 50개는 전부 피아노이고, 로더는 **삽입 전용**이라 열을 더해도 이미 적재된 행에는 닿지 않는다 — `collection_guide` 처럼 **백필 패스를 하나 더** 만들어야 하는데, §6 이 "시드가 관리자 입력을 언제 덮는지 아무도 설명 못 하게 되므로 구멍을 여러 개 뚫지 않는다" 고 못 박았다. 여기서는 그럴 필요가 아예 없다: 엔티티 기본값이 `PIANO` 라 **로더가 만드는 새 곡도 `PIANO`** 이고, 이미 적재된 곡은 위 SQL 한 줄이 끝낸다. 시드로 다른 구분의 곡을 넣게 되는 날 CSV 에 열을 더한다.
- **(2026-09-10 원안, 2026-09-23 개정) 1차에 `section` 값을 바꾸는 경로는 없었다 — 이제 생겼다.** 기획 04 §9 8-7 이 "구분 배정은 구분을 여는 시점의 과제"라고 미뤄 둔 시점이 지금이다(사용자 요청 2026-09-23 "피아노 말고 다른 악보들도 다 하자"). 값을 바꾸는 경로는 §3-3 표에 적은 둘(신규 곡 생성 시 배정 / 관리자가 §4-8 로 수정)뿐이고, **수집이 `NOT_PIANO_SOLO` 를 다른 구분으로 자동 전환하는 배치는 여전히 없다**(기획 04 §2-2 그대로) — 그 부분은 §9-2 원안의 판단이 유지된다. 자세한 내용·근거는 **§9-4**(crawl_job.target_section)·**§9-5**(HiddenReason 확장)·02 §0-7·§4-8·§6-2.

### 9-4. `crawl_job.target_section` — 수집 작업의 대상 구분 (2026-09-23)

**배경.** 사용자 요청 "피아노 말고 다른 악보들도 다 하자"로 바이올린 구분을 연다(1단계). `work.section` 은 §9-2 로 이미 NOT NULL 컬럼이지만 그 값을 정하는 경로가 없었다 — 이제 **수집이 신규 곡을 만들 때 이 컬럼 값으로 정한다**(02 §6-10). 그러려면 "이 수집 작업이 무엇을 찾고 있는가"를 작업 자체가 알아야 한다.

**왜 작업(`crawl_job`) 단위인가, 항목(`crawl_item`) 단위가 아닌가.** 관리자는 "바이올린 소나타 URL 30개"처럼 **구분이 같은 묶음**으로 수집을 돌린다(01_MVP §F7 의 주소 확인 흐름 그대로 — 03_1차_큐레이션 문서가 피아노 100곡을 그렇게 모았다). 항목마다 구분을 따로 받으면 관리자가 매 줄 고르는 입력만 늘고, 실제로 섞어서 돌릴 이유가 없다(있다면 관리자가 잘못 고른 것이고, 그건 편성 판정이 걸러 준다 — 02 §6-11).

**같은 패턴 재사용.** `work.section`(§9-2)과 완전히 같은 문제·같은 해법이다: `@ColumnDefault("'PIANO'")` 를 붙여 실행 순서(SQL 먼저, 코드 기동은 마지막)를 그대로 따른다. **생략하면 옛 동작과 완전히 같다** — 지금까지 수집 작업은 전부 암묵적으로 "피아노를 찾는다"였고, 이 컬럼의 기본값이 그 암묵을 명시값으로 바꿀 뿐이다.

```sql
ALTER TABLE crawl_job ADD COLUMN target_section VARCHAR(30) DEFAULT 'PIANO' NOT NULL;
UPDATE crawl_job SET target_section = 'PIANO' WHERE target_section IS NULL OR target_section = '';
SELECT target_section, COUNT(*) FROM crawl_job GROUP BY target_section;  -- 기존 행은 전부 PIANO 한 줄
```

**`ORCHESTRA` 는 작업 생성에서 막는다(400).** 오케스트라 총보의 편성 판정 규칙(§9-5 의 `SectionInstrumentRule` 과 같은 모양이 될 것)은 아직 정하지 않았다 — 규칙 없이 `target_section=ORCHESTRA` 를 받으면 편성 판정이 전부 통과하거나 전부 실패하는 미정의 동작이 된다. 2단계에서 오케스트라를 열 때 이 제한을 푼다.

### 9-5. `HiddenReason.NOT_VIOLIN_ENSEMBLE` — enum 상수 추가와 `CHECK` 제약 (2026-09-23)

03_기술결정 §25-3 이 미리 적어 둔 "다음에 enum 상수를 실제로 추가하는 첫 순간"이 이것이다. §9-1 로 `hidden_reason` 컬럼의 **DDL 타입**은 네이티브 `enum(...)` 이 아니라 `VARCHAR(30)` 이지만, Hibernate 6 은 `@Enumerated(STRING)` 컬럼에 **별도로 `CHECK (hidden_reason in ('NOT_PIANO_SOLO'))` 같은 제약을 만든다** — 이건 컬럼 타입과 무관한 별개 메커니즘이라 §9-1 로 없어지지 않았다.

**증상 — 손으로 실행하지 않으면.** 바이올린 대상 수집이 편성 불일치 곡을 `hidden_reason = 'NOT_VIOLIN_ENSEMBLE'` 로 저장하려는 순간, 옛 제약(`NOT_PIANO_SOLO` 하나만 허용)에 걸려 `INSERT`/`UPDATE` 가 **제약 위반 500** 이 된다. `seed_load.seed_type` 사고(§9 표 2번째 줄)와 같은 모양이다.

**대책.**

```sql
-- 1) 제약 이름 확인 — H2·MySQL 모두 생성 DDL 로 실제 이름을 본다(엔진·버전마다 이름 규칙이 다르다, 03_기술결정 §25-3)
--    H2 예: SHOW COLUMNS FROM work; 또는 INFORMATION_SCHEMA.CONSTRAINTS 조회로 CHECK 제약 이름을 찾는다.
--    MySQL 8 예: SELECT CONSTRAINT_NAME FROM information_schema.CHECK_CONSTRAINTS WHERE TABLE_NAME='work';
-- 2) 그 이름으로 드롭 (이름은 backend-dev 가 로컬에서 확인해 채운다 — 값을 지어내지 않는다)
ALTER TABLE work DROP CONSTRAINT <확인한 제약 이름>;
-- 3) 새 코드 기동 → Hibernate 가 새 CHECK(NOT_PIANO_SOLO, NOT_VIOLIN_ENSEMBLE 둘 다 허용)를 다시 만든다
-- 4) 확인: 바이올린 대상 수집 1건이 편성 불일치 곡을 NOT_VIOLIN_ENSEMBLE 로 정상 저장하는지
```

- **`section` 컬럼은 이 문제가 없다.** `Section` enum 은 §9-2 시점에 이미 `PIANO/VIOLIN/ORCHESTRA` 세 값이 전부 선언돼 있었으므로, 컬럼이 **처음 만들어질 때** `CHECK` 제약도 세 값을 전부 허용하도록 한 번에 생성된다. 이번 사고는 "**나중에** 상수를 추가"하는 경우에만 난다.
- **2단계(오케스트라)를 열 때 같은 절차가 한 번 더 필요하다** — `HiddenReason` 에 상수를 또 추가하면(예: `NOT_ORCHESTRA_SCORE`) 이 표에 같은 모양의 줄이 하나 더 늘어난다. 그때 손대는 다른 enum(예: 오케스트라 전용 판본 종류가 생기면)도 같이 확인한다.
- 회귀 가드는 §9-1 의 `SchemaEnumColumnTypeIntegrationTest` 로는 못 잡는다(그 테스트는 **타입**만 본다 — 03_기술결정 §25-3 에 이미 적힌 한계). 이 마이그레이션 자체의 검증은 수동(로컬 기동 후 §9-4 마지막 줄과 같은 확인 절차) — 새 회귀 테스트를 추가하지 않는다(CI/로컬 H2 는 매번 `create-drop` 이라 이 종류의 사고를 애초에 재현하지 못한다, §9-1 의 기존 한계와 같다).

### 9-6. `work.musical_key` 확장 + 크롤러 문자열 길이 안전장치 (2026-09-23, 실데이터 사고)

**실제로 터진 것.** 준비 중 곡(판본 0개)을 로그로 추적한 결과, 여러 건이 이 모양이었다.

```
ERROR CrawlWorker - 수집 항목 처리 중 예기치 않은 오류 - itemId: 176,
      url: https://imslp.org/wiki/10_Preludes,_Op.23_(Rachmaninoff,_Sergei)
org.springframework.dao.DataIntegrityViolationException: could not execute statement
  [Value too long for column "MUSICAL_KEY CHARACTER VARYING(50)":
   "U&'Uses all major and minor keys (together ...
  at CrawlPersistService.upsertWork(CrawlPersistService.java:131)
```

라흐마니노프 전주곡 Op.23 의 IMSLP `Key` 필드는 "C major" 같은 표기가 아니라 "Uses all major and minor keys (together with …)" 처럼 **문장형**이다. `work.musical_key` 가 `VARCHAR(50)` 이라 이 값 하나가 `CrawlPersistService.upsertWork`(01_ERD §7 "수집 upsert")의 **단일 트랜잭션**을 `DataIntegrityViolationException` 으로 굴렸고, 그 트랜잭션 안에서 만들던 곡·별칭·작품번호·판본이 **전부 롤백**됐다 — `musical_key` 하나가 길다고 곡 전체가 사라진 것이다. 관리 화면에는 `CrawlFailReason.INTERNAL_ERROR` 의 고정 문구 `"처리 중 오류가 났어요"` 만 남아(02 §6-6) 원인을 알 수 없었다.

**전수 점검 — `ImslpWorkPageParser` 가 `work`·`edition` 에 넣는 모든 문자열 필드.** 컬럼 길이는 이 문서 §3-3·§3-6 대조.

| 필드 | 컬럼 길이 | 점검 전 파서 상태 | 조치 |
|---|---|---|---|
| `work.musical_key` |~~50~~ → **300** | **안 자름 — 실제로 터진 필드** | **컬럼 확장 + 파서 truncate(300)** |
| `work.title_original` | 300 | 안 자름(위험은 낮지만 무방비) | 파서에서 길이만 clamp(300) — NOT NULL 이라 §하단 이유로 `truncate()` 재사용 안 함 |
| `composer.name_original` | 200 | 안 자름 | 파서 truncate(200). **URL(`composerImslpUrl`)은 자르기 전 원문으로 만든다** — 잘라서 만들면 존재하지 않는 카테고리 페이지로 링크가 깨진다 |
| `work_alias.alias`(Alternative Title·Name Translations·Name Aliases) | 200 | 안 자름 | 파서 truncate(200), 항목마다 |
| `work_catalog_number.catalog_value`(Opus/Catalogue Number) | 100 | 안 자름 | 파서 truncate(100), 항목마다. 파생값 `sort_key`(600)는 `CatalogSortKey.of()` 가 이미 자체적으로 600자에서 자르므로(주석 참고) 원문을 먼저 자르면 이중으로 안전하다 |
| `edition.section_label`(탭의 `h4` 제목) | 200 | 안 자름 | 파서 truncate(200) |
| `edition.imslp_file_id` | 20 | 안 자름 | **자르지 않는다** — IMSLP 가 만드는 시스템 식별자라 사람이 쓴 자유 텍스트가 아니고(위험이 사실상 0), 더 중요하게는 **자르면 잘못된 파일을 가리키는 값이 조용히 만들어진다**(다운로드 URL·유니크 조회가 전부 이 값을 쓴다 — 01_ERD §7 "수집 판본 조회"). 식별자·URL 류는 자르는 대상이 아니라는 원칙(아래) |
| `edition.imslp_original_file_name` / `imslp_description` / `scanner` / `editor` / `arranger` / `publisher` / `plate_number` / `imslp_copyright_text` | 각 300/300/200/200/200/300/100/200 | **이미 파서가 자르고 있었다**(`ImslpWorkPageParser.truncate` 기존 사용처) | 변경 없음 |
| `work.composition_year` / `work.movements` | 20 / 500 | **이미 자르고 있었다** | 변경 없음 |
| `work.imslp_url` / `composer.imslp_url` / `edition.imslp_file_url` | 500 | 안 자름(파생 URL) | **손대지 않는다** — 아래 "남은 미결" |

**정책 (질문 3개에 대한 답).**

1. **한 필드가 길어도 곡 전체가 실패하면 안 된다 → "자른다"를 택한다.** 컬럼을 전부 넓히는 방향은 "얼마나 넓히면 충분한가"에 끝이 없다(IMSLP 는 사람이 쓴 위키라 상한이 없다) — 결국 안전장치가 필요하고, 안전장치가 있으면 대부분의 필드는 넓힐 필요가 없다. **예외 하나가 `musical_key` 다** — 이 필드만 "정상적인 값"이 문장형일 수 있다는 근거(라흐마니노프 Op.23 이 실증)가 있어 50 → 300 으로 **같이** 넓혔다. 나머지(작곡가명·별칭·작품번호·섹션 라벨)는 넘치는 것 자체가 IMSLP 쪽의 드문 이상값이라 컬럼을 넓히지 않고 **안전장치(자르기)만** 둔다 — 잘려도 검색·표시가 약간 불완전해질 뿐 곡이 사라지는 것보다는 훨씬 낫다.
2. **자르는 자리는 파서 하나뿐이다.** `ImslpWorkPageParser` 가 이미 `imslp_description`·`scanner`·`editor`·`arranger`·`publisher`·`plate_number`·`imslp_copyright_text`·`movements`·`composition_year` 를 이 방식으로 자르고 있었다 — 그 관례를 나머지 필드로 넓힌 것뿐이다. 엔티티(`WorkEntity`/`EditionEntity`)나 `CrawlPersistService` 에는 자르는 코드를 두지 않는다 — 규칙이 두 곳에 살면 한쪽만 고치고 잊는 날이 온다. **식별자·URL 류(`imslp_file_id`, `*_url`)는 자르지 않는다** — 자유 텍스트가 아니라 다른 곳(다운로드·유니크 조회·카테고리 링크)이 참조하는 값이라, 자르면 "덜 보이는 것"이 아니라 "잘못된 것을 가리키는 것"이 된다.
3. **NOT NULL 컬럼(`title_original`)은 기존 `truncate()`(빈 문자열 → `null`)를 그대로 쓰지 않는다.** `ImslpWorkPageParser.truncate` 는 `movements`·`composition_year` 처럼 nullable 컬럼을 염두에 두고 "빈 값이면 null" 로 짠 것이라, `title_original` 처럼 NOT NULL 인 필드에 그대로 쓰면 **입력이 어쩌다 빈 문자열일 때 길이 초과 대신 NULL 제약 위반이라는 새 실패 모드를 만든다.** `parseTitle()` 안에서 길이만 자르는 두 줄을 따로 뒀다(빈 문자열이면 빈 문자열 그대로 반환 — 어차피 `parseTitle()` 은 `<title>` 태그·URL 순으로 폴백하므로 실질적으로 빈 값이 나올 일이 없다).

**DTO 검증도 같이 넓혔다.** `WorkSaveDTO.musicalKey` 의 `@Size(max = 50)` 을 그대로 두면 수집은 성공하는데 관리자가 **그 곡을 관리 화면에서 다시 저장**하려는 순간(§4-8, 제목만 고쳐도 PUT 은 전체 교체라 `musicalKey` 도 함께 왕복된다) 400 `VALIDATION_ERROR` 를 맞는다 — 컬럼과 DTO 상한은 02 §0-6 이 "같은 값"이라고 못박은 계약이라 한쪽만 넓히면 그 자체로 새 어긋남이다. `@Size(max = 300)` 으로 함께 바꿨다(회귀 가드: `AdminSaveLengthValidationIntegrationTest#work_musicalKey_maxLength`).

**마이그레이션.** `ddl-auto: update` 는 **추가만** 한다(이 대장 서두) — `musical_key` 컬럼은 이미 존재하므로 "없는 컬럼을 추가"하는 경우가 아니라 **길이 확장(MODIFY)** 이고, Hibernate SchemaUpdate 는 기존 컬럼의 타입·길이를 바꾸지 않는다(`work.section` §9-2·`crawl_job.target_section` §9-4 는 반대로 **신설** 컬럼이라 `update` 가 반영했던 것과 다르다 — 혼동하지 않는다). 그래서 위 §9 표에 SQL 을 적었다. **실데이터 111곡이 있는 DB**(로컬 `data/devdb`) 라 백업 후 손으로 실행한다.

```sql
-- 0) data/ 백업
-- 1) 컬럼 확장 (H2, 서버를 내린 상태에서)
ALTER TABLE work ALTER COLUMN musical_key VARCHAR(300);
-- 2) 확인 — 실패했던 라흐마니노프 Op.23 재수집 1건이 SUCCESS·판본 N개로 끝나는지
-- 3) 새 코드 기동
```

넓히기만 하고 파서를 고치지 않으면(또는 그 반대) §9-6 사고가 재현된다 — 파서가 300자로 잘라도 컬럼이 여전히 50자면 넘치고, 컬럼만 300자면 파서가 안 자른 340자짜리 값(더 긴 IMSLP 문장)이 다시 곡을 통째로 날릴 수 있다. **둘은 반드시 같이 간다.**

**Red 테스트.**

| 스택 | 파일 | 검증 |
|---|---|---|
| 크롤러 (컨트롤러 통합) | `CrawlFieldLengthIntegrationTest`(신규) | `musical_key`·`title_original`·`composer.name_original`·`work_alias.alias`·`work_catalog_number.catalog_value` 를 컬럼 길이보다 명백히 길게 만든 픽스처(`long_fields.html`)로 수집 1건을 돌려 **항목이 SUCCESS·판본 1개**로 끝나고(=트랜잭션이 롤백되지 않고) 각 필드가 정확히 자른 길이로 저장되는지 |
| 관리 API 검증 (컨트롤러 통합) | `AdminSaveLengthValidationIntegrationTest#work_musicalKey_maxLength`(신규 메서드, 기존 파일에 추가) | `musicalKey` 301자 → 400 `VALIDATION_ERROR` field `musicalKey`, 경계값 300자 → 201(기존 파일의 "경계값은 통과해야 한다" 관례 그대로) |

**실패 사유가 `"처리 중 오류가 났어요"` 로만 남는 문제 — 문구는 바꾸지 않는다.**

1. **그 문구는 계약이다.** 02 §6-6 이 "message 고정 문구(qa 대조용)" 이라고 못박았고, `CrawlFailReason.INTERNAL_ERROR` 의 문구를 조건부로 바꾸면 §6-6 을 대조하는 qa 회귀와 정확히 부딪힌다(같은 문서가 바이올린 구분 작업으로 HIDDEN 문구를 `targetSection` 별로 나누는 중이라 — §6-6 최신본 참고 — 이 자리를 더 건드리면 두 변경이 뒤섞인다).
2. **원인은 이미 서버 로그에 남아 있었다.** `CrawlWorker.processItem` 의 `catch (Exception e)` 가 `log.error(..., reason, e)` 로 **예외 객체(스택 트레이스 포함)를 마지막 인자로 넘긴다** — 이번 사고의 원인(`Value too long for column "MUSICAL_KEY..."`)도 그 경로로 이미 잡을 수 있었다(이 조사 자체가 그 로그로 시작했다). 부족했던 것은 "관리자가 화면만 보고 원인을 안다"가 아니라 "원인 자체가 재발한다"였다 — 이번 수정(자르기)이 바로 그 재발을 없앤다.
3. **과하게 만들지 않는다.** "관리자가 화면에서 더 자세한 사유를 본다"는 것은 이번 결함과 독립된 **일반 기능 요청**이다(INTERNAL_ERROR 뿐 아니라 다른 실패 사유에도 해당할 질문) — 필요하면 product-planner/senior-dev 가 별도로 범위를 정할 일이고, 이 티켓(컬럼 길이) 하나를 고치자고 메시지 계약과 워커 예외 처리 구조를 같이 흔들지 않는다.

**남은 미결.**

- **정규화 컬럼의 이론적 잔여 위험.** `SearchNormalizer.normalize()` 는 `ß→ss`·`æ→ae` 같은 1~2자 치환표가 있어, 이미 컬럼 길이만큼 자른 원문이라도 정규화 후 **아주 드물게** 같은 컬럼 길이를 조금 넘을 수 있다(예: 300자 전부가 `ß` 인 극단값). 실데이터 111곡·1차 큐레이션 어디에도 이런 입력은 없고, 이걸 막으려면 정규화 컬럼마다 별도 clamp 가 필요해 범위 대비 이득이 작다고 판단해 이번에는 손대지 않는다.
- **파생 URL(`composer.imslp_url` 등) 은 원문 그대로 쓴다.** 작곡가명이 200자를 넘는 것만으로도 이미 실데이터에 없는 극단값인데, 그 값으로 만든 URL이 500자를 넘으려면 작곡가명이 사실상 460자를 넘어야 한다 — 사실상 도달 불가능한 입력이라 안전장치를 추가하지 않았다.
- **"주소를 고친 재수집이 새 곡을 만드는" 별도 결함(코디네이터 공유, 이 티켓 범위 밖).** 실데이터에서 관리자가 잘못된 IMSLP 주소를 바로잡아 재수집하면 `findByImslpUrl` 이 예전 곡을 못 찾아 **새 곡**이 생기고(한국어 제목·별칭이 없는 채로), 원래 곡은 판본 0개로 "준비 중"에 남는다(실데이터 8곡, id 101~108 계열). **이것은 `upsert` 설계가 틀린 게 아니다** — `imslp_url` 을 동일성 키로 쓰는 것 자체는 01_ERD §7 의 기존 계약이고, 관리자가 **먼저 §4-8(곡 저장)의 `imslpUrl` 필드로 기존 곡의 주소를 바로잡은 뒤** 그 주소로 재수집하면 오늘 코드로도 정확히 ATTACH/REFRESH 된다 — 즉 **API 는 이미 있다.** 빠진 것은 "주소를 고칠 때는 재수집 전에 먼저 곡 편집에서 URL 을 갱신하라"는 **운영 절차(관리자 워크플로) 안내** 쪽일 가능성이 높다. 다만 이 판단은 정황 추론이고 실제 8곡이 그 절차를 안 거쳐서 생겼는지는 확인하지 못했다 — 코드를 바꿀 문제인지 안내(런북)만 보완할 문제인지는 그 8곡의 실제 발생 경위를 본 뒤(코디네이터가 DB 정리 중) 다시 판단해야 한다. 이번 `musical_key` 수정과는 독립적이라 범위에 넣지 않았다.

### 9-7. `ImslpWorkPageParser.parseBlock` — "판(版) 탭"이 발췌로 오분류되던 것 (2026-09-23, 실데이터 사고)

**증상(코디네이터 111곡 전수 측정).** `scope=MOVEMENT && movementNumber=null` 인 판본 45개(영향 곡 7개) — 그중 **4곡(녹턴 20번 유작·위안·프랑스 모음곡·안나 막달레나 음악 수첩)은 전곡·전체 판본이 0개**가 되어 §01_ERD "추천 후보 자격"(`kind=COMPLETE_SCORE && scope=COMPLETE`)에 하나도 걸리지 않는다 — 자동 추천이 영원히 불가능하다. 녹턴 20번 유작은 국내 최다 검색 피아노곡 중 하나이고 1위 판본(다운로드 123,763)이 있는데도 받을 수 없었다.

**원인.** `parseBlock` 의 옛 규칙: `sectionLabel` 이 정확히 `"Complete"` 가 아니면 **무조건** `MOVEMENT`. IMSLP 는 전곡 악보를 **판(version)별 탭**으로도 묶는데("2nd version, S.172", "Later version (B.49)") 이건 악장 구분이 아니라 같은 곡의 다른 판이다. `scope=MOVEMENT` 인데 `movementNumber=null` 인 것 자체가 이미 모순(악장이면 번호가 있어야 한다)이었다.

**전수 조사 — 오분류 45개의 섹션 제목 11종, 그리고 이 규칙이 각각을 어떻게 가르는지.**

| 섹션 제목 | 개수 | 실제 성격 | `version(s)` 포함? | 새 규칙 판정 | 맞는가 |
|---|---|---|---|---|---|
| Revised Version | 17 | 판(전곡) | ✅ | COMPLETE | ✅ |
| 2nd version, S.172 | 10 | 판(전곡) | ✅ | COMPLETE | ✅ |
| Later version (B.49) | 5 | 판(전곡) | ✅ | COMPLETE | ✅ |
| Full versions | 2 | 판(전곡) | ✅ | COMPLETE | ✅ |
| 1st version, S.171a | 1 | 판(전곡) | ✅ | COMPLETE | ✅ |
| Early version (KK IVa No.16) | 1 | 판(전곡) | ✅ | COMPLETE | ✅ |
| 1st Book (1722) | 2 | 부분(분책) | ❌ | MOVEMENT(변경 없음) | ✅ |
| 2nd Book (1725) | 2 | 부분(분책) | ❌ | MOVEMENT(변경 없음) | ✅ |
| Books I-II (Nos.1-10) | 2 | 부분(발췌 10곡) | ❌ | MOVEMENT(변경 없음) | ✅ |
| Aria | 2 | 부분(단일곡) | ❌ | MOVEMENT(변경 없음) | ✅ |
| Selections | 1 | 부분(발췌) | ❌ | MOVEMENT(변경 없음) | ✅ |

**11종 전부 정확히 갈린다.** IMSLP 의 "판" 탭 명명 관례(버전 표기는 거의 항상 "version"/"versions" 단어를 쓴다 — 리스트 위안류의 "1st/2nd version", 쇼팽 유작류의 "Early/Later version" 이 대표적인 실제 관례이지 이 11개 샘플에서만 우연히 나온 패턴이 아니다)가 근거다.

**정책 — 후보 ⑴⑵⑶ 중 ⑴(제목 키워드) 을 골랐고, ⑵⑶ 은 버렸다.**

1. **⑵ "`imslpDescription` 이 정확히 `Complete Score`" 는 버린다.** 이건 파일(=판본) 레벨 설명이라 "이 파일이 (그 섹션 안에서) 완결된 스캔이다" 라는 뜻이지 "이 섹션이 전곡이다" 라는 뜻이 아니다. 만약 "1st Book (1722)" 섹션의 파일도 IMSLP 가 "Complete Score" 라고 적어 놨다면(그 책 한 권 자체는 완결된 스캔이므로 충분히 있을 수 있다) 이 신호를 쓰면 **부분을 전곡으로** 오분류한다 — 지금 결함보다 나쁜 방향이다.
2. **⑶ "`work.movements == null` 이면 무조건 COMPLETE" 도 버린다(전면 채택은 안 함).** 녹턴 20번·위안은 실제로 movements 가 없어 이 신호가 맞지만, **프랑스 모음곡(work 64, "Revised Version" 17개)은 다악장·다곡 모음이라 movements 가 채워져 있을 가능성이 높다** — 이 경우 ⑶ 신호는 17개를 못 고친다. 반대로 안나 막달레나 음악 수첩(work 6, "1st/2nd Book")처럼 느슨한 모음곡은 IMSLP 가 movements 를 아예 안 채웠을 수도 있는데, 그때 ⑶ 을 그대로 적용하면 **진짜 분책("1st Book")을 전곡으로** 오분류한다(정확한 값은 확인 못 함 — `data/devdb` 접속 금지). 이 불확실성 자체가 ⑶ 을 **자동 재분류 규칙**으로 쓰면 안 되는 이유다.
3. **결론: `\bversions?\b`(대소문자 무시, 단어 경계) 키워드 하나만 코드에 넣는다.** `sectionLabel == null || "Complete" 완전일치(대소문자 무시) || "version(s)" 포함` 이면 `COMPLETE`. 근거: 위 11종 전부를 정확히 가르고(표), IMSLP 의 실제 명명 관례에 근거하며(추측이 아니다), **틀리는 방향이 항상 안전한 쪽**이다 — 키워드가 없는 새로운 "판" 탭 이름(예: "Urtext", "Facsimile")을 놓치면 그 판이 계속 `MOVEMENT`(발췌)로 남아 추천 후보에서 빠질 뿐이고(과소 분류, 손해는 "추천 후보가 하나 줄어든다"), 반대로 진짜 발췌를 "version" 으로 잘못 넣는 방향의 오탐은 이 11종 조사에서 전혀 나타나지 않았다.

**`scope=MOVEMENT && movementNumber=null` 불변식을 코드로 막을 것인가 — 막지 않는다.** 겉보기엔 튼튼해 보이지만(악장이면 번호가 있어야 한다) **"Aria"·"Selections"·"Books I-II (Nos.1-10)" 도 번호가 없다** — 이 세 개는 번호가 없어도 진짜 부분이 맞다(발췌·묶음이라 애초에 단일 번호로 못 나타낸다). 이 조합을 "위반이면 COMPLETE 로 강제 전환" 같은 하드 규칙으로 쓰면 이 세 개가 **부분인데 전곡으로 승격**돼 지금 결함보다 나쁜 오탐이 생긴다. 대신 **진단 신호로만 남긴다** — 새 `sectionLabel` 패턴이 나타나 이 조합이 다시 생기면 로그로 보이되(기존 파싱 실패처럼 조용히 넘어가지 않는다는 뜻, §6 아래), 자동으로 아무것도 바꾸지 않는다.

**섹션 제목(`sectionLabel`) 은 COMPLETE 로 바뀌어도 버린다 — 변경 없음.** 기존에 리터럴 `"Complete"` 탭도 `sectionLabel=null` 로 저장하던 것과 같은 규칙을 "version" 탭에도 그대로 적용한다(코드 한 곳, 예외 없음). 여러 "판" 을 서로 구분해 보여주는 화면 기능(예: "1st version" vs "2nd version" 배지)은 이번 범위 밖이다 — 필요하면 product-planner 가 별도로 판단할 일이고, 지금은 `editor`/`imslp_original_file_name`/`publishYear` 같은 기존 필드로도 여러 판을 구분할 수 있다.

**구현.** `ImslpWorkPageParser.VERSION_LABEL = Pattern.compile("(?i)\\bversions?\\b")`, `parseBlock` 의 `complete` 판정에 `|| VERSION_LABEL.matcher(sectionLabel).find()` 한 줄 추가 — 이미 반영했다.

**이미 저장된 45개 보정.** 스키마 변경이 아니라 **데이터 재계산**이라 이 문서 §9 마이그레이션 대장(SQL)이 아니라 **재수집**으로 고친다.

1. **사전 확인(코디네이터/backend-dev, 실데이터 조회만, 쓰기 없음)**: 영향받은 7곡의 판본 중 `admin_edited_at IS NOT NULL` 인 것이 있는지 본다. 있으면 그 판본은 관리자가 이미 손을 댄 것이라 `EditionEntity.refreshFromCrawl` 이 **의도적으로 건드리지 않는다**(01_ERD §7 "재수집 결과가... 관리자 편집 필드는 adminEditedAt 이 NULL 일 때만 갱신") — 위험한 덮어쓰기가 아니라 "재수집해도 그 판본만 자동으로는 안 고쳐진다" 는 뜻이니, 그런 판본이 있으면 그것만 관리자가 §5-2/§5-3 으로 손으로 `scope` 를 고친다(§9-8 참고 — 지금은 `scope` 가 관리 저장 API 필드에 없다, 아래 "관리자 수동 보정 경로" 참고).
2. **재수집**: 영향받은 **7곡**(work 64·68·26·6·102·98·4)의 IMSLP 주소로 `POST /api/admin/crawl/jobs` 를 `refresh: true` 로 한 번에 묶어 돌린다(작업 1개, 항목 7개). §6-1 규칙상 이미 있는 곡은 `refresh=true` 면 `REFRESH` 모드가 되고, **`REFRESH` 는 메타(페이지+위키텍스트)만 다시 읽고 파일은 재요청하지 않는다**(`CrawlWorker.processItem` 의 `mode == REFRESH` 분기, 메시지 "판본 정보 갱신 (파일 재요청 없음)") — 이미 받아 둔 PDF 는 그대로 재사용되고 새로 스캔하지 않는다. **IMSLP 요청은 정확히 7곡 × 2(작품 페이지 + 위키텍스트) = 14회**, 기존 `Crawl-delay` 게이트(`imslpGate.awaitRequestSlot()`, 요청 간 2초)가 자동으로 지킨다 — 이 절차를 위해 새로 만들 코드가 없다.
3. **같은 재수집이 §9-8(editor 줄 경계) 도 함께 고친다** — 같은 파서, 같은 HTML 요청이라 IMSLP 요청이 늘지 않는다(코디네이터 지시대로 묶어서 설계).
4. **저작권 자동 판정 재실행(순서 고정)**: ① 파서 배포(§9-6·§9-7·§9-8 전부 포함) → ② 위 7곡 재수집(REFRESH) → ③ `POST /api/admin/copyright/auto-judge`(§5-11, 먼저 `dryRun: true` 로 바뀔 건수 확인 후 `dryRun: false`) — 이 엔드포인트는 "+추천 판본 자동 지정" 까지 겸하고 **재실행해도 멱등**(02 §5-11 "재실행해도 안전")이라 새 코드를 만들 필요가 없다. `editor` 값이 이제 부록 B 의 4개 값과 완전 일치하는 판본이 있으면 그때 `FREE` 로 열리고, COMPLETE 로 바로잡힌 판본이 있는 곡은 그때 추천이 자동 지정된다. ④ 4곡(★추천 불가였던 곡)이 추천을 얻었는지, `recommendedEditionReviewed` 가 필요하면 관리자가 §5-6-1 로 확인함 처리.

**관리자 수동 보정 경로가 필요한가 — 지금은 아니다, 다만 여지는 남긴다.** 파서가 앞으로도 새로운 IMSLP 표기(예: "Urtext")를 놓칠 수 있다는 건 인정하지만, §4-7/§5-2 판본 수정 API 에 `scope` 필드를 여는 것은 **이번 범위를 넘는 새 계약**이다(요청 DTO·검증·화면 폼까지 늘어난다). 지금 45건은 **전부 재수집으로 고쳐지므로 수동 경로가 당장 필요하지 않다** — 다음에 또 이런 오분류가 나오고 "재수집으로는 못 고치는" 사례(예: IMSLP 원문 자체가 애매해서 코드가 영구히 못 가르는 경우)가 실제로 쌓이면 그때 product-planner·senior-dev 가 `scope` 수동 편집 계약을 논의한다. 미결로 남긴다.

### 9-8. `ImslpWorkPageParser` — `<br>` 로 나뉜 편집자·판 표기가 한 값으로 붙던 것 (2026-09-23, 실데이터 사고)

**증상.** `Editor`/`Arranger` 칸 안에서 IMSLP 가 `<br>` 로 줄바꿔 적은 값(공동 편집자 여러 명, 또는 "편집자 이름 + 판 표기")이 `td.text()` 로 공백 하나에 뭉개진다 — `"Ignacy Jan Paderewski Ludwik Bronarski Józef Turczyński"`(편집자 3명), `"Narodowy Instytut Fryderyka Chopina Twelfth edition"`(기관명 + 판 표기)처럼 몇 명인지·무엇이 이름이고 무엇이 표기인지 읽을 수 없는 값이 저장된다.

**왜 그냥 두면 안 되나.**

1. **02_저작권_판정_지침 부록 B 가 `editor` 완전 일치(대소문자 무시)에 기댄다.** `First edition`/`First edition (reprint)`/`First edition (reissue)`/`First edition (French)` 4개 값과 정확히 같을 때만 "편집 작업 없음" 으로 규칙 5(편집자 없음 → 출판+70년)를 태운다. IMSLP 원문이 실제로 "First edition" 한 줄뿐이었어도 그 뒤에 `<br>` 로 다른 줄이 붙어 있으면(있을 수 있다 — 부록 B 조사 자체가 `<br>` 경계 없는 원본 데이터로 했다는 보장이 없다) 완전 일치가 깨져 계속 막힌다.
2. **추천 근거 화면이 `editor` 를 그대로 노출한다**(이번 라운드 핵심 요구). "Ignacy Jan Paderewski Ludwik Bronarski Józef Turczyński" 한 덩어리로는 관리자가 몇 명인지·누가 무엇을 했는지 읽을 수 없다.

**실 IMSLP HTML 구조 확인 — 새로 접속하지 않고 기존 픽스처로 확인했다.** `src/test/resources/imslp/moonlight.html` 에 **이미 실제 구조 그대로의 사례**가 있다(모두 실제 IMSLP 마크업을 옮겨 적은 픽스처, 00 조사 §1):

```html
<!-- 공동 편집자 2명 — moonlight.html IMSLP32718 -->
<td><a ...>Louis Köhler</a>&nbsp;(1820–1886)<br><a ...>Adolf Ruthardt</a>&nbsp;(1849–1934)</td>

<!-- 편집자 + 판 표기 — elise.html IMSLP103834 -->
<td><a ...>Ludwig Nohl</a>&nbsp;(1831–1885)<br>First edition</td>
```
**`<br>` 하나로 줄이 나뉜다.** `<li>`/목록 구조가 아니다 — 이미 `scanner()` 메서드가 같은 모양(`div.we_file_info span.mh555` 안의 "PDF scanned by X<br>업로더 (날짜)")을 `<br>` 분리로 처리하고 있어(298행 부근, 기존 코드) 이번 결함과 같은 패턴임을 그 코드 자체가 방증한다.

**정책.**

1. **경계는 `<br>` 로 쪼갠 뒤 기존 `;`(세미콜론) 관례로 잇는다** — 새 구분자를 만들지 않는다(코디네이터 지시). `td.html()` 을 `<br>`(대소문자 무시, `<br/>` 도) 로 나누고 각 조각을 `Jsoup.parse(fragment).text()` 로 정리한 뒤 `"; "` 로 합친다 — `scanner()` 가 이미 쓰는 `info.html().split("<br>...")` 기법을 재사용했다(신규 `BR_TAG` 상수로 두 곳에서 공유).
2. **`, revision`/`, preface`/`, fingering` 같은 역할 꼬리표는 손대지 않는다** — 미결. 이건 **같은 줄 안**에서 **쉼표**로 붙는 사람 이름의 일부 같은 꼬리표라(`<br>` 경계 문제가 아니다), 이름과 역할을 가르려면 역할 사전을 만들어야 하는데 범위가 이번 결함(줄 경계)보다 크다. 지금은 `"Carl Adolf Martienssen, revision"` 처럼 한 조각으로 남는다 — 이전에도 그랬고, 부록 B 판정에는 영향이 없다(실명 포함 값은 원래도 "편집자 있음" 으로 막혀야 정상이고 계속 그렇다).
3. **분류 결과가 바뀌는 경우는 없고, 값이 더 읽기 좋아질 뿐이다** — 확인한 3가지 사례(moonlight 공동편집자·elise 이름+판표기·정책 문서의 "Max Pauer Carl Adolf Martienssen, revision" 류) 전부 고친 뒤에도 부록 B 4개 값과 **여전히 불일치**(실명이 포함돼 있으므로) 해서 "편집자 있음" 그대로다 — 이 수정 자체가 새로 `FREE` 로 여는 판본을 만들지는 않는다(부록 A §A-1 규칙 5 는 여전히 안 탄다). 다만 IMSLP 원문이 진짜로 "First edition" 한 줄뿐인데 `<br>` 로 다른 잡음이 붙어 있던 판본이 있었다면 그건 이제 정확히 일치해 새로 열릴 수 있다 — 몇 건인지는 재수집·재판정을 돌려 봐야 안다(아래).

**이미 저장된 값의 보정 — §9-7 과 같은 재수집으로 함께 처리한다(코디네이터 지시).** 별도 IMSLP 요청을 만들지 않는다. §9-7 의 7곡 재수집이 이 필드도 같이 고친다. **다만 이 결함은 7곡보다 넓게 퍼져 있을 수 있다** — 부록 B 조사가 111곡 전체의 `editor` 값 2,008건(`EDITOR_UNVERIFIABLE`)을 대상으로 했으므로, `<br>` 로 붙은 값이 이 7곡 밖에도 있을 수 있다. **111곡 전체 재수집은 이번 범위에 넣지 않는다** — 위험 방향이 안전 쪽(과잉 차단만 발생, 잘못된 `FREE` 개방은 없다, 위 정책 3번)이라 급하지 않고, 111곡 × 2요청 = 222회(약 7분, Crawl-delay 2초 기준)는 운영 판단이 필요한 규모다. 다음 정기 재수집 사이클에 자연히 반영되거나, 코디네이터가 필요하다고 판단하면 별도로 돌린다.

**저작권 자동 판정 재실행 순서 — §9-7 과 완전히 같다(같은 재수집이므로).** 파서 배포 → 7곡 REFRESH → `POST /api/admin/copyright/auto-judge`(`dryRun: true` 로 먼저 확인) 순서 하나로 두 결함이 함께 반영된다.

**구현.** `BR_TAG` 상수 신설(기존 `scanner()` 의 인라인 정규식을 상수로 승격, 동작 변경 없음) + `joinLines(Element td)` 헬퍼 신설 + `Editor`/`Arranger` 추출을 `clean(td.text())` → `joinLines(td)` 로 교체 — 이미 반영했다. `Publisher`/`Copyright` 칸은 이번 조사에서 `<br>` 다중 사례가 확인되지 않아 손대지 않았다(`Copyright` 는 애초에 `<a title^=IMSLP:>` 링크에서 값을 읽어 `<br>` 문제와 무관).


### 9-9. `ImslpWorkPageParser` — 출판 연도가 권·카탈로그 번호로 읽히던 것, 그리고 그 연도가 저작권 판정을 오염시킨 것 (2026-11-23, 실데이터 사고)

**마이그레이션: 필요 없다.** `edition.publish_year`(§3-6)는 이미 `INT NULL` 이고 컬럼·제약·인덱스가 하나도 바뀌지 않는다. 바뀌는 것은 **저장되는 값**뿐이라
§9 맨 위 표(손으로 실행할 SQL 목록)에 줄을 더하지 않는다 — 값 보정은 SQL 이 아니라 **재수집**(§6-12)과 **자동 판정 재실행**(§5-11·§5-12)으로 한다.
(데이터 UPDATE SQL 로 고치지 않는 이유: 정답은 IMSLP 원문 `publisher` 문자열에서 다시 읽어야 나온다. 문자열은 `edition.publisher` 에 있지만 300자로 잘려 있고, 같은 규칙을 SQL 로
다시 짜면 규칙이 두 곳에 산다 — §9-6 이 "자르는 자리는 파서 하나뿐"이라고 한 것과 같은 이유다.)

**증상(코디네이터 실데이터 전수 측정).** 판본 6,405개 중 **178개**가 비정상 연도(1700 미만 또는 2026 초과). 옛 `YEAR = (1[0-9]{3}|20[0-9]{2})` 가 `publisher` 문자열의 **첫 4자리 숫자**를 집었고,
IMSLP `Pub. Info.` 칸에는 연도보다 먼저 권·카탈로그·판 번호가 온다(`No. 1376`, `Vol.1127`, `(LMC 1039)`, `Plate 11410`).

**진짜 문제 — 틀린 연도가 판정을 관대한 쪽으로만 틀렸다.** 틀린 값은 번호라 거의 항상 실제 연도보다 작다. `CopyrightAutoJudge` 규칙 7(`publishYear + 120 < 올해` → `PD_OLD_PUBLICATION` FREE)이
작은 값을 "아주 오래된 판"으로 읽는다. 측정: `PD_OLD_PUBLICATION` FREE 1,190건 중 **177건**이 틀린 연도 기반. 최악: 짐노페디 ed 546 — `No. 1376, 1980` 의 1980년 우르텍스트 판을 **1376년 출판**으로 읽고 공개 판정.

**⚠ 코디네이터 측정이 놓친 두 번째 오염 경로 — 규칙 5(`PD_NO_EDITOR`)도 연도를 본다.** 규칙 5 는 `publishYear == null || publishYear + 70 < 올해` 면 FREE 다.
편집자 표기가 없는데 실제 연도가 최근(올해 − 70 이내, 즉 1957 이후)인 판본이 번호로 틀린 작은 연도를 가졌다면 **규칙 5 로도 열렸다**(실제 연도가 있으면 `PUBLICATION_TOO_RECENT` 로 막혔어야 한다).
177건 집계는 `PD_OLD_PUBLICATION` 만 센 것이라 **`PD_NO_EDITOR` 쪽 오염은 아직 세지 않았다.** 아래 "보정" 이 `undo → 재판정` 전체 경로라 이 경로도 함께 바로잡히지만, 영향 규모는 재판정 결과의
`skipped.PUBLICATION_TOO_RECENT` 증가분으로 확인한다(§5-11 응답에 이미 있다 — 새 코드 불필요).

**안전 방향 — "잘못 읽는 것"과 "못 읽는 것" 중 못 읽는 쪽이 안전하다.**

| 읽기 결과 | 규칙 5 (편집자 없음) | 규칙 7 (편집자 있음) | 판정 |
|---|---|---|---|
| 실제보다 **작게 잘못 읽음**(옛 버그) | 열림 — 최근 판도 "오래됨" | 열림 — 120년 경과로 오인 | **위험: 없는 근거로 연다** |
| 실제보다 **크게 잘못 읽음**(예: 번호 1950 vs 실제 1890) | 막힘(TOO_RECENT) | 막힘(EDITOR_UNVERIFIABLE) | 안전: 사람이 한 번 더 본다 |
| **못 읽음 = `null`**(n.d.) | 열림 — 규칙 5 는 n.d. 를 원래 통과시킨다(부록 A §A-2: 편집자 표기 없는 옛 스캔은 새 저작권이 없다) | 막힘 | 규칙 5 는 기존 정책 그대로, 규칙 7 은 안전 |

그래서 파서는 **(1) 확신 못 하면 `null`, (2) 후보가 둘 이상이면 큰 쪽, (3) 타당 범위(1500~올해) 밖은 `null`** 로 기운다. 큰 쪽/null 이 틀려도 비용은 "관리자가 한 번 더 본다"이고, 작은 쪽이 틀리면 **남의 저작물을 연다**.
(비대칭 원칙: 오탐 비용은 대기함 한 줄, 미탐 비용은 법적 리스크.) 새 규칙의 정의는 02 §6-13.

**구현 위치.** 파서의 `YEAR` 정규식을 지우고 순수 함수 `PublishYearExtractor.extract(String publisher, int currentYear)` 하나로 옮긴다(`CopyrightAutoJudge` 와 같은 패턴: 값만 받아 값을 돌려준다, 시계 없음).
`currentYear` 는 `ImslpWorkPageParser` 가 생성자로 받은 `app.timezone`(`CopyrightAutoJudgeService` 와 같은 `@Value("${app.timezone}")`)으로 `Year.now(zone)` 를 구해 넘긴다 — 상수로 박지 않는다.
`PLATE` 정규식(판 번호 추출)은 **건드리지 않는다.** 연도 추출이 `Plate` 이후를 보지 않으므로(02 §6-13 규칙 ①) 두 추출이 같은 문자열을 읽어도 충돌하지 않는다.

**이미 저장된 오염의 보정 — 절차와 파급은 02 §6-13-2.** 요약: 파서 배포 → **104곡 메타 재수집(REFRESH, `refresh:true`)** → `undo` → 즉시 `auto-judge`. 이 한 번으로 §9-7(`scope` 오분류)·§9-8(`editor` 줄 경계)·이번 건이 전부 반영된다.
**사람이 연도를 고친 판본(`admin_edited_at IS NOT NULL`)은 재수집이 건드리지 않으므로**(§6-12 (1)) 그 판본의 연도가 범위 밖이면 관리자가 §5-3 으로 고쳐야 한다 — 보정 절차의 사전 조회 항목이다.

### 9-10. 초보자 연습용 판본 기준 — 컬럼 추가 2 + 근거 이력 1 + enum 상수 3 (2026-11-23, senior-dev)

**추가형(손으로 실행할 것 없음 — `ddl-auto: update` 가 만든다, §9 서두 기준)**
- `edition.non_solo BOOLEAN NOT NULL DEFAULT FALSE` (`@ColumnDefault("false")`) — 혼자 칠 수 없는 판본(4手·두 대 피아노·반주보)의 관리자 표시. 기본 false 라 기존 6,772행이 그대로 열린다(`recommended_edition_reviewed` 와 같은 패턴). **실데이터 복사본으로 기동해 기존 행이 전부 false 인지 확인**(DDL 실패가 조용히 삼켜지는 §9-2 위험).
- `edition.imslp_image_type VARCHAR(50) NULL` — IMSLP 위키텍스트 `Image Type` 원문(`Normal Scan`/`Typeset`/`Manuscript Scan`…). IMSLP 거울 필드(02 §6-12: 재수집이 항상 갱신). **enum 이 아니다**(값이 늘어도 CHECK 사고가 없게). 기존 행은 재수집(REFRESH)이 한 번 돌아야 채워진다 — 그 전에는 자필 탐지가 `publisher` 문구 신호만으로 동작한다.
- `work_recommendation_log.batch_id VARCHAR(36) NULL` + 인덱스 `idx_recommendation_log_batch(batch_id)` — 재선정 실행 단위(02 §13-9). 기존 줄은 전부 NULL.
- 새 enum 컬럼은 없다. **새 컬럼이 enum 이 아니므로 `SchemaEnumColumnTypeIntegrationTest` 영향 없음.**

**CHECK 마이그레이션 필요(§9-5 와 같은 절차) — 실행하지 않았다, 메인 세션이 실행**
대상 컬럼 둘: `work_recommendation_log.auto_rule`(허용값 `MOST_IMSLP_DOWNLOADS, PRACTICE_TIER, PRACTICE_TIER_UNDO`), `work_recommendation_log.cleared_reason`(`EDITION_DELETED, EDITION_FILE_REMOVED, NOT_PRACTICE_READY`).
```sql
-- 1) 제약 이름 확인 (엔진마다 다르다 — 값을 지어내지 않는다)
--    H2   : SELECT CONSTRAINT_NAME, CHECK_CLAUSE FROM INFORMATION_SCHEMA.CHECK_CONSTRAINTS WHERE CHECK_CLAUSE LIKE '%AUTO_RULE%' OR CHECK_CLAUSE LIKE '%CLEARED_REASON%';
--    MySQL: SELECT CONSTRAINT_NAME, CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS WHERE CHECK_CLAUSE LIKE '%auto_rule%' OR CHECK_CLAUSE LIKE '%cleared_reason%';
-- 2) 확인한 이름으로 드롭 (H2: ALTER TABLE ... DROP CONSTRAINT <이름>;  MySQL 8: ALTER TABLE ... DROP CHECK <이름>;)
ALTER TABLE work_recommendation_log DROP CONSTRAINT <auto_rule 제약 이름>;
ALTER TABLE work_recommendation_log DROP CONSTRAINT <cleared_reason 제약 이름>;
-- 3) 새 코드로 기동 → Hibernate 가 새 허용값으로 CHECK 를 다시 만든다 (기동 순서: SQL 먼저, 새 코드 기동은 마지막)
-- 4) 확인: 자동 판정 1건 실행(assignRecommended) 뒤 근거 줄이 PRACTICE_TIER 로 저장되는지, 재선정 apply 1곡이 500 이 아닌지
```
**안 하면**: 새 코드가 뜬 직후 자동 판정 일괄 실행(§5-11)과 재선정 apply 가 `CHECK` 위반 500.

---

## 10. 게시판·채팅방 테이블 폐기 (2026-12-07 senior-dev, 기획 `01` §19 · 02 §15)

| 테이블 | 조치 | 어떻게 사라지나 |
|---|---|---|
| `community` | 폐기 | `CommunityEntity` 삭제 → `ddl-auto` 가 더 이상 만들지 않는다(로컬·테스트) |
| `comment` | 폐기 | `CommentEntity` 삭제 |
| `chat_room` | 폐기 | `RoomEntity` 삭제 |

**남는 것 — 지우지 않는다**

- **`files` 테이블과 `RefType.COMMUNITY` 상수.** 저장된 행이 그 값을 가리키고(`data-files.sql` 1건 + 운영 업로드분),
  enum 상수 삭제는 `CHECK` 제약 마이그레이션(§9-5)을 부른다. 파일 모듈은 판본 PDF 가 올라타 있는 **공용 부품**이다(02 §15-3).
- `users`·`user_roles`·`refresh` — 로그인·회원가입·마이페이지가 그대로 남는다(기획 §19-1).

**🚨 적재 스크립트를 함께 고치지 않으면 로컬이 안 뜬다** (02 §15-4a):
`src/main/resources/data-local.sql` 의 `INSERT INTO "COMMUNITY"`·`"COMMENT"`·`"CHAT_ROOM"` 블록과
`src/test/resources/` 의 `data-community.sql`·`data-comment.sql`·`data-rooms.sql`(+ 테스트 yml 3줄)을
**엔티티 삭제와 같은 변경에서** 지운다. 덤프는 매 기동 실행되는 유일한 진실이라, 없는 테이블에 INSERT 하면 기동이 죽는다.

**운영 DB 의 `DROP TABLE` 은 이번 범위가 아니다.** §9 의 마이그레이션 대장 성격(비추가형)이고 **되돌릴 수 없는 데이터 삭제**라
사람이 실행한다. 테이블을 남겨 둬도 코드가 읽지 않으므로 제품 동작에는 영향이 없다 — 배포 체크리스트에 올리고,
한동안 지켜본 뒤 지운다(순서: 코드 배포 → 관찰 → `DROP`).
