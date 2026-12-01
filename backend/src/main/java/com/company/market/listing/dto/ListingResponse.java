package com.company.market.listing.dto;

import java.util.List;

public record ListingResponse(
		String userId,
		String regDate,
		String prodId,
		String prodName,
		String prodBrand,
		String prodNo,
		String prodSpecInfo,
		String prodClassNo,
		Integer prodUsefulLife,
		String warrantyMethod,
		String alterProdName,
		String tradeType,
		String prodState,
		String makeDate,
		Integer usePeriod,
		Integer salesUnitPrice,
		Integer salesQuantity,
		Integer minOrderQuantity,
		Integer orderUnit,
		String deliveryDate,
		Integer stockQuantity,
		String description,
		String listingDataSheet,
		List<String> photos,
		Integer warrantyPeriod,
		String warrantyCoverage,
		String replaceProd,
		String testReport,
		String certificateOfAuthen,
		String dtUpdate,
		String dtExpire,
		String category,
		/** "대 > 중 > 소" 이름. 목록에 없는 코드면 null */
		String categoryPath,
		String tradeStatus,
		String warrantyUntil) {
}
