import { my } from "@/messages/my";

// TODO(임시 표시): 점수 규칙·API 가 없어 모든 사용자에게 같은 값을 보여 준다. 온도 API 를 붙일 때 제거
export const TEMP_TRUST_TEMPERATURE = 36.5;

// 그림 좌표: 눈금 100℃ 와 0℃ 의 y
const Y_MAX = 10;
const Y_MIN = 70;
const TICKS = [0, 25, 50, 75, 100];
const yOf = (degree: number) => Y_MIN - ((Y_MIN - Y_MAX) * degree) / 100;

/** 온도 + 온도계 그림. 눈금 0~100℃, 현재 온도 높이까지 관이 찬다 */
export function TrustTemperature() {
  // 범위를 벗어난 값이 관 밖으로 그려지지 않게
  const top = yOf(Math.min(100, Math.max(0, TEMP_TRUST_TEMPERATURE)));
  return (
    <div className="shrink-0 flex items-center gap-3">
      <div className="flex flex-col items-end">
        <span className="text-xs text-ink-2">{my.temperature.label}</span>
        <span className="font-mono tabular-nums text-xl font-semibold text-primary">
          {TEMP_TRUST_TEMPERATURE}
          {my.temperature.unit}
        </span>
      </div>
      <svg aria-hidden="true" viewBox="0 0 54 100" className="h-32 w-auto">
        {/* 유리관 + 아래 둥근 통 */}
        <path d="M10 71V12a8 8 0 0 1 16 0v59a14 14 0 1 1-16 0Z" className="fill-primary-soft stroke-primary" strokeWidth="2" strokeLinejoin="round" />
        <circle cx="18" cy="82" r="10" className="fill-primary" />
        <rect x="14" y={top} width="8" height={82 - top} rx="2" className="fill-primary" />
        {TICKS.map((degree) => (
          <g key={degree}>
            <line x1="29" x2="34" y1={yOf(degree)} y2={yOf(degree)} className="stroke-ink-3" strokeWidth="1" />
            <text x="37" y={yOf(degree) + 2.5} className="fill-ink-3 font-mono text-[7px]">
              {degree}
            </text>
          </g>
        ))}
      </svg>
    </div>
  );
}
