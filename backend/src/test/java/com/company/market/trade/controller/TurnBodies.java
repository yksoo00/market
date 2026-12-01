package com.company.market.trade.controller;

import org.springframework.jdbc.core.JdbcTemplate;

/** accept·reject 본문 — 화면이 보고 있는 값(횟수·단가·수량·납품희망일)을 DB 의 지금 값으로 만든다 */
final class TurnBodies {

	private TurnBodies() {
	}

	static String current(JdbcTemplate jdbc, String tradeId) {
		return jdbc.queryForList("""
				select coalesce(adjust_count, 0) as c, order_unit_price as p, order_quantity as q, req_deli_date as d
				  from trd_trade_info where trade_id = ?
				""", tradeId).stream().findFirst()
			.map(r -> of(((Number) r.get("c")).intValue(), ((Number) r.get("p")).intValue(), ((Number) r.get("q")).intValue(), (String) r.get("d")))
			.orElseGet(() -> of(0, 1, 1, "20991231"));
	}

	static String of(int adjustCount, int price, int quantity, String reqDeliDate) {
		return "{\"adjustCount\":" + adjustCount + ",\"orderUnitPrice\":" + price + ",\"orderQuantity\":" + quantity
				+ ",\"reqDeliDate\":\"" + reqDeliDate + "\"}";
	}

}
