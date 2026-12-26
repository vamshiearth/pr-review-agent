import {
  AmbientLight, BufferAttribute, BufferGeometry, CanvasTexture, Color, DirectionalLight, Group, LinearFilter, LinearMipmapLinearFilter,
  Mesh, MeshBasicMaterial, MeshPhysicalMaterial, NoToneMapping, PerspectiveCamera, PlaneGeometry, PMREMGenerator, Scene,
  ShaderMaterial, SphereGeometry, SRGBColorSpace, Texture, Vector3, Vector4, WebGLRenderer, BackSide, BoxGeometry, DoubleSide,
} from 'three'
import type { IUniform } from 'three'
import { bend, line, ring, tick, words, Writing } from './ink'
import { along, clamp, ease, lerp, pause } from './motion'
import { BEFORE, AFTER, LINE, FIRST, LEFT, drawPage } from './page'

// One unit is a decimetre. The sheets are A4, and the pencil is a real one.
const PAGE = { width: 2.1, height: 2.97 }
const PENCIL = { length: 1.72, apothem: 0.036, cone: 0.24, lead: 0.0125 }
const SUN = new Vector3(-0.62, 0.86, -0.5).normalize()
export const STOPS = 6

/** Where text sits on the page: the row and the column of a letter. */
const at = (row: number, column: number): [number, number] => [LEFT + column * LINE.char, FIRST + row * LINE.height]

/** The same light for everything that lies on the desk, worked out per point: sun through a window, leaves, and what stands in its way. */
const LIGHT = /* glsl */ `
  uniform vec3 sun; uniform sampler2D windowLight; uniform float time; uniform vec3 penTip; uniform vec3 penEnd; uniform vec4 sheets[3]; uniform vec2 focus;
  const vec3 SUNLIGHT = vec3(.90, .845, .765); const vec3 SKY = vec3(.33, .368, .415);
  float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
  float noise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f); return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y); }

  float throughTheWindow(vec3 p) {
    vec2 uv = (p.xz - sun.xz / sun.y * p.y) * .135 + vec2(.47, .5);
    vec2 wind = vec2(sin(time * .7) + .6 * sin(time * 1.73 + 1.), .7 * cos(time * .53)) * .0035;
    float leaves = min(mix(1., texture2D(windowLight, uv + wind * (1.3 - uv.y)).g, .9), mix(1., texture2D(windowLight, uv + wind.yx * 1.7).b, .78));
    return texture2D(windowLight, uv).r * leaves;
  }
  /** How the bottom right corner of a sheet lifts. Paper that was held is never flat. */
  float curl(vec2 at) { float t = max(0., (at.x / 2.1 + at.y / 2.97 - 1.58) / .42); return .15 * t * t * (1.6 - .6 * t); }
  float sheetShadow(vec3 p, vec4 sheet) {
    float shade = 0., c = cos(sheet.w), s = sin(sheet.w);
    for (int i = 0; i < 9; i++) {
      float h = float(i) * .02 + .003;
      vec2 q = p.xz + sun.xz / sun.y * h - sheet.xy;
      vec2 at = vec2(c * q.x - s * q.y, s * q.x + c * q.y) + vec2(1.05, 1.485);
      vec2 edge = max(-at, at - vec2(2.1, 2.97));
      float inside = 1. - smoothstep(-.004 - h * .12, .006 + h * .16, max(edge.x, edge.y));
      shade = max(shade, inside * (1. - smoothstep(.012, .03, abs(curl(at) + sheet.z - p.y - h))));
    }
    return shade;
  }
  /** The shadow of the pencil is exact: how close the ray to the sun passes it, and softer the further away it is. */
  vec2 pencil(vec3 p) {
    vec3 along = penEnd - penTip, r = p - penTip;
    float e = dot(along, along), b = dot(sun, along), f = dot(along, r), c = dot(sun, r);
    float t = clamp((b * max(0., (b * f - c * e) / (e - b * b)) + f) / e, 0., 1.);
    float s = max(0., b * t - c);
    float radius = min(.038, .004 + t * sqrt(e) * .16), soft = .003 + s * .045;
    float shade = 1. - smoothstep(radius - soft, radius + soft, length(p + sun * s - penTip - along * t));
    float near = length(r - along * clamp(f / e, 0., 1.));
    return vec2(shade * (1. - .35 * smoothstep(.2, 1.4, s)), 1. - .42 * radius / (near + .02));
  }
  vec3 lightAt(vec3 p, vec3 n, float level) {
    float direct = throughTheWindow(p) * max(0., dot(n, sun)) / sun.y;
    float open = 1.;
    for (int i = 0; i < 3; i++) if (float(i) > level) { float s = sheetShadow(p, sheets[i]); direct *= 1. - s; open *= 1. - .3 * s; }
    vec2 pen = pencil(p);
    return SUNLIGHT * direct * (1. - pen.x) * .86 + SKY * (.62 + .38 * n.y) * open * pen.y;
  }
  /** How many times smaller the picture gets when it is out of focus. The browser's own smaller copies do the blurring. */
  float blurAt(float depth) { return log2(1. + abs(depth - focus.x) / depth * focus.y); }
`
const VERTEX = /* glsl */ `
  varying vec2 at; varying vec3 place; varying vec3 facing; varying float depth;
  void main() {
    at = uv; vec4 world = modelMatrix * vec4(position, 1.); place = world.xyz; facing = normalize(mat3(modelMatrix) * normal);
    vec4 seen = viewMatrix * world; depth = -seen.z; gl_Position = projectionMatrix * seen;
  }`

