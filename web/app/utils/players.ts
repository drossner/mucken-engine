const aiNames = ['Wolfgang', 'Magic Mike', 'Saach Kadder', 'Berry'] as const

/** Fixed seat identities, independent of AI strength or the viewer's own seat. */
export function aiName(index: number): string {
  return aiNames[index] ?? 'KI'
}
