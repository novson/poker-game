import { describe, expect, it } from 'vitest'
import { roomLayout, fitTableScene, stageHeight } from './roomLayout'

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
})

it.each([[320,238,true],[390,480,true],[414,546,true],[518,330,false],[844,216,false],[1280,650,false]])(
  'fits the entire scene beside or above the action controls at %i x %i', (width,height,compact) => {
    const { layout, zoom } = fitTableScene(width,height,compact)
    expect(zoom).toBeGreaterThan(0)
    expect(zoom).toBeLessThanOrEqual(1)
    expect(layout.sceneHeight * zoom).toBeLessThanOrEqual(height + 1)
    expect(layout.sceneWidth * zoom).toBeLessThanOrEqual(width + 1)
    if (!compact) expect(layout.tableWidth).toBeGreaterThanOrEqual(600)
  }
)

it('reserves the same portrait table area for waiting, betting, odds and settlement', () => {
  for (const width of [360, 390, 412, 768]) {
    const sizes = [70, 94, 126, 163.5, 166].map(footer => stageHeight(784 - footer, footer, width))
    expect(new Set(sizes).size).toBe(1)
    expect(sizes[0]).toBeGreaterThan(600)
    expect(stageHeight(580, 204, width, 32)).toBeLessThanOrEqual(580)
  }
})

it('yields to a tall editor and does not reserve space for a side panel', () => {
  expect(stageHeight(410, 260, 390)).toBe(410)
  expect(stageHeight(330, 0, 844)).toBe(330)
  expect(stageHeight(78, 70, 320)).toBeGreaterThan(0)
  expect(stageHeight(642, 96, 1366)).toBe(stageHeight(638, 100, 1366))
})
