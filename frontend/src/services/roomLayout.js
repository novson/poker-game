/**
 * 牌桌场景的尺寸。
 *
 * sideSpace 是牌桌左右两侧给座位留的空间：座位是 absolute 定位在牌桌边缘外侧
 * （移动端 seat-1/2 是 left:-16px、seat-4/5 是 right:-16px，seat 自身宽 84px），
 * 也就是说座位会往牌桌外多探出 16+1px。这个值必须大于两倍探出量，
 * 否则场景宽度不够，右侧座位会被 .table-stage 的 overflow:hidden 裁掉。
 */
export function roomLayout(width, height, compact) {
  const sideSpace = compact ? 92 : 160
  const verticalSpace = compact ? 120 : 130
  const availableHeight = Math.max(260, height - verticalSpace)
  const tableWidth = Math.max(0, Math.min(compact ? 300 : 850, width - sideSpace,
    compact ? Infinity : availableHeight * 1.78))
  const tableHeight = compact ? Math.min(tableWidth / 0.7, availableHeight) : tableWidth / 1.78
  return { tableWidth, tableHeight, sceneWidth: tableWidth + sideSpace, sceneHeight: tableHeight + verticalSpace }
}
