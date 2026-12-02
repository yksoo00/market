# 관리자 페이지 기본 틀 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (직접 구현) 또는 subagent-driven-development. 단계는 체크박스(`- [ ]`)로 추적.

**Goal:** `.env` 의 로그인 ID 목록으로 관리자를 구분하고, 관리자에게만 헤더 [관리자] 버튼과 `/admin` 빈 틀(아이콘 타일 → 상위·하위 탭)을 보인다.

**Architecture:** 서버가 유일한 권한 판정자다. `AdminChecker` 가 판정하고, `/api/v1/admin/**` 에 건 인터셉터가 관리자가 아니면 403 을 낸다. 프론트는 `me.admin` 으로 버튼만 숨기고, `/admin` 화면은 `GET /api/v1/admin/check` 로 서버에 다시 묻는다.

**Tech Stack:** Spring Boot, Next.js, Vitest, JUnit(Testcontainers).

**Spec:** `docs/superpowers/specs/2026-12-02-admin-base-design.md`

## Global Constraints

- `ADMIN_LOGIN_IDS` 는 `.env` 에만 둔다. `.env.example` 에는 키 이름과 주의 주석만(값 없음). 저장소는 공개이므로 실제 로그인 ID 를 파일·커밋·PR 에 쓰지 않는다(`git grep` 으로 확인).
- 클라이언트가 보낸 `userId` 는 믿지 않는다 — 인증 주체(`AuthenticatedUser`)만 쓴다.
- 로그인 ID 값·목록은 API 응답·로그에 넣지 않는다.
- 캐시를 두지 않는다. 라이브러리·의존성을 추가하지 않는다. 스키마 변경 없음.
- 사용자에게 보이는 문구는 `frontend/src/messages/admin.ts` 에만 둔다.
- 한글 파일은 필요한 줄만 국소 수정한다(BOM 없는 UTF-8).
- 테스트는 바꾼 영역만(`./gradlew test --tests`, `pnpm exec vitest run <파일>`), 프론트 typecheck·lint 는 항상 같이. 전체 `./gradlew check` 는 PR 직전 1번.
- 문의 게시판의 하드코딩 관리자(`InquiryService.ADMIN_LOGIN_ID`)는 건드리지 않는다.

## Review Focus

- 목록이 비었거나 공백·쉼표만 있을 때: 아무도 관리자가 아니다(빈 문자열 로그인 ID 가 맞아떨어지면 안 된다). → 작업 1
- 목록에 대문자·앞뒤 공백이 섞여도 판정된다. → 작업 1
- 인증 주체가 아닌 값(헤더 `X-User-Id`·쿼리 `userId`)으로 관리자를 사칭할 수 없다. → 작업 2
- 비로그인은 403 이 아니라 401 이다. → 작업 2
- 모르는 `group`·`tab` 쿼리 값은 첫 화면으로 떨어진다. → 작업 3
- `check` 호출이 네트워크·500 으로 실패하면 "권한 없음"이 아니라 "다시 시도"를 보인다. → 작업 4

---

### 작업 1: 관리자 목록과 판정

**Files:**
- Modify: `backend/src/main/java/com/company/market/common/config/AppProperties.java` (컴포넌트 `List<String> adminLoginIds` 추가, 정규화), `backend/src/main/resources/application.yml` (`app.admin-login-ids: ${ADMIN_LOGIN_IDS:}`), `.env.example`
- Modify: `backend/src/main/java/com/company/market/user/service/UserDirectory.java`
- Create: `backend/src/main/java/com/company/market/common/auth/AdminChecker.java`
- Test: `common/config/AppPropertiesTest.java`(생성자 인자 추가 + 새 케이스), `user/service/IdentityVerifierConfigTest.java`(생성자 인자 추가), `common/auth/AdminCheckerTest.java`(신규)

