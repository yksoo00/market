"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useState, type ReactNode } from "react";
import { cn } from "cn";
import { ArrowLeftRight, Check, History, X, type LucideIcon } from "lucide-react";
import { DetailFilter } from "@/components/common/DetailFilter";
import { NoticeDialog, useNotice } from "@/components/common/NoticeDialog";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { Pager } from "@/components/common/Pager";
import { ResultDialog } from "@/components/common/ResultDialog";
import { SortableTh } from "@/components/common/SortableTh";
import { rememberXScroll, StickyXScroll } from "@/components/common/StickyXScroll";
import { AdjustDialog } from "@/components/trade/AdjustDialog";
import { PurchaseDialog } from "@/components/trade/PurchaseDialog";
import { QuoteDialog } from "@/components/trade/QuoteDialog";
import { QuoteRequestsDialog } from "@/components/trade/QuoteRequestsDialog";
import { TrailDialog } from "@/components/trade/TrailDialog";
import { nextSort, sortStateOf, type ColumnSortValues } from "@/lib/columnSort";
import { tradesApi } from "@/lib/api/trades";
import { notifyCartChanged } from "@/lib/cart";
import { filterParams, type FilterValues } from "@/lib/detailFilter";
import { historyFieldFromApi, tradeSearchField } from "@/lib/historyFilter";
import { formatPrice } from "@/lib/format";
import { isFreeShare } from "@/lib/freeShare";
import { FreeShareBadge, priceOrBadge } from "@/components/common/FreeShareBadge";
import { tabPageHref } from "@/lib/myTabs";
import { withQuoteChanges } from "@/lib/quoteDiff";
import { listingHref } from "@/lib/search";
import { isMyQuoteTurn, rowActions, type RowAction } from "@/lib/tradeActions";
import { emptyTradeFilter, TRADE_SORT_COLUMNS, TRADE_SORTS, TRADE_STATUS_VALUES, tradeFields, type TradeSortColumn } from "@/lib/tradeFilter";
import { listFilterSchema } from "@/lib/validation/historyFilter";
import { common } from "@/messages/common";
import { my } from "@/messages/my";
import { trade } from "@/messages/trade";
import type { Trade, TradeRole, TradeStats } from "@/types/trade";

const t = trade.list;
const c = t.columns;
const qty = new Intl.NumberFormat("ko-KR");

type Load = { kind: "loading" } | { kind: "error"; fields?: Record<string, string> } | { kind: "ready"; items: Trade[]; page: number; totalPages: number; total: number };

interface Props {
  /** buyer = 내 구매목록, seller = 받은 구매요청 */
  role: TradeRole;
  /** 진행 중인 거래만 (내 활동내역). 생략하면 확정된 것까지 전부 */
  active?: boolean;
  /** seller 일 때 이 매물(regDate)의 요청만 */
  reg?: string;
  /** 보는 페이지 (1부터). 주소 ?page= 에서 부모가 읽어 넘긴다 */
  page: number;
  /** 번호 줄 링크의 경로·쿼리 (서버 화면에서 클라이언트로 함수는 못 넘겨서 값으로 받는다). pageParams 는 탭 등 기본 쿼리 — 검색·필터 값은 filter 에서 더한다 */
  pagePath: string;
  pageParams: Record<string, string | undefined>;
  /** 검색어·상태·기간·금액·정렬 (주소에서 읽은 값). 바뀌면 부모가 key 로 다시 마운트한다 */
  filter: FilterValues;
}

/**
 * 거래 목록 (스펙 2026-10-15-purchase-design.md·2026-10-20-quote-request-design.md "화면"). 구매자·판매자 화면이 같이 쓴다.
 * 줄마다 누를 수 있는 버튼은 lib/tradeActions. 취소하면 행이 지워져 줄을 뺀다. 상대가 먼저 처리했으면(409·404) 목록을 다시 읽는다.
 */
