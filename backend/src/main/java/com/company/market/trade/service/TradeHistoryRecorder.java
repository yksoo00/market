package com.company.market.trade.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.company.market.trade.domain.TradeHistory;
import com.company.market.trade.domain.TradeHistoryId;
import com.company.market.trade.domain.TradeInfo;
import com.company.market.trade.domain.TradeStats;
import com.company.market.trade.repository.TradeHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래 과정을 거래이력에 한 줄씩 쌓는 단 하나의 곳 (계획 2026-12-02). 거래정보는 지금 상태를 덮어쓰고, 지나온 단계는 여기서 쌓는다.
 * 거래정보를 고친 같은 트랜잭션 안에서만 부른다(MANDATORY) — 중간에 실패하면 이력도 같이 롤백된다.
 * 장바구니·비교(구매검토)는 부르지 않는다. 조정회수는 그 줄이 쌓인 때 거래정보의 조정회수다(조정마다 한 줄, 견적 조정 2026-12-02).
 * <p>
 * 이력 PK 가 (user_id, trade_id, trade_date) 라 같은 거래가 같은 초에 두 번 바뀌면 겹친다 — 겹치면 1초씩 늦춰 줄 순서를 지킨다.
 * 거래정보의 trade_date 는 엔티티에 매핑하지 않고 여기서 JDBC 로 쓴다: 엔티티에 두면 나중에 오래된 영속 엔티티가 flush 될 때 값을 되돌릴 수 있다.
 */
@Component
@RequiredArgsConstructor
public class TradeHistoryRecorder {

	/** 이력에만 있는 거래상태 — TradeStats 는 화면 필터에도 쓰여서 넣지 않는다 */
	static final String CANCELED = "취소";

	/** 이력에만 있는 거래상태 — 판매완료로 대기 견적이 끝남. 거래정보는 견적거절이지만 아무도 거절하지 않았다 (2026-12-03) */
	static final String SOLD_OUT_CLOSED = "판매완료종료";

	private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

	private final TradeHistoryRepository histories;

	private final JdbcTemplate jdbc;

	private final Clock clock;

	/** 상태가 바뀐 거래를 한 줄 쌓고 거래정보 거래일시를 같은 값으로 쓴다. 거래정보 행이 이미 저장(flush)돼 있어야 한다 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void record(TradeInfo trade, TradeStats stats) {
		String at = save(trade, stats.label());
		jdbc.update("update trd_trade_info set trade_date = ? where user_id = ? and trade_id = ?", at, trade.getUserId(), trade.getTradeId());
	}

	/** record 와 같되 거래상태를 판매완료종료로 남긴다 — 내역에 "누가 거절했다"가 나오지 않게 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void recordSoldOutClosed(TradeInfo trade) {
		String at = save(trade, SOLD_OUT_CLOSED);
		jdbc.update("update trd_trade_info set trade_date = ? where user_id = ? and trade_id = ?", at, trade.getUserId(), trade.getTradeId());
	}

	/** 취소 한 줄. 거래정보 행은 호출한 쪽이 지우므로 거래일시는 쓰지 않는다 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void recordCanceled(TradeInfo trade) {
		save(trade, CANCELED);
	}

	private String save(TradeInfo trade, String stats) {
		LocalDateTime at = LocalDateTime.now(clock);
		while (histories.existsById(new TradeHistoryId(trade.getUserId(), trade.getTradeId(), at.format(TIMESTAMP_FORMAT)))) {
			at = at.plusSeconds(1);
		}
		String tradeDate = at.format(TIMESTAMP_FORMAT);
		histories.saveAndFlush(TradeHistory.builder()
			.userId(trade.getUserId())
			.tradeId(trade.getTradeId())
			.tradeDate(tradeDate)
			.prodId(trade.getProdId())
			.tradeType(trade.getTradeType())
			.sellerId(trade.getSellerId())
			.tradeUnitPrice(trade.getOrderUnitPrice())
			.tradeQuantity(trade.getOrderQuantity())
			// 요청 때 int 범위를 넘는 금액은 이미 거절했으므로 넘치지 않는다
			.tradeAmount(trade.getOrderUnitPrice() * trade.getOrderQuantity())
			.tradeStats(stats)
			.adjustCount(trade.adjustCount())
			.reqDeliDate(trade.getReqDeliDate())
			.build());
		return tradeDate;
	}

}
