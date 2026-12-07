import { ref } from 'vue'

// 基础配色的预览图（Playwright 截的真实界面）
import previewB from './assets/themes/b.webp'
import previewA from './assets/themes/a.webp'
import previewC from './assets/themes/c.webp'
import previewDark from './assets/themes/dark.webp'
import previewAuto from './assets/themes/auto.webp'

// 12 套插画主题的背景图
import bgWheat from './assets/themes/bg-wheat.webp'
import bgDartmouth from './assets/themes/bg-dartmouth.webp'
import bgCircle from './assets/themes/bg-circle.webp'
import bgBranch from './assets/themes/bg-branch.webp'
import bgPixel from './assets/themes/bg-pixel.webp'
import bgPop from './assets/themes/bg-pop.webp'
import bgDoodle from './assets/themes/bg-doodle.webp'
import bgOcean from './assets/themes/bg-ocean.webp'
import bgWind from './assets/themes/bg-wind.webp'
import bgClassic from './assets/themes/bg-classic.webp'

/**
 * 主题注册表。
 *
 * 两种：
 *  - base: true  纯配色，色板写在 main.css 的 html[data-theme] 里
 *  - 插画主题     这里给一套色板（运行时注入 CSS 变量）+ 一张背景图
 */
export const THEMES = [
  // ---------------- 基础配色 ----------------
  { key: 'b', name: '政务深蓝', desc: '默认配色，沉稳', base: true, preview: previewB },
  { key: 'a', name: '经典企业蓝', desc: '明亮，蓝白对比强', base: true, preview: previewA },
  { key: 'c', name: '极简浅灰', desc: '低饱和，长时间看不累', base: true, preview: previewC },
  { key: 'dark', name: '深色', desc: '晚上用不刺眼', base: true, dark: true, preview: previewDark },
  { key: 'auto', name: '跟随系统', desc: '系统深色就跟着深', base: true, auto: true, preview: previewAuto },

  // ---------------- 插画主题 ----------------
  {
    key: 'wheat', name: '麦浪', desc: '金色麦田，秋日暖阳',
    bg: bgWheat, primary: '#A8762A', accent: '#E3C083',
    sb: '#3A2E1E', sb2: '#4A3B27', layout: '#FAF5EA'
  },
  {
    key: 'dartmouth', name: '校园夏日', desc: '红砖钟楼，草坪',
    bg: bgDartmouth, primary: '#A8503F', accent: '#4C7A3F',
    sb: '#2E3A33', sb2: '#3A4A41', layout: '#F8F4EE'
  },
  {
    key: 'circle', name: '同心圆', desc: '暖沙粉，包容协作',
    bg: bgCircle, primary: '#BF6A50', accent: '#EFB183',
    sb: '#4A342C', sb2: '#5C4238', layout: '#FCF4EC'
  },
  {
    key: 'branch', name: '折枝', desc: '留白线稿，东方禅意',
    bg: bgBranch, primary: '#55534E', accent: '#B7A68C',
    sb: '#2E2D2A', sb2: '#3A3935', layout: '#FAF8F3'
  },
  {
    key: 'pixel', name: '晴天牧场', desc: '复古像素，轻松有趣',
    bg: bgPixel, primary: '#2F7F45', accent: '#F2C14E',
    sb: '#1E3324', sb2: '#28422E', layout: '#F2FAF3'
  },
  {
    key: 'pop', name: '语翼', desc: '波普潮流，色彩强烈',
    bg: bgPop, primary: '#7A3FD8', accent: '#FF6FA5',
    sb: '#2A1633', sb2: '#3A2047', layout: '#FBF3FC'
  },
  {
    key: 'doodle', name: '奇思妙想', desc: '童趣涂鸦，天马行空',
    bg: bgDoodle, primary: '#E06235', accent: '#3E93D0',
    sb: '#3A2A22', sb2: '#4A362C', layout: '#FFF8F1'
  },
  {
    key: 'ocean', name: '洄游', desc: '深蓝水波，安静清凉',
    bg: bgOcean, primary: '#1F6FA8', accent: '#7FC7E8',
    sb: '#123348', sb2: '#1A435C', layout: '#F1F8FC'
  },
  {
    key: 'wind', name: '有风', desc: '水彩森林，护眼放松',
    bg: bgWind, primary: '#2F7D5B', accent: '#9FD39A',
    sb: '#1E3329', sb2: '#294435', layout: '#F3FAF5'
  },
  {
    key: 'classic', name: '极简浅蓝', desc: '干净，复古软件风',
    bg: bgClassic, primary: '#1AA7E0', accent: '#FFC53D',
    sb: '#123A4E', sb2: '#1A4A63', layout: '#F2FBFE'
  }
]

/** 老代码里还在用 SKINS，保留兼容 */
export const SKINS = THEMES

const KEY = 'invoice-skin'
export const skin = ref('b')
/** 每次换肤 +1，图表之类需要重绘的地方 watch 它 */
export const skinVersion = ref(0)