export function TradeList({ role, reg, active, page, pagePath, pageParams, filter }: Props) {
  const router = useRouter();
  const fields = useMemo(() => tradeFields(role), [role]);
  const schema = useMemo(() => listFilterSchema(TRADE_STATUS_VALUES[role], TRADE_SORTS), [role]);
  const fparams = filterParams(fields, filter, "q", tradeSearchField);
  const filtered = Object.keys(fparams).length > 0;
  const hrefFor = (n: number) => tabPageHref(pagePath, { ...pageParams, ...fparams }, n);
  // scroll: false — 정렬·필터를 바꿔도 세로 스크롤이 맨 위로 튀지 않게 (가로 위치는 StickyXScroll 이 이어 간다, 사용자 지시 2026-11-03)
  const applyFilter = (values: FilterValues) =>
    router.push(tabPageHref(pagePath, { ...pageParams, ...filterParams(fields, values, "q", tradeSearchField) }, 1), { scroll: false });
  // 열 머리를 누르면 오름 → 내림 → 기본(최신순). 다른 열을 누르면 그 열의 오름부터
  const sortBy = (values: ColumnSortValues) => {
    rememberXScroll("trade-table");
    applyFilter({ ...filter, sort: nextSort(filter.sort ?? "latest", values, "latest") });
  };
  const th = (column: TradeSortColumn, label: string, className: string) => (
    <SortableTh
      label={label}
      state={sortStateOf(filter.sort ?? "latest", TRADE_SORT_COLUMNS[column])}
      onSort={() => sortBy(TRADE_SORT_COLUMNS[column])}
      className={className}
    />
  );
  const [load, setLoad] = useState<Load>({ kind: "loading" });
  // 올리면 지금 페이지를 다시 읽는다
  const [attempt, setAttempt] = useState(0);
  const [busy, setBusy] = useState<string | null>(null);
  // 처리 실패 안내는 모달로 (사용자 지시 2026-10-30 — 클릭 뒤 안내는 전부 모달)
  const { notice, show: showNotice, close: closeNotice } = useNotice();
  // 수락된 견적 줄의 [구매] — 바뀐 매물을 지금 구매 모달로 산다
  const [buying, setBuying] = useState<Trade | null>(null);
  const [purchased, setPurchased] = useState(false);
  // 협상 중 견적 줄의 [조정]
  const [adjusting, setAdjusting] = useState<Trade | null>(null);
  // 거절된 견적 줄의 [재요청] — 같은 매물에 견적 요청 모달을 다시 연다 (서버가 기존 견적 행을 덮어쓴다)
  const [requoting, setRequoting] = useState<Trade | null>(null);
  const [requoted, setRequoted] = useState(false);
  // 요청사항 전체 보기 팝업 (표에선 한 줄로 잘려 있다)
  // 열림은 따로 둔다 — 닫힐 때 내용이 먼저 비면 닫히는 애니메이션 동안 빈 팝업이 보인다
  const [remarksOf, setRemarksOf] = useState<Trade | null>(null);
  const [remarksOpen, setRemarksOpen] = useState(false);
  const showRemarks = (item: Trade) => {
    setRemarksOf(item);
    setRemarksOpen(true);
  };
  // 판매자의 요청 탭: [모든 견적요청 보기] — 받은 견적요청을 한 모달에서 한꺼번에 처리 (2026-11-03)
  const [bulkOpen, setBulkOpen] = useState(false);
  const asBuyer = role === "buyer";
  // 줄의 [내역] — 누가 무엇을 어떻게 바꿨는지 (2026-12-03)
  const [trailOf, setTrailOf] = useState<Trade | null>(null);

  useEffect(() => {
    let alive = true;
    void tradesApi.list(role, { reg, active, page, filter }).then((res) => {
      if (!alive) return;
      if (res.ok) {
        setLoad({ kind: "ready", ...res.data });
        return;
      }
      // 서버가 필드별로 돌려준 오류(검증 실패)는 해당 칸에 보인다
      const fields = res.fields
        ? Object.fromEntries(Object.entries(res.fields).map(([k, v]) => [historyFieldFromApi[k] ?? k, v]))
        : undefined;
      setLoad({ kind: "error", fields });
    });
    return () => {
      alive = false;
    };
  }, [role, reg, active, page, filter, attempt]);

  const reload = () => {
    setLoad({ kind: "loading" });
    setAttempt((n) => n + 1);
  };

  const replaceRow = (updated: Trade) =>
    setLoad((prev) => (prev.kind === "ready" ? { ...prev, items: prev.items.map((i) => (i.tradeId === updated.tradeId ? updated : i)) } : prev));

  const confirmText: Record<Exclude<RowAction, "buy" | "requote" | "adjust">, (item: Trade) => string> = {
    complete: (item) => (isFreeShare(item.orderUnitPrice) ? t.confirmCompleteFree : t.confirmComplete),
    cancel: (item) =>
      item.tradeStats === "quoteAccepted" ? t.confirmCancelAccepted : item.tradeStats.startsWith("quote") ? t.confirmCancelQuote : t.confirmCancel,
    accept: (item) => withQuoteChanges(asBuyer ? t.confirmAcceptAsBuyer : t.confirmAccept, item),
    reject: (item) => withQuoteChanges(t.confirmReject, item),
  };

  const act = async (item: Trade, what: RowAction) => {
    if (what === "buy") {
      setBuying(item);
      return;
    }
    if (what === "requote") {
      setRequoting(item);
      return;
    }
    if (what === "adjust") {
      setAdjusting(item);
      return;
    }
    if (!window.confirm(confirmText[what](item))) return;
    setBusy(item.tradeId);
    const res = await (what === "cancel"
      ? tradesApi.cancel(item.tradeId, item)
      : what === "complete"
        ? tradesApi.complete(item.tradeId)
        : tradesApi[what](item.tradeId, item));
    setBusy(null);
    if (res.ok) {
      setLoad((prev) => {
        if (prev.kind !== "ready") return prev;
        // 취소는 행이 지워진다(204) — 줄을 뺀다
        if (res.data === null) return { ...prev, items: prev.items.filter((i) => i.tradeId !== item.tradeId) };
        const updated = res.data;
        return { ...prev, items: prev.items.map((i) => (i.tradeId === updated.tradeId ? updated : i)) };
      });
      return;
    }
    // 수락 때의 재고 부족은 "주문량을 줄여 주세요"(구매자용)가 아니라 판매자용 안내
    const message = what === "accept" && res.code === "TRADE_OUT_OF_STOCK" ? t.acceptStockShort : (trade.errors[res.code] ?? res.message);
    showNotice({ tone: "error", title: common.notice.tradeActionFailed, message });
    // 상대가 먼저 처리했으면(지워졌으면 404) 지금 상태를 다시 보여 준다
    // 낡은 화면은 차례가 아니라서 403 이 될 수도 있다
    // 재고 부족도 다시 읽어 "재고 부족" 표시가 붙게
    if (res.code === "TRADE_NOT_PENDING" || res.code === "TRADE_NOT_FOUND" || res.code === "FORBIDDEN" || res.code === "TRADE_OUT_OF_STOCK") setAttempt((n) => n + 1);
  };

  return (
    <section className="flex flex-col gap-3">
      <DetailFilter
        labels={{
          toolbar: my.activityFilter.label,
          searchPlaceholder: my.history.filter.searchPlaceholder,
          search: my.history.filter.search,
          filters: my.history.filter.chips,
          apply: my.history.filter.apply,
          reset: my.history.filter.reset,
          clear: my.history.filter.clear,
        }}
        searchKey="q"
        searchField={tradeSearchField}
        fields={fields}
        schema={schema}
        values={filter}
        empty={emptyTradeFilter()}
        onApply={applyFilter}
        serverErrors={load.kind === "error" ? load.fields : undefined}
      />
      {filtered && load.kind === "ready" && <p className="px-1 text-[13px] text-ink-2">{my.history.filter.resultCount(load.total)}</p>}
      {reg && (
        <div className="flex items-center gap-3 text-[13px] text-ink-2">
          <span className="grow">{my.sales.filtered}</span>
          <Link href="/my/activity?tab=requests" className="shrink-0 text-primary font-medium hover:underline">
            {my.sales.showAll}
          </Link>
        </div>
      )}
      <NoticeDialog notice={notice} onClose={closeNotice} />
      <Dialog open={remarksOpen} onOpenChange={setRemarksOpen}>
        <DialogContent className="max-w-md flex flex-col gap-4">
          <div className="flex flex-col gap-1">
            <DialogTitle>{t.remarksLabel}</DialogTitle>
            <DialogDescription className="text-[13px]">{remarksOf?.prodName}</DialogDescription>
          </div>
          <p className="text-sm text-ink whitespace-pre-wrap wrap-break-word">{remarksOf?.remarks}</p>
          <Button type="button" variant="outline" onClick={() => setRemarksOpen(false)} className="h-11">
            {t.remarksClose}
          </Button>
        </DialogContent>
      </Dialog>
      {role === "seller" && active && (
        <div className="flex">
          <button
            type="button"
            onClick={() => setBulkOpen(true)}
            className="h-9 px-4 rounded-md border border-primary text-primary text-[13px] font-medium hover:bg-primary-soft"
          >
            {trade.bulk.open}
          </button>
        </div>
      )}
      {bulkOpen && <QuoteRequestsDialog open onOpenChange={(next) => !next && setBulkOpen(false)} onChanged={reload} />}
      <Body load={load} asBuyer={asBuyer} sortTh={th} busy={busy} onAct={act} onRetry={reload} onShowRemarks={showRemarks} onTrail={setTrailOf} firstPageHref={page > 1 ? hrefFor(1) : null} filtered={filtered} />
      {trailOf && <TrailDialog tradeId={trailOf.tradeId} prodName={trailOf.prodName} listedPrice={trailOf.salesUnitPrice} onClose={() => setTrailOf(null)} />}
      {adjusting && (
        <AdjustDialog
          item={adjusting}
          onClose={() => setAdjusting(null)}
          onAdjusted={(updated) => {
            setAdjusting(null);
            replaceRow(updated);
          }}
          onStale={(message) => {
            setAdjusting(null);
            showNotice({ tone: "error", title: common.notice.tradeActionFailed, message });
            setAttempt((n) => n + 1);
          }}
        />
      )}
      {buying && (
        <PurchaseDialog
          sellerId={buying.sellerId}
          regDate={buying.regDate}
          // 수락된 견적이면 그 행이 구매요청이 된다 — 새 줄이 생기지 않는다
          quoteTradeId={buying.tradeId}
          defaultQuantity={buying.orderQuantity}
          // 수락된 견적은 수락 단가·수량 그대로 (매물 단가가 아니다). 납품희망일·요청사항도 견적 때 보낸 값이 기본값이다 —
          // 안 넘기면 매물의 납기일로 바뀌어 보인다
          quoteUnitPrice={buying.orderUnitPrice}
          defaultReqDeliDate={buying.reqDeliDate ?? undefined}
          defaultRemarks={buying.remarks ?? undefined}
          open
          onOpenChange={(open) => !open && setBuying(null)}
          // 그 줄이 구매요청으로 바뀌었으니 목록을 다시 읽고, 구매 모달을 연 다른 곳과 같은 완료 안내를 띄운다
          onPurchased={() => {
            // 서버가 그 매물을 장바구니에서 지웠다 — 헤더 숫자를 맞춘다
            notifyCartChanged();
            setPurchased(true);
            reload();
          }}
        />
      )}
      {requoting && (
        <QuoteDialog
          targets={[{ sellerId: requoting.sellerId, regDate: requoting.regDate }]}
          open
          onOpenChange={(open) => !open && setRequoting(null)}
          // 같은 행이 견적요청으로 돌아갔으니 목록을 다시 읽는다
          onRequested={() => {
            notifyCartChanged();
            setRequoted(true);
            reload();
          }}
        />
      )}
      <ResultDialog
        open={requoted}
        tone="success"
        title={trade.quote.doneTitle}
        message={trade.quote.doneMessage}
        actionLabel={t.confirmDone}
        onAction={() => setRequoted(false)}
        onClose={() => setRequoted(false)}
      />
      <ResultDialog
        open={purchased}
        tone="success"
        title={trade.purchase.doneTitle}
        message={trade.purchase.doneMessage}
        actionLabel={t.confirmDone}
        onAction={() => setPurchased(false)}
        onClose={() => setPurchased(false)}
      />
      {load.kind === "ready" && <Pager page={load.page} totalPages={load.totalPages} total={load.total} hrefFor={hrefFor} />}
    </section>
  );
}

