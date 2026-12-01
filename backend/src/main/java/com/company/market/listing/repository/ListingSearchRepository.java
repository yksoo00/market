package com.company.market.listing.repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.company.market.listing.domain.ListingId;
import com.company.market.listing.dto.ListingSearchCondition;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * 매물 검색. 조건이 있을 때만 붙는 동적 JPQL — 값은 전부 파라미터 바인딩(문자열에 끼워 넣지 않음, security.md 인젝션).
 * listings 와 products 는 엔티티 연관 없이 prod_id 로만 이어져 있어 명시 조인.
 */
@Repository
@RequiredArgsConstructor
public class ListingSearchRepository {

	private final EntityManager em;

	/**
	 * 각 행은 [Listing, Product]. ownerId 가 있으면 그 사용자 글만, keys 가 있으면 그 매물들만(내 구매 범위 — 빈 목록이면 결과 없음),
	 * after* 가 있으면 그 커서 다음부터
	 */
	public List<Object[]> findPage(ListingSearchCondition c, String ownerId, Collection<ListingId> keys, String afterRegDate,
			String afterUserId, int limit) {
		Map<String, Object> params = new HashMap<>();
		StringBuilder jpql = new StringBuilder("select l, p from Listing l join Product p on p.prodId = l.prodId where 1=1");
		appendConditions(jpql, params, c, ownerId, keys);
		if (afterRegDate != null) {
			jpql.append(" and (l.regDate < :cr or (l.regDate = :cr and l.userId < :cu))");
			params.put("cr", afterRegDate);
			params.put("cu", afterUserId);
		}
		jpql.append(" order by l.regDate desc, l.userId desc");
		TypedQuery<Object[]> query = em.createQuery(jpql.toString(), Object[].class);
		params.forEach(query::setParameter);
		return query.setMaxResults(limit).getResultList();
	}

	/** 내 매물 한 페이지(각 행 [Listing, Product]). 같은 사용자의 regDate 는 유일해 regDate 만으로 커서가 된다 */
	public List<Object[]> findMinePage(String userId, String afterRegDate, int limit) {
		StringBuilder jpql = new StringBuilder(
				"select l, p from Listing l join Product p on p.prodId = l.prodId where l.userId = :u and l.dtExpire is null");
		if (afterRegDate != null) {
			jpql.append(" and l.regDate < :cr");
		}
		jpql.append(" order by l.regDate desc");
		TypedQuery<Object[]> query = em.createQuery(jpql.toString(), Object[].class).setParameter("u", userId);
		if (afterRegDate != null) {
			query.setParameter("cr", afterRegDate);
		}
		return query.setMaxResults(limit).getResultList();
	}

	/**
	 * 같은 조건의 정렬 키만 전부, c.sort() 순서로 [regDate, userId]. 페이지 번호의 경계와 전체 건수를 한 번에 구한다
	 * (PageKeys — 조건에 맞는 행의 키를 전부 훑는 비용은 설계 2026-10-27 PR 5 에서 감수). 최신순이면 findPage 와 같은 순서,
	 * 아니면 정렬 열 다음에 최신순으로 끝을 맞춘다 (같은 값끼리 순서가 페이지마다 흔들리지 않게)
	 */
	public List<Object[]> findKeys(ListingSearchCondition c, String ownerId, Collection<ListingId> keys) {
		Map<String, Object> params = new HashMap<>();
		StringBuilder jpql = new StringBuilder("select l.regDate, l.userId from Listing l join Product p on p.prodId = l.prodId where 1=1");
		appendConditions(jpql, params, c, ownerId, keys);
		// 정렬 열은 고정 문자열 중에서만 고른다 (값을 끼워 넣지 않음 — SORT_PATTERN 이 값 모양도 막는다)
		jpql.append(orderBy(c.sort()));
		TypedQuery<Object[]> query = em.createQuery(jpql.toString(), Object[].class);
		params.forEach(query::setParameter);
		return query.getResultList();
	}

