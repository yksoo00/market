"use client";

import { useState, type ComponentProps, type ReactNode } from "react";
import { useFormContext, useWatch, type FieldValues, type Path } from "react-hook-form";
import { Eye, EyeOff } from "lucide-react";
import { cn } from "cn";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { auth as t } from "@/messages/auth";

/**
 * 한 필드의 표시 상태. FormProvider 안에서만.
 * 상태 테두리(design.md "폼 페이지"): blur 전엔 기본, blur 후 오류면 down, 통과면 up.
 * 입력 중 고쳐지면 즉시 반영 (useForm 의 reValidateMode: "onChange").
 */
export function useFieldStatus<T extends FieldValues>(name: Path<T>) {
  const { getFieldState, formState, control } = useFormContext<T>();
  const state = getFieldState(name, formState);
  const value = useWatch({ control, name }) as unknown;
  // 버튼 비활성으로 보통 못 오지만, 제출을 시도했다면 blur 안 한 칸도 오류를 보여준다
  const touched = state.isTouched || formState.isSubmitted;
  const error = touched ? state.error?.message : undefined;
  const valid = touched && !state.error && value !== "" && value !== undefined;
  return { error, valid, touched };
}

/** 입력 요소에 붙일 상태 클래스. aria-invalid 는 호출부가 붙인다 (오류 = destructive 테두리) */
export function statusClass(valid: boolean): string {
  return cn("h-11 px-3 text-[15px] bg-surface", valid && "border-up focus-visible:border-up focus-visible:ring-up/30");
}

interface ShellProps {
  label: string;
  htmlFor?: string;
  hint?: string;
  /** 필드 아래 오류 문구. 없으면 안 그림 */
  error?: string;
  /** 오류가 없을 때 아래에 보여줄 안내 (예: "사용할 수 있는 아이디입니다") */
  note?: ReactNode;
  /** 라벨을 입력 왼쪽에 (매물 등록 폼·가입 폼, design.md "폼 페이지"). 기본은 위 */
  inline?: Inline;
  children: ReactNode;
}

// 라벨 왼쪽 배치(inline)의 격자. 웹은 칸이 좁아도 늘 옆에, 휴대폰(화면 768 미만)에서만 위로 쌓는다 (사용자 결정 2026-10-30).
// 칸 폭(@md)이 아니라 화면 폭(md:)인 이유: 웹 분할 칸은 768 미만일 수 있다. iframe 칸은 화면 폭이 곧 칸 폭이라 framed: 를 같이 쓴다 (iframe 칸은 넓은 화면에만 뜬다).
// 사진·데이터시트 업로더도 같은 격자를 써서 칸끼리 어긋나지 않게 export
export const inlineShell = "md:grid md:grid-cols-[6.5rem_minmax(0,1fr)] md:gap-x-3 framed:grid framed:grid-cols-[6.5rem_minmax(0,1fr)] framed:gap-x-3";
// min-h-11 = 입력 높이(44)라 라벨이 첫 줄 가운데에. self-start 로 여러 줄 칸(설명·사진)에서도 위에 붙는다 (stretch 면 행 한가운데)
export const inlineMinH = "md:min-h-11 framed:min-h-11";
export const inlineLabel = `${inlineMinH} md:self-start md:flex-wrap md:gap-x-1 md:gap-y-0 md:leading-tight framed:self-start framed:flex-wrap framed:gap-x-1 framed:gap-y-0 framed:leading-tight`;
export const inlineBelow = "md:col-start-2 framed:col-start-2";

// 가입 폼(카드 폭 560)용 좁은 격자: 가장 가까운 @container(AuthCard 본문) 폭 @sm(384) 이상이면 라벨 왼쪽.
// 카드 안쪽은 데스크톱 510 안팎이라 늘 옆에 붙고, 휴대폰(카드 안쪽 310 안팎)에선 위로 쌓인다
const narrow = {
  shell: "@sm:grid @sm:grid-cols-[6.5rem_minmax(0,1fr)] @sm:gap-x-3",
  label: "@sm:min-h-11 @sm:self-start @sm:flex-wrap @sm:gap-x-1 @sm:gap-y-0 @sm:leading-tight",
  below: "@sm:col-start-2",
};

