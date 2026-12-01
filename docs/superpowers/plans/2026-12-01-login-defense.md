# 로그인 방어와 access 토큰 블랙리스트 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 로그인 시도를 계정·IP 로 제한하고, 끊은 세션의 access 토큰을 바로 거절한다.

**Architecture:** 모든 상태는 Redis 에 둔다. 제한은 `AuthService` 의 로그인 두 경로가 `LoginAttemptGuard` 를 부른다. 블랙리스트는 `RefreshSessionStore` 의 삭제 경로가 쓰고 `JwtAuthenticationFilter` 가 읽는다.

**Tech Stack:** Spring Boot 4.1, Spring Data Redis, Testcontainers (새 의존성 없음), Next.js 16

**Spec:** `docs/superpowers/specs/2026-12-01-login-defense-design.md`

## Global Constraints

- 브랜치 `feat/login-defense` (작업 폴더 `c:\market-login`, `origin/dev` 기준). DB 마이그레이션 없음.
- 계정: 첫 실패부터 10분 안에 5번 → 10분 잠금. IP: 1분 20번. 블랙리스트: access 수명 + 1분.
- 문구: `LOCKED` "로그인을 5회 이상 실패해 10분간 잠겼습니다." (화면은 뒤에 " 잠시 후 다시 시도하세요."), `RATE_LIMITED` 는 기존 문구.
- 로그에 아이디·이메일·토큰·Redis 키를 남기지 않는다.
- 다른 rate limit(가입·업로드·등록 등)은 넣지 않는다. `Retry-After` 와 끄는 설정도 넣지 않는다.

## Review Focus

- 같은 계정에 동시 요청 30개: 비밀번호 확인은 5번 이하여야 한다 (Task 1).
- 아이디 대소문자를 바꾼 재시도: 같은 횟수로 센다 (Task 1).
- refresh 회전 뒤 로그아웃: 회전 전에 받은 access 토큰도 401 (Task 2).
- 한 기기 로그아웃: 같은 사용자의 다른 기기는 계속 통과 (Task 2).
- 틀린 비밀값의 refresh 토큰으로 로그아웃: 남의 세션이 블랙리스트에 오르지 않는다 (Task 2).

---

### Task 1: 로그인 잠금과 IP 제한

**Files:**
- Create: `backend/src/main/java/com/company/market/common/ratelimit/RateLimiter.java`, `common/auth/LoginAttemptGuard.java`
- Modify: `common/exception/ErrorCode.java`, `user/service/AuthService.java`, `frontend/src/messages/auth.ts`
- Test: `backend/src/test/java/com/company/market/user/controller/AuthApiTest.java`

**Interfaces:**
- Produces: `long RateLimiter.increment(String key, Duration window)` (INCR + 첫 EXPIRE 를 Lua 한 번에), `void RateLimiter.reset(String key)`. 되살리는 것은 이 둘뿐이다 (`git show d30202a^:backend/src/main/java/com/company/market/common/ratelimit/RateLimiter.java`).
- Produces: `void LoginAttemptGuard.acquire(String loginId, String ip)`, `void recordFailure(String loginId, String ip)`, `void recordSuccess(String loginId)`
- `acquire` 순서: ① `login:ip:{ip}` +1, 20 초과면 `RATE_LIMITED` ② `login:lock:{id}` 있으면 `LOCKED` ③ `login:fail:user:{id}` +1, 5 초과면 잠금을 `setIfAbsent` 하고 `LOCKED`. `{id}` 는 `toLowerCase(Locale.ROOT)`.
- `recordFailure`: `login:fail:user:{id}` 값이 5 이상이면 잠금을 `setIfAbsent` 하고 횟수 키를 지운다. 횟수는 `acquire` 에서 이미 올렸으므로 여기서 올리지 않는다.
- `recordSuccess`: 횟수 키를 지운다.
- `ErrorCode.LOCKED(HttpStatus.TOO_MANY_REQUESTS, …)`

- [ ] **Step 1: 실패하는 테스트** (`AuthApiTest`)
  - `fiveFailuresLockEvenCorrectPassword`: 틀린 비밀번호 5번은 모두 401 `INVALID_CREDENTIALS`, 6번째 맞는 비밀번호는 429 `LOCKED`. `login:lock:tester1` TTL 은 1~600초.
  - `successResetsFailureCount`: 4번 실패 → 성공 → 4번 실패 → 성공 200.
  - `unknownIdLocksToo`: `nobody1` 6번째가 `LOCKED`.
  - `caseAndTabShareCount`: `TESTER1`·`tester1`, 일반·기업 경로를 섞어 5번 실패 → 6번째 `LOCKED`.
  - `lockedAttemptDoesNotExtendLock`: 잠금 TTL 을 100초로 줄인 뒤 시도해도 TTL 은 100 이하.
  - `concurrentAttemptsCheckPasswordAtMostFiveTimes`: 스레드 30개 → 응답 `INVALID_CREDENTIALS` 5개 이하, 나머지 `LOCKED` 또는 `RATE_LIMITED`.
  - `twentyFirstRequestFromIpIsRateLimited`: 서로 다른 아이디로 20번은 401, 21번째 429 `RATE_LIMITED`, 그 아이디의 `login:fail:user:` 키 없음. 다른 `remoteAddr` 은 401. `login:ip:` TTL 1~60초. 이어서 `/auth/refresh` 는 429 가 아니다.
  - `lockLogHasNoLoginId`: `CapturedOutput` 에 잠금 WARN 이 있고 `tester1` 이 없다.
