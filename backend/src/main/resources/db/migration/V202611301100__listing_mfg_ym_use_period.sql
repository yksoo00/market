-- 매물에 제조년월·사용기간 칸을 추가한다 (사용자 지시 2026-11-30). 정의서 TRD_PROD_REG 에 없는 칸이고 이름·타입·길이는 사용자 승인.
-- prod_mufc_ym = yyyyMM, use_period = 사용 개월. 범위·필수 여부는 서버 검증이 본다.
-- 둘 다 nullable 이라 직전 배포 버전 코드와 호환된다.
-- 되돌리기: alter table trd_prod_reg drop column prod_mufc_ym, drop column use_period;

alter table trd_prod_reg
    add column prod_mufc_ym varchar(6),
    add column use_period   integer;

comment on column trd_prod_reg.prod_mufc_ym is '제조년월';
comment on column trd_prod_reg.use_period is '사용기간';
