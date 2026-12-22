export interface PublicBid { playerIndex: number; declaredType: string; round?: number }

/** The next seat in this auction, not the next card player or the last trick winner. */
export function nextBidder(history: readonly PublicBid[], active: number | null, forehand: number | null, round: number): number | null {
  if (active === null || forehand === null) return null
  const next = (active + 1) % 4
  if (next !== forehand) return next
  // On the dealer's turn a further round is guaranteed only after a public overcall.
  let announced = false
  let overcalled = false
  for (const call of history) {
    if (call.declaredType === 'PASS') continue
    if (announced && (call.round ?? 1) === round) overcalled = true
    announced = true
  }
  return overcalled ? forehand : null
}
