package com.company.market.trade.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.company.market.trade.domain.TradeInfo;
import com.company.market.trade.domain.TradeInfoId;
import com.company.market.trade.domain.TradeStats;
import com.company.market.trade.domain.TradeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TradeInfoRepository extends JpaRepository<TradeInfo, TradeInfoId> {

	/** 거래ID 는 생성기(시간대 + 순번, 잠금)가 겹치지 않게 만들어 구매자 없이 하나로 찾는다 (DB unique 는 2026-10-27 에 뺐다) */
	Optional<TradeInfo> findByTradeId(String tradeId);

	/**
	 * 거래 행을 잠그고 읽는다 — 장바구니 줄을 구매·견적으로 바꿀 때. 같은 줄을 30분 자동 삭제(CartService.expire)가 동시에 지우면 묶은
	 * 수량이 두 번 풀리거나 지워진 행을 갱신하게 되므로, 먼저 온 쪽이 끝난 뒤에 다른 쪽이 보게 한다 (2026-11-02)
	 */
	@org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from TradeInfo t where t.tradeId = :tradeId")
	Optional<TradeInfo> findForUpdateByTradeId(@Param("tradeId") String tradeId);

	/**
	 * 구매자·매물당 견적 단계 행은 하나(ux_trd_trade_info_one_quote) — 재요청이 볼 행. 구매 단계로 넘어간 행은 찾지 않는다.
	 * 처음 읽을 때 잠근다 — 상태를 본 뒤 덮어쓰기 전에 [수락]이 끼어들면 수락된 행이 덮인다
	 */
	@org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			select t from TradeInfo t
			 where t.userId = :userId and t.sellerId = :sellerId and t.prodRegDate = :prodRegDate and t.prodId = :prodId
			   and t.tradeType = :tradeType and t.tradeStats in :stats
			""")
	Optional<TradeInfo> findQuoteForUpdate(@Param("userId") String userId, @Param("sellerId") String sellerId,
			@Param("prodRegDate") String prodRegDate, @Param("prodId") String prodId, @Param("tradeType") TradeType tradeType,
			@Param("stats") Collection<TradeStats> stats);

	/** findQuoteForUpdate 와 같은 행을 잠그지 않고 읽는다 — 직접 구매 전에 "견적이 있나"만 볼 때 (2026-12-03) */
	Optional<TradeInfo> findByUserIdAndSellerIdAndProdRegDateAndProdIdAndTradeTypeAndTradeStatsIn(String userId, String sellerId,
			String prodRegDate, String prodId, TradeType tradeType, Collection<TradeStats> stats);

	/** 이 매물에 거래 행이 남아 있는지 — 매물 삭제를 막을 때 (FK 가 없어 DB 가 막지 않는다) */
	boolean existsBySellerIdAndProdRegDateAndProdId(String sellerId, String prodRegDate, String prodId);

	/**
	 * 구매검토 1행 — 장바구니(거래상태 '장바구니')나 비교용('비교용'). 이미 있으면(동시에 담은 다른 요청 포함) 아무것도 안 한다 → 0.
	 * 예외를 잡아 넘기지 않는 이유: Postgres 는 실패한 문장 뒤로 그 트랜잭션을 못 쓴다.
	 * on conflict 절에 대상을 안 쓴다 — 어떤 unique 인덱스와 부딪혀도 건너뛴다. 대상을 쓰면 ux_trd_trade_info_one_cart 의 조건과
	 * 글자까지 같아야 해서, 그 인덱스를 바꿀 때(같은 매물을 장바구니에 여러 줄 담기, 2026-11-02 계획) 옛 코드가 깨진다
	 */
	@Modifying
	@Query(nativeQuery = true, value = """
			insert into trd_trade_info (user_id, trade_id, trade_type, seller_id, prod_reg_date, reg_date, prod_id,
				prod_state, sales_unit_price, stock_quantity, min_order_quantity, order_unit, prov_date, order_unit_price,
				order_quantity, req_deli_date, remarks, trade_stats)
			values (:userId, :tradeId, '구매검토', :sellerId, :prodRegDate, :regDate, :prodId, :prodState, :salesUnitPrice,
				:stockQuantity, :minOrderQuantity, :orderUnit, :provDate, :orderUnitPrice, :orderQuantity, :reqDeliDate, cast(:remarks as varchar),
				:tradeStats)
			on conflict do nothing
			""")
	int insertReviewIfAbsent(@Param("userId") String userId, @Param("tradeId") String tradeId, @Param("sellerId") String sellerId,
			@Param("prodRegDate") String prodRegDate, @Param("regDate") String regDate, @Param("prodId") String prodId,
			@Param("prodState") String prodState,
			@Param("salesUnitPrice") Integer salesUnitPrice, @Param("stockQuantity") Integer stockQuantity,
			@Param("minOrderQuantity") Integer minOrderQuantity, @Param("orderUnit") Integer orderUnit,
			@Param("provDate") String provDate, @Param("orderUnitPrice") int orderUnitPrice,
			@Param("orderQuantity") int orderQuantity, @Param("reqDeliDate") String reqDeliDate,
			@Param("remarks") String remarks, @Param("tradeStats") String tradeStats);

	/** 판매자가 받은 견적요청 — 오래된 요청부터(요청 시각, 같으면 거래ID). 한꺼번에 처리 모달용 */
	@Query("""
			select t from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeType = :type and t.tradeStats = :stats
			   and mod(coalesce(t.adjustCount, 0), 2) = 0
			 order by t.regDate asc, t.tradeId asc
			""")
	List<TradeInfo> findPendingBySeller(@Param("sellerId") String sellerId, @Param("type") TradeType type,
			@Param("stats") TradeStats stats, Pageable pageable);

	@Query("""
			select count(t) from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeType = :type and t.tradeStats = :stats
			   and mod(coalesce(t.adjustCount, 0), 2) = 0
			""")
	long countPendingBySeller(@Param("sellerId") String sellerId, @Param("type") TradeType type, @Param("stats") TradeStats stats);

	/** 장바구니 줄의 담은 수량만 바꾼다 (담은 시각·납품희망일·요청사항은 그대로). 줄은 호출자가 잠가 두었다 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update TradeInfo t set t.orderQuantity = :quantity where t.tradeId = :tradeId and t.tradeStats = :stats")
	int updateCartQuantity(@Param("tradeId") String tradeId, @Param("quantity") int quantity, @Param("stats") TradeStats stats);

	/** 장바구니 빼기 — 내 행만 지운다. 지운 수가 요청 수보다 적으면 호출자가 404 로 되돌린다 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from TradeInfo t where t.userId = :buyerId and t.tradeId in :tradeIds and t.tradeStats = :stats")
	int deleteCartRows(@Param("buyerId") String buyerId, @Param("tradeIds") Collection<String> tradeIds,
			@Param("stats") TradeStats stats);

	/** 이 매물의 내 장바구니 거래 행 (구매·견적이 이 행을 바꿔 쓴다). 구매자·매물당 장바구니 행은 하나 */
	@Query("""
			select t from TradeInfo t
			 where t.userId = :buyerId and t.sellerId = :sellerId and t.prodRegDate = :prodRegDate and t.prodId = :prodId
			   and t.tradeType = :type and t.tradeStats = :stats
			""")
	Optional<TradeInfo> findReviewRow(@Param("buyerId") String buyerId, @Param("sellerId") String sellerId,
			@Param("prodRegDate") String prodRegDate, @Param("prodId") String prodId, @Param("type") TradeType type,
			@Param("stats") TradeStats stats);

	/** 내 구매검토 행 중 그 거래상태(비교용) 전부 삭제 — 비교 교체·비우기 때만 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from TradeInfo t where t.userId = :buyerId and t.tradeType = :type and t.tradeStats = :stats")
	int deleteByUserAndTypeAndStats(@Param("buyerId") String buyerId, @Param("type") TradeType type, @Param("stats") TradeStats stats);

	/** 구매자별 비교 목록 교체를 줄 세운다 (트랜잭션 끝까지) — 지우고 담는 사이에 같은 구매자의 다른 요청이 끼지 않게 */
	@Query(value = "select 1 from (select pg_advisory_xact_lock(hashtext('compare:' || cast(:userId as text)))) l", nativeQuery = true)
	Integer lockCompare(@Param("userId") String userId);

	/** 매물 삭제 때 지워질 행 — 지우기 전에 거래이력에 취소를 남기려고 같은 조건으로 읽는다 */
	@Query("""
			select t from TradeInfo t
			 where t.sellerId = :sellerId and t.prodRegDate = :prodRegDate and t.prodId = :prodId and t.tradeType = :type
			   and t.tradeStats in :stats
			""")
	List<TradeInfo> findByListingAndTypeAndStats(@Param("sellerId") String sellerId, @Param("prodRegDate") String prodRegDate,
			@Param("prodId") String prodId,
			@Param("type") TradeType type, @Param("stats") Collection<TradeStats> stats);

	/** 매물 삭제 때 그 매물의 견적 단계 행을 모두 지운다 (구매요청·구매확정 행은 그대로 — 남아 있으면 TradeListingCleanup 이 삭제를 막는다) */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			delete from TradeInfo t
			 where t.sellerId = :sellerId and t.prodRegDate = :prodRegDate and t.prodId = :prodId and t.tradeType = :type
			   and t.tradeStats in :stats
			""")
	int deleteByListingAndTypeAndStats(@Param("sellerId") String sellerId, @Param("prodRegDate") String prodRegDate,
			@Param("prodId") String prodId,
			@Param("type") TradeType type, @Param("stats") Collection<TradeStats> stats);

	/**
	 * 같은 시간대의 가장 큰 거래ID — 거래ID 순번. LIKE 'prefix%' 는 기본 collation 의 trade_id 인덱스(ix_trd_trade_info_trade_id)를 못 타지만
	 * 범위(between)는 탄다 (11자 고정 길이 숫자라 문자열 순서 = 숫자 순서)
	 */
	@Query("select max(t.tradeId) from TradeInfo t where t.tradeId between :from and :to")
	Optional<String> findMaxTradeIdBetween(@Param("from") String from, @Param("to") String to);

	/**
	 * from 상태일 때만 바꾼다. 확정·취소가 동시에 와도 행 잠금 뒤 조건을 다시 보므로 한쪽만 1행, 다른 쪽은 0행.
	 * 0 이면 이미 다른 상태 (호출자가 409).
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update TradeInfo t set t.tradeStats = :to
			 where t.tradeId = :tradeId and t.tradeStats = :from
			""")
	int updateStatus(@Param("tradeId") String tradeId, @Param("from") TradeStats from, @Param("to") TradeStats to);

	/** 견적 조정 — 읽은 횟수 그대로인 협상 중 견적만. 0 이면 그 사이 상대가 처리했거나 같은 조정이 먼저 들어왔다 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update TradeInfo t set t.orderUnitPrice = :price, t.reqDeliDate = :reqDeliDate, t.adjustCount = :expected + 1
			 where t.tradeId = :tradeId and t.tradeStats = com.company.market.trade.domain.TradeStats.QUOTE_REQUESTED
			   and coalesce(t.adjustCount, 0) = :expected
			""")
	int adjustQuote(@Param("tradeId") String tradeId, @Param("price") int price, @Param("reqDeliDate") String reqDeliDate,
			@Param("expected") int expected);

	/** 수락·거절 — updateStatus 에 횟수 조건을 더한 것. 본 적 없는 금액이 수락되지 않게 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update TradeInfo t set t.tradeStats = :to
			 where t.tradeId = :tradeId and t.tradeStats = com.company.market.trade.domain.TradeStats.QUOTE_REQUESTED
			   and coalesce(t.adjustCount, 0) = :expected and t.orderUnitPrice = :price and t.orderQuantity = :quantity
			""")
	int replyQuote(@Param("tradeId") String tradeId, @Param("to") TradeStats to, @Param("expected") int expected,
			@Param("price") int price, @Param("quantity") int quantity);

	/** 판매자의 협상 중 취소 — 그 사이 구매자가 조정해 판매자 차례가 됐으면 지우지 않는다 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			delete from TradeInfo t
			 where t.tradeId = :tradeId and t.tradeStats = com.company.market.trade.domain.TradeStats.QUOTE_REQUESTED
			   and coalesce(t.adjustCount, 0) = :expected
			""")
	int deletePendingQuote(@Param("tradeId") String tradeId, @Param("expected") int expected);

	/** 취소 = 행 삭제. updateStatus 와 같은 이유로 그 상태일 때만 지운다 — 0 이면 이미 다른 상태 (호출자가 409) */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from TradeInfo t where t.tradeId = :tradeId and t.tradeStats = :stats")
	int deleteIfStatus(@Param("tradeId") String tradeId, @Param("stats") TradeStats stats);

	/**
	 * 내가 구매자인 거래, trade_id 내림차순(= 최신순, 11자 고정 길이라 문자열 순서가 시간 순서). cursor 보다 앞만.
	 * hidden 종류(구매검토 = 장바구니)는 뺀다 — 장바구니는 따로 된 화면에서만 본다
	 */
	@Query("""
			select t from TradeInfo t
			 where t.userId = :buyerId and t.tradeType <> :hidden and t.tradeStats in :stats
			   and coalesce(t.regDate, '00000000000000') >= :fromDate and coalesce(t.regDate, '00000000000000') <= :toDate
			   and cast(t.orderUnitPrice as long) * t.orderQuantity >= :minAmount and cast(t.orderUnitPrice as long) * t.orderQuantity <= :maxAmount
			   and (:useProds = false or t.prodId in :prodIds)
			   and (:cursor is null or t.tradeId < :cursor)
			 order by t.tradeId desc
			""")
	List<TradeInfo> findBuyerPage(@Param("buyerId") String buyerId, @Param("hidden") TradeType hidden,
			@Param("stats") Collection<TradeStats> stats, @Param("fromDate") String fromDate, @Param("toDate") String toDate, @Param("minAmount") int minAmount,
			@Param("maxAmount") int maxAmount, @Param("useProds") boolean useProds, @Param("prodIds") Collection<String> prodIds,
			@Param("cursor") String cursor, Pageable page);

	/**
	 * 내가 판매자인 거래. regDate 가 있으면 그 매물만. hidden 종류(구매검토 = 구매자의 장바구니)는 판매자에게 안 보인다.
	 * stats 는 보일 거래상태 (내 활동내역은 진행 중만)
	 */
	@Query("""
			select t from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeType <> :hidden and t.tradeStats in :stats
			   and (:regDate is null or t.prodRegDate = :regDate)
			   and coalesce(t.regDate, '00000000000000') >= :fromDate and coalesce(t.regDate, '00000000000000') <= :toDate
			   and cast(t.orderUnitPrice as long) * t.orderQuantity >= :minAmount and cast(t.orderUnitPrice as long) * t.orderQuantity <= :maxAmount
			   and (:useProds = false or t.prodId in :prodIds)
			   and (:cursor is null or t.tradeId < :cursor)
			 order by t.tradeId desc
			""")
	List<TradeInfo> findSellerPage(@Param("sellerId") String sellerId, @Param("hidden") TradeType hidden,
			@Param("stats") Collection<TradeStats> stats, @Param("regDate") String regDate,
			@Param("fromDate") String fromDate, @Param("toDate") String toDate, @Param("minAmount") int minAmount,
			@Param("maxAmount") int maxAmount, @Param("useProds") boolean useProds, @Param("prodIds") Collection<String> prodIds,
			@Param("cursor") String cursor, Pageable page);

	/**
	 * findBuyerPage 와 같은 조건의 정렬 키만 전부 — 페이지 번호의 경계와 전체 건수 (PageKeys).
	 * 행 = [거래ID, 구매자ID, 금액(단가×수량), 판매자ID, 상품ID, 수량, 단가, 납품희망일, 거래상태] — 앞 둘이 PK 이고 나머지는 정렬용.
	 * 정렬은 호출자가 이 키 목록을 자바에서 한다 — 금액은 컬럼이 아니라 식이고 상품명·상대 별명은 이 테이블 밖 값이라 Sort 로 못 건다 (열 머리 정렬 2026-11-03)
	 */
	@Query("""
			select t.tradeId, t.userId, cast(t.orderUnitPrice as long) * t.orderQuantity, t.sellerId, t.prodId, t.orderQuantity, t.orderUnitPrice,
			       t.reqDeliDate, t.tradeStats from TradeInfo t
			 where t.userId = :buyerId and t.tradeType <> :hidden and t.tradeStats in :stats
			   and coalesce(t.regDate, '00000000000000') >= :fromDate and coalesce(t.regDate, '00000000000000') <= :toDate
			   and cast(t.orderUnitPrice as long) * t.orderQuantity >= :minAmount and cast(t.orderUnitPrice as long) * t.orderQuantity <= :maxAmount
			   and (:useProds = false or t.prodId in :prodIds)
			""")
	List<Object[]> findBuyerKeys(@Param("buyerId") String buyerId, @Param("hidden") TradeType hidden,
			@Param("stats") Collection<TradeStats> stats, @Param("fromDate") String fromDate, @Param("toDate") String toDate, @Param("minAmount") int minAmount,
			@Param("maxAmount") int maxAmount, @Param("useProds") boolean useProds, @Param("prodIds") Collection<String> prodIds);

	/** findSellerPage 와 같은 조건의 정렬 키만 전부 (행 모양은 findBuyerKeys 와 같다) */
	@Query("""
			select t.tradeId, t.userId, cast(t.orderUnitPrice as long) * t.orderQuantity, t.sellerId, t.prodId, t.orderQuantity, t.orderUnitPrice,
			       t.reqDeliDate, t.tradeStats from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeType <> :hidden and t.tradeStats in :stats
			   and (:regDate is null or t.prodRegDate = :regDate)
			   and coalesce(t.regDate, '00000000000000') >= :fromDate and coalesce(t.regDate, '00000000000000') <= :toDate
			   and cast(t.orderUnitPrice as long) * t.orderQuantity >= :minAmount and cast(t.orderUnitPrice as long) * t.orderQuantity <= :maxAmount
			   and (:useProds = false or t.prodId in :prodIds)
			""")
	List<Object[]> findSellerKeys(@Param("sellerId") String sellerId, @Param("hidden") TradeType hidden,
			@Param("stats") Collection<TradeStats> stats, @Param("regDate") String regDate,
			@Param("fromDate") String fromDate, @Param("toDate") String toDate, @Param("minAmount") int minAmount,
			@Param("maxAmount") int maxAmount, @Param("useProds") boolean useProds, @Param("prodIds") Collection<String> prodIds);

	/** findBuyerPage 범위(검색 조건 빼고)에 나온 상품ID — 검색어는 이 상품들 안에서만 맞춰 본다 (decisions.md 2026-11-02) */
	@Query("""
			select distinct t.prodId from TradeInfo t
			 where t.userId = :buyerId and t.tradeType <> :hidden and t.tradeStats in :stats and t.prodId is not null
			""")
	List<String> findBuyerProdIds(@Param("buyerId") String buyerId, @Param("hidden") TradeType hidden, @Param("stats") Collection<TradeStats> stats);

	/** findSellerPage 범위(검색 조건 빼고)에 나온 상품ID */
	@Query("""
			select distinct t.prodId from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeType <> :hidden and t.tradeStats in :stats
			   and (:regDate is null or t.prodRegDate = :regDate) and t.prodId is not null
			""")
	List<String> findSellerProdIds(@Param("sellerId") String sellerId, @Param("hidden") TradeType hidden,
			@Param("stats") Collection<TradeStats> stats, @Param("regDate") String regDate);

	/**
	 * 그 매물에 수량을 묶고 있는 거래가 있나 (구매요청·수락된 견적 — 장바구니 묶기는 PR 2). 구매 확정 뒤 "더 묶인 건이 없을 때만
	 * 판매완료" 판정에 쓴다 (2026-11-02)
	 */
	boolean existsBySellerIdAndProdRegDateAndProdIdAndTradeStatsIn(String sellerId, String prodRegDate, String prodId,
			Collection<TradeStats> stats);

	/** 담은 지 오래된 장바구니 줄의 거래ID (reg_date = 담은 시각 14자리, cutoff 보다 이르면) — 30분 자동 정리용 */
	@Query("select t.tradeId from TradeInfo t where t.tradeType = :type and t.tradeStats = :stats and t.regDate < :cutoff order by t.tradeId")
	List<String> findStaleTradeIds(@Param("type") TradeType type, @Param("stats") TradeStats stats, @Param("cutoff") String cutoff);

	/** 판매자가 처리할 매물별 그 상태들 건수(조정을 보내고 기다리는 견적은 제외) → [매물 등록일시, count]. 한 판매자 안에서 등록일시는 매물 하나 (같은 초 등록 409) */
	@Query("""
			select t.prodRegDate, count(t) from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeStats in :stats
			   and (t.tradeStats <> com.company.market.trade.domain.TradeStats.QUOTE_REQUESTED or mod(coalesce(t.adjustCount, 0), 2) = 0)
			 group by t.prodRegDate
			""")
	List<Object[]> countBySellerGroupByListing(@Param("sellerId") String sellerId, @Param("stats") Collection<TradeStats> stats);

	/** 판매자 매물별 그 상태들의 주문 수량 합 → [매물 등록일시, sum]. 수량을 묶고 있는 상태(장바구니·수락된 견적·구매요청)를 넘겨 쓴다 */
	@Query("""
			select t.prodRegDate, sum(t.orderQuantity) from TradeInfo t
			 where t.sellerId = :sellerId and t.tradeStats in :stats
			 group by t.prodRegDate
			""")
	List<Object[]> sumHeldBySellerGroupByListing(@Param("sellerId") String sellerId, @Param("stats") Collection<TradeStats> stats);

	/** 내가 구매자인 거래 중 hidden 종류(구매검토)가 아닌 행이 있나 (검색 "내 구매" 탭 판정) */
	boolean existsByUserIdAndTradeTypeNot(String userId, TradeType hidden);

	/** 내가 구매자인 거래(hidden 종류 제외)의 매물 → [판매자 id, 매물 등록일시], 최신 거래부터. 같은 매물은 한 번 (내 구매 범위) */
	@Query("""
			select t.sellerId, t.prodRegDate, max(t.tradeId) from TradeInfo t
			 where t.userId = :buyerId and t.tradeType <> :hidden
			 group by t.sellerId, t.prodRegDate
			 order by max(t.tradeId) desc
			""")
	List<Object[]> findPurchasedListings(@Param("buyerId") String buyerId, @Param("hidden") TradeType hidden, Pageable page);


	/** 매물 수정으로 상품이 바뀌면 그 매물을 가리키는 거래 행도 새 prod_id 로 — 세 값으로 계속 찾게 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update TradeInfo t set t.prodId = :newProdId
			 where t.sellerId = :sellerId and t.prodRegDate = :prodRegDate and t.prodId = :oldProdId
			""")
	int changeListingProdId(@Param("sellerId") String sellerId, @Param("prodRegDate") String prodRegDate,
			@Param("oldProdId") String oldProdId, @Param("newProdId") String newProdId);

}
