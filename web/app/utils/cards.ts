import type { CardDto } from '~/composables/useGameSocket'

const suits: Record<string, string> = { EICHEL: 'Eichel', GRUEN: 'Grün', HERZ: 'Herz', SCHELLEN: 'Schellen' }
const values: Record<string, string> = { NEUN: 'Neun', ZEHN: 'Zehn', UNTER: 'Unter', OBER: 'Ober', KOENIG: 'König', ASS: 'Ass' }

export function cardLabel(card: CardDto): string {
  return `${suits[card.color] || card.color} ${values[card.value] || card.value}`
}

export function isTrump(card: CardDto, gameType: string): boolean {
  return card.value === 'UNTER' || (gameType !== 'WENZ' && (card.value === 'OBER' || card.color === 'HERZ'))
}

export function moveExplanation(card: CardDto, playable: boolean, myTurn: boolean, lead: CardDto | undefined, gameType: string): string {
  if (!myTurn) return 'Warte, bis du dran bist.'
  if (playable) return lead ? 'Diese Karte darfst du spielen.' : 'Du spielst aus und darfst jede Karte wählen.'
  return lead && isTrump(lead, gameType)
    ? 'Trumpf wurde angespielt. Du hast Trumpf und musst bedienen.'
    : `Du hast eine Nicht-Trumpfkarte in ${lead ? suits[lead.color] || lead.color : 'der angespielten Farbe'} und musst diese Farbe bedienen.`
}
