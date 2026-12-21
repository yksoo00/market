# 마이페이지 개인정보 수정 — 설계

> 2026-12-04. 브레인스토밍에서 사용자와 정한 내용. 다음 단계는 구현 계획(`docs/superpowers/plans/`).

## 목적

로그인한 사용자가 마이페이지에서 자기 계정 정보 일부를 고친다. 지금은 가입 뒤 이메일·주소·연락 수단·별명을 바꿀 길이 없다.
기업은 담당자가 바뀌면 담당자 정보를 본인인증 후 교체한다.

## 범위

### 고칠 수 있는 것

| 구분 | 항목 | 컬럼 |
|---|---|---|
| 개인 | 이메일 | `user_email` |
| 개인 | 별명, 별명 사용 여부 | `user_nickname`, `nickname_usage` |
| 개인 | 주소 | `user_address` |
| 개인 | 연락 수단 | `contact_method` |
| 기업 | 이메일(담당자 이메일) | `user_email` |
| 기업 | 연락 수단 | `contact_method` |
| 기업 | 회사 전화 | `company_tel` |
| 기업 | 회사 주소 | `company_address` (기업 가입의 "주소"가 여기에 저장된다 — `SignupService`) |
| 기업 | 담당자 변경 (본인인증 후 한 번에) | `user_name`, `user_phone`, `user_email` |

### 고칠 수 없는 것 (화면에 읽기 전용으로만)

- 공통: 로그인 아이디(`user_id`). 화면에도 보이지 않는다 — 로그인 응답 밖으로 내지 않는 규칙(security.md 2026-12-02) 유지.
- 개인: 실명(`user_name`), 휴대폰(`user_phone`).
- 기업: 사업자등록번호(`bus_reg_id`), 기업 구분, 회사명(`company_name` — 기업의 표시 이름이라 거래 상대에게 보이는 이름도 고정), 개업일.

### 이번에 하지 않는 것

- 비밀번호 변경 (세션 끊기까지 있어 다음 기능으로).
- 이메일 소유 확인 메일 (메일 인증 흐름이 아직 없다). 이메일은 형식만 검사하고 바로 바뀐다.
- 탈퇴.

## 접근 방식: 비밀번호 재확인 + 세션에 묶은 통과 표시

수정 화면은 본인에게 이메일·주소·실명 등을 보여 준다. 로그인된 채 둔 기기에서 남이 열람·변경하지 못하게, 화면에 들어갈 때 비밀번호를 다시 받는다.

- 비밀번호가 맞으면 Redis `reauth:sid:{deviceId}` 를 **10분** 둔다. `deviceId` 는 access 토큰의 `sid`(refresh 세션 번호)다.
- 프로필 조회·수정·담당자 변경 API 는 요청한 access 토큰의 `sid` 로 이 키가 있는지 본다. 없으면 403 `REAUTH_REQUIRED`.
- 세션이 끊기면(로그아웃, 모든 기기 로그아웃, refresh 재사용 감지) 그 `sid` 의 access 토큰은 블랙리스트로 거절되므로 통과 표시를 따로 지우지 않는다. 10분 TTL 로 사라진다.
- `sid` 가 없는 옛 토큰(블랙리스트 도입 전 발급, 16분 안에 모두 만료)은 재확인을 받지 않는다(403 `REAUTH_REQUIRED`). 다음 refresh 뒤에 된다.
- 고른 이유: 새 토큰 형식·서명 키가 없고, 기존 `blacklist:sid:` 와 같은 패턴이다. 짧은 재인증 토큰을 응답으로 주는 방식은 프론트 보관·새 토큰 형식이 늘고, 매 요청 비밀번호를 보내는 방식은 비밀번호가 요청에 자주 실린다.
- 필요한 변경: `JwtAuthenticationFilter` 가 이미 읽는 `sid` 를 컨트롤러에서 꺼낼 수 있게 한다(인증 객체의 details 또는 요청 속성). `AuthenticatedUser` 레코드 모양은 바꾸지 않는다 — 쓰는 곳이 많다.

### 재확인 실패 제한