**Interfaces:**
- Produces: `AppProperties.adminLoginIds(): List<String>` — 공백을 자르고 소문자로, 빈 항목·중복은 버린 목록(바인딩 값이 null 이면 빈 목록). 쉼표 목록 문자열이 `List<String>` 으로 바인딩되는 건 기존 `allowedOrigins` 와 같은 방식이다.
- Produces: `UserDirectory.hasAnyLoginId(String id, Collection<String> loginIds): boolean` — 사용자를 한 번 조회해 로그인 ID 가 목록에 있는지만 돌려준다(값은 안 내보냄). 목록이 비면 조회 없이 false.
- Produces: `AdminChecker.isAdmin(String userId): boolean` — `userId` 가 null 이면 false, 아니면 `userDirectory.hasAnyLoginId(userId, props.adminLoginIds())`.

- [ ] **Step 1: 실패하는 테스트를 쓴다**
  - `AppPropertiesTest`: 목록 `" Admin1 , ,ADMIN2,admin1"` → `["admin1", "admin2"]`; null → 빈 목록. (기존 두 테스트 헬퍼의 `new AppProperties(...)` 에 새 인자를 넣어 컴파일되게 한다.)
  - `AdminCheckerTest`(Spring 통합, `@Transactional`): 사용자 `adminchk1` 을 저장하고, 목록 `["adminchk1"]` → true, `["other"]` → false, `[]` → false, `userId=null` → false, 존재하지 않는 id → false.
