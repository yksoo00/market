import { my } from "@/messages/my";

// TODO(임시 표시): 점수 규칙·API 가 없어 모든 사용자에게 같은 값을 보여 준다. 온도 API 를 붙일 때 제거
export const TEMP_TRUST_TEMPERATURE = 36.5;

/** 온도계 그림 + 온도. 0~100℃ 눈금에서 현재 온도만큼 관을 채운다 */
export function TrustTemperature() {
  // 관은 y=4(100℃)부터 y=15(0℃)까지
  const top = 15 - (11 * TEMP_TRUST_TEMPERATURE) / 100;
  return (
    <div className="shrink-0 flex items-center gap-2">
      <div className="flex flex-col items-end">
        <span className="text-xs text-ink-2">{my.temperature.label}</span>
        <span className="font-mono tabular-nums text-xl font-semibold text-primary">
          {TEMP_TRUST_TEMPERATURE}
          {my.temperature.unit}
        </span>
      </div>
      <svg aria-hidden="true" viewBox="0 0 24 24" className="size-11 text-primary">
        <path d="M9 14.5V4a3 3 0 0 1 6 0v10.5a5 5 0 1 1-6 0Z" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" />
        <rect x="11" y={top} width="2" height={18 - top} rx="1" fill="currentColor" />
        <circle cx="12" cy="18" r="2.6" fill="currentColor" />
      </svg>
    </div>
  );
}
