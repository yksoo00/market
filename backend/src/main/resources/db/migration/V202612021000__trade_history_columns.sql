-- 거래이력에 과정을 쌓기 위한 칸(거래상태·조정회수·납품희망일)과 거래정보의 거래일시(상태가 마지막으로 바뀐 시각)를 추가한다 (사용자 지시 2026-12-02, 정의서 반영).
-- 거래이력은 지금까지 구매확정 한 줄만 있었다. 앞으로 견적요청·조정·수락·거절·취소 같은 단계도 한 줄씩 쌓는다 — 현재 상태는 거래정보가, 지나온 기록은 거래이력이 맡는다.
-- 새 칸은 모두 nullable 이고 DB 기본값·제약이 없다(사용자 결정: 값은 백엔드가 넣는다). 직전 버전의 insert 와 호환된다.
-- 기존 거래이력은 전부 구매확정이라 거래상태 '구매확정'·조정회수 0 으로 채운다. 기존 거래정보의 거래일시는 등록일시로 채운다(실제 변경 시각은 모른다).
-- 예비컬럼 길이는 정의서에 맞춰 100 → 103. 거래이력 trade_date 의 뜻은 확정일시 → 거래일시(그 줄이 쌓인 시각)로 바뀐다.
-- 되돌리기: alter table trd_trade_history alter column spare_col type varchar(100);
--   alter table trd_trade_history drop column req_deli_date, drop column adjust_count, drop column trade_stats;
--   alter table trd_trade_info drop column trade_date;
--   comment on column trd_trade_history.trade_date is '확정일시';

alter table trd_trade_info add column trade_date varchar(14);
update trd_trade_info set trade_date = reg_date;

alter table trd_trade_history add column trade_stats varchar(10);
alter table trd_trade_history add column adjust_count integer;
alter table trd_trade_history add column req_deli_date varchar(10);
update trd_trade_history set trade_stats = '구매확정', adjust_count = 0;
alter table trd_trade_history alter column spare_col type varchar(103);

comment on column trd_trade_info.trade_date is '거래일시';
comment on column trd_trade_history.trade_date is '거래일시';
comment on column trd_trade_history.trade_stats is '거래상태';
comment on column trd_trade_history.adjust_count is '조정회수';
comment on column trd_trade_history.req_deli_date is '납품희망일';