const curl = (x: number, y: number) => {
  const t = Math.max(0, (x / PAGE.width + y / PAGE.height - 1.58) / 0.42)
  return 0.15 * t * t * (1.6 - 0.6 * t)
}

function sheetGeometry() {
  const geometry = new PlaneGeometry(PAGE.width, PAGE.height, 42, 60).rotateX(-Math.PI / 2)
  const points = geometry.getAttribute('position') as BufferAttribute
  for (let i = 0; i < points.count; i++) points.setY(i, curl(points.getX(i) + PAGE.width / 2, points.getZ(i) + PAGE.height / 2))
  geometry.computeVertexNormals()
  return geometry
}

/** Every line as a ribbon that knows when each of its points was drawn. */
function inkGeometry(writing: Writing) {
  const place: number[] = []
  const when: number[] = []
  const across: number[] = []
  const index: number[] = []
  for (const { dots, at: times } of writing.strokes) {
    const first = place.length / 3
    dots.forEach(([x, y, width], i) => {
      const [ax, ay] = dots[Math.max(0, i - 1)]
      const [bx, by] = dots[Math.min(dots.length - 1, i + 1)]
      const length = Math.hypot(bx - ax, by - ay) || 1
      const [nx, ny] = [(-(by - ay) / length) * width * 1.5, ((bx - ax) / length) * width * 1.5]
      for (const side of [-1, 1]) {
        place.push(x + nx * side - PAGE.width / 2, curl(x, y) + 0.0012, y + ny * side - PAGE.height / 2)
        when.push(times[i])
        across.push(side)
      }
      if (i) index.push(first + i * 2 - 2, first + i * 2 - 1, first + i * 2, first + i * 2, first + i * 2 - 1, first + i * 2 + 1)
    })
  }
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new BufferAttribute(new Float32Array(place), 3))
  geometry.setAttribute('when', new BufferAttribute(new Float32Array(when), 1))
  geometry.setAttribute('across', new BufferAttribute(new Float32Array(across), 1))
  geometry.setIndex(index)
  return geometry
}

