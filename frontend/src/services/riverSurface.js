import { onBeforeUnmount, watch } from 'vue'
import backUrl from '../assets/river-back.svg'
import { riverPose } from './cardMotion'

// One narrow strip of paper. Integrating cos/sin over its width bends it
// around a cylinder without stretching the print. The left edge touches first.
const vertex = `
attribute vec2 uv;
uniform vec4 pose;   // angle, curvature, focus, lift
uniform vec4 slot;   // aspect, scale, rise, drift
uniform mediump float face;
varying mediump vec2 printUV;
varying mediump float normalAngle;
void main() {
  float angle = pose.x, arc = pose.y;
  float a = angle + arc * (uv.x - 0.5);
  float x = (uv.x - 0.5) * cos(angle);
  float z = uv.x * sin(angle);
  if (arc > 0.001) {
    x = (sin(a) - sin(angle)) / arc;
    z = (cos(angle - 0.5 * arc) - cos(a)) / arc;
  }
  float height = z * slot.x + 0.12 * pose.w;
  vec2 p = vec2(x * slot.x, uv.y - 0.5);
  float roll = -0.11 * sin(angle) - 0.07 * (1.0 - face) * (1.0 - pose.w);
  p = mat2(cos(roll),sin(roll),-sin(roll),cos(roll)) * p;
  p.y -= height * 0.19;
  p *= mix(1.0,slot.y,pose.z);
  float w = 1.0 - height * 0.13;
  vec2 offset = vec2(slot.w * slot.x,slot.z) * pose.z;
  offset += vec2(0.09 * sin(angle),0.0);
  offset -= (1.0 - face) * (1.0 - pose.z) * vec2(0.13,0.48);
  gl_Position = vec4((p + offset * w) / vec2(1.5 * slot.x,-1.5),0.0,w);
  printUV = vec2(mix(uv.x,1.0-uv.x,face),uv.y);
  normalAngle = a;
}`

const fragment = `
precision mediump float;
uniform sampler2D paper;
uniform mediump float face;
varying mediump vec2 printUV;
varying mediump float normalAngle;
void main() {
  vec2 edge = abs(printUV - 0.5) * vec2(0.7,1.0);
  float corner = length(max(edge - vec2(0.29,0.44),0.0));
  if (corner > 0.06) discard;
  vec3 ink = texture2D(paper,printUV).rgb;
  float side = abs(cos(normalAngle));
  float light = max(0.0, cos(normalAngle - mix(0.64,2.56,face) + 0.15 * (printUV.y-0.5)));
  vec3 shine = vec3(1.0,0.93,0.73) * pow(light,46.0) * mix(0.37,0.17,face);
  vec3 lit = ink * (0.58 + 0.42 * side) + shine;
  gl_FragColor = vec4(mix(lit,vec3(1.0,0.93,0.8),smoothstep(0.049,0.06,corner)),1.0);
}`

// Only the already public side of the active board is uploaded. In particular
// the back renderer has no table snapshot, deck, rank or future face texture.
function textureFor(card, back) {
  const canvas = document.createElement('canvas')
  canvas.width = 280
  canvas.height = 400
  const ctx = canvas.getContext('2d')
  if (back) {
    ctx.drawImage(back, 0, 0, 280, 400)
    return canvas
  }
  const front = card.querySelector('.card-front')
  const dark = card.closest('[data-face="dark"]')
  const wash = ctx.createLinearGradient(0, 0, 280, 400)
  wash.addColorStop(0, dark ? '#384040' : '#ffffff')
  wash.addColorStop(1, dark ? '#141719' : '#f4efe1')
  ctx.fillStyle = wash
  ctx.fillRect(0, 0, 280, 400)
  const scale = canvas.width / front.offsetWidth
  ctx.textBaseline = 'middle'
  for (const node of front.querySelectorAll('.rank, .suit')) {
    const style = getComputedStyle(node)
    ctx.fillStyle = style.color
    ctx.font = style.fontWeight + ' ' + parseFloat(style.fontSize)*scale + 'px ' + style.fontFamily
    ctx.fillText(node.textContent, node.offsetLeft*scale, (node.offsetTop + node.offsetHeight/2)*scale)
  }
  return canvas
}

