package com.company.market.trade.service;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.stream.Stream;

import com.company.market.common.exception.ApiException;
import com.company.market.common.exception.ErrorCode;
import com.company.market.common.time.KoreanDates;
import com.company.market.trade.repository.TradeHistoryRepository;
import com.company.market.trade.repository.TradeInfoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래ID = 한국 시간 yyMMddHH + 그 시간대 순번 3자리 (예 26092917001, 사용자 지시 2026-10-15).
 * 순번은 "그 시간대 최댓값 + 1" — trade_id 인덱스(ix_trd_trade_info_trade_id) 범위 조회라 LIKE 건수 세기와 달리 거래가 쌓여도 느려지지 않는다. 같은 시간대에 동시에 만들면 같은 번호가 나오는데, 겹친 뒤 다시 시도할 수는 없다 —
 * Postgres 는 실패한 문장 하나로 트랜잭션 전체가 중단돼서. 그래서 시간대별 advisory lock 으로 세기부터 저장·커밋까지 줄 세운다.
 * 락은 호출자 트랜잭션이 끝날 때 풀리므로 그 트랜잭션 안에서만 부른다(MANDATORY).
 */
@Component
@RequiredArgsConstructor
public class TradeIdGenerator {

	private static final DateTimeFormatter PREFIX_FORMAT = DateTimeFormatter.ofPattern("yyMMddHH");

	private static final int MAX_SEQUENCE = 999;

	private final TradeInfoRepository trades;

	/** 취소하면 거래정보 행이 지워지지만 이력에는 번호가 남는다 — 두 곳의 최댓값을 모두 본다 (2026-12-02) */
	private final TradeHistoryRepository histories;

	private final JdbcTemplate jdbc;

	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public String next() {
		String prefix = KoreanDates.now(clock).format(PREFIX_FORMAT);
		jdbc.queryForList("select pg_advisory_xact_lock(hashtext('trade_id:' || ?))", prefix);
		int sequence = Stream.of(trades.findMaxTradeIdBetween(prefix + "000", prefix + "999"),
				histories.findMaxTradeIdBetween(prefix + "000", prefix + "999"))
			.flatMap(Optional::stream)
			.mapToInt(max -> Integer.parseInt(max.substring(prefix.length())) + 1)
			.max()
			.orElse(1);
		if (sequence > MAX_SEQUENCE) {
			throw new ApiException(ErrorCode.TRADE_ID_EXHAUSTED);
		}
		return prefix + String.format("%03d", sequence);
	}

}