/** A six-sided pencil, turned to a point. The scallops where the paint ends come from the two shapes meeting, as on a real one. */
function pencilGeometry() {
  const { length, apothem, cone, lead } = PENCIL
  const around = 72
  const rows = [0, 0.004, 0.012, 0.03, 0.06, ...Array.from({ length: 22 }, (_, i) => 0.1 + (i / 21) * 0.2), 0.5, 1, length - 0.012, length - 0.003, length]
  const slope = (apothem * 1.16 - lead * 0.2) / cone
  const place: number[] = []
  const index: number[] = []
  rows.forEach((y, row) => {
    for (let k = 0; k <= around; k++) {
      const angle = (k / around) * Math.PI * 2
      const part = ((angle + Math.PI / 6) % (Math.PI / 3)) - Math.PI / 6
      const side = Math.min(apothem / Math.cos(part), apothem * 1.115)
      const end = row === rows.length - 1 ? 0.0001 : row === rows.length - 2 ? 0.9 : 1
      const radius = Math.min(side * end, Math.max(0.0028, lead * 0.2 + y * slope))
      place.push(Math.cos(angle) * radius, y, Math.sin(angle) * radius)
      if (row && k) {
        const [a, b] = [(row - 1) * (around + 1) + k, row * (around + 1) + k]
        index.push(a - 1, b - 1, a, a, b - 1, b)
      }
    }
  })
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new BufferAttribute(new Float32Array(place), 3))
  geometry.setIndex(index)
  geometry.computeVertexNormals()
  return geometry
}

function foil() {
  const canvas = document.createElement('canvas')
  canvas.width = 1024
  canvas.height = 48
  const g = canvas.getContext('2d')!
  g.fillStyle = '#fff'
  g.font = '600 30px "Martian Mono"'
  g.textBaseline = 'middle'
  g.fillText('PR REVIEW AGENT', 20, 26)
  g.font = '400 24px "Martian Mono"'
  g.fillText('· ADVICE, NOT APPROVAL', 420, 26)
  const texture = new CanvasTexture(canvas)
  texture.anisotropy = 8
  return texture
}

