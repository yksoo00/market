import { FieldShell } from "@/components/auth/FormField";
import { my } from "@/messages/my";

/** 개인정보 수정 화면의 바꿀 수 없는 칸 (실명·휴대폰·회사명 등). 입력처럼 보이지 않게 회색 칸 */
export function ReadonlyField({ label, value }: { label: string; value: string | undefined }) {
  return (
    <FieldShell label={label} hint={my.profile.readonlyHint} inline="narrow">
      <p className="min-h-11 flex items-center rounded-md bg-bg px-3 text-[15px] text-ink-2 break-all">{value || "-"}</p>
    </FieldShell>
  );
}
