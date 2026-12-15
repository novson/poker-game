import { describe, expect, it } from 'vitest'
import { roomLayout } from './roomLayout'

// 移动端座位是绝对定位在牌桌外侧的：seat-1/2 是 left:-16px、seat-4/5 是 right:-16px，
// 座位自身宽 84px，也就是往牌桌外探出 16px。场景宽度必须容得下这部分，
// 否则右侧座位会被 .table-stage 的 overflow:hidden 裁掉。
const SEAT_OVERHANG = 16

describe('room layout', () => {
  it('fits a six-seat scene between the header and action controls on small phones', () => {
    const layout = roomLayout(375, 435, true)
    expect(layout.sceneWidth).toBeLessThanOrEqual(375)
    expect(layout.sceneHeight).toBeLessThanOrEqual(435)
    expect(layout.tableHeight + 120).toBe(layout.sceneHeight)
    expect(layout.tableHeight).toBeGreaterThanOrEqual(260)
  })
  it('keeps seats readable and provides a scrollable scene when a keyboard leaves little height', () => {
    const layout = roomLayout(320, 180, true)
    expect(layout.sceneHeight).toBeGreaterThan(180)
    expect(layout.tableHeight).toBe(260)
    expect(layout.sceneWidth).toBeLessThanOrEqual(320)
  })
  it('fits a wide table in a short desktop window', () => {
    const layout = roomLayout(1280, 490, false)
    expect(layout.sceneHeight).toBeLessThanOrEqual(490)
    expect(layout.sceneWidth).toBeLessThanOrEqual(1280)
  })
  it('leaves room for the seats that stick out beside the table on phones', () => {
    for (const width of [320, 360, 390, 414]) {
      const layout = roomLayout(width, 700, true)
      // 场景左右各留出的空间要大于座位探出量，右侧座位才不会被屏幕右缘切掉
      const sideRoom = (layout.sceneWidth - layout.tableWidth) / 2
      expect(sideRoom).toBeGreaterThanOrEqual(SEAT_OVERHANG)
      expect(layout.sceneWidth).toBeLessThanOrEqual(width)
    }
  })
})
