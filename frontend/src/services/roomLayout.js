export function roomLayout(width, height, compact) {
  const sideSpace = compact ? 76 : 160
  const verticalSpace = compact ? 120 : 130
  const availableHeight = Math.max(260, height - verticalSpace)
  const tableWidth = Math.max(0, Math.min(compact ? 300 : 850, width - sideSpace,
    compact ? Infinity : availableHeight * 1.78))
  const tableHeight = compact ? Math.min(tableWidth / 0.7, availableHeight) : tableWidth / 1.78
  return { tableWidth, tableHeight, sceneWidth: tableWidth + sideSpace, sceneHeight: tableHeight + verticalSpace }
}

// Give cards and seats their own space before scaling the scene to the stage.
// With a soft keyboard, keep a scrollable minimum instead of shrinking to zero.
export function fitTableScene(width, height, compact) {
  const layout = roomLayout(Math.max(width, compact ? 320 : 800),
    Math.max(height, compact ? 380 : 490), compact)
  const fit = Math.min(1, width / layout.sceneWidth, height / layout.sceneHeight)
  return { layout, zoom: Math.max(compact ? .55 : .4, fit) }
}

// Anchor the felt to the space above a normal turn bar, including the safe area.
// A taller raise editor, keyboard or settlement may still shrink the scene.
export function stageHeight(available, footer, viewportWidth, safeBottom = 0) {
  if (footer < 1) return available
  const reserve = (viewportWidth <= 1000 ? 168 : 104) + safeBottom
  return Math.min(available, Math.max(220, available + footer - reserve))
}
