/**
 * 表格列宽：可独立拖动、可记住。
 *
 * 用法（每个表格一份）：
 *   const { tableRef, fillerW, w, onColDrag, initColWidth } =
 *     useColWidth('ledger-colw', { '发票号码': 174, '开票日期': 104 })
 *   模板：
 *     <el-table :fit="false" ref="tableRef" @header-dragend="onColDrag">
 *       <el-table-column label="发票号码" :width="w('发票号码', 174)" />
 *       ...
 *       <el-table-column :width="fillerW" label="" />
 */
import { nextTick, onBeforeUnmount, ref } from 'vue'

export function useColWidth(storageKey, defaults, flexKey) {
  const colW = ref({ ...defaults })
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey) || '{}')
    Object.keys(defaults).forEach((k) => {
      if (typeof saved[k] === 'number' && saved[k] > 24) colW.value[k] = saved[k]
    })
  } catch (e) {
    /* 忽略 */
  }

  const tableRef = ref(null)
  const fillerW = ref(80)

  /** 取某列宽度（记过就用记的，否则用默认） */
  function w(key, def) {
    return colW.value[key] ?? def ?? defaults[key] ?? 80
  }

  /** 弹性列的宽度（剩余空间都给它） */
  const flexWidth = ref(0)

  /** 取列宽：弹性列用算出来的宽度 */
  function cw(key, def) {
    if (flexKey && key === flexKey && flexWidth.value > 0) return flexWidth.value
    return w(key, def)
  }

  /** 剩余空间分给弹性列；没有弹性列就交给隐形占位列 */
  function calcFiller() {
    const el = tableRef.value?.$el
    if (!el) return
    const ths = [...el.querySelectorAll('.el-table__header-wrapper th')]
      .filter((th) => !th.classList.contains('filler-col'))
    if (flexKey) {
      const others = ths.filter((th) => {
        const idx = th.cellIndex
        const col = tableRef.value?.columns?.[idx]
        return (col?.label || '') !== flexKey
      })
      const sum = others.reduce((s, th) => s + th.getBoundingClientRect().width, 0)
      const avail = el.clientWidth - 2
      flexWidth.value = Math.max(defaults[flexKey] || 80, Math.round(avail - sum))
      fillerW.value = 1
    } else {
      const sum = ths.reduce((s, th) => s + th.getBoundingClientRect().width, 0)
      fillerW.value = Math.max(1, Math.round(el.clientWidth - 2 - sum))
    }
  }

  /** 列头拖完：存宽度、重算占位 */
  function onColDrag(newWidth, oldWidth, column) {
    const key = column?.property || column?.label
    if (key && defaults[key] !== undefined) {
      colW.value[key] = Math.round(newWidth)
      try {
        localStorage.setItem(storageKey, JSON.stringify(colW.value))
      } catch (e) {
        /* 忽略 */
      }
    }
    nextTick(() => {
      calcFiller()
      setTimeout(calcFiller, 60)
    })
  }

  /** 挂载时调一次；窗口变化时重算 */
  function initColWidth() {
    nextTick(calcFiller)
    setTimeout(calcFiller, 120)
    window.addEventListener('resize', calcFiller)
    onBeforeUnmount(() => window.removeEventListener('resize', calcFiller))
  }

  return { colW, tableRef, fillerW, w, cw, flexWidth, onColDrag, initColWidth, calcFiller }
}