/** 记录注入过的变量，切换时先清掉 */
let injected = []

function hex2rgb(h) {
  const s = h.replace('#', '')
  return [parseInt(s.slice(0, 2), 16), parseInt(s.slice(2, 4), 16), parseInt(s.slice(4, 6), 16)]
}

function rgb2hex(r, g, b) {
  return '#' + [r, g, b].map(v => Math.max(0, Math.min(255, Math.round(v)))
    .toString(16).padStart(2, '0')).join('')
}

/** 往白色混合，得到 Element 的 light-3/5/7/8/9 */
function lighten(hex, ratio) {
  const [r, g, b] = hex2rgb(hex)
  return rgb2hex(r + (255 - r) * ratio, g + (255 - g) * ratio, b + (255 - b) * ratio)
}

function darken(hex, ratio) {
  const [r, g, b] = hex2rgb(hex)
  return rgb2hex(r * (1 - ratio), g * (1 - ratio), b * (1 - ratio))
}

function clearVars(root) {
  injected.forEach(v => root.style.removeProperty(v))
  injected = []
}

function setVars(root, map) {
  Object.entries(map).forEach(([k, v]) => {
    if (v == null) return
    root.style.setProperty(k, v)
    injected.push(k)
  })
}


/** 系统是不是深色偏好 */
const darkQuery = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null
let sysWatcher = null

function applySystemDark() {
  const root = document.documentElement
  if (darkQuery && darkQuery.matches) root.setAttribute('data-dark', '1')
  else root.removeAttribute('data-dark')
}

function watchSystem() {
  if (!darkQuery || sysWatcher) return
  sysWatcher = (e) => {
    if (skin.value !== 'auto') return
    if (e.matches) document.documentElement.setAttribute('data-dark', '1')
    else document.documentElement.removeAttribute('data-dark')
  }
  darkQuery.addEventListener('change', sysWatcher)
}

function stopWatchSystem() {
  if (!darkQuery || !sysWatcher) return
  darkQuery.removeEventListener('change', sysWatcher)
  sysWatcher = null
}

export function applySkin(key, save = true) {
  const t = THEMES.find(x => x.key === key)
  const target = t || THEMES[0]
  skin.value = target.key
  const root = document.documentElement

  clearVars(root)
  root.removeAttribute('data-theme')
  root.removeAttribute('data-bg')
  root.removeAttribute('data-dark')

  if (target.auto) {
    // 跟随系统：清掉强制深色，交给系统偏好
    applySystemDark()
    watchSystem()
  } else if (target.dark) {
    // 强制深色
    stopWatchSystem()
    root.setAttribute('data-dark', '1')
  } else if (target.base) {
    stopWatchSystem()
    // a/b/c 的色板写在 main.css 里
    if (target.key !== 'b') root.setAttribute('data-theme', target.key)
  } else {
    // 插画主题：运行时注入色板 + 背景图
    const p = target.primary
    setVars(root, {
      '--brand-primary': p,
      '--brand-accent': target.accent,
      '--brand-layout': target.layout,
      '--sb-bg': target.sb,
      '--sb-bg2': target.sb2,
      '--sb-text': 'rgba(255,255,255,.72)',
      '--sb-on-bg': p + '55',
      '--sb-on-border': target.accent,
      '--sb-group': 'rgba(255,255,255,.45)',
      '--sb-foot': 'rgba(255,255,255,.40)',
      '--sb-logo-bg': target.accent,
      '--sb-logo-fg': target.sb,
      '--login-bg': `linear-gradient(135deg, ${darken(p, .45)} 0%, ${p} 60%, ${darken(p, .3)} 100%)`,
      '--login-brand-bg': `linear-gradient(135deg, ${p} 0%, ${darken(p, .22)} 100%)`,
      '--selbar-bg': lighten(p, .90),
      '--selbar-line': lighten(p, .70),
      '--el-color-primary': p,
      '--el-color-primary-light-3': lighten(p, .30),
      '--el-color-primary-light-5': lighten(p, .50),
      '--el-color-primary-light-7': lighten(p, .70),
      '--el-color-primary-light-8': lighten(p, .80),
      '--el-color-primary-light-9': lighten(p, .90),
      '--el-color-primary-dark-2': darken(p, .20),
      '--brand-bg-image': `url(${target.bg})`
    })
    root.setAttribute('data-bg', target.key)
  }

  if (save) {
    try { localStorage.setItem(KEY, target.key) } catch (e) { /* 隐私模式忽略 */ }
  }
  skinVersion.value += 1
}

export function initSkin() {
  let saved = 'b'
  try { saved = localStorage.getItem(KEY) || 'b' } catch (e) { /* 忽略 */ }
  applySkin(saved, false)
}

/** 取当前主题的主色，给 echarts 用 */
export function primaryColor() {
  const v = getComputedStyle(document.documentElement)
    .getPropertyValue('--el-color-primary').trim()
  return v || '#1B4F8C'
}