- 계정당 **10분 안에 5회** 실패하면 **10분 잠금**(429 `REAUTH_LOCKED` — 새 코드. 기존 `LOCKED` 문구는 "로그인"을 말해서). 로그인 제한과 같은 수치이고 Redis 키는 따로 쓴다(`reauth:` 접두사) — 재확인 실패로 로그인까지 잠기지 않게, 로그인 실패로 재확인이 잠기지 않게.
- 구현은 `LoginAttemptGuard` 의 확인 중/실패 분리 방식을 따른다(키 접두사만 다르게). 계정 키는 인증 정보의 사용자 id.
- 로그: 실패 INFO, 잠금 WARN. `userId`·`ip` 만.

## API (`user` 패키지, 새 테이블·마이그레이션 없음)

모두 로그인 필요(없으면 401). 사용자 id 는 인증 정보에서만 읽고 본문·경로에 없다. 남의 정보를 가리킬 방법이 없다.

### `POST /api/v1/users/me/reauth`

- 본문 `{ password }` (`@NotBlank`, 32자 이하 — 가입 규칙 상한).
- 맞으면 204. 틀리면 400 `REAUTH_PASSWORD_MISMATCH`(새 코드, 필드 `password`), 잠기면 429 `REAUTH_LOCKED`.
- 기존 `INVALID_CREDENTIALS` 를 쓰지 않는 이유: 401 이라 프론트의 401 처리(토큰 갱신·로그인으로 보내기)와 섞인다.

### `GET /api/v1/users/me/profile`

- 재확인 필요.
- 응답(개인): `kind, name, phoneMasked, email, nickname, nicknameUsage, address, contactMethod`.
- 응답(기업): `kind, busRegId, companyType, companyName, companyOpenDate, managerName, phoneMasked, email, companyTel, companyAddress, contactMethod`.
- `phoneMasked` 는 `010-****-1234` 꼴(가운데 가림). 원래 번호는 응답에 없다.
- 로그인 아이디·비밀번호 해시·약관 기록은 없다.
- 이 응답이 "PII 는 어느 응답에도 없다" 규칙의 유일한 예외다 → security.md "개인정보"·decisions.md 에 기록.

### `PATCH /api/v1/users/me/profile/personal`, `/business`

- 재확인 필요.
- 경로를 계정 종류로 나눈다: `/personal` 본문 `{ email, nickname, nicknameUsage, address, contactMethod }`, `/business` 본문 `{ email, contactMethod, companyTel, companyAddress }`. 가입도 개인·기업 DTO 가 따로라 같은 모양. 계정 종류와 다른 쪽을 부르면 403 `FORBIDDEN`.
- 고칠 수 없는 필드(실명·휴대폰·회사명 등)는 DTO 에 없다. 들어오면 무시하지 않고 400 으로 거절한다. 전역 설정(모르는 필드 무시)은 바꾸지 않고 이 DTO 들에서만.
- 검증 수치는 가입 DTO 와 같다(security.md "입력 검증 > 계정"):
  - 이메일 필수, RFC 형식, 100자 이하(컬럼 길이). 중복 허용.
  - 별명 2~20자. `nicknameUsage` 는 `Y`/`N` 필수. `Y` 면 별명 필수. 사용 중인 별명과 같으면 409(본인 현재 별명은 제외).
  - 주소 200자 이하(개인 선택, 기업 회사 주소 필수 — 가입과 같다).
  - 회사 전화 20자 이하, 선택.
  - 연락 수단 `1`/`2`/`3` 필수.
- 성공하면 새 프로필(조회와 같은 모양) 반환. `dt_update` 갱신.
- 별명이 바뀌면 다음 `GET /users/me` 부터 새 표시 이름이 나간다(헤더·마이페이지 카드).

### `PATCH /api/v1/users/me/manager` (기업만)

- 재확인 필요. 개인 계정이면 403.
- 본문 `{ verificationToken, name, phone, email }`. 이름·휴대폰·이메일 규칙은 기업 가입의 담당자 칸과 같다.
- `IdentityVerifier.resolve(token, name, phone)` 로 확인한다. 실패면 410 `VERIFICATION_EXPIRED`(가입과 같은 코드). 지금은 stub(개발 전용, 운영에서는 거부).
- 확인된 이름·휴대폰과 이메일로 `user_name`·`user_phone`·`user_email` 을 한 번에 바꾼다.
- 세션은 끊지 않는다(로그인 아이디·비밀번호는 그대로).

