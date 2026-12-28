// chips remains the friend balance for existing clients; AI cash and race fees share aiChips.
export function walletBalance(profile, ai, initial) {
  return profile ? (ai ? (profile.aiChips ?? 0) : (profile.chips ?? initial)) : initial
}

// Mirrors the server's fixed entry price and prize schedule for the race preview.
export function prizeBands(fee, entrants) {
  if (fee <= 0) return []
  const band = (first, last, reward) => ({ first, last, reward })
  if (entrants === 900) return [
    band(1, 1, fee * 50), band(2, 2, fee * 30), band(3, 3, fee * 20),
    band(4, 9, fee * 10), band(10, 45, fee * 4), band(46, 135, fee + Math.floor(fee / 2))
  ]
  const pool = fee * entrants
  if (entrants <= 2) return [band(1, 1, pool)]
  if (entrants <= 5) {
    const first = Math.floor(pool * 65 / 100)
    return [band(1, 1, first), band(2, 2, pool - first)]
  }
  const first = Math.floor(pool * 50 / 100), second = Math.floor(pool * 30 / 100)
  return [band(1, 1, first), band(2, 2, second), band(3, 3, pool - first - second)]
}
