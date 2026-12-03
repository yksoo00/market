"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { History } from "lucide-react";
import { Pager } from "@/components/common/Pager";
import { TrailDialog } from "@/components/trade/TrailDialog";
import { tradesApi } from "@/lib/api/trades";
import { formatPrice } from "@/lib/format";
import { tabPageHref } from "@/lib/myTabs";
import { formatTrailTime } from "@/lib/tradeTrail";
import { trade } from "@/messages/trade";
import type { CanceledTrade, CanceledTradePage } from "@/types/trade";

const t = trade.canceled;

type Load = { kind: "loading" } | { kind: "error" } | ({ kind: "ready" } & CanceledTradePage);

/** 내 활동내역 "취소됨" 탭 — 내가 구매자·판매자였던 취소 거래 */
export function CanceledList({ page }: { page: number }) {
  const [load, setLoad] = useState<Load>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [trailOf, setTrailOf] = useState<CanceledTrade | null>(null);

  useEffect(() => {
    let alive = true;
    void tradesApi.canceled(page).then((res) => {
      if (alive) setLoad(res.ok ? { kind: "ready", ...res.data } : { kind: "error" });
    });
    return () => {
      alive = false;
    };
  }, [page, attempt]);

  if (load.kind === "loading") {
    return (
      <p className="py-16 text-center text-[13px] text-ink-2" aria-busy="true">
        {t.loading}
      </p>
    );
  }
  if (load.kind === "error") {
    return (
      <div className="py-16 flex flex-col items-center gap-3">
        <p className="text-[15px] font-bold text-ink">{t.loadFailed}</p>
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
    );
  }
  if (load.items.length === 0) {
    return (
      <div className="py-16 flex flex-col items-center gap-2 text-center bg-surface border border-line rounded-md">
        <p className="text-[15px] font-bold text-ink">{t.emptyTitle}</p>
        <p className="text-[13px] text-ink-2">{t.emptyDesc}</p>
        {page > 1 && (
          <Link href={tabPageHref("/my/activity", { tab: "canceled" }, 1)} className="text-[13px] text-primary font-medium hover:underline">
            {t.firstPage}
          </Link>
        )}
      </div>
    );
  }
  return (
    <>
      <ul className="flex flex-col gap-2">
        {load.items.map((item) => (
          <li key={`${item.tradeId}-${item.canceledAt}`} className="bg-surface border border-line rounded-md p-3 flex items-center gap-3">
            <div className="grow min-w-0 flex flex-col gap-0.5">
              <p className="text-sm font-medium wrap-break-word">{item.prodName ?? "-"}</p>
              <p className="text-[12px] text-ink-2">
                {t.sides[item.side]} · {item.counterpartNickname ?? "-"} · {t.canceledAt} {formatTrailTime(item.canceledAt)}
              </p>
              <p className="text-[13px] font-mono tabular-nums">
                {item.unitPrice === null ? "-" : formatPrice(item.unitPrice)} × {item.quantity?.toLocaleString("ko-KR") ?? "-"}
              </p>
            </div>
            <button
              type="button"
              onClick={() => setTrailOf(item)}
              aria-label={trade.trail.openAria(item.prodName ?? "-")}
              title={trade.trail.open}
              className="shrink-0 size-8 inline-flex items-center justify-center rounded-md border border-line text-ink-2 hover:bg-bg"
            >
              <History aria-hidden className="size-4" />
            </button>
          </li>
        ))}
      </ul>
      <Pager page={load.page} totalPages={load.totalPages} total={load.total} hrefFor={(n) => tabPageHref("/my/activity", { tab: "canceled" }, n)} />
      {trailOf && <TrailDialog tradeId={trailOf.tradeId} prodName={trailOf.prodName ?? "-"} onClose={() => setTrailOf(null)} />}
    </>
  );
}