/** inline: true = 매물 등록 폼 격자(화면 md), "narrow" = 가입 폼 격자(@sm) */
export type Inline = boolean | "narrow";

export function inlineClasses(inline: Inline | undefined) {
  if (inline === "narrow") return narrow;
  if (inline) return { shell: inlineShell, label: inlineLabel, below: inlineBelow };
  return { shell: "", label: "", below: "" };
}

/** 라벨 + 입력 자리 + 오류 문구 */
export function FieldShell({ label, htmlFor, hint, error, note, inline = false, children }: ShellProps) {
  const errorId = htmlFor ? `${htmlFor}-error` : undefined;
  const c = inlineClasses(inline);
  return (
    <div className={cn("flex flex-col gap-1.5", c.shell)}>
      <Label htmlFor={htmlFor} className={cn("text-[13px] text-ink-2", c.label)}>
        {label}
        {hint && <span className="font-normal text-ink-3">{hint}</span>}
      </Label>
      {children}
      {error ? (
        <p id={errorId} role="alert" className={cn("text-xs text-down", c.below)}>
          {error}
        </p>
      ) : (
        note && <p className={cn("text-xs", c.below)}>{note}</p>
      )}
    </div>
  );
}

interface Props<T extends FieldValues> extends Omit<ComponentProps<"input">, "name" | "form"> {
  name: Path<T>;
  label: string;
  /** 라벨 오른쪽에 붙는 안내 (예: "변경 불가") */
  hint?: string;
  note?: ReactNode;
  /** 라벨을 입력 왼쪽에 (FieldShell inline) */
  inline?: Inline;
  /** 입력 오른쪽에 붙는 요소 (중복확인 버튼 등) */
  trailing?: ReactNode;
  /** true = 검증 표시(오류 문구·초록/빨간 테두리)를 하지 않는다 — 잠긴 칸(채워진 값을 보여만 주는 칸)용 */
  noStatus?: boolean;
}

/** 라벨 + 텍스트 입력 + 오류 문구. 비밀번호는 보기 토글 포함 */
export function FormField<T extends FieldValues>({ name, label, hint, note, inline, trailing, noStatus = false, className, type, onChange, ...rest }: Props<T>) {
  const { register } = useFormContext<T>();
  const status = useFieldStatus<T>(name);
  const error = noStatus ? undefined : status.error;
  const valid = noStatus ? false : status.valid;
  const touched = noStatus ? false : status.touched;
  const [show, setShow] = useState(false);
  const isPassword = type === "password";
  const reg = register(name);
  // 한 화면에 같은 name 의 폼이 둘이면(개인정보의 담당자 폼) id 를 따로 줘야 라벨이 제 칸을 가리킨다
  const id = rest.id ?? name;

  return (
    <FieldShell label={label} htmlFor={id} hint={hint} error={error} note={note} inline={inline}>
      <div className="flex gap-2">
        <div className="relative grow min-w-0">
          <Input
            id={id}
            type={isPassword && show ? "text" : type}
            aria-invalid={touched && Boolean(error)}
            aria-describedby={error ? `${id}-error` : undefined}
            className={cn(statusClass(valid), isPassword && "pr-11", className)}
            {...reg}
            {...rest}
            onChange={(e) => {
              void reg.onChange(e); // register 의 onChange 를 덮어쓰지 않도록 둘 다 호출
              onChange?.(e);
            }}
          />
          {isPassword && (
            <button
              type="button"
              onClick={() => setShow((s) => !s)}
              aria-label={show ? t.login.hidePassword : t.login.showPassword}
              aria-pressed={show}
              className="absolute inset-y-0 right-0 w-11 flex items-center justify-center text-ink-3 hover:text-ink"
            >
              {show ? <EyeOff size={18} /> : <Eye size={18} />}
            </button>
          )}
        </div>
        {trailing}
      </div>
    </FieldShell>
  );
}
