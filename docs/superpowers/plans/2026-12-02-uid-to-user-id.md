# 사용자 식별자 uid → 로그인 아이디 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (직접 구현) 또는 subagent-driven-development. 단계는 체크박스(`- [ ]`)로 추적.

**Goal:** `trd_user_info` 밖에서 `uid` 로 사용자를 가리키거나 찾던 모든 곳이 로그인 아이디(`trd_user_info.user_id`)를 쓰게 바꾼다.

**Architecture:** 마이그레이션 한 개가 자식 테이블의 사용자 칸 값을 `uid` → 로그인 아이디로 옮기고 PK 를 다시 만든다. 서버는 `AuthenticatedUser.id`·JWT subject·사용자 조회를 로그인 아이디로 바꾼다. `trd_user_info` 와 그 PK(`uid`)는 건드리지 않는다.

**Tech Stack:** Spring Boot, JPA, Flyway, PostgreSQL 16, Redis, JUnit(Testcontainers).

**Spec:** `docs/superpowers/specs/2026-12-02-uid-to-user-id-design.md`

## Global Constraints

- `trd_user_info` 는 건드리지 않는다(PK `uid`·가입 때 `uid` 부여 그대로).
- 자식 칸 길이는 varchar(20) (정의서 `USER_ID`). 외래키를 만들지 않는다. 짝이 없는 행은 지우거나 막지 않고 그대로 둔다.
- 로그인 아이디·비밀번호·토큰을 로그에 새로 남기지 않는다. 지금 있는 `userId=` 로그는 값이 로그인 아이디가 될 뿐이다.
- 외래키 없음, 무중단 규칙의 예외(스펙 "마이그레이션")를 마이그레이션 머리 주석에 쓴다.
- 문의 작성자 칸 이름은 `author_user_id` (스펙 "내가 정한 것").
- 한글 파일은 필요한 줄만 국소 수정한다(BOM 없는 UTF-8). 테스트는 바꾼 영역만 먼저, 끝에 `./gradlew check` 1번.

## Review Focus

- 옛 형식 토큰(subject `UP…`)은 401, 새 로그인 아이디 형식(소문자+숫자, 숫자만인 옛 기업 계정, 20자)은 통과한다. → 작업 2
- 로그인 → 재발급(refresh) → 로그아웃 → 모든 기기 로그아웃이 로그인 아이디 키로 끝까지 된다. → 작업 2
- 마이그레이션 뒤 짝이 없는 행(지워진 사용자)은 그대로이고, 같은 사용자의 여러 행이 PK 충돌 없이 옮겨진다. → 작업 1
- 문의 본인 수정·삭제와 관리자 삭제가 로그인 아이디로 판정된다. → 작업 2
- 임시 테이블 엑셀 가져오기: 자식 행의 `user_id` 가 사용자 시트의 `user_id` 와 맞는다. → 작업 3

---

### 작업 1: 마이그레이션

**Files:**
- Create: `backend/src/main/resources/db/migration/V202612021100__user_key_login_id.sql`
- Create: `backend/src/test/java/com/company/market/UserKeyMigrationTest.java` (`MakeDateMigrationTest` 방식: 별도 스키마, 직전 버전 `202612021000` 까지 적용 → 행 입력 → 나머지 적용)
- Modify: `backend/src/test/java/com/company/market/SchemaConstraintsTest.java` (자식 칸 길이 단언), `docs/data-model.md`

**Interfaces:**
- Produces: 자식 칸이 varchar(20) 이고 값이 로그인 아이디인 스키마. 문의 칸 `author_user_id`.

