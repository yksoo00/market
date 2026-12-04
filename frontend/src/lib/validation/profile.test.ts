import { describe, expect, it } from "vitest";
import { businessProfileSchema, managerSchema, personalProfileSchema, reauthSchema } from "@/lib/validation/profile";

const personal = { email: "a@example.com", nickname: "별명", nicknameUsage: "Y" as const, address: "", contactMethod: "1" as const };
const business = { email: "b@example.com", contactMethod: "2" as const, companyTel: "", companyAddress: "서울" };

describe("personalProfileSchema", () => {
  it("별명 사용(Y)인데 별명이 비면 nickname 오류", () => {
    const r = personalProfileSchema.safeParse({ ...personal, nickname: "" });
    expect(r.success).toBe(false);
    expect(r.error?.issues[0]?.path).toEqual(["nickname"]);
  });

  it("별명 사용 안 함(N)이면 별명이 비어도 통과", () => {
    expect(personalProfileSchema.safeParse({ ...personal, nickname: "", nicknameUsage: "N" }).success).toBe(true);
  });

  it("연락 수단은 1·2·3 만", () => {
    expect(personalProfileSchema.safeParse({ ...personal, contactMethod: "4" }).success).toBe(false);
  });

  it("이메일은 100자까지 (컬럼 길이)", () => {
    const at100 = `${"a".repeat(88)}@example.com`;
    expect(at100).toHaveLength(100);
    expect(personalProfileSchema.safeParse({ ...personal, email: at100 }).success).toBe(true);
    expect(personalProfileSchema.safeParse({ ...personal, email: `a${at100}` }).success).toBe(false);
  });

  it("주소는 200자까지", () => {
    expect(personalProfileSchema.safeParse({ ...personal, address: "가".repeat(201) }).success).toBe(false);
  });
});

describe("businessProfileSchema", () => {
  it("회사 전화는 20자까지, 회사 주소는 필수", () => {
    expect(businessProfileSchema.safeParse(business).success).toBe(true);
    expect(businessProfileSchema.safeParse({ ...business, companyTel: "0".repeat(21) }).success).toBe(false);
    expect(businessProfileSchema.safeParse({ ...business, companyAddress: "" }).success).toBe(false);
  });
});

describe("managerSchema", () => {
  it("휴대폰은 01X 로 시작하는 숫자 11자리", () => {
    const ok = { name: "새담당", phone: "01011112222", email: "m@example.com" };
    expect(managerSchema.safeParse(ok).success).toBe(true);
    expect(managerSchema.safeParse({ ...ok, phone: "0101234567" }).success).toBe(false);
    expect(managerSchema.safeParse({ ...ok, phone: "010-1111-2222" }).success).toBe(false);
  });
});

describe("reauthSchema", () => {
  it("비밀번호는 비우지 않고 32자까지", () => {
    expect(reauthSchema.safeParse({ password: "" }).success).toBe(false);
    expect(reauthSchema.safeParse({ password: "x".repeat(33) }).success).toBe(false);
  });
});
