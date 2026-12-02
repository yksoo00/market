import { api } from "@/lib/api/client";

export const adminApi = {
  /** 관리자 화면이 me.admin 만 믿지 않고 서버에 다시 묻는다. 204 = 관리자, 403 = 아님, 401 = 비로그인 */
  check: () => api<null>("/api/v1/admin/check", { cache: "no-store" }),
};
