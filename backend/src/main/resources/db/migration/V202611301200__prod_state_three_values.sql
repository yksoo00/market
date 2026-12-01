-- 상품상태를 미개봉·단순 개봉·중고 3종으로 바꾼다 (사용자 지시 2026-11-30, decisions.md). 데이터 변환만 한다.
-- 신품 → 단순 개봉 (미개봉이었는지 알 수 없다), 신품대비 N%·구간 → 중고. 그 밖의 옛 자유 글은 그대로 둔다.
-- 코드(3종만 받는 검증)와 같은 배포 단위로 올린다 — 옛 코드는 새 값을 검색 필터·수정에서 다루지 못한다.
-- 되돌리기: 불가 (% 값은 남지 않는다). 필요하면 적용 전 백업에서 prod_state 를 복원한다.

update trd_prod_reg set prod_state = case when prod_state = '신품' then '단순 개봉' else '중고' end
 where prod_state = '신품' or prod_state like '신품대비%';

update trd_trade_info set prod_state = case when prod_state = '신품' then '단순 개봉' else '중고' end
 where prod_state = '신품' or prod_state like '신품대비%';

update trd_cart_info set prod_state = case when prod_state = '신품' then '단순 개봉' else '중고' end
 where prod_state = '신품' or prod_state like '신품대비%';
