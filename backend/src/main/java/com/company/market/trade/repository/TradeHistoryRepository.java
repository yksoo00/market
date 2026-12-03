package com.company.market.trade.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.company.market.trade.domain.TradeHistory;
import com.company.market.trade.domain.TradeHistoryId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TradeHistoryRepository extends JpaRepository<TradeHistory, TradeHistoryId> {

	/** 그 구간(예: 한 시간대)에서 이력에 쓰인 가장 큰 거래ID — 취소로 거래정보에서 지워진 번호를 다시 쓰지 않으려고 (2026-12-02) */
	@Query("select max(h.tradeId) from TradeHistory h where h.tradeId between :from and :to")
	Optional<String> findMaxTradeIdBetween(@Param("from") String from, @Param("to") String to);

	/** 거래들의 견적요청 줄 전부, 최근 줄이 앞 — 목록의 바뀐 값·조정 범위를 한 번에 읽는다 (건마다 읽지 않게) */
	@Query("select h from TradeHistory h where h.tradeId in :tradeIds and h.tradeStats = '견적요청' order by h.tradeDate desc")
	List<TradeHistory> findQuoteLines(@Param("tradeIds") Collection<String> tradeIds);

	/** 그 거래의 조정회수 n 인 가장 최근 줄 — 견적 조정의 직전 제안(범위·바뀐 값 표시). 재요청으로 협상이 다시 시작되면 최근 줄이 새 협상의 것이다 */
	Optional<TradeHistory> findFirstByTradeIdAndTradeStatsAndAdjustCountOrderByTradeDateDesc(String tradeId, String tradeStats, Integer adjustCount);

	/** 한 거래의 이력 전부(오래된 순) — 그 거래의 구매자나 판매자일 때만 */
	@Query("select h from TradeHistory h where h.tradeId = :tradeId and (h.userId = :me or h.sellerId = :me) order by h.tradeDate")
	List<TradeHistory> findTrail(@Param("tradeId") String tradeId, @Param("me") String me);

	/** 내가 구매자이거나 판매자인 그 거래상태의 줄, 최신순 — 취소됨 목록 */
	@Query("select h from TradeHistory h where (h.userId = :me or h.sellerId = :me) and h.tradeStats = :stats order by h.tradeDate desc, h.tradeId desc")
	Page<TradeHistory> findByStatsOfParty(@Param("me") String me, @Param("stats") String stats, Pageable page);

	/**
	 * 내가 구매자인 구매확정 이력이 하나라도 있나 (검색 "내 구매" 탭 판정). 취소·견적 줄만 있으면 아니다 — 목록이 비는 탭이 보이지 않게
	 * (거래상태가 빈 옛 줄은 구매확정, 2026-12-02)
	 */
	@Query("select count(h) > 0 from TradeHistory h where h.userId = :userId and (h.tradeStats is null or h.tradeStats = '구매확정')")
	boolean existsConfirmedByUserId(@Param("userId") String userId);

	/**
	 * 거래내역은 구매확정 줄만 — 이력에는 견적·구매요청·취소 줄도 쌓인다. 거래상태가 빈 줄(2026-12-02 이전·롤링 배포 중 옛 버전이 쌓은 줄)은 구매확정이다 (사용자 결정, 2026-12-02).
	 * 내 거래이력, 거래일시·거래ID 내림차순. buy 면 내가 구매자인 줄, sell 이면 내가 판매자인 줄 (둘 다 true 면 전체).
	 * 커서는 마지막 줄의 (확정일시, 거래ID) — 둘 다 고정 길이 숫자 문자열이라 문자열 순서가 시간 순서.
	 * 필터 값은 null 대신 "걸지 않는 값"(기간 00000000000000~99999999999999, 금액 0~int 최대, useProds=false)으로 받는다 —
	 * null 파라미터는 Postgres 가 타입을 못 정해 실패할 수 있다. 금액이 없는 줄은 0 으로 본다
	 */
	@Query("""
			select h from TradeHistory h
			 where ((:buy = true and h.userId = :me) or (:sell = true and h.sellerId = :me))
			   and h.tradeDate >= :fromDate and h.tradeDate <= :toDate
			   and coalesce(h.tradeAmount, 0) >= :minAmount and coalesce(h.tradeAmount, 0) <= :maxAmount
			   and (:useProds = false or h.prodId in :prodIds)
			   and (h.tradeStats is null or h.tradeStats = '구매확정')
			   and (:cursorDate is null or h.tradeDate < :cursorDate or (h.tradeDate = :cursorDate and h.tradeId < :cursorId))
			 order by h.tradeDate desc, h.tradeId desc
			""")
	List<TradeHistory> findPage(@Param("me") String me, @Param("buy") boolean buy, @Param("sell") boolean sell,
			@Param("fromDate") String fromDate, @Param("toDate") String toDate, @Param("minAmount") int minAmount,
			@Param("maxAmount") int maxAmount, @Param("useProds") boolean useProds, @Param("prodIds") Collection<String> prodIds,
			@Param("cursorDate") String cursorDate, @Param("cursorId") String cursorId, Pageable page);

	/**
	 * findPage 와 같은 조건의 정렬 키만 전부 — 페이지 번호의 경계와 전체 건수 (PageKeys). 순서는 호출자(서비스)가 자바에서 정한다
	 * (열 머리 정렬 2026-11-03: 상품명·상대 이름은 이력 테이블 밖 값이라 DB 정렬 키로 못 쓴다).
	 * 행 = [확정일시, 거래ID, 구매자ID, 판매자ID, 상품ID, 수량, 단가, 금액] — 앞 셋이 PK, 나머지는 정렬용
	 */
	@Query("""
			select h.tradeDate, h.tradeId, h.userId, h.sellerId, h.prodId, h.tradeQuantity, h.tradeUnitPrice, h.tradeAmount from TradeHistory h
			 where ((:buy = true and h.userId = :me) or (:sell = true and h.sellerId = :me))
			   and h.tradeDate >= :fromDate and h.tradeDate <= :toDate
			   and coalesce(h.tradeAmount, 0) >= :minAmount and coalesce(h.tradeAmount, 0) <= :maxAmount
			   and (:useProds = false or h.prodId in :prodIds)
			   and (h.tradeStats is null or h.tradeStats = '구매확정')
			""")
	List<Object[]> findKeys(@Param("me") String me, @Param("buy") boolean buy, @Param("sell") boolean sell,
			@Param("fromDate") String fromDate, @Param("toDate") String toDate, @Param("minAmount") int minAmount,
			@Param("maxAmount") int maxAmount, @Param("useProds") boolean useProds, @Param("prodIds") Collection<String> prodIds);

	/**
	 * 내 이력에 나온 상품ID (겹침 없이). 검색어는 이 상품들 안에서만 상품마스터에 맞춰 본다 — 전체 상품에서 찾으면
	 * 상한을 둬야 해 결과가 빠졌다 (decisions.md 2026-11-02)
	 */
	@Query("""
			select distinct h.prodId from TradeHistory h
			 where ((:buy = true and h.userId = :me) or (:sell = true and h.sellerId = :me)) and h.prodId is not null
			   and (h.tradeStats is null or h.tradeStats = '구매확정')
			""")
	List<String> findProdIds(@Param("me") String me, @Param("buy") boolean buy, @Param("sell") boolean sell);

}
