-- 기초 마스터(정의서 TRD_BASIC_CODE). 설계: docs/superpowers/specs/2026-12-01-basic-code-design.md
-- 정의서와 다른 점: code_type_eng 길이 20 → 50 (사용자 결정 2026-12-01).
-- 새 테이블 추가라 직전 배포 버전과 호환.
-- 되돌리기: drop table trd_basic_code;

create table trd_basic_code (
    code_class_eng varchar(20) not null,
    code_class_kor varchar(20),
    code_type_eng  varchar(50) not null,
    code_type_kor  varchar(20),
    code_id        varchar(10) not null,
    code_name      varchar(50) not null,
    is_usage       varchar(1),
    dt_reg         varchar(14),
    spare_col      varchar(40),
    constraint trd_basic_code_pkey primary key (code_class_eng, code_type_eng, code_id)
);

comment on table trd_basic_code is '기초 마스터';
comment on column trd_basic_code.code_class_eng is '구분_영어';
comment on column trd_basic_code.code_class_kor is '구분_한글';
comment on column trd_basic_code.code_type_eng is '종류_영어';
comment on column trd_basic_code.code_type_kor is '종류_한글';
comment on column trd_basic_code.code_id is '코드';
comment on column trd_basic_code.code_name is '코드 명';
comment on column trd_basic_code.is_usage is '사용여부';
comment on column trd_basic_code.dt_reg is '등록 일시';
comment on column trd_basic_code.spare_col is '예비컬럼';
