import { expect, it, vi } from 'vitest'
import { createTableFoley, dealTimes, stereoPosition } from './tableFoley'

function setup() {
  const decoded = { duration:3 }
  const sources = []
  const context = {
    state:'running', currentTime:1, destination:{},
    decodeAudioData:vi.fn(async () => decoded),
    createGain:() => ({ gain:{ value:1 }, connect() {} }),
    createStereoPanner:() => ({ pan:{ value:0 }, connect() {} }),
    createBufferSource() {
      const node = { playbackRate:{ value:1 }, connect() {}, start:vi.fn(), stop:vi.fn() }
      sources.push(node)
      return node
    }
  }
  const fetch = vi.fn(async () => ({ ok:true, arrayBuffer:async () => new ArrayBuffer(1) }))
  return { foley:createTableFoley({fetch}), context, sources, fetch }
}

it('keeps two deal passes audible on short tables and caps a full ring at six cues', () => {
  expect(dealTimes(0)).toEqual([])
  expect(dealTimes(2)).toEqual([0,84])
  expect(dealTimes(9)).toEqual([0,126,252,378,504,630])
  expect(stereoPosition(0,{ left:0, width:100 })).toBeCloseTo(-.4)
  expect(stereoPosition(125,{ left:0, width:100 })).toBeCloseTo(.4)
  expect(stereoPosition(50,{ left:0, width:0 })).toBe(0)
})

it('loads once on demand, drops cold sounds and schedules only the selected sample', async () => {
  const {foley,context,sources,fetch} = setup()
  expect(fetch).not.toHaveBeenCalled()
  const ready = foley.prepare(context)
  foley.play('flip')
  expect(sources).toHaveLength(0)
  await Promise.all([ready,foley.prepare(context)])
  foley.play('land',320)
  expect(fetch).toHaveBeenCalledTimes(1)
  expect(context.decodeAudioData).toHaveBeenCalledTimes(1)
  expect(sources).toHaveLength(1)
  const [at,start,length] = sources[0].start.mock.calls[0]
  expect(at).toBeCloseTo(1.32)
  expect(start).toBeCloseTo(1.35,1)
  expect(length).toBeLessThan(.24)
  foley.stop()
  expect(sources[0].stop).toHaveBeenCalled()
})

it('interrupts queued sounds on mute and does not replay a suspended or closed table', async () => {
  const {foley,context,sources} = setup()
  await foley.prepare(context)
  foley.play('pay',710)
  foley.setVolume(0)
  expect(sources[0].stop).toHaveBeenCalled()
  foley.play('pay')
  foley.setVolume(40)
  context.state = 'suspended'
  foley.play('chip')
  context.state = 'running'
  foley.destroy()
  foley.play('deal')
  expect(sources).toHaveLength(1)
})

it('leaves a failed download or unsupported audio context silent', async () => {
  const {foley,fetch,context,sources} = setup()
  fetch.mockRejectedValueOnce(new Error('offline'))
  await foley.prepare(context)
  await foley.prepare(context)
  foley.play('spread')
  expect(fetch).toHaveBeenCalledTimes(1)
  expect(sources).toHaveLength(0)
})

it('schedules one non-looping double pulse through the same gain and cancels it on skip', async () => {
  const { foley, context, sources } = setup()
  const samples = new Float32Array(48000*.4)
  context.sampleRate = 48000
  context.createBuffer = vi.fn(()=>({getChannelData:()=>samples}))
  await foley.prepare(context)
  foley.play('pulse',530)
  expect(sources).toHaveLength(1)
  expect(sources[0].start.mock.calls[0][0]).toBeCloseTo(1.53)
  expect(Math.max(...samples.slice(0,4800))).toBeGreaterThan(.3)
  expect(Math.max(...samples.slice(9400,9500))).toBeLessThan(.01)
  expect(Math.max(...samples.slice(10560,14500))).toBeGreaterThan(.2)
  foley.stop()
  expect(sources[0].stop).toHaveBeenCalledOnce()
  foley.play('pulse')
  expect(context.createBuffer).toHaveBeenCalledOnce()
})
