// 내 정보가 바뀌었다는 신호. 저장하는 화면은 칸(iframe)일 수 있고 헤더는 최상위 창이라 BroadcastChannel (lib/cart.ts 와 같은 이유)
const CHANNEL = "market-profile";

export function notifyProfileChanged(): void {
  if (typeof BroadcastChannel === "undefined") return;
  const channel = new BroadcastChannel(CHANNEL);
  channel.postMessage("changed");
  channel.close();
}

/** 구독 — 돌려준 함수로 끊는다 */
export function onProfileChanged(listener: () => void): () => void {
  if (typeof BroadcastChannel === "undefined") return () => {};
  const channel = new BroadcastChannel(CHANNEL);
  channel.onmessage = () => listener();
  return () => channel.close();
}
