/* ------------------------------------------------------------------
   三个微交互的重写版（按平台主题）
   纯原生 JS，不依赖框架；每个都能独立初始化。
   ------------------------------------------------------------------ */
(function () {
  'use strict'

  /* ============================================================
     1. 乐观开关：先翻，后台保存；慢则转圈，失败回滚 + 重试
     ============================================================ */
  function optimisticSwitch(root, opts) {
    const o = Object.assign({ on: false, latency: 500, fail: false }, opts || {})
    const sw = root.querySelector('.rs-osw-sw')
    const msg = root.querySelector('.rs-osw-msg')
    const spin = root.querySelector('.rs-osw-spin')

    let on = !!o.on
    let saving = false
    let pendingTimer = null

    function paint() {
      root.dataset.on = String(on)
      root.dataset.pending = String(saving)
      sw.setAttribute('aria-checked', String(on))
    }

    function say(text, failed) {
      root.dataset.failed = String(!!failed)
      msg.innerHTML = text
    }

    function save() {
      saving = true
      paint()
      // 300ms 内保存完就不显示转圈，避免闪
      pendingTimer = setTimeout(function () { spin.style.opacity = '1' }, 300)

      setTimeout(function () {
        clearTimeout(pendingTimer)
        spin.style.opacity = '0'
        saving = false
        if (o.fail) {
          on = !on                      // 回滚
          paint()
          say('保存失败，<u data-retry>重试</u>', true)
          const r = msg.querySelector('[data-retry]')
          if (r) r.onclick = function () { o.fail = false; say('已重试…'); toggle() }
        } else {
          paint()
          say(on ? '已保存' : '已取消')
        }
      }, o.latency)
    }

    function toggle() {
      if (saving) return
      on = !on                          // 乐观翻转
      paint()
      say('保存中…')
      save()
    }

    sw.addEventListener('click', toggle)
    sw.addEventListener('keydown', function (e) {
      if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); toggle() }
    })
    paint()
    say(on ? '已报销' : '未报销')

    return {
      setFail: function (v) { o.fail = v },
      setLatency: function (v) { o.latency = v }
    }
  }

  /* ============================================================
     2. 防误触开关：按住往右拖过 65% 才生效，松手回弹
     ============================================================ */
  function guardedSwitch(root, opts) {
    const o = Object.assign({ on: false, threshold: 0.65 }, opts || {})
    const track = root.classList.contains('rs-gsw') ? root : root.querySelector('.rs-gsw')
    const knob = track.querySelector('i')
    const hint = track.querySelector('.rs-gsw-hint')

    const MAX = 32          // 可拖动的像素距离（58 - 20 - 左右各 2）
    let on = !!o.on
    let dragging = false
    let startX = 0
    let offset = 0

    function paint() {
      track.dataset.on = String(on)
      if (hint) hint.textContent = on ? '已生效' : '按住往右拖'
    }

    function setKnob(px, animate) {
      knob.style.transition = animate ? '' : 'none'
      knob.style.left = (2 + Math.max(0, Math.min(MAX, px))) + 'px'
    }

    function down(e) {
      dragging = true
      startX = (e.touches ? e.touches[0].clientX : e.clientX) - (on ? MAX : 0)
      track.classList.add('dragging')
      knob.style.transition = 'none'
      document.addEventListener('mousemove', move)
      document.addEventListener('mouseup', up)
      document.addEventListener('touchmove', move, { passive: false })
      document.addEventListener('touchend', up)
      e.preventDefault()
    }

    function move(e) {
      if (!dragging) return
      const x = e.touches ? e.touches[0].clientX : e.clientX
      offset = Math.max(0, Math.min(MAX, x - startX))
      setKnob(offset, false)
      if (e.touches) e.preventDefault()
    }

    function up() {
      if (!dragging) return
      dragging = false
      track.classList.remove('dragging')
      document.removeEventListener('mousemove', move)
      document.removeEventListener('mouseup', up)
      document.removeEventListener('touchmove', move)
      document.removeEventListener('touchend', up)

      if (offset / MAX >= o.threshold) {
        on = true
      } else if (offset > 6 && on) {
        on = false                 // 往回拖过 65% 就关
      }
      offset = 0
      setKnob(on ? MAX : 0, true)
      paint()
    }

    knob.addEventListener('mousedown', down)
    knob.addEventListener('touchstart', down, { passive: false })
    paint()

    return { isOn: function () { return on } }
  }

  /* ============================================================
     3. 进度条：带「第几张 / 总共」的文字，完成后变绿
     ============================================================ */
  function progressBar(root, opts) {
    const o = Object.assign({ label: '查验', unit: '张', total: 42 }, opts || {})
    const bar = root.querySelector('.rs-prog-bar i')
    const meta = root.querySelector('.rs-prog-meta')
    const text = meta.querySelector('.rs-prog-text')
    const pct = meta.querySelector('.rs-prog-pct')

    let done = 0
    let timer = null

    function paint() {
      const p = o.total ? Math.round((done / o.total) * 100) : 0
      bar.style.width = p + '%'
      pct.textContent = p + '%'
      text.textContent = done >= o.total
        ? o.label + '完成　共 ' + o.total + ' ' + o.unit
        : o.label + '中　第 ' + done + ' / ' + o.total + ' ' + o.unit
      root.classList.toggle('done', done >= o.total)
    }

    function start(speed) {
      stop()
      done = 0
      paint()
      timer = setInterval(function () {
        done = Math.min(o.total, done + 1 + Math.floor(Math.random() * 2))
        paint()
        if (done >= o.total) stop()
      }, speed || 90)
    }

    function stop() {
      if (timer) clearInterval(timer)
      timer = null
    }

    paint()
    return { start: start, stop: stop }
  }

  window.RS = { optimisticSwitch: optimisticSwitch, guardedSwitch: guardedSwitch, progressBar: progressBar }
})()