	// 열 머리 정렬 (2026-11-03). 비어 있을 수 있는 열은 오름·내림 모두 비어 있는 줄을 맨 뒤로 (nulls last).
	// 같은 값끼리는 최신순으로 끝을 맞춘다 — 페이지가 바뀌어도 순서가 흔들리지 않게. 카테고리는 코드(대→중→소) 순서
	private static final Map<String, String> SORT_COLUMNS = Map.ofEntries(
			Map.entry("name", "p.prodName"),
			Map.entry("brand", "p.prodBrand"),
			Map.entry("price", "l.salesUnitPrice"),
			Map.entry("stock", "l.stockQuantity"),
			// 글자순이면 '단순 개봉'이 '미개봉'보다 앞서므로 좋은 상태 순위를 직접 준다. 목록 밖 옛 글은 맨 뒤
			Map.entry("state", "case l.prodState when '미개봉' then 0 when '단순 개봉' then 1 when '중고' then 2 else null end"),
			Map.entry("category", "p.majorCategory %1$s nulls last, p.middleCategory %1$s nulls last, p.minorCategory"),
			Map.entry("minOrder", "l.minOrderQuantity"),
			Map.entry("orderUnit", "l.orderUnit"),
			Map.entry("delivery", "l.deliveryDate"));

	/** " order by ..." 전체. sort 는 SORT_PATTERN 을 통과한 값 (그 밖의 값은 최신순) */
	static String orderBy(String sort) {
		if ("regDateAsc".equals(sort)) {
			return " order by l.regDate asc, l.userId asc";
		}
		boolean desc = sort != null && sort.endsWith("Desc");
		String column = sort == null ? null : sort.replaceFirst("(Asc|Desc)$", "");
		String expr = column == null ? null : SORT_COLUMNS.get(column);
		if (expr == null) {
			return " order by l.regDate desc, l.userId desc";
		}
		String dir = desc ? "desc" : "asc";
		return " order by " + expr.formatted(dir) + " " + dir + " nulls last, l.regDate desc, l.userId desc";
	}

	/**
	 * 키(regDate, userId) 목록의 매물만 [Listing, Product] — 순서는 보장하지 않는다(호출자가 키 순서로 맞춘다). 정렬된 페이지용.
	 * 같은 검색 조건을 다시 건다: 키를 읽은 뒤 그 사이에 조건에서 벗어난 매물(거래완료·가격 수정)이 섞이지 않게
	 */
	public List<Object[]> findByKeys(ListingSearchCondition c, String ownerId, Collection<ListingId> keys, List<Object[]> pageKeys) {
		if (pageKeys.isEmpty()) {
			return List.of();
		}
		Map<String, Object> params = new HashMap<>();
		StringBuilder jpql = new StringBuilder("select l, p from Listing l join Product p on p.prodId = l.prodId where 1=1");
		appendConditions(jpql, params, c, ownerId, keys);
		jpql.append(" and (");
		for (int i = 0; i < pageKeys.size(); i++) {
			jpql.append(i == 0 ? "" : " or ").append("(l.regDate = :pkr").append(i).append(" and l.userId = :pku").append(i).append(")");
			params.put("pkr" + i, pageKeys.get(i)[0]);
			params.put("pku" + i, pageKeys.get(i)[1]);
		}
		jpql.append(")");
		TypedQuery<Object[]> query = em.createQuery(jpql.toString(), Object[].class);
		params.forEach(query::setParameter);
		return query.getResultList();
	}

	public long count(ListingSearchCondition c, String ownerId, Collection<ListingId> keys) {
		Map<String, Object> params = new HashMap<>();
		StringBuilder jpql = new StringBuilder("select count(l) from Listing l join Product p on p.prodId = l.prodId where 1=1");
		appendConditions(jpql, params, c, ownerId, keys);
		TypedQuery<Long> query = em.createQuery(jpql.toString(), Long.class);
		params.forEach(query::setParameter);
		return query.getSingleResult();
	}

