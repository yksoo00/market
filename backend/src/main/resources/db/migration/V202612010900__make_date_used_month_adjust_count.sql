-- 매물의 제조년월·사용기간을 정의서의 MAKE_DATE(제조년월일)·USED_MONTH(사용월수)로 바꾸고, 거래정보에 ADJUST_COUNT(조정회수)를 추가한다 (사용자 지시 2026-12-01).
-- 제조일은 일까지 받는다(yyyyMMdd). 기존 6자리 값은 01 일을 붙인다 (사용자 결정).
-- 옛 두 컬럼은 main 에 배포된 적이 없어 이름 변경을 한 번에 한다. adjust_count 는 nullable + 기본값이라 직전 버전 insert 와 호환된다.
-- 되돌리기: alter table trd_trade_info drop column adjust_count;
--   alter table trd_prod_reg rename column used_month to use_period;
--   alter table trd_prod_reg rename column make_date to prod_mufc_ym;
--   update trd_prod_reg set prod_mufc_ym = substr(prod_mufc_ym, 1, 6);  (일은 사라진다)
--   alter table trd_prod_reg alter column prod_mufc_ym type varchar(6);

alter table trd_prod_reg rename column prod_mufc_ym to make_date;
alter table trd_prod_reg alter column make_date type varchar(10);
update trd_prod_reg set make_date = make_date || '01' where length(make_date) = 6;
alter table trd_prod_reg rename column use_period to used_month;
alter table trd_trade_info add column adjust_count integer default 0;

comment on column trd_prod_reg.make_date is '제조년월일';
comment on column trd_prod_reg.used_month is '사용월수';
comment on column trd_trade_info.adjust_count is '조정회수';
