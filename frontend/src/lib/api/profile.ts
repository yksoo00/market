import { api, post } from "@/lib/api/client";
import type { Profile } from "@/types/profile";

// 마이페이지 개인정보 수정. 조회·수정은 비밀번호 재확인(세션 단위 10분) 뒤에만 되고, 지나면 403 REAUTH_REQUIRED
const BASE = "/api/v1/users/me";

const patch = (path: string, body: unknown) => api<Profile>(`${BASE}${path}`, { method: "PATCH", body: JSON.stringify(body) });

export const profileApi = {
  reauth: (password: string) => post<null>(`${BASE}/reauth`, { password }),
  get: () => api<Profile>(`${BASE}/profile`, { cache: "no-store" }),
  updatePersonal: (body: { email: string; nickname: string | null; nicknameUsage: "Y" | "N"; address: string; contactMethod: string }) =>
    patch("/profile/personal", body),
  updateBusiness: (body: { email: string; contactMethod: string; companyTel: string; companyAddress: string }) =>
    patch("/profile/business", body),
  changeManager: (body: { verificationToken: string; name: string; phone: string; email: string }) => patch("/manager", body),
};

export const REAUTH_REQUIRED = "REAUTH_REQUIRED";
