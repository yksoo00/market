package com.company.market.trade.service;

import com.company.market.trade.domain.TradeInfo;

/** 견적 조정의 횟수와 차례 (사용자 결정 2026-12-01): 합쳐서 3번, 판매자 → 구매자 → 판매자 */
final class QuoteTurns {

	static final int MAX_ADJUST = 3;

	private QuoteTurns() {
	}

	static boolean sellerTurn(TradeInfo trade) {
		return trade.adjustCount() % 2 == 0;
	}

	/** 지금 수락·조정·거절할 수 있는 사람 */
	static String turnUserId(TradeInfo trade) {
		return sellerTurn(trade) ? trade.getSellerId() : trade.getUserId();
	}

}
