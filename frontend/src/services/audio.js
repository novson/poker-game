import { createTableFoley } from './tableFoley'

export const VOICE_EMOTES = Object.freeze([
  { id: 'nice-hand', icon: '👍', label: '打得不错' },
  { id: 'good-luck', icon: '🍀', label: '祝你好运' },
  { id: 'thinking', icon: '🤔', label: '让我想想' },
  { id: 'call-you', icon: '🔥', label: '跟你到底' },
  { id: 'wow', icon: '🃏', label: '好牌' },
  { id: 'cheers', icon: '🎉', label: '干得漂亮' },
  { id: 'steal', icon: '🐔', label: '你小子又偷鸡！' },
  { id: 'doubt', icon: '🧐', label: '我不信你有！' },
  { id: 'dare', icon: '😏', label: '有本事你就跟！' },
  { id: 'respect', icon: '🤝', label: '这把算你狠！' },
  { id: 'river', icon: '🙏', label: '河牌救我！' },
  { id: 'script', icon: '🎬', label: '导演，这剧本不对！' },
  { id: 'thanks', icon: '💰', label: '感谢老板送的筹码！' },
  { id: 'hurry', icon: '⏳', label: '别想了，赶紧出牌！' },
  { id: 'watch', icon: '🍉', label: '我就看看，不说话。' },
  { id: 'stay', icon: '🌙', label: '今天谁也别想走！' }
])

const MUSIC_KEY = 'poker.audio.music'
const VOLUME_KEY = 'poker.audio.volume'
const VOICE_KEY = 'poker.audio.voice'
const EFFECTS_KEY = 'poker.audio.effects'
const TABLE_KEY = 'poker.audio.table'

export function readAudioPreferences(storage = window.localStorage) {
  const storedVolume = storage.getItem(VOLUME_KEY)
  const volume = Number(storedVolume)
  return {
    musicEnabled: storage.getItem(MUSIC_KEY) === 'true',
    volume: storedVolume !== null && Number.isFinite(volume) && volume >= 0 && volume <= 100 ? volume : 32,
    voiceEnabled: storage.getItem(VOICE_KEY) !== 'false',
    effectsEnabled: storage.getItem(EFFECTS_KEY) !== 'false',
    tableEnabled: (storage.getItem(TABLE_KEY) ?? storage.getItem(EFFECTS_KEY)) !== 'false'
  }
}

export function saveAudioPreferences(preferences, storage = window.localStorage) {
  storage.setItem(MUSIC_KEY, String(Boolean(preferences.musicEnabled)))
  storage.setItem(VOLUME_KEY, String(Math.max(0, Math.min(100, Number(preferences.volume) || 0))))
  storage.setItem(VOICE_KEY, String(Boolean(preferences.voiceEnabled)))
  storage.setItem(EFFECTS_KEY, String(preferences.effectsEnabled !== false))
  storage.setItem(TABLE_KEY, String((preferences.tableEnabled ?? preferences.effectsEnabled) !== false))
}

export function emoteById(id) {
  return VOICE_EMOTES.find(emote => emote.id === id) || null
}