- [ ] **Step 2:** `./gradlew test --tests "*AuthApiTest"` → 새 테스트 FAIL
- [ ] **Step 3: 구현.** `AuthService.login`·`loginBusiness` 가 사용자 조회 전에 `acquire(loginId, ip)` 를 부른다. 실패·성공 기록은 `authenticate` 에서 한다(`loginId` 를 넘긴다). `TODO(rate limit 보류…)` 로그인 주석을 지운다. 프론트 `auth.ts` 의 `errors` 에 `LOCKED` 추가.
- [ ] **Step 4:** `./gradlew test --tests "com.company.market.user.*"` → PASS
- [ ] **Step 5: 커밋** `feat: 로그인 실패 잠금과 IP 요청 제한`

### Task 2: access 토큰 블랙리스트

**Files:**
- Create: `common/auth/AccessBlacklist.java`, `backend/src/test/java/com/company/market/common/auth/AccessBlacklistTest.java`
- Modify: `common/auth/JwtProvider.java`, `JwtAuthenticationFilter.java`, `RefreshSessionStore.java`, `user/service/AuthService.java`, `user/service/OAuthLoginService.java`
- Test: `AuthApiTest.java`

**Interfaces:**
- Produces: `void AccessBlacklist.revoke(UUID sessionId)` — `blacklist:sid:{id}`, TTL `jwt.accessTtl().plusMinutes(1)`
- Produces: `boolean AccessBlacklist.isRevoked(UUID sessionId)` — Redis 예외면 WARN 후 `true`
- `String JwtProvider.createAccessToken(String userId, UUID sessionId)` → `sid` 클레임. 기존 `createAccessToken(String userId)` 는 임의 `sid` 로 위를 부른다 (기존 테스트 약 30곳이 쓴다).
- `Optional<JwtProvider.AccessToken> parse(String token)`, `record AccessToken(AuthenticatedUser user, UUID sessionId)` — `sid` 클레임이 없으면 `sessionId` 는 null. 형식이 틀리면 empty. `AuthenticatedUser` 는 바꾸지 않는다.
- `RefreshSessionStore.issue(String userId, boolean remember)` → `record Issued(String token, UUID deviceId)`, `Rotated` 에 `UUID deviceId` 추가
- `revoke(token)`: 비밀값이 맞을 때만 `revoke(deviceId)` 후 세션 삭제. `revokeAll(userId)`: 키마다 `deviceId` 를 뽑아(`:prev` 접미어 제거) 블랙리스트를 먼저 쓰고 삭제.

- [ ] **Step 1: 실패하는 테스트**
  - `AuthApiTest`: `logoutRevokesAccessToken`(옛 access 로 `/me` 401, `blacklist:sid:` TTL 901~960초), `logoutKeepsOtherDevice`(다른 기기 200), `logoutAllRevokesEveryDevice`, `reuseDetectionRevokesAccessTokens`(`:prev` 키를 지워 유예를 끝낸 뒤 옛 refresh 재사용), `logoutAfterRotationRevokesOldAccess`, `forgedRefreshSecretDoesNotBlacklist`, `tokenWithoutSidStillWorks`(`jwtSecret` 으로 직접 서명)
  - `AccessBlacklistTest`: `StringRedisTemplate.hasKey` 가 `RedisConnectionFailureException` 을 던지면 `isRevoked` 는 `true`
- [ ] **Step 2:** `./gradlew test --tests "*AuthApiTest" --tests "*AccessBlacklistTest"` → FAIL
- [ ] **Step 3: 구현.** 필터는 `sessionId` 가 null 이거나 `!isRevoked` 일 때만 인증을 설정한다.
- [ ] **Step 4:** `./gradlew test --tests "com.company.market.user.*" --tests "com.company.market.common.*"` → PASS
- [ ] **Step 5: 커밋** `feat: 끊은 세션의 access 토큰을 바로 거절`

### Task 3: 클라이언트 IP 확인, 문서, PR

**Files:** `docs/security.md`, `docs/decisions.md`, `.claude/rules/backend.md`

- [ ] **Step 1: IP 확인.** 이 브랜치의 백엔드를 띄우고 (a) `X-Forwarded-For` 를 바꿔 가며 8080 에 직접 로그인 실패, (b) same-origin 프록시를 거쳐 로컬·다른 기기에서 로그인 실패 → 로그의 `ip=` 값을 기록한다. 로컬 DB 에 #180 마이그레이션이 이미 적용돼 있으면 로컬 DB 를 바꾸지 않고 별도 임시 DB 를 쓴다. 속일 수 있거나 모두 같은 IP 면 **고치기 전에 사용자에게 방법을 묻는다.** 다른 기기로 확인할 수 없으면 확인하지 못했다고 적는다.
- [ ] **Step 2: 문서.** `security.md`: 로그인 시도 제한 줄과 Rate limit 절(로그인 두 줄만 적용, 나머지는 보류), 블랙리스트와 Redis 장애 동작. `decisions.md` 맨 아래에 추가하고 색인의 "인증" 줄 갱신. `backend.md` 45행에 로그인은 예외라고 적는다.
- [ ] **Step 3:** `./gradlew check`, `pnpm typecheck && pnpm lint && pnpm test` → PASS. E2E `flow.spec.ts` 1번 → PASS (로컬 DB 조건이 안 되면 건너뛰고 PR 에 적는다)
- [ ] **Step 4:** 커밋 `docs: 로그인 방어·블랙리스트 반영`, 푸시, `dev` 대상 PR. `/code-review` 와 `/security-review` 뒤 타당한 지적 반영, 검사 재실행. 머지는 사용자.
