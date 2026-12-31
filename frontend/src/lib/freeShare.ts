/** 무료나눔 = 단가 0원 (이슈 44). 매물은 등록단가, 거래는 요청 때 저장한 주문 단가로 본다 */
export function isFreeShare(price: number | null | undefined): boolean {
  return price === 0;
}