export function createPokerAudio(environment = globalThis) {
  const AudioContext = environment.AudioContext || environment.webkitAudioContext
  const table = createTableFoley(environment)
  let context
  let master
  let timer
  let startPromise
  let musicWanted = false
  let chordIndex = 0
  let currentVolume = 32
  const chords = [
    [130.81, 164.81, 196],
    [110, 146.83, 174.61],
    [98, 130.81, 164.81],
    [116.54, 146.83, 196]
  ]

  function ensureContext() {
    if (!AudioContext) return null
    if (!context) {
      try { context = new AudioContext() } catch (_) { return null }
      master = context.createGain()
      master.gain.value = 0
      master.connect(context.destination)
    }
    return context
  }

  function setVolume(value) {
    currentVolume = Math.max(0, Math.min(100, Number(value) || 0))
    table.setVolume(currentVolume)
    if (!master || !context) return
    master.gain.cancelScheduledValues(context.currentTime)
    const audibleGain = currentVolume === 0 ? 0 : 0.08 + (currentVolume / 100) * 0.34
    master.gain.setTargetAtTime(audibleGain, context.currentTime, 0.12)
  }

  function note(frequency, startsAt, duration, level) {
    const oscillator = context.createOscillator()
    const gain = context.createGain()
    oscillator.type = 'triangle'
    oscillator.frequency.value = frequency
    gain.gain.setValueAtTime(0.0001, startsAt)
    gain.gain.exponentialRampToValueAtTime(level, startsAt + 0.12)
    gain.gain.exponentialRampToValueAtTime(0.0001, startsAt + duration)
    oscillator.connect(gain)
    gain.connect(master)
    oscillator.start(startsAt)
    oscillator.stop(startsAt + duration + 0.05)
  }

  function playBar() {
    if (!context || !master) return
    const startsAt = context.currentTime + 0.04
    const chord = chords[chordIndex++ % chords.length]
    chord.forEach((frequency, index) => note(frequency, startsAt + index * 0.22, 2.8, 0.16))
    note(chord[0] / 2, startsAt, 3.1, 0.11)
    note(chord[0] * 2, startsAt + 1.35, 1.2, 0.09)
  }

  function startMusic(volume = currentVolume) {
    musicWanted = true
    if (!ensureContext()) return Promise.resolve(false)
    setVolume(volume)
    if (timer) return Promise.resolve(context.state === 'running')
    if (startPromise) return startPromise
    const pending = (async () => {
      try {
        if (context.state !== 'running') await context.resume()
        if (!musicWanted || context.state !== 'running') return false
        setVolume(currentVolume)
        playBar()
        timer = environment.setInterval(playBar, 3600)
        return true
      } catch (_) {
        return false
      }
    })()
    startPromise = pending
    pending.finally(() => {
      if (startPromise === pending) startPromise = null
    })
    return pending
  }

  async function unlock(volume = currentVolume, withTable = false) {
    if (!ensureContext()) return false
    setVolume(volume)
    try {
      if (context.state !== 'running') await context.resume()
      if (withTable) table.prepare(context)
      return context.state === 'running'
    } catch (_) {
      return false
    }
  }

  function tick(seconds = 5, volume = currentVolume) {
    if (!context || context.state !== 'running' || Number(volume) <= 0) return false
    setVolume(volume)
    const startsAt = context.currentTime + 0.01
    const oscillator = context.createOscillator()
    const gain = context.createGain()
    oscillator.type = seconds <= 2 ? 'square' : 'sine'
    oscillator.frequency.value = seconds <= 2 ? 1_080 : 820
    gain.gain.setValueAtTime(0.0001, startsAt)
    gain.gain.exponentialRampToValueAtTime(seconds <= 2 ? 0.16 : 0.1, startsAt + 0.008)
    gain.gain.exponentialRampToValueAtTime(0.0001, startsAt + 0.09)
    oscillator.connect(gain)
    gain.connect(master)
    oscillator.start(startsAt)
    oscillator.stop(startsAt + 0.11)
    return true
  }

  function impact(volume = currentVolume) {
    if (!context || context.state !== 'running' || Number(volume) <= 0) return
    setVolume(volume)
    const start = context.currentTime
    const drum = context.createOscillator()
    const envelope = context.createGain()
    drum.frequency.setValueAtTime(185, start)
    drum.frequency.exponentialRampToValueAtTime(55, start + 0.19)
    envelope.gain.setValueAtTime(0, start)
    envelope.gain.linearRampToValueAtTime(0.26, start + 0.008)
    envelope.gain.exponentialRampToValueAtTime(0.0001, start + 0.29)
    drum.connect(envelope)
    envelope.connect(master)
    drum.start(start)
    drum.stop(start + 0.3)
  }

  function stopMusic() {
    musicWanted = false
    if (timer) environment.clearInterval(timer)
    timer = null
    if (master && context) {
      master.gain.cancelScheduledValues(context.currentTime)
      master.gain.setTargetAtTime(0, context.currentTime, 0.08)
    }
  }

  function speak(text, volume = currentVolume) {
    if (!environment.speechSynthesis || !environment.SpeechSynthesisUtterance) return false
    const utterance = new environment.SpeechSynthesisUtterance(text)
    const voices = environment.speechSynthesis.getVoices?.() || []
    utterance.voice = voices.find(voice => voice.lang?.toLowerCase().startsWith('zh')) || null
    utterance.lang = 'zh-CN'
    utterance.rate = 0.96
    utterance.pitch = 0.92
    utterance.volume = Math.max(0.2, Math.min(1, volume / 100))
    environment.speechSynthesis.cancel()
    environment.speechSynthesis.speak(utterance)
    return true
  }

  function destroy() {
    table.destroy()
    stopMusic()
    environment.speechSynthesis?.cancel()
    context?.close().catch(() => {})
    context = null
    master = null
  }

  return { destroy, impact, setVolume, speak, startMusic, stopMusic, table, tick, unlock }
}
