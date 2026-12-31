import sampleUrl from '../assets/table-foley.mp3'

// One mono sprite of original close-up foley, with silence between cuts.
// Offsets, lengths (seconds) and relative gain. Leave room for decoder padding.
const cuts = {
  deal: [.05,.15,.42], flip: [.27,.156,.84], spread: [.50,.36,.94],
  brush: [.94,.314,.82], land: [1.35,.17,.96], chip: [1.60,.126,.74],
  stack: [1.80,.225,.83], collect: [2.10,.317,.68], pay: [2.50,.416,.76]
}

export function dealTimes(seats) {
  const times = []
  // Two passes at 42 ms per card. Group neighbouring cards on larger tables.
  for (let round = 0; round < 2; round++) {
    for (let i = 0; i < seats; i += Math.max(2, Math.ceil(seats/3))) times.push((round*seats+i)*42)
  }
  return times
}

export function stereoPosition(x, rect) {
  if (!rect.width) return 0
  return Math.max(-.4, Math.min(.4, .8*((x - rect.left)/rect.width - .5)))
}

// A pair of short, damped impacts under the river close-up. Keep them in
// one buffer so cancelling the first beat always cancels the second too.
function heartbeat(ctx) {
  const rate = ctx.sampleRate
  const buffer = ctx.createBuffer(1, Math.ceil(rate * .4), rate)
  const data = buffer.getChannelData(0)
  for (let i = 0; i < data.length; i++) {
    const time = i / rate
    const echo = time >= .22
    const t = echo ? time-.22 : time
    const decay = Math.min(1,t/.008) * Math.exp(-32*t)
    const phase = 2*Math.PI * ((echo ? 73 : 60)*t + 1.4*(1-Math.exp(-46*t)))
    data[i] = (echo ? .62 : 1) * decay * (.79*Math.sin(phase)+.21*Math.sin(phase*2))
  }
  return buffer
}

export function createTableFoley(environment) {
  let loading, buffer, pulse, ctx, output, volume = 32, variation = 0, closed = false
  const active = new Set()
  function stop() {
    for (const source of active) source.stop()
    active.clear()
  }
  function setVolume(value) {
    volume = value
    if (!volume) stop()
    if (output) output.gain.value = volume * .006
  }
  function prepare(context) {
    if (closed || !volume || !context?.decodeAudioData || !environment.fetch) return
    if (loading) return loading
    loading = (async () => {
      try {
        const response = await environment.fetch(sampleUrl)
        if (!response.ok || closed) return
        const data = await context.decodeAudioData(await response.arrayBuffer())
        if (closed) return
        ctx = context
        output = ctx.createGain()
        output.connect(ctx.destination)
        setVolume(volume)
        buffer = data
      } catch {
        // Optional, loaded at most once per room. Never replay a missed action.
      }
    })()
    return loading
  }
  function play(name, delay = 0, pan = 0) {
    if (!buffer || !volume || ctx.state !== 'running') return
    const beat = name === 'pulse'
    if (beat ? !ctx.createBuffer : !cuts[name]) return
    if (beat) pulse ??= heartbeat(ctx)
    const [offset,length,level] = beat ? [0,.4,.7] : cuts[name]
    const source = ctx.createBufferSource()
    source.buffer = beat ? pulse : buffer
    // Tiny deterministic pitch differences keep repeated chip hits distinct.
    if (!beat) source.playbackRate.value = [1,.974,1.021,.991][variation++ % 4]
    const gain = ctx.createGain()
    gain.gain.value = level
    source.connect(gain)
    if (pan && ctx.createStereoPanner) {
      const panner = ctx.createStereoPanner()
      panner.pan.value = pan
      gain.connect(panner)
      panner.connect(output)
    } else gain.connect(output)
    source.onended = () => active.delete(source)
    source.start(ctx.currentTime + delay/1000, Math.max(0,offset - .006), length + .04)
    active.add(source)
  }
  function destroy() {
    closed = true
    stop()
    output?.disconnect?.()
    output = buffer = pulse = ctx = null
  }
  return { prepare, play, stop, setVolume, destroy }
}
