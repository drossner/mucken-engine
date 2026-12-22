import type { ContractDto } from '~/composables/useGameSocket'

export const bidOptions = [
  { id: 'MUCK', label: 'Muck', points: 2, description: 'Ober, Unter und Herz sind Trumpf.' },
  { id: 'WENZ', label: 'Wenz!', points: 3, description: 'Nur die vier Unter sind Trumpf.' },
  { id: 'SCHNEIDER_MUCK', label: 'Schneider Muck', points: 4, description: 'Die Gegner dürfen höchstens 30 Punkte bekommen.' },
  { id: 'SCHNEIDER_WENZ', label: 'Schneider Wenz', points: 5, description: 'Wenz mit höchstens 30 Punkten für die Gegner.' },
  { id: 'SCHWARZ_MUCK', label: 'Schwarz Muck', points: 7, description: 'Die Gegner dürfen keinen einzigen Stich machen.' },
  { id: 'SCHWARZ_WENZ', label: 'Schwarz Wenz', points: 8, description: 'Wenz, bei dem dein Team alle sechs Stiche gewinnen muss.' }
] as const

export function bidLabel(bid: string): string {
  if (bid === 'PASS') return 'Weiter'
  if (bid === 'PFLICHT_MUCK') return 'Pflichtmuck'
  return bidOptions.find(option => option.id === bid)?.label || bid
}

export function contractTarget(contract: ContractDto): string {
  if (contract.requirement === 'PFLICHT') return 'Mehr als 60 Punkte gewinnt. Bei 60:60 gibt es keinen Matchpunkt.'
  if (contract.requirement === 'SCHNEIDER') return `Team ${contract.targetTeam} muss die Gegner bei höchstens 30 Punkten halten — auch nach Kontra/Re.`
  if (contract.requirement === 'SCHWARZ') return `Team ${contract.targetTeam} muss alle sechs Stiche gewinnen — auch nach Kontra/Re.`
  return `Team ${contract.targetTeam} braucht mindestens 61 Punkte. Bei 60:60 verliert dieses Team.`
}