interface BodyProps {
  load: Load;
  asBuyer: boolean;
  /** 눌러서 정렬하는 열 머리 (정렬 상태·이동은 TradeList 가 쥔다) */
  sortTh: (column: TradeSortColumn, label: string, className: string) => ReactNode;
  busy: string | null;
  onAct: (item: Trade, what: RowAction) => void;
  onRetry: () => void;
  /** 요청사항 줄을 눌렀을 때 — 전체 글 팝업을 연다 */
  onShowRemarks: (item: Trade) => void;
  /** 줄의 [내역] — 진행 내역 모달을 연다 */
  onTrail: (item: Trade) => void;
  /** 2페이지 이후를 못 읽었을 때(건수가 줄어 범위 밖이 된 경우 등) 1페이지로 가는 주소 */
  firstPageHref: string | null;
  /** 검색어·필터가 걸려 있나 — 빈 결과를 "아직 없어요"가 아니라 "조건에 맞는 게 없어요"로 */
  filtered: boolean;
}

function Body({ load, asBuyer, sortTh, busy, onAct, onRetry, onShowRemarks, onTrail, firstPageHref, filtered }: BodyProps) {
  if (load.kind === "loading") {
    return (
      <div className="py-16 text-center text-[13px] text-ink-2" aria-busy="true">
        {t.loading}
      </div>
    );
  }
  if (load.kind === "error") {
    return (
      <div className="py-16 flex flex-col items-center gap-3 text-center">
        <p className="text-[15px] font-bold text-ink">{t.loadFailed}</p>
        <button type="button" onClick={onRetry} className="h-8.5 px-4 rounded-md border border-primary text-primary text-sm font-medium hover:bg-primary-soft">
          {t.retry}
        </button>
        {firstPageHref && (
          <Link href={firstPageHref} className="text-[13px] text-primary font-medium hover:underline">
            {t.firstPage}
          </Link>
        )}
      </div>
    );
  }
  if (load.items.length === 0 && filtered) {
    return (
      <div className="py-16 flex flex-col items-center gap-2 text-center bg-surface border border-line rounded-md">
        <p className="text-[15px] font-bold text-ink">{my.activityFilter.emptyTitle}</p>
        <p className="text-[13px] text-ink-2">{my.activityFilter.emptyDesc}</p>
      </div>
    );
  }
  if (load.items.length === 0) {
    const empty = asBuyer ? my.purchases : my.sales;
    return (
      <div className="py-16 flex flex-col items-center gap-2 text-center bg-surface border border-line rounded-md">
        <p className="text-[15px] font-bold text-ink">{empty.emptyTitle}</p>
        <p className="text-[13px] text-ink-2">{empty.emptyDesc}</p>
        {asBuyer && (
          <Link href="/search" className="text-[13px] text-primary font-medium hover:underline">
            {my.purchases.toSearch}
          </Link>
        )}
      </div>
    );
  }

  const actions = (item: Trade) => {
    const list = rowActions(item, asBuyer);
    const waiting = item.tradeStats === "quoteRequested" && !isMyQuoteTurn(item.adjustCount, asBuyer);
    return (
      <div className="flex flex-wrap items-center gap-1.5 justify-end">
        {waiting && <span className="text-[12px] text-ink-3">{t.waiting}</span>}
        {list.map((what) => (
          <button
            key={what}
            type="button"
            onClick={() => onAct(item, what)}
            disabled={busy !== null}
            aria-label={actionAria[what](item.prodName)}
            // 아이콘만 있는 버튼은 마우스를 올리면 무엇인지 보인다
            title={actionIcon[what] ? t[what] : undefined}
            className={cn(
              "h-8 inline-flex items-center justify-center gap-1 rounded-md text-[13px] whitespace-nowrap disabled:opacity-40",
              actionIcon[what] ? "w-8" : "px-3",
              primaryActions.has(what)
                ? "bg-primary text-white font-bold hover:bg-primary-dark"
                : "border border-line font-medium text-ink-2 hover:bg-bg",
            )}
          >
            {actionIcon[what] ? <ActionIcon what={what} /> : t[what]}
          </button>
        ))}
        {/* 어느 상태에서든 지나온 흐름을 볼 수 있다 */}
        <button
          type="button"
          onClick={() => onTrail(item)}
          aria-label={trade.trail.openAria(item.prodName)}
          title={trade.trail.open}
          className="h-8 w-8 inline-flex items-center justify-center rounded-md border border-line text-ink-2 hover:bg-bg"
        >
          <History aria-hidden className="size-4" />
        </button>
      </div>
    );
  };
  // 등록단가·직전 제안은 목록에 두지 않고 조정창에서 보인다 (2026-12-03 사용자 지시)
  const isQuote = (item: Trade) => item.tradeStats.startsWith("quote") && item.salesUnitPrice !== null;
  const counterpart = asBuyer ? c.seller : c.buyer;

  const stickyEnd = "sticky right-0 z-10 shadow-[inset_1px_0_0_var(--color-line-2)]";
  return (
    <>
      {/* 넓은 칸: 표. 좁은 칸(휴대폰·1/4 타일): 카드 — 기준은 검색 결과와 같은 칸 폭 576 */}
      <StickyXScroll memoryKey="trade-table" className="hidden @min-[36rem]:block bg-surface border border-line rounded-md">
        {/* 칸 안 글자는 줄바꿈하지 않는다 (사용자 지시 2026-10-30) — 넘치면 표가 가로 스크롤. 요청사항은 한 줄로 자르고 전체는 툴팁 */}
        <table className="w-full min-w-4xl text-sm whitespace-nowrap">
          <thead className="bg-bg text-[12px] text-ink-2">
            <tr>
              {sortTh("name", c.product, "px-3 py-2.5 text-left font-medium")}
              {sortTh("party", counterpart, "px-3 py-2.5 text-left font-medium w-28")}
              {sortTh("quantity", c.quantity, "px-3 py-2.5 text-right font-medium w-20")}
              {sortTh("unitPrice", c.unitPrice, "px-3 py-2.5 text-right font-medium w-28")}
              {sortTh("amount", c.amount, "px-3 py-2.5 text-right font-medium w-32")}
              {sortTh("reqDeli", c.reqDeliDate, "px-3 py-2.5 text-left font-medium w-28")}
              {sortTh("status", c.status, "px-3 py-2.5 text-left font-medium w-20")}
              {/* 처리 칸은 오른쪽에 붙여 둔다 — 좁은 분할 칸에서 표가 가로로 넘쳐도 버튼이 스크롤 뒤로 밀리지 않게 (2026-12-28) */}
              <th className={cn("px-3 py-2.5 text-right font-medium w-40 bg-bg", stickyEnd)}>{c.actions}</th>
            </tr>
          </thead>
          <tbody>
            {load.items.map((item) => (
              <tr key={item.tradeId} className="border-t border-line-2 align-top">
                <td className="px-3 py-2.5">
                  <Link href={listingHref({ userId: item.sellerId, regDate: item.regDate })} className="font-medium hover:text-primary">
                    {item.prodName}
                  </Link>
                  {item.remarks && (
                    <button
                      type="button"
                      onClick={() => onShowRemarks(item)}
                      aria-label={t.remarksView(item.prodName)}
                      className="mt-0.5 block max-w-80 truncate text-left text-[12px] text-ink-2 hover:text-primary hover:underline"
                    >
                      {t.remarksLabel}: {item.remarks}
                    </button>
                  )}
                </td>
                <td className="px-3 py-2.5 truncate">{item.counterpartNickname ?? "-"}</td>
                <td className="px-3 py-2.5 text-right font-mono tabular-nums">{qty.format(item.orderQuantity)}</td>
                <td className="px-3 py-2.5 text-right font-mono tabular-nums">{priceOrBadge(item.orderUnitPrice)}</td>
                {/* 무료나눔은 단가 칸 배지 하나로 — 금액 0 을 또 보이지 않는다 */}
                <td className="px-3 py-2.5 text-right font-mono tabular-nums font-bold">{isFreeShare(item.orderUnitPrice) ? "" : formatPrice(item.amount)}</td>
                <td className="px-3 py-2.5 font-mono tabular-nums">
                  {item.reqDeliDate ?? "-"}
                </td>
                <td className="px-3 py-2.5">
                  <StatsBadge stats={item.tradeStats} />
                  <AdjustCount item={item} />
                  {item.stockShort && <p className="text-[12px] font-semibold text-down">{t.stockShort}</p>}
                  {item.listingCompleted && item.tradeStats === "quoteRejected" && <p className="text-[12px] text-ink-2">{t.listingSold}</p>}
                </td>
                <td className={cn("px-3 py-2.5 bg-surface", stickyEnd)}>{actions(item)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </StickyXScroll>
      <ul className="@min-[36rem]:hidden flex flex-col gap-2">
        {load.items.map((item) => (
          <li key={item.tradeId} className="bg-surface border border-line rounded-md p-3.5 flex flex-col gap-1.5">
            <div className="flex items-start gap-2">
              <Link href={listingHref({ userId: item.sellerId, regDate: item.regDate })} className="grow min-w-0 line-clamp-2 break-words text-sm font-medium">
                {item.prodName}
              </Link>
              <StatsBadge stats={item.tradeStats} />
              <AdjustCount item={item} />
              {item.stockShort && <span className="text-[12px] font-semibold text-down">{t.stockShort}</span>}
              {item.listingCompleted && item.tradeStats === "quoteRejected" && <span className="text-[12px] text-ink-2">{t.listingSold}</span>}
            </div>
            <p className="text-[12px] text-ink-2">
              {counterpart} {item.counterpartNickname ?? "-"} · {c.reqDeliDate} <span className="font-mono">{item.reqDeliDate ?? "-"}</span>
            </p>
            {isQuote(item) ? (
              <div className="text-[13px] font-mono tabular-nums flex flex-col gap-0.5">
                <p>
                  <span className="font-sans text-ink-2">{c.quantity}</span> {qty.format(item.orderQuantity)}
                </p>
                <p>
                  <span className="font-sans text-ink-2">{t.wantedPrice}</span> {formatPrice(item.orderUnitPrice)}
                </p>
                <p>
                  <span className="font-sans text-ink-2">{c.amount}</span> <span className="font-bold">{formatPrice(item.amount)}</span>
                </p>
              </div>
            ) : (
              <p className="text-[13px] font-mono tabular-nums">
                {isFreeShare(item.orderUnitPrice) ? (
                  <>
                    {qty.format(item.orderQuantity)} × <FreeShareBadge />
                  </>
                ) : (
                  <>
                    {qty.format(item.orderQuantity)} × {formatPrice(item.orderUnitPrice)} = <span className="font-bold">{formatPrice(item.amount)}</span>
                  </>
                )}
              </p>
            )}
            {item.remarks && (
              <p className="text-[12px] text-ink-2 wrap-break-word">
                {t.remarksLabel}: {item.remarks}
              </p>
            )}
            {actions(item)}
          </li>
        ))}
      </ul>
    </>
  );
}

const statsClass: Record<TradeStats, string> = {
  cart: "bg-line-2 text-ink-2",
  compare: "bg-line-2 text-ink-2",
  quoteRequested: "bg-green-soft text-green",
  quoteAccepted: "bg-up/10 text-up",
  quoteRejected: "bg-down/10 text-down",
  requested: "bg-primary-soft text-primary",
  confirmed: "bg-up/10 text-up",
};

/** 채운 버튼 — 그 줄에서 주로 누를 것 */
const primaryActions = new Set<RowAction>(["complete", "accept", "buy", "requote"]);

/** 견적 답하기 버튼은 아이콘만 — 글자까지 넣으면 처리 칸에서 줄이 바뀐다 (2026-12-03 사용자 지시) */
const actionIcon: Partial<Record<RowAction, LucideIcon>> = { accept: Check, adjust: ArrowLeftRight, reject: X };

function ActionIcon({ what }: { what: RowAction }) {
  const Icon = actionIcon[what];
  return Icon ? <Icon aria-hidden className="size-4" /> : null;
}

function AdjustCount({ item }: { item: Trade }) {
  if (item.tradeStats !== "quoteRequested" || item.adjustCount === 0) return null;
  return <span className="block text-[11px] text-ink-3 whitespace-nowrap">{t.adjustCount(item.adjustCount)}</span>;
}

const actionAria: Record<RowAction, (name: string) => string> = {
  complete: t.completeAria,
  cancel: t.cancelAria,
  accept: t.acceptAria,
  adjust: t.adjustAria,
  reject: t.rejectAria,
  buy: t.buyAria,
  requote: t.requoteAria,
};

function StatsBadge({ stats }: { stats: TradeStats }) {
  return (
    <span className={cn("inline-flex items-center h-5 px-1.5 rounded-[5px] text-[11px] font-semibold whitespace-nowrap", statsClass[stats])}>
      {t.stats[stats]}
    </span>
  );
}
