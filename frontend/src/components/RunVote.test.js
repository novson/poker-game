// @vitest-environment jsdom
import { createApp, h, reactive, nextTick } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import RunVote from './RunVote.vue'

let app
afterEach(() => app?.unmount())
function mount(automatic) {
  const root = document.createElement('div')
  const onVote = vi.fn()
  const props = reactive({ hand:7, automatic, ready:true, now:10000,
    vote:{ canVote:true, deadline:15000, pot:1201, agreed:1, required:2 } })
  app = createApp({ render:() => h(RunVote, { ...props, onVote }) })
  app.mount(root)
  return { root, props, onVote }
}

it('keeps the absolute five-second limit and sends the current hand on rejection', async () => {
  const { root, props, onVote } = mount(false)
  expect(root.textContent).toContain('5 秒')
  expect(root.textContent).toContain('1201')
  expect(root.textContent).toContain('1/2')
  root.querySelector('button').click()
  expect(onVote).toHaveBeenCalledWith(7, false)
  props.now = 15000
  await nextTick()
  expect(root.querySelector('.gold').disabled).toBe(true)
  expect(onVote).toHaveBeenCalledTimes(1)
})

it('sends only one automatic consent through table and connection refreshes', async () => {
  const { root, props, onVote } = mount(true)
  expect(onVote).toHaveBeenCalledWith(7, true)
  props.ready = false
  await nextTick()
  props.ready = true
  await nextTick()
  props.vote.canVote = false
  await nextTick()
  expect(root.querySelector('button')).toBeNull()
  expect(onVote).toHaveBeenCalledTimes(1)
})