- [ ] **Step 1: 실패하는 테스트를 쓴다.** `UserKeyMigrationTest`: 사용자 2명(`uid` `UP261201001`·`UP261201002`, 로그인 아이디 `keyuser1`·`keyuser2`)과 그 uid 를 가진 매물(`trd_prod_reg`), 거래(`user_id`·`seller_id` 둘 다), 바구니, 이력, 문의 글·답글을 넣는다. 짝 없는 uid(`UP261201999`)를 가진 매물 한 줄도 넣는다. 마이그레이션 뒤: 모든 칸이 `keyuser1`/`keyuser2` 로 바뀜, 짝 없는 행은 `UP261201999` 그대로, `trd_user_info` 의 `uid`·`user_id` 는 그대로, 칸 길이 20, 같은 사용자의 매물 두 줄(등록일시 다름)이 PK 충돌 없이 존재, 문의 칸 이름이 `author_user_id`. `SchemaConstraintsTest` 에 자식 칸 `character varying(20)` 단언을 더한다.
- [ ] **Step 2:** `./gradlew test --tests "*UserKeyMigrationTest" --tests "*SchemaConstraintsTest"` 실행. FAIL 확인.
- [ ] **Step 3:** 마이그레이션을 쓴다(머리 주석: 이유, 호환성 예외, 되돌리기). 순서: 칸 길이 확장 → 값 이동(`update … from trd_user_info u where child.col = u.uid`) → PK 재생성(`trd_prod_reg`·`trd_trade_info`·`trd_cart_info`·`trd_trade_history`, 기존 PK 이름과 칸 구성은 기존 마이그레이션에서 확인) → 문의 칸 `rename` 과 값 이동. 인덱스가 사용자 칸을 쓰면 값 이동 뒤에도 유효한지 확인.
- [ ] **Step 4:** 같은 명령 PASS 확인.
- [ ] **Step 5:** 커밋 `db: 사용자 칸을 uid 에서 로그인 아이디로`

### 작업 2: 서버 — 사용자 키를 로그인 아이디로

**Files (찾은 곳 — 구현 전 `git grep -n "getId()\|findById(\|findAllById(\|UID_SUBJECT\|UP\\d" backend/src/main` 으로 빠진 곳이 없는지 다시 확인):**
- Modify: `user/service/AuthService.java`(로그인·재발급의 `user.getId()` 와 `users.findById(rotated.userId())`), `user/service/OAuthLoginService.java`, `user/service/SignupService.java`(가입 결과가 돌려주는 id), `user/service/UserService.java`(`me`), `user/service/UserDirectory.java`(`findAllById`·`findById`), `user/dto/MeResponse.java`, `user/repository/UserRepository.java`
- Modify: `common/auth/JwtProvider.java`(subject 형식 검사), `inquiry/domain/Inquiry.java`·`InquiryReply.java`·`inquiry/service/InquiryService.java`·`inquiry/dto/*`(`authorUid` → `authorUserId`, 칸 `author_user_id`)
- Test: `common/auth/JwtProviderTest.java`(신규 또는 기존에 추가), `user/controller/AuthApiTest.java`, `inquiry` 관련 테스트, 그리고 사용자를 만들어 `getId()` 를 키로 쓰던 24개 테스트 파일(`grep -rln "build()).getId()" backend/src/test`)

**Interfaces:**
- Produces: `UserRepository.findAllByLoginIdIn(Collection<String> loginIds): List<User>`. `MeResponse.from(User, boolean admin)` 의 `id` 는 로그인 아이디. `UserDirectory.nicknamesOf`·`emailsOf` 의 인자와 맵 키는 로그인 아이디. `AuthenticatedUser.id` 는 로그인 아이디.
- `JwtProvider.parse`: subject 가 `^[A-Za-z0-9]{1,20}$` 이면 통과, 아니면 empty(옛 `UP…` 토큰은 `UP261008001` 이 11자 영문+숫자라 형식만으로는 통과할 수 있으니 — **옛 토큰은 발급 시각이 아니라 DB 에서 걸러진다**: `UserService.me`/인증 필터가 그 로그인 아이디의 사용자를 못 찾으면 401. 구현 중 이 경로를 테스트로 확인하고, 막히지 않으면 `UP`+9자리 숫자 모양을 거절하는 한 줄을 형식 검사에 더하고 근거를 주석에 쓴다.)

- [ ] **Step 1: 실패하는 테스트를 쓴다.**
  - 사용자를 만들 때 키로 쓰는 값을 `getLoginId()` 로 바꾼다(24개 파일의 `….build()).getId()` → `….build()).getLoginId()`; 변수 이름은 그대로 둔다). 로그인 아이디 형식이 `UT`+숫자에 기대는 SQL·값은 새 값으로 바꾼다.
  - `AuthApiTest`: 로그인 응답의 `userId`·토큰 subject 가 로그인 아이디, `/api/v1/users/me` 의 `id` 가 로그인 아이디, 재발급·로그아웃·모든 기기 로그아웃이 이어서 동작.
  - `JwtProviderTest`: subject `keyuser1`·`1234567890`(사업자번호 숫자)·`a` + 19자 통과, 빈 값·공백·`../x`·21자 거절. 옛 `UP261008001` 모양의 토큰이 인증을 통과하지 못한다(사용자가 없으면 401).
  - 문의: 본인 수정·삭제 통과, 남은 403, 관리자(`ADMIN_LOGIN_ID`) 삭제 통과.
