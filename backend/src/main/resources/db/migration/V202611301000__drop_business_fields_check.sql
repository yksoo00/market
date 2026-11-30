-- 기업 행의 사업자등록번호·기업구분·회사명 필수 제약을 없앤다 (사용자 지시 2026-11-30, decisions.md).
-- 사용자가 지시한 적 없는 제약이었다. 기업 가입 API 의 필수값 검증은 그대로다.
-- 제약을 푸는 것뿐이라 직전 배포 버전 코드(세 값을 항상 넣음)와 호환된다.
-- 되돌리기: 세 값 중 하나라도 빈 기업 행이 없을 때만
--   alter table trd_user_info add constraint ck_trd_user_info_business_fields check (
--       user_class <> 'business' or (bus_reg_id is not null and company_type is not null and company_name is not null));

alter table trd_user_info drop constraint if exists ck_trd_user_info_business_fields;
