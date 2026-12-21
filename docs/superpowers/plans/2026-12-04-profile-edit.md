# 마이페이지 개인정보 수정 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 로그인 사용자가 비밀번호 재확인 뒤 `/my/profile` 에서 이메일·별명·주소·연락 수단(기업은 회사 전화·주소, 담당자 교체)을 고친다.

**Architecture:** `user` 패키지에 재확인·프로필 API 를 더한다. 재확인 통과는 Redis `reauth:sid:{deviceId}` 10분이고, `JwtAuthenticationFilter` 가 요청 속성으로 넘긴 `sid` 로 확인한다. 프론트는 새 화면 하나(재확인 → 폼)와 마이페이지 카드.

**Tech Stack:** Spring Boot 4.1 / Java 21, Redis, Testcontainers, Next.js 16, react-hook-form + zod, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-04-profile-edit-design.md`

## Global Constraints

- 브랜치 `feat/profile-edit` (dev 에서). PR 대상 dev. 스키마 변경 없음.
- 재확인 통과 10분. 재확인 실패 계정당 10분 5회 → 10분 잠금. 키 접두사 `reauth:` (로그인 키와 섞지 않음).
- 새 오류 코드: `REAUTH_REQUIRED`(403), `REAUTH_PASSWORD_MISMATCH`(400), `REAUTH_LOCKED`(429).
- 검증 수치는 가입 DTO 와 같다: 이메일 100자·`@Email`, 별명 2~20자, `nicknameUsage` `^[YN]$`, 주소 200자, 회사 전화 20자, 연락 수단 `^[123]$`, 이름 `^[가-힣A-Za-z][가-힣A-Za-z ]{0,28}[가-힣A-Za-z]$`, 휴대폰 `^01[016789]\d{8}$`.
- 수정 DTO 에 없는 필드가 오면 400 (`@JsonIgnoreProperties(ignoreUnknown = false)`).
- 응답에 로그인 아이디·원래 휴대폰 번호 없음. 휴대폰은 `010-****-1234`.
- 로그는 `userId`·`ip` 만. 문구는 `frontend/src/messages/my.ts`.

## Review Focus

- 다른 기기(다른 `sid`)에서 재확인한 표시로 통과하면 안 된다 → Task 1 테스트 `otherSessionNotReauthed`.
- 재확인 잠금이 로그인까지 잠그면 안 된다 → Task 1 `reauthLockDoesNotLockLogin`.
- 별명을 그대로 두고 저장(본인 현재 별명)하면 중복 409 가 나면 안 된다 → Task 2 `keepOwnNickname`.
- 개인이 별명 사용 `Y` 인데 별명을 비우면 400 → Task 2 `nicknameRequiredWhenUsed`.
- 재확인 10분이 지나 저장하면 폼이 조용히 실패하면 안 되고 재확인 단계로 돌아간다 → Task 5 화면 처리(E2E 밖, 직접 확인).

---

### Task 1: 재확인 API

**Files:**
- Modify: `backend/src/main/java/com/company/market/common/auth/JwtAuthenticationFilter.java` — 인증 성공 시 `req.setAttribute(SESSION_ID_ATTR, token.sessionId())` (`public static final String SESSION_ID_ATTR = "auth.sessionId"`). null 이면 넣지 않음.
- Modify: `backend/src/main/java/com/company/market/common/exception/ErrorCode.java` — 코드 3개.
- Create: `backend/src/main/java/com/company/market/user/service/ReauthGuard.java`
- Create: `backend/src/main/java/com/company/market/user/dto/ReauthRequest.java` — `record ReauthRequest(@NotBlank @Size(max = 32) String password)`
- Create: `backend/src/main/java/com/company/market/user/controller/ProfileController.java` (`/api/v1/users/me`)
- Test: `backend/src/test/java/com/company/market/user/controller/ProfileApiTest.java`

**Interfaces:**
- Produces: `ReauthGuard.verify(String userId, UUID sessionId, String password, String ip)` (틀리면 `REAUTH_PASSWORD_MISMATCH`, 잠기면 `REAUTH_LOCKED`, `sessionId == null` 이면 `REAUTH_REQUIRED`), `ReauthGuard.require(UUID sessionId)` (표시 없으면 `REAUTH_REQUIRED`).
- 컨트롤러는 `@RequestAttribute(name = JwtAuthenticationFilter.SESSION_ID_ATTR, required = false) UUID sid` 로 받는다.
- 실패 제한은 `LoginAttemptGuard` 의 ACQUIRE/FAIL/RELEASE Lua 와 같은 방식, 키 `reauth:lock:{userId}`·`reauth:fail:{userId}`·`reauth:pending:{userId}`. IP 제한은 없음(로그인 상태 전제). 스크립트 복붙 대신 `LoginAttemptGuard` 에 키 접두사를 받는 생성 방법이 깔끔하면 그쪽 — 단 로그인 동작·테스트는 그대로.

- [ ] Step 1: `ProfileApiTest` 에 테스트 작성 (AuthApiTest 처럼 로그인해서 `access_token` 쿠키 사용)
  - `reauthOk`: 맞는 비밀번호 → 204, Redis `reauth:sid:*` 키 1개, TTL 600초 이하.
  - `reauthWrongPassword`: 400 `$.code == "REAUTH_PASSWORD_MISMATCH"`, `$.fields.password` 있음.
  - `reauthLocksAfterFive`: 5번 틀림 → 6번째 맞는 비밀번호도 429 `REAUTH_LOCKED`.
  - `reauthLockDoesNotLockLogin`: 잠긴 뒤 `/auth/login` 은 200.
  - `reauthRequiresLogin`: 쿠키 없음 → 401.
  - `otherSessionNotReauthed`: 로그인 2번(두 세션), A 에서 재확인 → B 로 `GET /users/me/profile` 은 403 `REAUTH_REQUIRED` (Task 2 엔드포인트 — Task 2 에서 통과).
- [ ] Step 2: `./gradlew test --tests "*ProfileApiTest"` → 실패 확인.
- [ ] Step 3: 구현.
- [ ] Step 4: 같은 명령으로 Task 1 테스트 통과 (Task 2 테스트 제외).
- [ ] Step 5: 커밋 `feat(backend): 개인정보 화면용 비밀번호 재확인`

### Task 2: 프로필 조회·수정 API

**Files:**
- Modify: `User.java` — `updatePersonalProfile(email, nickname, nicknameUsage, address, contactMethod)`, `updateBusinessProfile(email, contactMethod, companyTel, companyAddress)`, getter 가 없으면 필요한 것만.
- Modify: `UserRepository.java` — `existsByNicknameAndKindAndIdNot` (JPQL, 기존 `existsByNicknameAndKind` 와 같은 모양 + `u.id <> :id`).
- Create: `user/dto/ProfileResponse.java` — 개인·기업 공통 record, 해당 없는 칸은 null (`@JsonInclude(NON_NULL)`). 필드: `kind, name, managerName, phoneMasked, email, nickname, nicknameUsage, address, contactMethod, busRegId, companyType, companyName, companyOpenDate, companyTel, companyAddress`. 개인은 `name`·`address`(=`user_address`), 기업은 `managerName`(=`user_name`)·`companyAddress`.
- Create: `user/dto/UpdatePersonalProfileRequest.java`, `UpdateBusinessProfileRequest.java` — 가입 DTO 와 같은 애너테이션·문구. 둘 다 `@JsonIgnoreProperties(ignoreUnknown = false)`.
- Create: `user/service/ProfileService.java` — `get(userId)`, `updatePersonal(userId, req)`, `updateBusiness(userId, req)`. 종류가 다르면 `FORBIDDEN`. 별명 사용 `Y` 인데 비면 `ValidationException(Map.of("nickname", "별명을 입력하세요."))`. 중복이면 `DUPLICATE_NICKNAME` (+ 저장 시 유일 제약 위반도 같은 코드). `phoneMasked`: 숫자 11자면 `앞3-****-뒤4`, 10자면 `앞3-***-뒤4`, 그 외 null.
- Modify: `ProfileController.java` — `GET /profile`, `PATCH /profile/personal`, `PATCH /profile/business`. 셋 다 먼저 `reauth.require(sid)`.
- Test: `ProfileApiTest.java`

**Interfaces:**
- Consumes: Task 1 `ReauthGuard.require`.
- Produces: `ProfileResponse` JSON (프론트 Task 5 타입과 1:1).

- [ ] Step 1: 테스트 작성
  - `profileRequiresReauth`: 조회·개인 수정·기업 수정 각각 403 `REAUTH_REQUIRED`.
  - `personalProfile`: 재확인 후 조회 → `name`, `phoneMasked == "010-****-5678"`, `email`, 본문에 `tester1`(로그인 아이디)·`01012345678` 없음.
  - `businessProfile`: 기업 계정 → `companyName`, `busRegId`, `managerName`, `companyAddress`.
  - `updatePersonal`: 이메일·별명·주소·연락 수단 바꿈 → 200, 응답·DB 값 바뀜, 이어서 `GET /users/me` 의 `nickname` 도 새 값.
  - `keepOwnNickname`: 현재 별명 그대로 → 200.
  - `duplicateNickname`: 다른 개인의 별명 → 409 `DUPLICATE_NICKNAME`.
  - `nicknameRequiredWhenUsed`: `Y` + 빈 별명 → 400 `fields.nickname`.
  - `personalValidation`: 잘못된 이메일·연락 수단 `4` → 400 해당 `fields`.
  - `immutableFieldRejected`: 개인 본문에 `"name"` 또는 `"phone"` → 400. 기업 본문에 `"companyName"` → 400.
  - `wrongKindForbidden`: 개인이 `/profile/business` → 403, 기업이 `/profile/personal` → 403.
  - `updateBusiness`: 이메일·연락 수단·회사 전화·회사 주소 → 200.
- [ ] Step 2: 실패 확인 → Step 3: 구현 → Step 4: `--tests "*ProfileApiTest"` 전부 통과 (Task 1 의 `otherSessionNotReauthed` 포함).
- [ ] Step 5: 커밋 `feat(backend): 내 개인정보 조회·수정 API`

### Task 3: 기업 담당자 변경 API

**Files:**
- Modify: `User.java` — `changeManager(name, phone, email)`.
- Create: `user/dto/ChangeManagerRequest.java` — `verificationToken @NotBlank`, `name`·`phone`·`email` 은 기업 가입 담당자 칸과 같은 규칙. `@JsonIgnoreProperties(ignoreUnknown = false)`.
- Modify: `ProfileService.java` — `changeManager(userId, req)`: 개인이면 `FORBIDDEN`. `identityVerifier.resolve(token, name, phone)` empty 면 `VERIFICATION_EXPIRED`. 확인된 `name`·`phone` 과 `req.email()` 저장. 프로필 반환.
- Modify: `ProfileController.java` — `PATCH /manager`.
- Test: `ProfileApiTest.java`

- [ ] Step 1: 테스트 — `managerRequiresReauth`(403), `managerPersonalForbidden`(403), `managerBadToken`(410 `VERIFICATION_EXPIRED`), `managerChanged`(`stub-verification-token` → 200, `managerName`·`phoneMasked`·`email` 바뀜).
- [ ] Step 2~4: 실패 확인 → 구현 → 통과.
- [ ] Step 5: 커밋 `feat(backend): 기업 담당자 본인인증 후 변경`

### Task 4: Bruno·문서

**Files:**
- Create: `bruno/users/reauth.bru`, `profile-get.bru`, `profile-personal.bru`, `profile-business.bru`, `manager.bru` (기존 `bruno/users/*.bru` 모양).
- Modify: `docs/security.md` — "개인정보"에 profile 응답 예외·휴대폰 가림, "인증"에 재확인 10분·실패 제한, rate limit 표 한 줄, 새 API 4개 설명.
- 커밋 `docs: 개인정보 수정 API 보안 정책과 Bruno 요청`
- (decisions.md 는 PR 뒤 dev 에 직접 따로 커밋.)

### Task 5: 프론트 화면

**Files:**
- Modify: `frontend/src/lib/api/auth.ts` 옆에 새 파일 `frontend/src/lib/api/profile.ts` — `reauth(password)`, `get()`, `updatePersonal(body)`, `updateBusiness(body)`, `changeManager(body)`.
- Create: `frontend/src/types/profile.ts` — `Profile` (Task 2 `ProfileResponse` 와 1:1, 선택 칸은 `?`).
- Create: `frontend/src/lib/validation/profile.ts` — `reauthSchema`, `personalProfileSchema`, `businessProfileSchema`, `managerSchema`. 이메일·별명·이름·주소 규칙은 `auth.ts`·`signup.ts` 의 스키마를 가져다 쓴다. 이메일 상한은 백엔드 컬럼 100자에 맞춘다(`emailSchema` 의 254 대신 `.max(100)` 추가).
- Test: `frontend/src/lib/validation/profile.test.ts` — 별명 `Y`+빈 값 실패, `N`+빈 값 통과, 연락 수단 `4` 실패, 이메일 101자 실패, 회사 전화 21자 실패, 담당자 휴대폰 `0101234567` 실패.
- Create: `frontend/src/app/my/profile/page.tsx` — `/my` 와 같은 틀 + `RequireLogin`.
- Create: `frontend/src/components/my/ProfileEditor.tsx` — 단계 상태(`reauth` | `form`). 아무 API 든 `code === "REAUTH_REQUIRED"` 면 `reauth` 로 돌아가 안내 문구.
- Create: `frontend/src/components/my/ReauthForm.tsx`, `PersonalProfileForm.tsx`, `BusinessProfileForm.tsx`, `ManagerChangeForm.tsx` (기업 폼 안에서 "담당자 변경"을 누르면 펼침, `IdentityVerifyButton` 재사용).
  - `mode: "onTouched"`, 저장 버튼은 `isDirty && isValid && !isSubmitting`, 서버 `fields` 는 `setError`, 못 붙이면 폼 상단.
  - 읽기 전용 칸: 개인 실명·휴대폰(가림), 기업 사업자번호·기업 구분·회사명·개업일·담당자명·담당 휴대폰.
- Modify: `frontend/src/components/my/MyHub.tsx` — 카드 `{ href: "/my/profile", title: my.menu.myProfile, desc: my.hub.profileDesc }`.
- Modify: `frontend/src/messages/my.ts` — `menu.myProfile`, `hub.profileDesc`, `profile.*` 문구.
- Modify: `frontend/src/lib/tileScreens.ts` — `{ id: "myProfile", group: "common", pattern: /^\/my\/profile$/ }`.

- [ ] Step 1: `profile.test.ts` 작성 → `pnpm exec vitest run src/lib/validation/profile.test.ts` 실패.
- [ ] Step 2: 스키마 구현 → 통과.
- [ ] Step 3: API·타입·화면·문구·화면 표.
- [ ] Step 4: `pnpm typecheck && pnpm lint && pnpm exec vitest run src/lib/validation/profile.test.ts src/lib/tileScreens.test.ts` 통과.
- [ ] Step 5: 화면 체크리스트 — 헤더 메뉴 → 마이페이지 → 카드로 열기 `[홈 | 마이페이지 | 개인정보]`, 새로고침 복원, 390px.
- [ ] Step 6: 커밋 `feat(frontend): 마이페이지 개인정보 수정 화면`

### Task 6: E2E·PR

**Files:**
- Create: `frontend/e2e/profile.spec.ts` — 로그인 → `/my/profile` → 비밀번호 → 이메일·주소 수정 → 저장 → 새로고침 후 재확인 → 바뀐 값 보임.

- [ ] Step 1: `pnpm e2e e2e/profile.spec.ts` 1회 통과.
- [ ] Step 2: `./gradlew check`, `pnpm typecheck && pnpm lint && pnpm test`.
- [ ] Step 3: 커밋 `test(frontend): 개인정보 수정 E2E` → 푸시 → PR(dev) → `/code-review` → `/security-review` (인증 변경 포함).
