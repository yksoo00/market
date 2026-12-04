import { z } from "zod";
import { nameSchema, nicknameSchema } from "@/lib/validation/signup";
import { auth as ta } from "@/messages/auth";
import { my } from "@/messages/my";

// 마이페이지 개인정보 수정. 수치는 docs/security.md "입력 검증 > 계정" 이 원본이고 백엔드 Update*ProfileRequest·ChangeManagerRequest 와 같다
const v = my.profile.validation;

// 가입 폼은 이메일을 앞·도메인으로 나눠 받지만 수정은 한 칸. 상한은 컬럼 길이(100) — 가입 검증의 254 가 아니다
const emailSchema = z.string().min(1, ta.validation.required).max(100, v.email).email(v.email);
const contactMethodSchema = z.enum(["1", "2", "3"]);

export const reauthSchema = z.object({ password: z.string().min(1, ta.validation.required).max(32, ta.validation.password) });
export type ReauthInput = z.input<typeof reauthSchema>;

export const personalProfileSchema = z
  .object({
    email: emailSchema,
    nickname: z.string().max(20, v.nickname),
    nicknameUsage: z.enum(["Y", "N"]),
    address: z.string().max(200, v.address),
    contactMethod: contactMethodSchema,
  })
  .superRefine((d, ctx) => {
    if (d.nicknameUsage === "Y" && !nicknameSchema.safeParse(d.nickname).success) {
      ctx.addIssue({ code: "custom", path: ["nickname"], message: v.nickname });
    }
  });
export type PersonalProfileInput = z.input<typeof personalProfileSchema>;

export const businessProfileSchema = z.object({
  email: emailSchema,
  contactMethod: contactMethodSchema,
  companyTel: z.string().max(20, v.companyTel),
  companyAddress: z.string().min(1, ta.validation.required).max(200, v.companyAddress),
});
export type BusinessProfileInput = z.input<typeof businessProfileSchema>;

export const managerSchema = z.object({
  name: nameSchema,
  phone: z.string().regex(/^01[016789]\d{8}$/, v.phone),
  email: emailSchema,
});
export type ManagerInput = z.input<typeof managerSchema>;
