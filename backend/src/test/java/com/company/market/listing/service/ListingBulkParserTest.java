package com.company.market.listing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import com.company.market.common.exception.ValidationException;
import com.company.market.listing.dto.BulkRowDto;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 엑셀 다량 등록 양식·파서 (계획 2026-11-05-bulk-listing-excel.md 작업 1) */
class ListingBulkParserTest {

	private final ListingBulkParser parser = new ListingBulkParser();

	/** 양식과 같은 헤더 + 주어진 데이터 줄. 줄은 헤더 순서대로 칸 값(문자열 또는 숫자)을 넣는다 */
	private static byte[] workbook(List<String> headers, List<Object[]> rows) throws IOException {
		try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Sheet sheet = wb.createSheet("양식");
			Row h = sheet.createRow(0);
			for (int c = 0; c < headers.size(); c++) {
				h.createCell(c).setCellValue(headers.get(c));
			}
			for (int r = 0; r < rows.size(); r++) {
				Row row = sheet.createRow(r + 1);
				Object[] values = rows.get(r);
				for (int c = 0; c < values.length; c++) {
					if (values[c] instanceof Number n) {
						row.createCell(c).setCellValue(n.doubleValue());
					}
					else if (values[c] instanceof LocalDate d) {
						CreationHelper helper = wb.getCreationHelper();
						CellStyle style = wb.createCellStyle();
						style.setDataFormat(helper.createDataFormat().getFormat("yyyy-mm-dd"));
						Cell cell = row.createCell(c);
						cell.setCellValue(d);
						cell.setCellStyle(style);
					}
					else if (values[c] != null) {
						row.createCell(c).setCellValue(values[c].toString());
					}
				}
			}
			wb.write(out);
			return out.toByteArray();
		}
	}

	private static Object[] line(Object name, Object price, Object date) {
		return new Object[] { name, "Cisco", null, null, "E01-F01-G001", null, "미개봉", price, 3, null, null, date, "메모", null, null };
	}

	private List<BulkRowDto> parse(byte[] bytes) {
		return parser.parse(new ByteArrayInputStream(bytes));
	}

	@Test
	@DisplayName("파서는 양식 헤더대로 읽는다")
	void readsByHeader() throws IOException {
		List<BulkRowDto> rows = parse(workbook(ListingBulkParser.HEADER_LABELS, List.<Object[]>of(line("스위치 C9300", 500000, "2026-12-01"))));

		assertThat(rows).hasSize(1);
		BulkRowDto r = rows.get(0);
		assertThat(r.rowNo()).isEqualTo(2);
		assertThat(r.prodName()).isEqualTo("스위치 C9300");
		assertThat(r.prodBrand()).isEqualTo("Cisco");
		assertThat(r.categoryCode()).isEqualTo("E01-F01-G001");
		assertThat(r.prodState()).isEqualTo("미개봉");
		assertThat(r.salesQuantity()).isEqualTo("3");
		assertThat(r.deliveryDate()).isEqualTo("2026-12-01");
		assertThat(r.description()).isEqualTo("메모");
		assertThat(r.prodClassNo()).isNull();
	}

	@Test
	@DisplayName("날짜 셀은 YYYY-MM-DD 문자열이 된다")
	void dateCell() throws IOException {
		List<BulkRowDto> rows = parse(workbook(ListingBulkParser.HEADER_LABELS, List.<Object[]>of(line("A", 1, LocalDate.of(2026, 12, 5)))));

		assertThat(rows.get(0).deliveryDate()).isEqualTo("2026-12-05");
	}

	@Test
	@DisplayName("제조년월일 칸의 날짜 셀은 yyyy-MM-dd 로 읽고, 옛 헤더 \"제조년월\" 도 같은 칸으로 읽는다")
	void makeDateCellAndOldHeader() throws IOException {
		Object[] row = line("A", 1, "2026-12-01");
		row[13] = LocalDate.of(2024, 3, 15);

		assertThat(parse(workbook(ListingBulkParser.HEADER_LABELS, List.<Object[]>of(row))).get(0).makeDate()).isEqualTo("2024-03-15");

		List<String> oldHeader = new java.util.ArrayList<>(ListingBulkParser.HEADER_LABELS);
		oldHeader.set(13, "제조년월");
		row[13] = "202403";
		assertThat(parse(workbook(oldHeader, List.<Object[]>of(row))).get(0).makeDate()).isEqualTo("202403");

		// 옛 헤더 칸의 날짜 셀은 일을 믿을 수 없다 (연월만 넣은 칸을 Excel 이 1일로 바꾼다)
		row[13] = LocalDate.of(2024, 3, 1);
		assertThat(parse(workbook(oldHeader, List.<Object[]>of(row))).get(0).makeDate()).isEqualTo("202403");
	}

	@Test
	@DisplayName("표시 형식에 일이 없는 날짜 셀은 yyyyMM 으로 읽어 넣지 않은 01 일이 저장되지 않는다")
	void monthOnlyDateCell() throws IOException {
		Object[] row = line("A", 1, "2026-12-01");
		row[13] = LocalDate.of(2024, 3, 1);
		byte[] file = workbook(ListingBulkParser.HEADER_LABELS, List.<Object[]>of(row));
		try (XSSFWorkbook wb = new XSSFWorkbook(new java.io.ByteArrayInputStream(file));
				ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Cell cell = wb.getSheetAt(0).getRow(1).getCell(13);
			CellStyle monthOnly = wb.createCellStyle();
			monthOnly.setDataFormat(wb.createDataFormat().getFormat("mmm-yy"));
			cell.setCellStyle(monthOnly);
			wb.write(out);
			assertThat(parse(out.toByteArray()).get(0).makeDate()).isEqualTo("202403");
		}
	}

	@Test
	@DisplayName("숫자 셀 1000.0 은 \"1000\" 이 된다")
	void numberCell() throws IOException {
		List<BulkRowDto> rows = parse(workbook(ListingBulkParser.HEADER_LABELS, List.<Object[]>of(line("A", 1000.0, "2026-12-01"))));

		assertThat(rows.get(0).salesUnitPrice()).isEqualTo("1000");
	}

	@Test
	@DisplayName("완전히 빈 줄은 건너뛰고 rowNo 는 엑셀 행 번호다")
	void skipsBlankRows() throws IOException {
		List<BulkRowDto> rows = parse(workbook(ListingBulkParser.HEADER_LABELS,
				List.of(line("A", 1, "2026-12-01"), new Object[] {}, line("B", 2, "2026-12-01"))));

		assertThat(rows).extracting(BulkRowDto::rowNo).containsExactly(2, 4);
	}

	@Test
	@DisplayName("헤더 순서가 바뀌어도 이름으로 읽는다")
	void reorderedHeaders() throws IOException {
		List<String> reversed = new java.util.ArrayList<>(ListingBulkParser.HEADER_LABELS);
		java.util.Collections.reverse(reversed);
		Object[] row = line("A", 1, "2026-12-01");
		Object[] reversedRow = new Object[row.length];
		for (int i = 0; i < row.length; i++) {
			reversedRow[row.length - 1 - i] = row[i];
		}

		List<BulkRowDto> rows = parse(workbook(reversed, List.<Object[]>of(reversedRow)));

		assertThat(rows.get(0).prodName()).isEqualTo("A");
		assertThat(rows.get(0).deliveryDate()).isEqualTo("2026-12-01");
	}

	@Test
	@DisplayName("헤더가 빠졌으면 ValidationException(file)")
	void missingHeader() throws IOException {
		List<String> headers = ListingBulkParser.HEADER_LABELS.subList(1, ListingBulkParser.HEADER_LABELS.size());

		assertThatThrownBy(() -> parse(workbook(headers, List.of())))
			.isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.getFields()).containsKey("file"));
	}

	@Test
	@DisplayName("데이터 201줄이면 거절한다")
	void tooManyRows() throws IOException {
		List<Object[]> rows = new java.util.ArrayList<>();
		for (int i = 0; i < 201; i++) {
			rows.add(line("상품" + i, 1, "2026-12-01"));
		}

		assertThatThrownBy(() -> parse(workbook(ListingBulkParser.HEADER_LABELS, rows)))
			.isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.getFields()).containsKey("file"));
	}

	@Test
	@DisplayName("엑셀이 아닌 파일은 ValidationException(file)")
	void notExcel() {
		assertThatThrownBy(() -> parse("not excel".getBytes()))
			.isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.getFields()).containsKey("file"));
	}

	@Test
	@DisplayName("새 양식(사용자가 아는 칸만)은 상품ID·분류번호·카테고리 코드 칸 없이도 읽는다")
	void readsNewTemplateWithoutHiddenColumns() throws IOException {
		assertThat(ListingBulkParser.TEMPLATE_LABELS).doesNotContain("상품ID", "분류번호", "카테고리 코드");
		Object[] row = { "스위치 C9300", "Cisco", "C9300-24T", "미개봉", 500000, 3, "2026-12-01", 2, 1, "메모" };

		List<BulkRowDto> rows = parse(workbook(ListingBulkParser.TEMPLATE_LABELS, List.<Object[]>of(row)));

		BulkRowDto r = rows.get(0);
		assertThat(r.prodName()).isEqualTo("스위치 C9300");
		assertThat(r.prodBrand()).isEqualTo("Cisco");
		assertThat(r.prodNo()).isEqualTo("C9300-24T");
		assertThat(r.prodState()).isEqualTo("미개봉");
		assertThat(r.salesUnitPrice()).isEqualTo("500000");
		assertThat(r.salesQuantity()).isEqualTo("3");
		assertThat(r.deliveryDate()).isEqualTo("2026-12-01");
		assertThat(r.minOrderQuantity()).isEqualTo("2");
		assertThat(r.orderUnit()).isEqualTo("1");
		assertThat(r.description()).isEqualTo("메모");
		assertThat(r.prodId()).isNull();
		assertThat(r.prodClassNo()).isNull();
		assertThat(r.categoryCode()).isNull();
	}

	@Test
	@DisplayName("필수(*) 6칸만 있는 양식도 읽는다. 선택 칸 헤더가 없어도 거절하지 않는다")
	void readsOnlyRequiredColumns() throws IOException {
		List<String> required = List.of("상품명*", "제조사*", "상품상태*", "단가*", "수량*", "제공가능일*");
		Object[] row = { "스위치", "Cisco", "미개봉", 1000, 2, "2026-12-01" };

		List<BulkRowDto> rows = parse(workbook(required, List.<Object[]>of(row)));

		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).prodNo()).isNull();
		assertThat(rows.get(0).description()).isNull();
	}

	@Test
	@DisplayName("필수 칸 헤더(제공가능일)가 없으면 ValidationException(file)")
	void missingRequiredHeader() throws IOException {
		List<String> headers = List.of("상품명*", "제조사*", "상품상태*", "단가*", "수량*");

		assertThatThrownBy(() -> parse(workbook(headers, List.of())))
			.isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.getFields().get("file")).contains("제공가능일"));
	}

	@Test
	@DisplayName("양식 build() 결과는 파서가 읽을 수 있고 데이터 줄은 비어 있다 (예시 줄을 두면 지우지 않은 채 올라온다)")
	void templateRoundTrip() {
		assertThat(parse(ListingBulkTemplate.build())).isEmpty();
	}

}
