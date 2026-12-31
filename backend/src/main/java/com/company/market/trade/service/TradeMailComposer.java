package com.company.market.trade.service;

import java.util.Locale;
import java.util.Objects;

/** 견적·거래 알림 메일의 제목·본문 (한 곳). 상대 연락처는 넣지 않는다 — 처리는 화면 링크로 */
final class TradeMailComposer {

	private TradeMailComposer() {
	}

	record Mail(String subject, String body) {
	}

	/** toSeller: 받는 사람이 판매자인가 (링크·문구가 갈린다). counterpart: 상대 표시 이름(없으면 null) */
	static Mail compose(TradeMailEvent e, boolean toSeller, String counterpart, String appUrl) {
		String who = counterpart == null ? "상대방" : counterpart;
		String link = appUrl + "/my/activity?tab=" + (toSeller ? "requests" : "purchases");
		String item = "상품: %s\n수량: %s개\n".formatted(e.prodName(), won(e.quantity()));
		String deli = "납품희망일: %s\n".formatted(date(e.reqDeliDate()));
		return switch (e.kind()) {
			case QUOTE_REQUESTED -> new Mail("[커널마켓] 견적 요청이 왔어요 — " + e.prodName(),
					"%s 님이 견적을 요청했어요.\n\n%s등록단가: %s원\n희망단가: %s원\n%s\n수락하면 그 수량이 구매자 몫으로 묶여요(매물 단가는 그대로예요).\n받은 구매요청에서 수락·조정·거절: %s\n"
						.formatted(who, item, won(e.salesUnitPrice()), won(e.unitPrice()), deli, link));
			// 바뀐 항목만 "이전 → 새 값". 이전 값은 DB 에 남기지 않아 이 메일에서만 보인다
			case QUOTE_ADJUSTED -> new Mail("[커널마켓] 견적 조정이 왔어요 — " + e.prodName(),
					"%s 님이 견적을 조정했어요. (조정 %d/%d)\n\n%s단가: %s\n납품희망일: %s\n\n확인하고 응답해 주세요: %s\n"
						.formatted(who, e.adjustCount(), QuoteTurns.MAX_ADJUST, item,
								change(e.prevUnitPrice() == null ? null : won(e.prevUnitPrice()) + "원", won(e.unitPrice()) + "원"),
								change(e.prevReqDeliDate() == null ? null : date(e.prevReqDeliDate()), date(e.reqDeliDate())), link));
			// 수락 단가는 이 거래 안에서만 쓰이고 매물 단가는 그대로, 수량은 구매자 몫으로 묶인다 (2026-11-02)
			case QUOTE_ACCEPTED -> new Mail("[커널마켓] 견적이 수락됐어요 — " + e.prodName(),
					toSeller
							? "%s 님이 견적을 수락했어요. 견적단가(%s원)로 수량을 묶어 뒀어요.\n\n%s%s\n받은 요청: %s\n"
								.formatted(who, won(e.unitPrice()), item, deli, link)
							: "%s 님이 견적을 수락했어요. 견적단가(%s원)로 구매할 수 있도록 수량을 묶어 뒀어요.\n\n%s%s\n내 구매목록에서 [구매]하거나 [취소]할 수 있어요: %s\n"
								.formatted(who, won(e.unitPrice()), item, deli, link));
			case QUOTE_REJECTED -> new Mail("[커널마켓] 견적이 거절됐어요 — " + e.prodName(),
					"%s 님이 견적을 거절했어요. 매물 단가는 그대로예요.\n\n%s견적단가: %s원\n%s\n%s: %s\n"
						.formatted(who, item, won(e.unitPrice()), deli, toSeller ? "받은 요청" : "내 구매목록", link));
			case QUOTE_CLOSED_SOLD_OUT -> new Mail("[커널마켓] 판매 완료로 견적이 종료됐어요 — " + e.prodName(),
					"매물이 판매 완료되어 견적이 종료됐어요. 판매자가 거절한 것이 아니에요.\n\n%s견적단가: %s원\n%s\n내 구매목록: %s\n"
						.formatted(item, won(e.unitPrice()), deli, link));
			case QUOTE_CANCELED -> new Mail("[커널마켓] 견적이 취소됐어요 — " + e.prodName(),
					"%s 님이 견적을 취소했어요.\n\n%s견적단가: %s원\n".formatted(who, item, won(e.unitPrice())));
			case PURCHASE_REQUESTED -> new Mail("[커널마켓] 구매요청이 왔어요 — " + e.prodName(),
					"%s 님이 구매를 요청했어요. 재고는 이미 줄었어요.\n\n%s단가: %s원\n\n받은 구매요청: %s\n"
						.formatted(who, item, won(e.unitPrice()), link));
			case PURCHASE_CANCELED -> new Mail("[커널마켓] 거래가 취소됐어요 — " + e.prodName(),
					"%s 님이 거래를 취소했어요.\n\n%s단가: %s원\n\n%s\n".formatted(who, item, won(e.unitPrice()), link));
			// 무료나눔(주문 단가 0원)은 판매자가 거래완료를 누른다 (이슈 44)
			case PURCHASE_CONFIRMED -> e.unitPrice() == 0 ? new Mail("[커널마켓] 나눔이 완료됐어요 — " + e.prodName(),
					"판매자가 전달을 완료했어요. 상대: %s\n\n%s\n%s\n".formatted(who, item, link))
					: new Mail("[커널마켓] 거래가 완료됐어요 — " + e.prodName(),
					"구매자가 거래완료를 눌러 거래가 확정됐어요. 상대: %s\n\n%s단가: %s원\n금액: %s원\n\n%s\n".formatted(who, item,
							won(e.unitPrice()), won((long) e.unitPrice() * e.quantity()), link));
		};
	}

	private static String change(String before, String after) {
		return before == null || Objects.equals(before, after) ? after : before + " → " + after;
	}

	/** DB 의 yyyyMMdd 를 화면처럼 yyyy-MM-dd 로 */
	private static String date(String value) {
		if (value == null) {
			return "-";
		}
		return value.matches("[0-9]{8}") ? value.substring(0, 4) + "-" + value.substring(4, 6) + "-" + value.substring(6) : value;
	}

	private static String won(Number n) {
		return n == null ? "-" : String.format(Locale.KOREA, "%,d", n.longValue());
	}

}
