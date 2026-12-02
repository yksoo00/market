package com.company.market.trade.service;

/**
 * 견적 조정에서 새 단가가 들어갈 수 있는 범위 — 내 직전 제안과 상대 직전 제안 사이, 양 끝 제외 (사용자 결정 2026-12-02).
 * 협상이 서로 가까워지는 쪽으로만 가게 한다. low·high 는 제외 경계이고 null 이면 그쪽은 제한이 없다
 * (그 경우 호출자가 기존 규칙 1 이상·등록단가 이하를 따로 적용한다)
 */
record QuoteRange(Integer low, Integer high) {

	/**
	 * ownPrevious 는 내 직전 제안, counterpartLast 는 상대 직전 제안(지금 단가). ownPrevious 가 null 이면(이력 도입 전부터 진행 중이던 협상)
	 * 상대 쪽 끝만 쓴다 — 상대 제안은 판매자 차례면 구매자 요청이라 아래 끝, 구매자 차례면 판매자 제안이라 위 끝이다
	 */
	static QuoteRange of(Integer ownPrevious, int counterpartLast, boolean sellerTurn) {
		if (ownPrevious == null) {
			return sellerTurn ? new QuoteRange(counterpartLast, null) : new QuoteRange(null, counterpartLast);
		}
		return new QuoteRange(Math.min(ownPrevious, counterpartLast), Math.max(ownPrevious, counterpartLast));
	}

	boolean contains(int price) {
		return (low == null || price > low) && (high == null || price < high);
	}

	/** 두 끝이 붙어 있어 사이에 정수가 없다 — 단가는 못 바꾸고 납품희망일만 조정할 수 있다 */
	boolean isEmpty() {
		return low != null && high != null && high - low <= 1;
	}

}
