package com.company.market.listing.service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.company.market.common.exception.ValidationException;
import com.company.market.listing.dto.BulkFile;
import com.company.market.listing.dto.BulkRowDto;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/** 다량 등록 엑셀(첫 시트)을 줄로 읽는다. 칸 순서는 HEADER_LABELS 가 단일 원본 — 헤더 이름으로 찾으므로 열 순서가 바뀌어도 읽는다 */
@Component
public class ListingBulkParser {

	/** 한 번에 받는 데이터 줄 수 (계획 2026-11-05) */
	public static final int MAX_ROWS = 200;

	/** 엑셀 파일 크기 (security.md 10MB). multipart 바깥 상한이 ZIP 때문에 50MB 가 되어 엑셀은 서비스가 직접 막는다 */
	public static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

	/**
	 * 헤더가 꼭 있어야 하는 칸 = 서버가 실제로 필수로 검사하는 칸(* 표시와 같다). 나머지 칸은 헤더가 없으면 빈 칸으로 읽는다 —
	 * 상품ID·분류번호·카테고리 코드는 사용자가 알 수 없는 값이라 새 양식에서 빼면서도(계획 2026-11-24) 옛 양식을 계속 읽기 위해
	 */
	private static final List<String> REQUIRED_LABELS = List.of("상품명", "제조사", "상품상태", "단가", "수량", "제공가능일");

	/** 양식(템플릿)이 내려주는 칸과 순서 — 판매자가 아는 값만. 필수(*)를 앞쪽에 두고 선택 칸은 뒤에. 첨부 칸은 FILE_LABELS */
	public static final List<String> TEMPLATE_LABELS = List.of("상품명*", "제조사*", "상품번호", "상품상태*", "단가*", "수량*", "제공가능일*",
			"최소주문수량", "주문단위", "설명", "사진1", "사진2", "사진3", "사진4", "데이터시트", "제조년월일", "사용기간");

	/** 읽을 수 있는 칸 전부 (옛 양식 포함). BulkRowDto 칸 순서와 같다. * 는 필수 표시 — 읽을 땐 * 와 공백을 뗀다 */
	public static final List<String> HEADER_LABELS = List.of("상품명*", "제조사*", "분류번호", "상품번호", "카테고리 코드", "상품ID",
			"상품상태*", "단가*", "수량*", "최소주문수량", "주문단위", "제공가능일*", "설명", "제조년월일", "사용기간");

	/**
	 * 선택 첨부 칸 — ZIP 안 파일 이름을 적는다 (계획 2026-11-18). BulkRowDto.FILE_FIELDS 순서와 같다.
	 * 옛 양식에는 없으므로 헤더가 없어도 거절하지 않고 빈 칸으로 읽는다
	 */
	public static final List<String> FILE_LABELS = List.of("사진1", "사진2", "사진3", "사진4", "데이터시트");

	/** HEADER_LABELS 안의 제조년월일 위치 */
	private static final int MAKE_DATE_INDEX = HEADER_LABELS.indexOf("제조년월일");

