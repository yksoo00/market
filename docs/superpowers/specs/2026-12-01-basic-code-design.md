# 기초코드 테이블 (`trd_basic_code`) 설계

## 목적

정의서(TRD_BASIC_CODE)대로 기초코드 테이블을 만들고 우리 서비스의 코드 24줄을 넣는다.

## 범위

- 한다: 테이블 생성, 24줄 입력, 확인 테스트, `docs/data-model.md` 의 "아직 구현 전" 표시 갱신.
- 안 한다: 기존 컬럼 값을 번호로 바꾸기(사용자 결정 2026-12-01 — 지금처럼 글자를 저장한다), 조회 API, JPA 엔티티, 화면 변경, 카테고리 코드.

## 테이블

컬럼·타입·PK·NOT NULL 의 원본은 `docs/data-model.md` "기초코드" 절이다.

| 정의서와 다른 점 | 정의서 | 적용 |
|---|---|---|
| `code_type_eng` 길이 | 20 | 50 (사용자 결정 2026-12-01) |

- PK `trd_basic_code_pkey (code_class_eng, code_type_eng, code_id)`. 다른 인덱스·제약·기본값·외래키는 없다.

## 데이터

- 24줄. 값의 원본은 `docs/data-model.md` "기초코드" 절의 표다.
- `is_usage` = `Y`.
- `dt_reg` = 마이그레이션 실행 시각, `yyyyMMddHHmmss`, UTC (다른 테이블의 일시와 같은 방식 — 구현 때 확인).
- `spare_col` = null.

## 마이그레이션

- 파일 두 개 (한 파일에 한 목적): 테이블 생성, 데이터 입력.
- 새 테이블이라 직전 배포 버전과 호환된다.
- 되돌리기: `drop table trd_basic_code;`
- `db/` 브랜치. 현재 작업 폴더의 다른 미커밋 변경은 넣지 않는다.

## 확인

- 테스트: 마이그레이션 적용 뒤 24줄, 구분별 줄 수, `is_usage` 전부 `Y`, `dt_reg` 14자리.
- PR 전 `./gradlew check`.
