-- 사용자를 가리키던 칸이 uid(UP+yyMMdd+일련번호) 대신 로그인 아이디(trd_user_info.user_id)를 담게 한다 (사용자 지시 2026-12-02).
-- 정의서의 USER_ID(varchar 20)와 같다. trd_user_info 는 건드리지 않는다 — PK uid 도, user_id 유일 인덱스도 그대로다.
-- 대상(2026-11-20 uid 조사와 같다): trd_prod_reg.user_id, trd_trade_info.user_id·seller_id, trd_cart_info.user_id·seller_id,
--   trd_trade_history.user_id·seller_id, trd_inquiry.author_uid·trd_inquiry_reply.author_uid(칸 이름도 author_user_id 로).
-- 값은 UPDATE 로 옮긴다. 외래키가 없고(2026-10-27 방침) 로그인 아이디는 유일해서 PK 충돌이 없으므로 PK 는 다시 만들지 않는다
--   (칸 구성이 그대로이고 길이만 늘어난다). 사용자 행이 없는(짝 없는) uid 는 옮기지 않고 그대로 둔다 — 마이그레이션이 지우거나 막지 않는다.
-- 무중단 규칙(직전 배포 버전과 호환)의 예외: 키의 뜻이 바뀌어 옛 앱과 새 DB 가 맞지 않는다. main 에 아직 배포되지 않았고 코드와
--   한 번에 올린다. 이 배포 뒤에는 리프레시 세션(Redis)·JWT 의 옛 uid 가 무효라 로그인한 모두가 다시 로그인한다.
-- 되돌리기: trd_user_info.uid 가 남아 있어 반대로 옮길 수 있다 — update <테이블> set <칸> = u.uid from trd_user_info u where <칸> = u.user_id
--   를 각 칸에 하고, 칸 길이를 11 로, trd_inquiry·trd_inquiry_reply 의 author_user_id 를 author_uid 로 되돌린다. 단 코드(User 키)도 같이 되돌려야 한다.

alter table trd_prod_reg alter column user_id type varchar(20);
alter table trd_trade_info alter column user_id type varchar(20);
alter table trd_trade_info alter column seller_id type varchar(20);
alter table trd_cart_info alter column user_id type varchar(20);
alter table trd_cart_info alter column seller_id type varchar(20);
alter table trd_trade_history alter column user_id type varchar(20);
alter table trd_trade_history alter column seller_id type varchar(20);
alter table trd_inquiry rename column author_uid to author_user_id;
alter table trd_inquiry alter column author_user_id type varchar(20);
alter table trd_inquiry_reply rename column author_uid to author_user_id;
alter table trd_inquiry_reply alter column author_user_id type varchar(20);

update trd_prod_reg set user_id = u.user_id from trd_user_info u where trd_prod_reg.user_id = u.uid;
update trd_trade_info set user_id = u.user_id from trd_user_info u where trd_trade_info.user_id = u.uid;
update trd_trade_info set seller_id = u.user_id from trd_user_info u where trd_trade_info.seller_id = u.uid;
update trd_cart_info set user_id = u.user_id from trd_user_info u where trd_cart_info.user_id = u.uid;
update trd_cart_info set seller_id = u.user_id from trd_user_info u where trd_cart_info.seller_id = u.uid;
update trd_trade_history set user_id = u.user_id from trd_user_info u where trd_trade_history.user_id = u.uid;
update trd_trade_history set seller_id = u.user_id from trd_user_info u where trd_trade_history.seller_id = u.uid;
update trd_inquiry set author_user_id = u.user_id from trd_user_info u where trd_inquiry.author_user_id = u.uid;
update trd_inquiry_reply set author_user_id = u.user_id from trd_user_info u where trd_inquiry_reply.author_user_id = u.uid;

comment on column trd_inquiry.author_user_id is '작성자 로그인 아이디';
comment on column trd_inquiry_reply.author_user_id is '작성자 로그인 아이디';