function buildPaper(canvas, gl) {
  const program = gl.createProgram()
  for (const [type, source] of [[gl.VERTEX_SHADER,vertex], [gl.FRAGMENT_SHADER,fragment]]) {
    const shader = gl.createShader(type)
    gl.shaderSource(shader, source)
    gl.compileShader(shader)
    gl.attachShader(program, shader)
    gl.deleteShader(shader)
  }
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw new Error('River surface unavailable')
  gl.useProgram(program)
  const points = []
  for (let i = 0; i <= 40; i++) points.push(i/40, 0, i/40, 1)
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(points), gl.STATIC_DRAW)
  const uv = gl.getAttribLocation(program, 'uv')
  gl.enableVertexAttribArray(uv)
  gl.vertexAttribPointer(uv, 2, gl.FLOAT, false, 0, 0)
  gl.bindTexture(gl.TEXTURE_2D, gl.createTexture())
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR)
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE)
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE)
  const pose = gl.getUniformLocation(program, 'pose')
  const slot = gl.getUniformLocation(program, 'slot')
  const side = gl.getUniformLocation(program, 'face')
  return (card, back) => {
    const style = getComputedStyle(card)
    const read = key => parseFloat(style.getPropertyValue(key))
    const scale = Math.min(3, window.devicePixelRatio || 1.5)
    canvas.width = Math.round(card.offsetWidth * 3 * scale)
    canvas.height = Math.round(card.offsetHeight * 3 * scale)
    gl.viewport(0, 0, canvas.width, canvas.height)
    gl.uniform4f(slot, canvas.width/canvas.height, read('--focus'), read('--lift')/100, read('--drift')/100)
    gl.uniform1f(side, back ? 0 : 1)
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, textureFor(card, back))
    if (gl.getError() !== gl.NO_ERROR) throw new Error('River texture unavailable')
    return t => {
      const { angle, bend, focus, lift } = riverPose(!back, t)
      gl.clear(gl.COLOR_BUFFER_BIT)
      gl.uniform4f(pose, angle, bend, focus, lift)
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, points.length / 2)
    }
  }
}

export function useRiverSurface(props, stage) {
  if (!window.WebGLRenderingContext || navigator.deviceMemory <= 2 || navigator.hardwareConcurrency <= 2) return
  const canvas = document.createElement('canvas')
  canvas.className = 'river-paper'
  canvas.setAttribute('aria-hidden', 'true')
  const back = new Image()
  let gl, prepare, frame, disabled = false
  function stop() {
    cancelAnimationFrame(frame)
    canvas.parentElement?.classList.remove('paper-live')
    canvas.remove()
  }
  function dispose() {
    if (disabled) return
    stop()
    disabled = true
    gl?.getExtension('WEBGL_lose_context')?.loseContext()
    gl = prepare = null
  }
  canvas.addEventListener('webglcontextlost', dispose, { once:true })
  onBeforeUnmount(dispose)
  // Never compile shaders in the river watcher. If the first reveal arrives
  // during warmup, CSS handles both sides of that reveal.
  const reduced = () => window.matchMedia('(prefers-reduced-motion: reduce)').matches
  watch(() => props.table.enhancedAnimations && props.connected && !props.riverStep &&
    !props.table.tournament?.fastForward && !props.table.tournament?.paused, (ready, _, cleanup) => {
    if (!ready || disabled || prepare || reduced()) return
    back.src = backUrl
    function warmup() {
      if (document.hidden || disabled || reduced()) return
      try {
        gl = canvas.getContext('webgl', { alpha:true, antialias:true, depth:false,
          failIfMajorPerformanceCaveat:true, powerPreference:'low-power' })
        if (!gl) return dispose()
        prepare = buildPaper(canvas, gl)
      } catch {
        dispose()
      }
    }
    if (window.requestIdleCallback) {
      const request = window.requestIdleCallback(warmup)
      cleanup(() => window.cancelIdleCallback(request))
    } else {
      const timer = setTimeout(warmup, 500)
      cleanup(() => clearTimeout(timer))
    }
  }, { immediate:true })
  watch([() => props.riverStep, () => props.table.activeRun, () => props.table.handNumber,
    () => props.connected], () => {
    stop()
    const face = props.riverStep === 'face'
    if (!prepare || !props.connected || (!face && props.riverStep !== 'cover') ||
        document.hidden || !back.naturalWidth || reduced()) return
    const card = stage.value?.querySelector(face ? '.river-face' : '.river-cover')
    const rotor = card?.querySelector('.card-rotor')
    const motion = rotor?.getAnimations?.().find(a => a.animationName === (face ? 'turn-in' : 'turn-away'))
    if (!motion) return
    // Keep the CSS timeline running under the canvas, including its edge-on
    // handoff. Skips, slow devices and lost contexts never delay the deal.
    try {
      const draw = prepare(card, face ? null : back)
      const duration = motion.effect.getTiming().duration
      let previous = 0, slow = 0
      function paint(now) {
        const t = motion.currentTime / duration
        if (!card.isConnected || document.hidden || t >= 1 || motion.playState === 'idle') return stop()
        slow = previous && now - previous > 50 ? slow + 1 : 0
        if (slow >= 4) return dispose()
        previous = now
        draw(t)
        canvas.style.opacity = face ? 1 : Math.min(1, t * 8)
        if (!canvas.parentElement) {
          card.append(canvas)
          card.classList.add('paper-live')
        }
        frame = requestAnimationFrame(paint)
      }
      frame = requestAnimationFrame(paint)
    } catch {
      dispose()
    }
  }, { flush:'post' })
}
