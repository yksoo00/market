-- 기초코드 31줄. 값의 기준은 docs/data-model.md "기초코드" 절. 기존 컬럼에 저장한 글자 값은 이 파일에서 바꾸지 않는다.
-- 되돌리기: delete from trd_basic_code;

insert into trd_basic_code (code_class_eng, code_class_kor, code_type_eng, code_type_kor, code_id, code_name, is_usage, dt_reg)
select v.*, 'Y', to_char(now() at time zone 'UTC', 'YYYYMMDDHH24MISS')
  from (values
    ('CATEGORY_DEPTH', '카테고리구분', 'Personal Use', '개인용', 'P', '개인용'),
    ('CATEGORY_DEPTH', '카테고리구분', 'Corporate Use', '기업용', 'E', '기업용'),
    ('CATEGORY_DEPTH', '카테고리구분', 'General Use', '일반용', 'G', '일반용'),
    ('CATEGORY_CLASS', '분류레벨', 'Major', '대분류', '1', '대'),
    ('CATEGORY_CLASS', '분류레벨', 'Middle', '중분류', '2', '중'),
    ('CATEGORY_CLASS', '분류레벨', 'Minor', '소분류', '3', '소'),
    ('USER_CLASS', '사용자구분', 'Personal User', '개인사용자', 'P', '개인회원'),
    ('USER_CLASS', '사용자구분', 'Corporate User', '기업사용자', 'E', '기업회원'),
    ('COMPANY_TYPE', '기업구분', 'Corporation', '법인사업자', '1', '법인사업자'),
    ('COMPANY_TYPE', '기업구분', 'Sole Proprietor', '개인사업자', '2', '개인사업자'),
    ('CONTACT_METHOD', '연락수단', 'All', '전체', '1', '전체'),
    ('CONTACT_METHOD', '연락수단', 'Phone', '휴대폰', '2', '휴대폰'),
    ('CONTACT_METHOD', '연락수단', 'Email', '이메일', '3', '이메일'),
    ('PROD_STATE', '상품상태', 'Unopened', '미개봉', '100', '미개봉'),
    ('PROD_STATE', '상품상태', 'Opened Unused', '단순 개봉', '95', '단순 개봉'),
    ('PROD_STATE', '상품상태', 'Used', '중고', '90', '중고'),
    ('WARRANTY_COVERAGE', '불량지원방법', 'Replacement', '대체', '1', '대체'),
    ('WARRANTY_COVERAGE', '불량지원방법', 'Refund', '환불', '2', '환불'),
    ('TRADE_TYPE', '거래종류', 'Product Registration', '등록', '1', '등록'),
    ('TRADE_TYPE', '거래종류', 'Purchase Review', '구매검토', '2', '구매검토'),
    ('TRADE_TYPE', '거래종류', 'Quote Adjustment', '견적조정', '3', '견적조정'),
    ('TRADE_TYPE', '거래종류', 'Trade', '거래', '4', '거래'),
    ('TRADE_STATS', '거래상태', 'Comparison Cart', '비교용', '1', '비교용'),
    ('TRADE_STATS', '거래상태', 'Shopping Cart', '장바구니', '2', '장바구니'),
    ('TRADE_STATS', '거래상태', 'Quote Requested', '견적요청', '3', '견적요청'),
    ('TRADE_STATS', '거래상태', 'Quote Accepted', '견적수락', '4', '견적수락'),
    ('TRADE_STATS', '거래상태', 'Quote Rejected', '견적거절', '5', '견적거절'),
    ('TRADE_STATS', '거래상태', 'Purchase Requested', '구매요청', '6', '구매요청'),
    ('TRADE_STATS', '거래상태', 'Purchase Confirmed', '구매확정', '7', '구매확정'),
    ('CART_TYPE', '바구니구분', 'Comparison Cart', '비교용', '1', '비교용'),
    ('CART_TYPE', '바구니구분', 'Shopping Cart', '장바구니', '2', '장바구니')
  ) as v(code_class_eng, code_class_kor, code_type_eng, code_type_kor, code_id, code_name);
