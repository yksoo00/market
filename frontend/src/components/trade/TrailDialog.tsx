"use client";

import { useEffect, useState } from "react";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { tradesApi } from "@/lib/api/trades";
import { formatPrice } from "@/lib/format";
import { formatTrailTime, lastChange, withChanges } from "@/lib/tradeTrail";
import { toDateInput } from "@/lib/validation/quoteAdjust";
import { trade } from "@/messages/trade";
import type { TradeTrailLine } from "@/types/trade";

const t = trade.trail;

type Load = { kind: "loading" } | { kind: "error" } | { kind: "ready"; lines: TradeTrailLine[] };

interface Props {
  tradeId: string;
  prodName: string;
  /** 등록단가 — 아는 곳(거래 줄)에서만 넘긴다 */
  listedPrice?: number | null;
  onClose: () => void;
}

/** 한 거래의 진행 내역 — 누가 언제 무엇을 했고 단가·납품희망일이 어떻게 바뀌었는지 */
export function TrailDialog({ tradeId, prodName, listedPrice, onClose }: Props) {
  const [load, setLoad] = useState<Load>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let alive = true;
    void tradesApi.trail(tradeId).then((res) => {
      if (alive) setLoad(res.ok ? { kind: "ready", lines: res.data } : { kind: "error" });
    });
    return () => {
      alive = false;
    };
  }, [tradeId, attempt]);

  const date = (value: string | null) => (value ? toDateInput(value) : "-");
  const latest = load.kind === "ready" ? lastChange(load.lines) : null;
  const signed = (diff: number) => `${diff > 0 ? "+" : "-"}${formatPrice(Math.abs(diff))}`;

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-w-md max-h-[calc(100dvh-2rem)] flex flex-col gap-3">
        <div className="flex flex-col gap-1">
          <DialogTitle>{t.title}</DialogTitle>
          <DialogDescription className="text-[13px] wrap-break-word">
            {prodName}
            {listedPrice != null && ` · ${t.listedPrice} ${formatPrice(listedPrice)}`}
          </DialogDescription>
        </div>
        {load.kind === "loading" && (
          <p className="py-8 text-center text-[13px] text-ink-2" aria-busy="true">
            {t.loading}
          </p>
        )}
        {load.kind === "error" && (
          <div className="py-8 flex flex-col items-center gap-3">
            <p className="text-[14px] text-ink">{t.loadFailed}</p>
            <button
              type="button"
              onClick={() => {
                setLoad({ kind: "loading" });
                setAttempt((n) => n + 1);
              }}
              className="h-8.5 px-4 rounded-md border border-primary text-primary text-sm font-medium hover:bg-primary-soft"
            >
              {t.retry}
            </button>
          </div>
        )}
        {load.kind === "ready" && load.lines.length === 0 && <p className="py-8 text-center text-[13px] text-ink-2">{t.empty}</p>}
        {latest && (
          <div className="rounded-md bg-primary-soft px-3 py-2 flex flex-col gap-0.5">
            <p className="text-[12px] text-ink-2">
              {t.lastChange} · {latest.actor ? `${t.actors[latest.actor]} · ` : ""}
              {formatTrailTime(latest.at)}
            </p>
            {latest.previousPrice !== null && latest.unitPrice !== null && (
              <p className="text-[14px] text-ink font-mono tabular-nums">
                {t.unitPrice} {formatPrice(latest.previousPrice)} → <span className="font-bold">{formatPrice(latest.unitPrice)}</span> (
                {signed(latest.unitPrice - latest.previousPrice)})
              </p>
            )}
            {latest.previousDate !== null && (
              <p className="text-[14px] text-ink font-mono tabular-nums">
                {t.reqDeliDate} {date(latest.previousDate)} → <span className="font-bold">{date(latest.reqDeliDate)}</span>
              </p>
            )}
          </div>
        )}
        {load.kind === "ready" && load.lines.length > 0 && (
          <ol className="min-h-0 overflow-y-auto flex flex-col">
            {withChanges(load.lines).map((line) => (
              <li key={line.at} className="py-2 border-t border-line-2 first:border-t-0 flex flex-col gap-0.5">
                <div className="flex items-baseline justify-between gap-2">
                  <span className="text-[14px] font-bold text-ink">
                    {line.actor ? `${t.actors[line.actor]} ` : ""}
                    {t.actions[line.action]}
                  </span>
                  <span className="shrink-0 text-[12px] text-ink-3 font-mono tabular-nums">{formatTrailTime(line.at)}</span>
                </div>
                <p className="text-[13px] text-ink-2 font-mono tabular-nums">
                  {t.unitPrice}{" "}
                  {line.previousPrice !== null && <span className="text-ink-3">{formatPrice(line.previousPrice)} → </span>}
                  <span className={line.previousPrice !== null ? "font-bold text-primary" : undefined}>
                    {line.unitPrice === null ? "-" : formatPrice(line.unitPrice)}
                  </span>
                  {" · "}
                  {t.quantity} {line.quantity?.toLocaleString("ko-KR") ?? "-"}
                </p>
                <p className="text-[13px] text-ink-2 font-mono tabular-nums">
                  {t.reqDeliDate} {line.previousDate !== null && <span className="text-ink-3">{date(line.previousDate)} → </span>}
                  <span className={line.previousDate !== null ? "font-bold text-primary" : undefined}>{date(line.reqDeliDate)}</span>
                </p>
              </li>
            ))}
          </ol>
        )}
      </DialogContent>
    </Dialog>
  );
}