	private static boolean isDateCell(Cell cell) {
		if (cell == null) {
			return false;
		}
		CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
		return type == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell);
	}

	/** 서식에 일(d)이 있는가. [$-409] 같은 대괄호 지시자와 따옴표 글자는 뺀다 */
	private static boolean showsDay(Cell cell) {
		String format = cell.getCellStyle().getDataFormatString();
		return format.replaceAll("\\[[^\\]]*]|\"[^\"]*\"", "").toLowerCase(Locale.ROOT).contains("d");
	}

	public List<BulkRowDto> parse(InputStream in) {
		try (XSSFWorkbook wb = new XSSFWorkbook(in)) {
			if (wb.getNumberOfSheets() == 0) {
				throw fileError("시트가 없습니다.");
			}
			Sheet sheet = wb.getSheetAt(0);
			Row header = sheet.getRow(0);
			if (header == null) {
				throw fileError("1행(헤더)이 없습니다. 양식을 내려받아 사용해 주세요.");
			}
			int[] columns = columnIndexes(header);
			boolean oldMakeDateHeader = columns[MAKE_DATE_INDEX] >= 0
					&& normalize(cellText(header.getCell(columns[MAKE_DATE_INDEX]))).equals("제조년월");
			int[] fileColumns = optionalColumnIndexes(header);
			List<BulkRowDto> rows = new ArrayList<>();
			// 서식만 칠해 둔 빈 행이 수만 개 있어도 내용이 있는 줄만 센다 (getLastRowNum 으로 막으면 정상 파일이 거절된다)
			for (Row row : sheet) {
				if (row.getRowNum() == 0) {
					continue;
				}
				String[] v = new String[columns.length];
				boolean any = false;
				for (int i = 0; i < columns.length; i++) {
					v[i] = columns[i] < 0 ? null : cellText(row.getCell(columns[i]));
					// 일을 믿을 수 없는 날짜 셀(옛 헤더, 일이 안 보이는 서식)은 연월만 남겨 줄 오류가 되게 한다
					if (i == MAKE_DATE_INDEX && columns[i] >= 0 && isDateCell(row.getCell(columns[i]))
							&& (oldMakeDateHeader || !showsDay(row.getCell(columns[i])))) {
						v[i] = v[i].substring(0, 4) + v[i].substring(5, 7);
					}
					any |= v[i] != null;
				}
				BulkFile[] files = new BulkFile[fileColumns.length];
				for (int i = 0; i < fileColumns.length; i++) {
					String name = fileColumns[i] < 0 ? null : cellText(row.getCell(fileColumns[i]));
					files[i] = name == null ? null : new BulkFile(name, null, null);
					any |= name != null;
				}
				if (!any) {
					continue;
				}
				if (rows.size() == MAX_ROWS) {
					throw fileError("한 번에 " + MAX_ROWS + "줄까지 올릴 수 있어요.");
				}
				// HEADER_LABELS 순서(상품명…설명)를 DTO 순서(상품ID가 앞)로
				rows.add(new BulkRowDto(row.getRowNum() + 1, v[5], v[0], v[1], v[2], v[3], v[4], v[6], v[7], v[8], v[9], v[10], v[11], v[12],
						files[0], files[1], files[2], files[3], files[4], v[13], v[14]));
			}
			return rows;
		}
		catch (ValidationException e) {
			throw e;
		}
		catch (IOException | RuntimeException e) {
			throw fileError("엑셀(.xlsx) 파일을 읽을 수 없습니다.");
		}
	}

	/** HEADER_LABELS 각 칸이 있는 열 번호. 하나라도 없으면 양식이 아니다 */
	private static int[] columnIndexes(Row header) {
		Map<String, Integer> byName = new HashMap<>();
		for (int c = 0; c < header.getLastCellNum(); c++) {
			String text = cellText(header.getCell(c));
			if (text != null) {
				byName.putIfAbsent(normalize(text), c);
			}
		}
		int[] columns = new int[HEADER_LABELS.size()];
		for (int i = 0; i < columns.length; i++) {
			Integer c = byName.get(normalize(HEADER_LABELS.get(i)));
			// 옛 양식의 헤더. 선택 칸이라 이름이 안 맞으면 값이 말없이 버려지므로 같은 칸으로 읽는다 (일이 없는 6자리 값은 줄 오류가 된다)
			if (c == null && HEADER_LABELS.get(i).equals("제조년월일")) {
				c = byName.get("제조년월");
			}
			// 필수가 아닌 칸은 헤더가 없어도(옛·새 양식 모두) 빈 칸으로 읽는다
			if (c == null && !REQUIRED_LABELS.contains(normalize(HEADER_LABELS.get(i)))) {
				columns[i] = -1;
				continue;
			}
			if (c == null) {
				throw fileError("헤더 \"" + HEADER_LABELS.get(i).replace("*", "") + "\" 칸이 없습니다. 양식을 내려받아 사용해 주세요.");
			}
			columns[i] = c;
		}
		return columns;
	}

	/** FILE_LABELS 각 칸이 있는 열 번호. 없는 칸은 -1 (옛 양식) */
	private static int[] optionalColumnIndexes(Row header) {
		Map<String, Integer> byName = new HashMap<>();
		for (int c = 0; c < header.getLastCellNum(); c++) {
			String text = cellText(header.getCell(c));
			if (text != null) {
				byName.putIfAbsent(normalize(text), c);
			}
		}
		return FILE_LABELS.stream().mapToInt(label -> byName.getOrDefault(normalize(label), -1)).toArray();
	}

	private static String normalize(String header) {
		return header.replace("*", "").replaceAll("\\s+", "");
	}

	/** 셀을 글자로. 숫자는 지수·뒤 0 없이("1000.0" → "1000"), 날짜 서식 셀은 YYYY-MM-DD, 빈 칸은 null */
	private static String cellText(Cell cell) {
		if (cell == null) {
			return null;
		}
		CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
		String text = switch (type) {
			case STRING -> cell.getStringCellValue();
			case NUMERIC -> DateUtil.isCellDateFormatted(cell)
				? cell.getLocalDateTimeCellValue().toLocalDate().toString()
				: BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
			case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
			default -> null;
		};
		return text == null || text.isBlank() ? null : text.trim();
	}

	private static ValidationException fileError(String message) {
		return new ValidationException(Map.of("file", message));
	}

}