- [ ] **Step 2:** `./gradlew test --tests "*AppPropertiesTest" --tests "*AdminCheckerTest"` 실행. FAIL(컴파일 오류) 확인.
- [ ] **Step 3:** 구현한다. 정규화는 `AppProperties` 의 compact constructor 에서(기존 `allowedOrigins` 처리 옆). `AdminChecker` 는 `new AdminChecker(AppProperties, UserDirectory)` 로 만든다. `.env.example` 주석: 쉼표 목록, 소문자 로그인 ID, **이미 가입한 계정만 적을 것**(없는 ID 를 적으면 그 ID 로 가입한 사람이 관리자가 됨).
- [ ] **Step 4:** 같은 명령 PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 관리자 로그인 ID 목록과 판정`

### 작업 2: 관문, 확인 API, me.admin

**Files:**
- Create: `backend/src/main/java/com/company/market/common/auth/AdminInterceptor.java`, `backend/src/main/java/com/company/market/common/auth/AdminWebConfig.java`(`WebMvcConfigurer`, 경로 `/api/v1/admin/**`), `backend/src/main/java/com/company/market/admin/controller/AdminController.java`(새 패키지)
- Modify: `common/auth/SecurityConfig.java`(`/api/v1/admin/**` 를 `authenticated()` 로 명시, `anyRequest` 앞), `user/dto/MeResponse.java`, `user/service/UserService.java`
- Create: `bruno/admin/check.bru`(+ 폴더 파일은 기존 폴더 방식을 따름), Modify: `bruno/me.bru` 설명
- Test: `backend/src/test/java/com/company/market/admin/AdminAccessApiTest.java`

**Interfaces:**
- Consumes: `AdminChecker.isAdmin(String)`.
- Produces: `GET /api/v1/admin/check` → 204(관리자) / 401(비로그인) / 403(`ErrorCode.FORBIDDEN`). `MeResponse(String id, UserKind kind, String nickname, boolean admin)`, 팩토리 `MeResponse.from(User u, boolean admin)`.
- `AdminInterceptor implements HandlerInterceptor`: `preHandle` 에서 `SecurityContextHolder` 의 `AuthenticatedUser` 로 `isAdmin` 을 확인, 아니면 `ApiException(ErrorCode.FORBIDDEN)`.

- [ ] **Step 1: 실패하는 테스트를 쓴다** (`AdminAccessApiTest`, `@SpringBootTest @AutoConfigureMockMvc`, 사용자 2명을 저장하고 `JwtProvider.createAccessToken` 으로 쿠키 — `TradeApiTest` 의 방식. 관리자 목록은 `@TestPropertySource(properties = "app.admin-login-ids=adminone")` 로 지정)
  - `adminGets204`, `nonAdminGets403`, `anonymousGets401`.
  - `meShowsAdminFlag`: 관리자 `/api/v1/users/me` → `$.data.admin` true, 일반 → false. 응답에 목록·로그인 ID 가 없다.
  - `forgedHeadersDoNotMakeAdmin`: 일반 사용자 쿠키 + `X-User-Id: <관리자 id>` 헤더·`?userId=<관리자 id>` → 여전히 403.
  - `emptyListMeansNoAdmin`: 별도 클래스 또는 `@Nested` 로 목록이 빈 설정에서 관리자 계정도 403.
- [ ] **Step 2:** `./gradlew test --tests "*AdminAccessApiTest"` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. `MeResponse.from(u)` 의 기존 호출부를 새 시그니처로 바꾼다(`UserService.me(String id)` 가 `AdminChecker` 로 계산).
- [ ] **Step 4:** 같은 명령과 `/api/v1/users/me` 를 쓰는 기존 테스트(`git grep -l "users/me" backend/src/test` 로 찾는다) PASS 확인.
- [ ] **Step 5:** 커밋 `feat(backend): 관리자 관문과 확인 API, me.admin`

### 작업 3: 프론트 데이터 층

**Files:**
- Create: `frontend/src/lib/adminTabs.ts`, `frontend/src/lib/adminTabs.test.ts`, `frontend/src/messages/admin.ts`, `frontend/src/lib/api/admin.ts`
- Modify: `frontend/src/lib/tileScreens.ts`, `frontend/src/lib/tileScreens.test.ts`, `frontend/src/lib/api/auth.ts`(`me` 응답 타입에 `admin: boolean`)

**Interfaces:**
- Produces (`adminTabs.ts`):
  - `type AdminGroupId = "trade" | "customer" | "review" | "data"`
  - `ADMIN_GROUPS: readonly { id: AdminGroupId; tabs: readonly { id: string }[] }[]` — trade: `status`·`listings`, customer: `inquiries`·`users`, review: `review`, data: `data`
  - `resolveAdminView(group: string | null, tab: string | null): { group: AdminGroupId; tab: string } | null` — 그룹이 모르는 값이면 null(첫 화면), 탭이 모르면 그 그룹의 첫 탭.
- Produces (`api/admin.ts`): `adminApi.check(): Promise<ApiResult<null>>` — `GET /api/v1/admin/check`(`api()` 클라이언트 규칙을 따름).
- 문구(`messages/admin.ts`): 헤더 버튼 `headerLink: "관리자"`, 그룹·탭 이름(거래 관리·고객 관리·평가 관리·데이터 / 거래상태·매물·문의·사용자), `preparing: "준비 중입니다."`, `forbidden: "관리자만 볼 수 있는 화면입니다."`, `checkFailed: "확인하지 못했습니다."`, 재시도 문구.

- [ ] **Step 1: 실패하는 테스트를 쓴다**
  - `adminTabs.test.ts`: `resolveAdminView("trade","listings")` → `{trade, listings}`; `("trade", null)` → 첫 탭 `status`; `("trade","nope")` → `status`; `("nope","status")` → null; `(null,null)` → null.
  - `tileScreens.test.ts`: `/admin`·`/admin?group=trade` 가 `screenOf(...).id === "admin"`, `isSolo` true.
- [ ] **Step 2:** `pnpm exec vitest run src/lib/adminTabs.test.ts src/lib/tileScreens.test.ts` 실행. FAIL 확인.
- [ ] **Step 3:** 구현한다. 화면 표 한 줄: `{ id: "admin", group: "common", pattern: /^\/admin(\/.*)?$/, solo: true }` 를 `devTables` 위에.
- [ ] **Step 4:** 같은 명령 PASS + `pnpm typecheck && pnpm lint` 확인.
- [ ] **Step 5:** 커밋 `feat(frontend): 관리자 탭 구성과 화면 표`

### 작업 4: 헤더 버튼과 `/admin` 화면

**Files:**
- Modify: `frontend/src/components/common/Header.tsx`(`profile` 에 `admin` 을 담고, `admin` 이면 [관리자] 링크 `/admin` 을 `nav` 옆이 아닌 사용자 아이콘 옆에)
- Create: `frontend/src/app/admin/page.tsx`, `frontend/src/components/admin/AdminView.tsx`(게이트 + 타일 + 탭)

**Interfaces:**
- Consumes: `adminApi.check()`, `resolveAdminView`, `ADMIN_GROUPS`, `messages/admin.ts`.
- `AdminView`: `check()` 결과 상태 `"checking" | "ok" | "forbidden" | "error"`. 401(`NOT_LOGGED_IN` 코드)은 `RequireLogin` 과 같게 `/login?next=/admin` 으로. `error` 는 `FormError` + 재시도(`RequireLogin` 과 같은 방식). `ok` 이면 `useSearchParams` 의 `group`·`tab` 으로 `resolveAdminView` — null 이면 타일 4개, 아니면 상단 그룹 탭 + 하위 탭 + "준비 중" 안내. 탭 이동은 `router.replace` 로 쿼리만 바꾼다.

- [ ] **Step 1:** 화면은 순수 함수(`resolveAdminView`)가 이미 테스트돼 있어 단위 테스트를 더 만들지 않는다. 헤더 노출 조건은 `profile?.admin === true` 한 줄이다.
- [ ] **Step 2:** 구현한다. 모양은 `docs/design.md` 를 따르고 시안(`https://claude.ai/artifact/8ot8XvC3zkn3pSdBNm96vR`)의 구조를 참고한다. 좁은 화면: 탭 가로 스크롤, 타일 2열.
- [ ] **Step 3:** `pnpm typecheck && pnpm lint && pnpm test` 실행. PASS 확인.
- [ ] **Step 4:** 개발 서버로 확인한다 — 관리자 계정으로 헤더 버튼 → 타일 → 탭 → 새로고침해도 탭 유지, 일반 계정으로 `/admin` 직접 열면 안내 문구. 못 하면 못 했다고 보고에 적는다.
- [ ] **Step 5:** 커밋 `feat(frontend): 헤더 관리자 버튼과 /admin 빈 틀`

### 작업 5: 문서와 PR

- [ ] **Step 1:** `docs/decisions.md` 아래에 2026-12-02 항목을 덧붙인다 — 관리자는 `.env` 로그인 ID 목록(서버 판정), 역할 컬럼은 나중(정의서에 컬럼 반영 뒤 재설계), 이유·감수(재배포·재기동 없이 못 바꿈, 계정 먼저 만들기)·재검토 조건. 맨 위 색인의 "계정" 줄 "관리자 시드 없음" 뒤에 이 항목을 잇는다.
- [ ] **Step 2:** `docs/security.md` 에 관리자 정책을 추가한다(서버 판정, 인터셉터, 계정 먼저 만들기, 목록은 `.env`). 타일·탭 모양을 새로 정했으면 `docs/design.md` 에도 규격을 적는다.
- [ ] **Step 3:** `git grep` 으로 실제 로그인 ID·주소가 새 파일에 없는지 확인한다.
- [ ] **Step 4:** `./gradlew check` 와 `pnpm typecheck && pnpm lint && pnpm test`.
- [ ] **Step 5:** 푸시, `dev` 대상 PR 생성(본문: 무엇을·왜·확인 방법, 관리자 목록 설정법, E2E 미실행 사유). `/code-review` 1번, `/security-review`(권한 검사 변경 포함). 머지는 사용자가 한다.
