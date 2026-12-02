package com.company.market.trade.domain;


import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Builder;
import lombok.Getter;
import org.springframework.data.domain.Persistable;

/**
 * 거래이력(TRD_TRADE_HISTORY). 거래 상태가 바뀔 때마다 1줄 — 견적요청·수락·거절·구매요청·구매확정·취소 (2026-12-02, 장바구니·비교 제외).
 * 쌓는 곳은 TradeHistoryRecorder 한 곳. PK 는 정의서 (user_id 구매자, trade_id, trade_date) (2026-10-27).
 * PK 직접 채움이라 Persistable (TradeInfo 와 같은 이유)
 */
@Entity
@Table(name = "trd_trade_history")
@IdClass(TradeHistoryId.class)
@Getter
public class TradeHistory implements Persistable<TradeHistoryId> {

	@Transient
	private boolean isNew = true;

	/** 구매자 */
	@Id
	@Column(name = "user_id")
	private String userId;

	@Id
	@Column(name = "trade_id")
	private String tradeId;

	@Id
	@Column(name = "trade_date")
	private String tradeDate;

	@Column(nullable = false)
	private String prodId;

	@Convert(converter = TradeType.DbConverter.class)
	@Column(nullable = false)
	private TradeType tradeType;

	@Column(nullable = false)
	private String sellerId;

	private Integer tradeUnitPrice;

	private Integer tradeQuantity;

	private Integer tradeAmount;

	/** 그 줄이 쌓인 때의 거래상태 라벨. 비어 있으면(2026-12-02 이전 줄) 구매확정 */
	private String tradeStats;

	private Integer adjustCount;

	private String reqDeliDate;

	private String spareCol;

	protected TradeHistory() {
	}

	@Builder
	private TradeHistory(String userId, String tradeId, String tradeDate, String prodId, TradeType tradeType, String sellerId,
			Integer tradeUnitPrice, Integer tradeQuantity, Integer tradeAmount, String tradeStats, Integer adjustCount, String reqDeliDate) {
		this.userId = userId;
		this.tradeId = tradeId;
		this.tradeDate = tradeDate;
		this.prodId = prodId;
		this.tradeType = tradeType;
		this.sellerId = sellerId;
		this.tradeUnitPrice = tradeUnitPrice;
		this.tradeQuantity = tradeQuantity;
		this.tradeAmount = tradeAmount;
		this.tradeStats = tradeStats;
		this.adjustCount = adjustCount;
		this.reqDeliDate = reqDeliDate;
	}

	@Override
	public TradeHistoryId getId() {
		return new TradeHistoryId(userId, tradeId, tradeDate);
	}

	@Override
	public boolean isNew() {
		return isNew;
	}

	@PostPersist
	@PostLoad
	void markNotNew() {
		this.isNew = false;
	}

}