### rate limit

- 재확인은 위 실패 제한. 조회·수정은 별도 rate limit 없음 — 재확인 통과가 전제라.

## 화면

- 새 경로 `/my/profile`. [MyHub](../../../frontend/src/components/my/MyHub.tsx) 에 "개인정보 수정" 카드를 더한다.
- 1단계: 비밀번호 입력 → 재확인. 실패 문구는 필드 옆, 잠금이면 잠금 문구.
- 2단계: 수정 폼. 읽기 전용 항목은 위에 회색 칸으로, 고칠 수 있는 항목은 입력 칸으로.
  - zod 로 즉시 검증, 서버 필드 오류는 해당 필드에, 저장 버튼은 "바뀐 값이 있고 검증 통과"일 때만 활성.
  - 저장 성공 시 안내 문구, 폼은 응답 값으로 다시 채움.
- 기업 담당자 블록: 기본 읽기 전용. "담당자 변경" 을 누르면 본인인증 버튼(`IdentityVerifyButton` 재사용) + 이름·휴대폰·이메일 입력이 나오고 따로 저장한다. 담당자 변경이 성공하면 위 폼의 이메일 칸도 새 값으로.
- 어느 API 든 403 `REAUTH_REQUIRED` 가 오면 1단계로 돌아가고 "다시 확인" 문구를 보인다(10분 지남). 입력하던 값은 버린다.
- 문구는 `frontend/src/messages/my.ts`. 넓은 화면 2분할·3분할(오른쪽 아래 1/4 칸 포함)에서 직접 열어 본다(`.claude/rules/frontend.md` 새 화면 체크리스트).
- zod 규칙은 가입 폼의 `lib/validation/{auth,signup}.ts` 에서 가져다 쓴다(같은 값을 두 번 쓰지 않는다).

## 문서

- security.md "개인정보": profile 응답 예외, 재확인 10분·실패 제한 수치, 휴대폰 가림.
- security.md rate limit 표: 재확인 실패 제한 한 줄.
- decisions.md: "본인 개인정보는 재확인 후 본인에게만 응답" 결정과 이유. dev 에 직접 커밋.
- data-model.md "Redis 키"(있으면): `reauth:sid:*`, 재확인 실패 키.
- bruno: 새 API 4개 요청 파일.

## 테스트

백엔드(`*ProfileApiTest`, Testcontainers):

- 재확인 없이 조회·수정·담당자 변경 → 403 `REAUTH_REQUIRED`.
- 틀린 비밀번호 5회 → 429 `REAUTH_LOCKED`, 그 뒤 맞는 비밀번호도 거절. 재확인 잠금이 로그인을 잠그지 않는다.
- 재확인 뒤 조회: 개인·기업 응답 필드, 휴대폰 가림, 로그인 아이디 없음.
- 개인 수정: 각 필드 검증 오류 400, 별명 중복 409, 본인 현재 별명 그대로 저장은 성공, 실명·휴대폰 필드를 넣으면 400.
- 기업 수정: 회사명 필드를 넣으면 400. 개인이 기업 경로 또는 기업이 개인 경로 → 403.
- 담당자 변경: 개인 403, 잘못된 토큰 410, 성공 시 이름·휴대폰·이메일 바뀜.
- 다른 세션(`sid`)의 재확인 표시로는 통과하지 않는다.

프론트:

- zod 스키마 단위 테스트(Vitest).
- PR 직전 E2E 1개: 로그인 → `/my/profile` → 재확인 → 이메일·주소 수정 → 저장 → 다시 열어 값 확인.

## 기초코드 후보

없음. 연락 수단은 이미 `CONTACT_METHOD`.

## 영향

- 공통 모듈: `JwtAuthenticationFilter`(sid 를 꺼낼 수 있게) — 다른 API 동작은 그대로.
- 다른 화면: 별명이 바뀌면 이후 매물·거래·장바구니 응답의 상대 표시 이름이 바뀐다(이미 매번 계정에서 읽는다 — 계획 때 확인).
- DB: 스키마 변경 없음.
