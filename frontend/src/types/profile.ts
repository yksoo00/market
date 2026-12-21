// GET /api/v1/users/me/profile 응답 (백엔드 ProfileResponse 와 1:1). 개인·기업에 없는 칸은 빠져서 온다
export interface Profile {
  kind: "PERSONAL" | "BUSINESS";
  /** 개인 실명 */
  name?: string;
  /** 기업 담당자명 */
  managerName?: string;
  /** 010-****-1234. 원래 번호는 오지 않는다 */
  phoneMasked?: string;
  email?: string;
  nickname?: string;
  nicknameUsage?: "Y" | "N";
  /** 개인 주소 */
  address?: string;
  contactMethod?: "1" | "2" | "3";
  busRegId?: string;
  companyType?: string;
  companyName?: string;
  /** YYYYMMDD */
  companyOpenDate?: string;
  companyTel?: string;
  companyAddress?: string;
}