function pencilMaterial() {
  const material = new MeshPhysicalMaterial({ color: '#fff', roughness: 0.3, clearcoat: 1, clearcoatRoughness: 0.16, envMapIntensity: 0.62 })
  const { length, apothem, cone, lead } = PENCIL
  const slope = (apothem * 1.16 - lead * 0.2) / cone
  material.onBeforeCompile = (shader) => {
    shader.uniforms.foil = { value: foil() }
    shader.vertexShader = shader.vertexShader.replace('#include <common>', '#include <common>\nvarying vec3 spot;').replace('#include <begin_vertex>', '#include <begin_vertex>\nspot = position;')
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', `#include <common>
        varying vec3 spot; uniform sampler2D foil; float paint, gold;
        float rough(vec2 p) { return fract(sin(dot(floor(p), vec2(12.9898, 78.233))) * 43758.5453); }`)
      .replace('#include <color_fragment>', `
        float a = atan(spot.z, spot.x), part = mod(a + .5235988, 1.0471976) - .5235988;
        float side = min(${apothem.toFixed(4)} / cos(part), ${(apothem * 1.115).toFixed(4)}), turned = ${(lead * 0.2).toFixed(5)} + spot.y * ${slope.toFixed(5)};
        paint = smoothstep(-.0009, .0009, turned - side);
        float core = 1. - smoothstep(${(lead * 0.94).toFixed(5)}, ${(lead * 1.06).toFixed(5)}, length(spot.xz) + (1. - paint) * .0006 * sin(a * 9.));
        float fibre = .82 + .18 * rough(vec2(a * 34., spot.y * 24.)) * rough(vec2(a * 90., 3.));
        vec3 wood = vec3(.80, .56, .34) * fibre;
        vec3 lacquer = vec3(.43, .0085, .007);
        lacquer = mix(lacquer, vec3(.012), smoothstep(${(length - 0.17).toFixed(3)}, ${(length - 0.168).toFixed(3)}, spot.y));
        gold = smoothstep(.0, .002, spot.y - ${(length - 0.2).toFixed(3)}) * (1. - smoothstep(.0, .002, spot.y - ${(length - 0.17).toFixed(3)}));
        float face = floor((a + 3.1415927) / 1.0471976 + .5);
        vec2 text = vec2((spot.y - ${(length - 1.18).toFixed(3)}) / .92, part / .62 + .5);
        if (mod(face, 3.) < .5 && text.x > 0. && text.x < 1. && text.y > 0. && text.y < 1.) gold = max(gold, texture2D(foil, vec2(text.x, text.y)).a);
        diffuseColor.rgb = mix(mix(wood, vec3(.62, .03, .022), core), mix(lacquer, vec3(.95, .66, .27), gold), paint);`)
      .replace('#include <roughnessmap_fragment>', 'float roughnessFactor = mix(.72, mix(.34, .28, gold), paint);')
      .replace('#include <metalnessmap_fragment>', 'float metalnessFactor = gold * paint;')
      .replace('#include <clearcoat_pars_fragment>', '#include <clearcoat_pars_fragment>')
      .replace('#include <lights_physical_fragment>', '#include <lights_physical_fragment>\nmaterial.clearcoat *= paint;')
  }
  return material
}

/** What the lacquer mirrors: a bright window on one side and a quiet room. */
function room(renderer: WebGLRenderer) {
  const scene = new Scene()
  const box = (size: [number, number, number], place: [number, number, number], color: string, power: number, side: typeof BackSide | typeof DoubleSide = DoubleSide) => {
    const mesh = new Mesh(new BoxGeometry(...size), new MeshBasicMaterial({ color: new Color(color).multiplyScalar(power), side }))
    mesh.position.set(...place)
    scene.add(mesh)
  }
  scene.add(new Mesh(new SphereGeometry(60), new MeshBasicMaterial({ color: new Color('#8f9aa3').multiplyScalar(0.7), side: BackSide })))
  box([0.4, 14, 9], [-22, 17, -13], '#fff4e2', 9)
  box([0.4, 14, 9], [-22, 17, -2], '#fff4e2', 7)
  box([40, 0.4, 40], [0, 34, 0], '#e8eef2', 1.2)
  box([40, 0.4, 40], [0, -9, 0], '#d6dde2', 0.55)
  const generator = new PMREMGenerator(renderer)
  const { texture } = generator.fromScene(scene, 0.02)
  generator.dispose()
  return texture
}

async function picture(address: string) {
  const blob = await fetch(address).then((response) => response.blob())
  const texture = new Texture(await createImageBitmap(blob, { imageOrientation: 'flipY', colorSpaceConversion: 'none' }))
  texture.flipY = false
  texture.minFilter = LinearMipmapLinearFilter
  texture.magFilter = LinearFilter
  texture.needsUpdate = true
  return texture
}

export type Desk = { draw: (p: number, seconds: number, lookX: number, lookY: number) => void; dispose: () => void }

/** Camera: where it is, what it looks at (both on the page), how wide it sees, and how much is out of focus. */
type View = [x: number, y: number, z: number, lookX: number, lookZ: number, fov: number, blur: number]
const WIDE: View[] = [
  [0.34, 2.75, 3.2, 0.5, 1.2, 34, 2.4],
  [1.3, 2.05, 2.62, 1.5, 1.2, 34, 7],
  [1.66, 1.95, 2.95, 1.6, 1.42, 34, 7],
  [1.66, 2.3, 2.4, 1.42, 0.86, 34, 5],
  [1.32, 2.55, 2.3, 1.46, 0.68, 34, 5],
  [1.05, 0.5, 1.75, 1.05, 1.5, 34, 4],
]
/** On a phone the words are above the picture, so the camera looks a little higher and stands further back. */
const TALL: View[] = [
  [1.05, 5.6, 4.6, 1.05, 0.7, 34, 2],
  [0.95, 2.7, 2.95, 1.0, 1.0, 36, 5],
  [1.6, 2.95, 3.65, 1.56, 1.34, 36, 5],
  [1.35, 3.7, 3.2, 1.28, 0.72, 36, 4],
  [1.36, 3.7, 3.3, 1.42, 0.7, 36, 4],
  [1.05, 0.5, 1.8, 1.05, 1.5, 36, 4],
]

/** The desk with the printed pull request. Throws when the browser has no WebGL, or when `left` says the visitor went on to another page. */
export async function buildDesk(stage: HTMLElement, calm: boolean, left: AbortSignal): Promise<Desk> {
  left.throwIfAborted()
  const renderer = new WebGLRenderer({ antialias: true, powerPreference: 'high-performance' })
  renderer.toneMapping = NoToneMapping
  const goOn = () => {
    if (!left.aborted) return
    renderer.dispose()
    renderer.forceContextLoss()
    left.throwIfAborted()
  }
  const [windowLight] = await Promise.all([picture('/img/window-light.webp'), document.fonts.load('500 30px "Martian Mono"'), document.fonts.load('700 30px "Martian Mono"')])
  goOn()

  const scene = new Scene()
  scene.background = new Color('#b9c2c9')
  const camera = new PerspectiveCamera(34, 1, 0.05, 40)
  const shared: Record<string, IUniform> = {
    sun: { value: SUN }, windowLight: { value: windowLight }, time: { value: 0 }, penTip: { value: new Vector3() }, penEnd: { value: new Vector3(0, 1, 0) },
    sheets: { value: [new Vector4(), new Vector4(), new Vector4()] }, focus: { value: { x: 3, y: 3 } },
  }

  const desk = new Mesh(new PlaneGeometry(26, 26).rotateX(-Math.PI / 2), new ShaderMaterial({
    uniforms: shared, vertexShader: VERTEX,
    fragmentShader: `${LIGHT} varying vec2 at; varying vec3 place; varying vec3 facing; varying float depth;
      void main() {
        float far = clamp(1.6 - blurAt(depth) * .5, 0., 1.) * clamp(4. / depth, 0., 1.);
        float speck = (noise(place.xz * 95.) - .5) * .07 * far + (noise(place.xz * 21.) - .5) * .03 + (noise(place.xz * vec2(1.3, 2.1)) - .5) * .05;
        vec3 color = vec3(.405, .468, .512) * (1. + speck);
        color *= lightAt(place, vec3(0., 1., 0.), -1.);
        gl_FragColor = vec4(color, 1.);
        #include <colorspace_fragment>
      }`,
  }))
  scene.add(desk)

  // ---- the sheets
  const size = Math.min(2400, renderer.capabilities.maxTextureSize, stage.clientWidth * Math.min(2, window.devicePixelRatio) > 1100 ? 2400 : 1600)
  const print = (page: Parameters<typeof drawPage>[1]) => {
    const canvas = document.createElement('canvas')
    canvas.width = size
    canvas.height = Math.round((size * PAGE.height) / PAGE.width)
    drawPage(canvas, page)
    const texture = new CanvasTexture(canvas)
    texture.colorSpace = SRGBColorSpace
    texture.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy())
    return texture
  }
  const paper = sheetGeometry()
  const reading: IUniform = { value: -9 }
  const sheet = (level: number, map: Texture, read: IUniform = { value: -9 }) => {
    const mesh = new Mesh(paper, new ShaderMaterial({
      side: DoubleSide, uniforms: { ...shared, map: { value: map }, level: { value: level }, reading: read }, vertexShader: VERTEX,
      fragmentShader: `${LIGHT} varying vec2 at; varying vec3 place; varying vec3 facing; varying float depth; uniform sampler2D map; uniform float level; uniform float reading;
        void main() {
          vec3 color = texture2D(map, at, blurAt(depth)).rgb;
          vec2 spot = vec2(at.x * 2.1, (1. - at.y) * 2.97);
          float row = (spot.y - ${(FIRST - LINE.height * 0.7).toFixed(4)}) / ${LINE.height.toFixed(4)} - reading;
          float band = smoothstep(-.12, .06, row) * (1. - smoothstep(.94, 1.12, row)) * step(.1, spot.x) * step(spot.x, 1.98);
          color *= mix(vec3(1.), vec3(1., .86, .5), band * .8);
          color *= .985 + .03 * noise(spot * 160.);
          vec3 n = normalize(facing); if (n.y < 0.) n = -n;
          color *= lightAt(place, n, level);
          gl_FragColor = vec4(color * 1.03, 1.);
          #include <colorspace_fragment>
        }`,
    }))
    const group = new Group()
    group.add(mesh)
    scene.add(group)
    return group
  }
  const old = sheet(0, print(null))
  await pause(); goOn()
  const first = sheet(1, print(BEFORE), reading)
  await pause(); goOn()
  const second = sheet(2, print(AFTER))
  await pause(); goOn()

  // ---- what the reviewer writes
  const [ax, ay] = at(5, 12)
  const unused = [
    line(...at(5.23, 20), ...at(5.23, 51), 0.007, 1), line(...at(6.23, 8), ...at(6.23, 53), 0.007, 2), line(...at(7.23, 8), ...at(7.23, 35), 0.007, 3),
    ...words('unused', ax + LINE.char * 28, ay + LINE.height * 1.38, 0.155, -0.05),
  ]
  const [vx, vy] = at(9, 25)
  const throws = [ring(vx, vy - 0.018, 0.225, 0.066, 0.0085, 2), bend(vx + 0.2, vy + 0.03, vx + 0.34, vy + 0.05, vx + 0.33, vy + 0.13), ...words('throws', vx + 0.02, vy + 0.075, 0.172, -0.035)]
  const score = [...words('twenty', 1.5, 0.05, 0.5, -0.06), ring(1.69, 0.31, 0.25, 0.2, 0.011, 5)]
  const marks = new Writing([...unused, ...throws, ...score])
  const timeOf = (strokes: number) => { const { at: times } = marks.strokes[strokes - 1]; return times[times.length - 1] }
  const [t1, t2] = [timeOf(unused.length), timeOf(unused.length + throws.length)]
  const [cx, cy] = at(3, 44)
  const [dx, dy] = at(4, 40)
  const good = new Writing([...tick(cx, cy - 0.04, 0.17), ...tick(dx, dy + 0.02, 0.17), ...words('zero', 1.6, 0.05, 0.5, -0.06), ring(1.69, 0.31, 0.21, 0.19, 0.011, 7)])

  const drawn: IUniform[] = [{ value: 0 }, { value: 0 }]
  ;[marks, good].forEach((writing, i) => {
    const mesh = new Mesh(inkGeometry(writing), new ShaderMaterial({
      transparent: true, depthWrite: false, side: DoubleSide, polygonOffset: true, polygonOffsetFactor: -2,
      uniforms: { ...shared, now: drawn[i], level: { value: i + 1 } },
      vertexShader: `attribute float when; attribute float across; varying float drawnAt; varying float side; varying vec3 place; varying vec2 spot; varying float depth;
        void main() { drawnAt = when; side = across; spot = position.xz; vec4 world = modelMatrix * vec4(position, 1.); place = world.xyz; vec4 seen = viewMatrix * world; depth = -seen.z; gl_Position = projectionMatrix * seen; }`,
      fragmentShader: `${LIGHT} varying float drawnAt; varying float side; varying vec3 place; varying vec2 spot; varying float depth; uniform float now; uniform float level;
        void main() {
          if (drawnAt > now) discard;
          float blur = blurAt(depth) * .16, grain = noise(spot * 150.) * .6 + noise(spot * 330.) * .4;
          float line = 1. - smoothstep(.62 - blur, .74 + blur, abs(side));
          float wax = smoothstep(.16, .52, grain + (1. - abs(side)) * .42);
          vec3 color = mix(vec3(.72, .028, .02), vec3(.56, .012, .012), grain) * lightAt(place, vec3(0., 1., 0.), level);
          gl_FragColor = vec4(color, line * mix(.5, .95, wax));
          #include <colorspace_fragment>
        }`,
    }))
    mesh.renderOrder = 2 + i
    ;[first, second][i].add(mesh)
  })

  // ---- the pencil
  scene.environment = room(renderer)
  const pencil = new Mesh(pencilGeometry(), pencilMaterial())
  const lamp = new DirectionalLight('#fff1dc', 2)
  lamp.position.copy(SUN)
  scene.add(pencil, lamp, new AmbientLight('#cfdbe6', 0.25))

  // ---- where everything is
  const HOME = { x: 1.12, z: 0.3, turn: 0.09 }
  const place = (group: Group, level: number, x: number, y: number, z: number, turn: number) => {
    group.position.set(x, y, z)
    group.rotation.y = turn
    shared.sheets.value[level].set(x, z, y, turn)
    group.updateMatrixWorld()
  }
  place(old, 0, HOME.x + 0.16, 0.004, HOME.z - 0.1, -0.1)
  place(first, 1, HOME.x, 0.012, HOME.z, HOME.turn)
  const point = new Vector3()
  /** From a place on a sheet to a place in the room. */
  const onSheet = (group: Group, x: number, y: number, up: number) => group.localToWorld(point.set(x - PAGE.width / 2, curl(x, y) + 0.004 + up, y - PAGE.height / 2)).clone()

  let width = 0
  let height = 0
  let quality = Math.min(2, window.devicePixelRatio)
  const tallWindow = window.matchMedia('(max-aspect-ratio: 1/1)')
  const resize = () => {
    width = stage.clientWidth
    height = stage.clientHeight
    if (!width || !height) return
    renderer.setPixelRatio(quality)
    renderer.setSize(width, height, false)
    camera.aspect = width / height
  }

  const up = new Vector3(0, 1, 0)
  const tip = new Vector3()
  const lean = new Vector3()
  const LYING = new Vector3(0.88, 0.0135, 0.47).normalize()
  const WRITING = new Vector3(0.6, 0.74, 0.12).normalize()
  const eye = new Vector3()
  const target = new Vector3()

  function draw(p: number, seconds: number, lookX: number, lookY: number) {
    const tall = tallWindow.matches
    shared.time.value = seconds

    // The new version comes in from the right and lands on the old one.
    const arrive = ease(3.3, 3.78, p)
    place(second, 2, lerp(HOME.x + 5.2, HOME.x + 0.03, arrive), 0.022 + Math.sin(arrive * Math.PI) * 0.25, lerp(HOME.z + 0.7, HOME.z + 0.015, arrive), lerp(-0.5, HOME.turn - 0.018, arrive))
    second.visible = arrive > 0

    reading.value = p < 0.35 || p > 1.3 ? -9 : lerp(-1.2, 15.4, clamp((p - 0.42) / 0.74))

    // The pencil: it lies there, reads along, writes, waits, and writes again.
    const now = p < 1.62 ? lerp(0, t1, ease(1.14, 1.56, p)) : p < 2.5 ? lerp(t1, t2, clamp((p - 1.66) / 0.62)) : lerp(t2, marks.length, clamp((p - 2.62) / 0.4))
    const then = good.length * clamp((p - 3.86) / 0.62)
    drawn[0].value = p < 1.14 ? -1 : now + 0.0001
    drawn[1].value = p < 3.86 ? -1 : then + 0.0001

    const spots: [number, Vector3, number][] = []
    const lying = onSheet(first, 1.0, 1.82, 0.012)
    const [readX, readY] = at(clamp(reading.value, 0, 14.6), 50)
    const writes = (group: Group, writing: Writing, time: number) => { const [x, y, high] = writing.tip(time); return onSheet(group, x, y, high) }
    const hover = onSheet(first, 1.92, 0.95, 0.42)
    spots.push([0, lying, 0], [0.34, lying, 0], [0.5, onSheet(first, readX, readY, 0.17), 1], [1.08, onSheet(first, readX, readY, 0.17), 1])
    spots.push([1.14, writes(first, marks, 0), 1], [3.04, writes(first, marks, now), 1], [3.24, hover, 1], [3.72, hover, 1])
    spots.push([3.86, writes(second, good, 0), 1], [4.5, writes(second, good, then), 1], [4.72, onSheet(second, 2.3, 0.7, 0.6), 1], [9, onSheet(second, 2.6, 0.5, 0.9), 1])
    let k = 1
    while (k < spots.length - 1 && spots[k][0] < p) k++
    const [from, to] = [spots[k - 1], spots[k]]
    const writingNow = (p >= 1.14 && p <= 3.04) || (p >= 3.86 && p <= 4.5)
    const t = writingNow ? 1 : ease(from[0], to[0], p)
    tip.lerpVectors(from[1], to[1], t)
    if (!writingNow) tip.y += Math.sin(t * Math.PI) * 0.12 * (from[1].distanceTo(to[1]) > 0.05 ? 1 : 0)
    const upright = lerp(from[2], to[2], t)
    lean.lerpVectors(LYING, WRITING, upright).normalize()
    if (writingNow || upright === 1) { lean.x += Math.sin(p * 40) * 0.012; lean.z += Math.cos(p * 31) * 0.012; lean.normalize() }
    pencil.position.copy(tip)
    pencil.quaternion.setFromUnitVectors(up, lean)
    pencil.rotateY(0.42)
    shared.penTip.value.copy(tip)
    shared.penEnd.value.copy(tip).addScaledVector(lean, PENCIL.length)

    // The camera.
    const [x, y, z, lx, lz, fov, blur] = along(tall ? TALL : WIDE, p)
    first.localToWorld(eye.set(x - PAGE.width / 2, y, z - PAGE.height / 2))
    first.localToWorld(target.set(lx - PAGE.width / 2, 0, lz - PAGE.height / 2))
    if (!calm) { eye.x += lookX * 0.16 * Math.min(1.4, y); eye.z += lookY * 0.12 * Math.min(1.4, y) }
    // A narrow window would cut off the sides, so the camera steps back.
    const back = tall ? Math.max(1, 0.56 / (width / height)) : Math.max(1, 1.5 / (width / height))
    camera.position.copy(target).addScaledVector(eye.sub(target), back)
    camera.up.set(0, 1, 0)
    camera.lookAt(target)
    camera.fov = fov
    // The words stand on the left, so the picture moves over to the right for them, except at the start, where the desk has room.
    const over = tall ? 0 : lerp(0.12, 0.2, ease(0.2, 0.9, p) * (1 - ease(4.55, 4.95, p)))
    camera.setViewOffset(width, height, -over * width, tall ? -0.12 * height * (1 - ease(4.5, 4.9, p)) : 0, width, height)
    camera.updateProjectionMatrix()
    shared.focus.value.x = camera.position.distanceTo(target)
    shared.focus.value.y = blur
    renderer.render(scene, camera)
  }

  resize()
  await renderer.compileAsync(scene, camera)
  goOn()
  for (const p of [0, 1.4, 2.8, 4]) { draw(p, 0, 0, 0); await pause(); goOn() }

  /** Sharpness is the first thing to give up when the graphics card is slow. */
  const gl = renderer.getContext()
  const dot = new Uint8Array(4)
  const cost = () => {
    const start = performance.now()
    for (let i = 0; i < 3; i++) draw(1.4 + i * 0.01, 0, 0, 0)
    gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, dot)
    return (performance.now() - start) / 3
  }
  cost()
  for (let ms = cost(); ms > 7 && quality > 0.8; ms = cost()) { quality = Math.max(0.75, quality * (ms > 14 ? 0.7 : 0.85)); resize(); await pause(); goOn() }

  const observer = new ResizeObserver(() => { if (stage.clientWidth !== width || stage.clientHeight !== height) resize() })
  observer.observe(stage)
  stage.append(renderer.domElement)

  return {
    draw(p, seconds, lookX, lookY) { if (width && height) draw(p, seconds, lookX, lookY) },
    dispose() {
      observer.disconnect()
      scene.traverse((object) => { if (object instanceof Mesh) object.geometry.dispose() })
      renderer.dispose()
      renderer.forceContextLoss()
      renderer.domElement.remove()
    },
  }
}