	private static void appendConditions(StringBuilder jpql, Map<String, Object> params, ListingSearchCondition c, String ownerId,
			Collection<ListingId> keys) {
		// keys 는 거래 도메인이 내 거래 행에서 모은 값 — 값마다 파라미터 바인딩. 같은 사용자의 regDate 는 유일해 두 값이면 매물이 하나다
		if (keys != null) {
			if (keys.isEmpty()) {
				jpql.append(" and 1=0");
			}
			else {
				jpql.append(" and (");
				int i = 0;
				for (ListingId key : keys) {
					jpql.append(i == 0 ? "" : " or ").append("(l.userId = :ku").append(i).append(" and l.regDate = :kr").append(i).append(")");
					params.put("ku" + i, key.getUserId());
					params.put("kr" + i, key.getRegDate());
					i++;
				}
				jpql.append(")");
			}
		}
		// ownerId 가 있으면 그 사용자 글만 (mine=true — id 는 인증 정보에서 온 값이라 파라미터 바인딩만 한다)
		if (ownerId != null) {
			jpql.append(" and l.userId = :owner");
			params.put("owner", ownerId);
		}
		appendWords(jpql, params, c.field(), c.q());
		switch (c.status()) {
			case "available" -> jpql.append(" and l.dtExpire is null");
			case "completed" -> jpql.append(" and l.dtExpire is not null");
			default -> {
			}
		}
		if (c.minStock() != null) {
			jpql.append(" and l.stockQuantity >= :minStock");
			params.put("minStock", c.minStock());
		}
		if (c.minPrice() != null) {
			jpql.append(" and l.salesUnitPrice >= :minPrice");
			params.put("minPrice", c.minPrice());
		}
		if (c.maxPrice() != null) {
			jpql.append(" and l.salesUnitPrice <= :maxPrice");
			params.put("maxPrice", c.maxPrice());
		}
		if (c.deliveryBy() != null) {
			// prov_date 는 yyyyMMdd 숫자 문자열이라 문자열 비교가 날짜 비교와 같다. 납기일 없는 매물은 제외
			jpql.append(" and l.deliveryDate is not null and l.deliveryDate <= :deliveryBy");
			params.put("deliveryBy", c.deliveryBy().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE));
		}
		appendDetailConditions(jpql, params, c);
	}

	/** 상품상태 "이 상태 이상" 필터 키 → 해당하는 저장 값 */
	private static final Map<String, List<String>> STATE_FILTERS = Map.of("sealed", List.of("미개봉"), "opened", List.of("미개봉", "단순 개봉"));

	// has 키 → 매물 컬럼. 검색 결과 표시(ListingService.toSearchItem)와 같게 매물 값만 본다
	private static final Map<String, String> HAS_COLUMNS = Map.of(
			"datasheet", "l.prodDataSheet is not null",
			"photo", "(l.prodPhoto1 is not null or l.prodPhoto2 is not null or l.prodPhoto3 is not null or l.prodImage4 is not null)",
			"testReport", "l.testReport is not null",
			"certificate", "l.certificateOfAuthen is not null",
			"replaceProd", "l.replaceProd is not null");

	/** 상세 필터 (2026-10-19). 값은 검증된 키뿐이고 조각은 위 상수에서만 고른다 — 사용자 입력은 바인딩으로만 */
	private static void appendDetailConditions(StringBuilder jpql, Map<String, Object> params, ListingSearchCondition c) {
		if (c.category() != null) {
			// 상품마스터의 대·중·소 조각과 하나씩 비교 — 'P01' 은 그 대분류 전부, 'P01-Q01' 은 그 중분류 전부 (2026-10-27 설계 PR 2).
			// 조각 수는 요청 검증(최대 3)이 막는다
			String[] parts = c.category().split("-");
			String[] columns = { "p.majorCategory", "p.middleCategory", "p.minorCategory" };
			for (int i = 0; i < parts.length; i++) {
				jpql.append(" and ").append(columns[i]).append(" = :cat").append(i);
				params.put("cat" + i, parts[i]);
			}
		}
		if (c.state() != null) {
			jpql.append(" and l.prodState in :states");
			params.put("states", STATE_FILTERS.get(c.state()));
		}
		if (c.madeFrom() != null) {
			// 저장값 yyyyMMdd 와 yyyyMM 의 문자열 비교 = 연월 이후 비교. null 은 비교에서 빠진다
			jpql.append(" and l.makeDate >= :madeFrom");
			params.put("madeFrom", c.madeFrom());
		}
		if (c.maxUse() != null) {
			jpql.append(" and (l.prodState in ('미개봉', '단순 개봉') or (l.prodState = '중고' and l.usePeriod <= :maxUse))");
			params.put("maxUse", c.maxUse());
		}
		if (c.brand() != null) {
			jpql.append(" and lower(p.prodBrand) like lower(:brand) escape '\\'");
			params.put("brand", "%" + escapeLike(c.brand()) + "%");
		}
		// 0 은 "상관없음" — 보증 없는(null) 매물도 남긴다
		if (c.minWarranty() != null && c.minWarranty() > 0) {
			jpql.append(" and l.warrantyPeriod >= :minWarranty");
			params.put("minWarranty", c.minWarranty());
		}
		if (c.coverage() != null) {
			jpql.append(" and l.warrantyCoverage = :coverage");
			params.put("coverage", "replace".equals(c.coverage()) ? "대체" : "환불");
		}
		for (String item : c.hasItems().stream().sorted().toList()) {
			jpql.append(" and ").append(HAS_COLUMNS.get(item));
		}
		if (c.maxMinOrder() != null) {
			jpql.append(" and l.minOrderQuantity <= :maxMinOrder");
			params.put("maxMinOrder", c.maxMinOrder());
		}
	}

	/**
	 * candidates 상품 중 검색어 q 가 field 범위(all·name·brand)에 맞는 상품ID (거래 검색 — 거래 줄은 prod_id 만 갖고 있다).
	 * 맞추는 규칙은 매물 검색과 같다 (appendWords). 후보 안에서만 찾으므로 상한이 없다
	 */
	public List<String> findProductIds(String field, String q, Collection<String> candidates) {
		if (candidates.isEmpty()) {
			return List.of();
		}
		Map<String, Object> params = new HashMap<>();
		StringBuilder jpql = new StringBuilder("select p.prodId from Product p where p.prodId in :candidates");
		params.put("candidates", candidates);
		appendWords(jpql, params, field, q);
		TypedQuery<String> query = em.createQuery(jpql.toString(), String.class);
		params.forEach(query::setParameter);
		return query.getResultList();
	}

	/** p(Product)의 field 범위에 q 의 낱말이 전부 들어 있어야 맞는다 */
	private static void appendWords(StringBuilder jpql, Map<String, Object> params, String field, String q) {
		String scope = switch (field == null ? "all" : field) {
			case "name" -> "concat(p.prodName, ' ', coalesce(p.prodNo, ''))";
			case "brand" -> "p.prodBrand";
			default -> "concat(p.prodName, ' ', coalesce(p.prodNo, ''), ' ', p.prodBrand)";
		};
		// 공백으로 나눈 낱말이 전부 들어 있어야 매칭 (프론트 10-01 규칙과 같음: "DDR4 ECC 32GB" ↔ "DDR4 32GB ECC RDIMM")
		// (?U): 한글 IME 의 전각 공백(U+3000)·NBSP 도 나눈다 (JS /\s+/ 와 같게)
		List<String> words = q == null ? List.of()
				: List.of(q.split("(?U)\\s+")).stream().filter(w -> !w.isEmpty()).toList();
		for (int i = 0; i < words.size(); i++) {
			// 소문자 변환은 양쪽 다 DB lower() 로 — Java 와 PostgreSQL 은 İ·Σ 같은 글자를 다르게 바꿔 매칭이 어긋난다
			jpql.append(" and lower(").append(scope).append(") like lower(:w").append(i).append(") escape '\\'");
			params.put("w" + i, "%" + escapeLike(words.get(i)) + "%");
		}
	}

	/** 사용자가 친 % _ \ 를 와일드카드가 아니라 글자로 */
	private static String escapeLike(String word) {
		return word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