- [ ] **Step 2:** `./gradlew test --tests "*AuthApiTest" --tests "*JwtProviderTest" --tests "*Inquiry*"` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. 사용자를 `uid` 로 찾던 곳은 `findByLoginId`/`findAllByLoginIdIn`, 키로 넘기던 곳은 `getLoginId()`. 인증 필터가 토큰 subject 로 사용자를 확인하는 곳이 있으면 같은 방식으로 바꾼다(`git grep` 결과 기준).
- [ ] **Step 4:** 같은 명령과 바꾼 24개 테스트 파일이 속한 영역(`*ListingApiTest`, `*TradeApiTest`, `*QuoteApiTest`, `*CartApiTest` 등) PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 사용자 키를 uid 에서 로그인 아이디로`

### 작업 3: 임시 테이블

**Files:**
- Modify: `backend/src/main/java/com/company/market/devtools/DevRowPreparer.java`, `DevTableRelations.java`, `DevTableAliases.java`, `DevTableService.java`
- Test: `devtools/DevTableApiTest.java`, `DevTableAutoKeysTest.java`, `DevTableCascadeTest.java`, `DevTableAliasTest.java`

**Interfaces:**
- 사용자 행은 지금처럼 새 `uid` 를 부여한다. 자식 행의 `user_id`·`seller_id` 는 엑셀의 값(로그인 아이디) 그대로 쓰고, 그 값의 사용자 존재는 `trd_user_info.user_id` 로 확인한다. 옛 uid → 새 uid 매핑은 사용자 행에서 만들지 않는다. `DevTableRelations` 의 사용자 연쇄 규칙(`uid`)은 로그인 아이디(`user_id`)로 찾는다.

- [ ] **Step 1: 실패하는 테스트를 쓴다.** 사용자 시트와 매물·거래 시트를 함께 가져오면 자식 행이 사용자의 로그인 아이디로 연결되고, 사용자 연쇄 삭제가 그 로그인 아이디의 자식 행을 지운다(기존 테스트의 기대값을 로그인 아이디로 바꾼다).
- [ ] **Step 2:** `./gradlew test --tests "*DevTable*"` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다.
- [ ] **Step 4:** 같은 명령 PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 임시 테이블도 로그인 아이디로 사용자를 잇는다`

### 작업 4: 문서와 PR

- [ ] **Step 1:** `docs/data-model.md`(자식 칸의 uuid·uid 문구를 로그인 아이디로), `docs/decisions.md` 아래에 2026-12-02 항목(uid 를 쓰던 곳을 로그인 아이디로, 이유·감수: 로그인 아이디 노출·옛 기업 계정 사업자번호·모두 다시 로그인·무중단 예외)을 덧붙이고 2026-11-20 "uid 를 UP+…" 항목에 `[일부 대체 → 2026-12-02]` 를 단다. `docs/security.md` 에 로그인 아이디 노출과 완화책을 적는다.
- [ ] **Step 2:** `git grep -nE "UP26[0-9]{7}|UT[0-9]{9}" -- backend/src/main` 으로 형식에 기댄 곳이 남았는지, 새 파일에 실제 로그인 아이디가 없는지 확인한다.
- [ ] **Step 3:** `./gradlew check`, 프론트 `pnpm typecheck && pnpm lint && pnpm test`(프론트는 불투명한 값으로 다루므로 변경이 거의 없어야 한다). 로그인·구매 E2E 는 백엔드가 이 브랜치 코드일 때만 — 못 돌리면 이유를 PR 에 적는다.
- [ ] **Step 4:** 푸시, `dev` 대상 PR(본문: 무엇을·왜·확인 방법, 배포 때 모두 다시 로그인함, 로그인 아이디 노출). `/code-review` 1번, `/security-review`(인증·마이그레이션 포함). 머지는 사용자가 한다.
