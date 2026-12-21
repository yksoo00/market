package com.company.market.trade.dto;


/**
 * 거래 한 건 (요청 응답·목록 항목). tradeType 은 quote|purchase, tradeStats 는 quoteRequested|quoteAccepted|quoteRejected|requested|confirmed.
 * salesUnitPrice 는 요청 때 등록단가, orderUnitPrice 는 거래 단가(견적이면 희망단가). reqDeliDate 는 견적이면 null.
 * counterpartNickname 은 보는 사람의 상대방(구매자가 보면 판매자) 닉네임 — 이메일·전화는 담지 않는다.
 * photo 는 매물 대표 사진의 공개 키만.
 */
public record TradeResponse(
		String tradeId,
		String tradeType,
		String tradeStats,
		String sellerId,
		String regDate,
		String prodName,
		int orderQuantity,
		Integer salesUnitPrice,
		int orderUnitPrice,
		long amount,
		String reqDeliDate,
		String remarks,
		String counterpartNickname,
		String photo,
		/** 견적 조정 횟수 (0~3). 짝수면 판매자, 홀수면 구매자 차례 */
		int adjustCount,
		/** 견적의 직전 제안 단가·납품희망일(yyyyMMdd) — 바뀐 값 표시용. 조정회수 0 이거나 이력 줄이 없으면 null (2026-12-02) */
		Integer previousUnitPrice,
		String previousReqDeliDate,
		/** 다음 조정에서 단가가 들어갈 범위의 제외 경계(양 끝 제외). 협상 중이 아니거나 조정이 끝났으면 null, 한쪽만 null 이면 그쪽은 제한 없음 */
		Integer adjustLow,
		Integer adjustHigh,
		/** 대기 견적(quoteRequested)인데 매물의 남은 재고가 견적 수량보다 적다 — 묶인 수량이 풀리면 사라진다 (2026-12-03) */
		boolean stockShort,
		/** 매물이 판매완료다 — 거절된 견적의 [재요청]을 감춘다 (눌러도 서버가 거절한다) */
		boolean listingCompleted) {
}
