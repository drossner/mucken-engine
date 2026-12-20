import type { CardDto } from '~/composables/useGameSocket'

const suits: Record<string, string> = { EICHEL: 'Eichel', GRUEN: 'Grün', HERZ: 'Herz', SCHELLEN: 'Schellen' }
const values: Record<string, string> = { NEUN: 'Neun', ZEHN: 'Zehn', UNTER: 'Unter', OBER: 'Ober', KOENIG: 'König', ASS: 'Ass' }

export function cardLabel(card: CardDto): string {
  return `${suits[card.color] || card.color} ${values[card.value] || card.value}`
}

export function isTrump(card: CardDto, gameType: string): boolean {
  return card.value === 'UNTER' || (gameType !== 'WENZ' && (card.value === 'OBER' || card.color === 'HERZ'))
}

export function cardPoints(card: CardDto): number {
  return ({ NEUN: 0, ZEHN: 10, UNTER: 2, OBER: 3, KOENIG: 4, ASS: 11 } as Record<string, number>)[card.value] ?? 0
}

export function playGuidance(hand: readonly CardDto[], lead: CardDto | undefined, gameType: string): { title: string; message: string } {
  if (!lead) return { title: 'Du spielst aus', message: 'Wähle deine erste Karte. Du gibst die Farbe vor.' }
  const trumpLead = isTrump(lead, gameType)
  const canFollow = hand.some(card => trumpLead
    ? isTrump(card, gameType)
    : card.color === lead.color && !isTrump(card, gameType))
  if (!canFollow) return { title: 'Freie Kartenwahl', message: 'Du kannst nicht bedienen und darfst jede Karte spielen.' }
  return {
    title: trumpLead ? 'Trumpf bedienen' : `${suits[lead.color] || lead.color} bedienen`,
    message: trumpLead ? 'Spiele einen Trumpf. Du musst nicht überstechen.' : 'Spiele eine Nicht-Trumpfkarte dieser Farbe. Gold markiert deine Möglichkeiten.'
  }
}

export function moveExplanation(card: CardDto, playable: boolean, myTurn: boolean, lead: CardDto | undefined, gameType: string): string {
  if (!myTurn) return 'Warte, bis du dran bist.'
  if (playable) return lead ? 'Diese Karte darfst du spielen.' : 'Du spielst aus und darfst jede Karte wählen.'
  return lead && isTrump(lead, gameType)
    ? 'Trumpf wurde angespielt. Du hast Trumpf und musst bedienen.'
    : `Du hast eine Nicht-Trumpfkarte in ${lead ? suits[lead.color] || lead.color : 'der angespielten Farbe'} und musst diese Farbe bedienen.`
}
