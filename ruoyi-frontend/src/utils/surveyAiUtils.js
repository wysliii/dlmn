/**
 * 收资表 AI 预填 Diff 筛选、选中统计与业主补数清单纯函数工具
 */

export const SURVEY_AI_SUPPORTED_EXTS = [
  'jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp',
  'pdf', 'docx', 'xlsx', 'xls', 'csv', 'txt', 'md', 'json'
]

export function isSurveyAiSupportedFile(fileName) {
  const s = String(fileName || '').trim()
  const idx = s.lastIndexOf('.')
  if (idx < 0 || idx === s.length - 1) return false
  return SURVEY_AI_SUPPORTED_EXTS.includes(s.slice(idx + 1).toLowerCase())
}

export function filterProposals(proposals, { sectionKey = '', actionFilter = 'ALL', keyword = '', showSame = false } = {}) {
  const kw = String(keyword || '').trim().toLowerCase()
  return (Array.isArray(proposals) ? proposals : []).filter((p) => {
    if (!p) return false
    if (!showSame && p.action === 'SAME') return false
    if (sectionKey && p.sectionKey !== sectionKey) return false
    if (actionFilter === 'FILL' && p.action !== 'FILL') return false
    if (actionFilter === 'OVERWRITE' && p.action !== 'OVERWRITE') return false
    if (actionFilter === 'MERGE_LIST' && p.action !== 'MERGE_LIST') return false
    if (actionFilter === 'HIGH_CONF' && Number(p.confidence || 0) < 0.8) return false
    if (kw) {
      const hay = [
        p.fieldLabel,
        p.fieldKey,
        p.sectionLabel,
        p.currentDisplay,
        p.proposedDisplay,
        p.evidence
      ]
        .filter(Boolean)
        .join(' ')
        .toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
}

export function summarizeProposalSelection(proposals, selectedIds) {
  const idSet = new Set(Array.isArray(selectedIds) ? selectedIds : [])
  let total = 0
  let fillCount = 0
  let overwriteCount = 0
  let mergeListCount = 0
  for (const p of Array.isArray(proposals) ? proposals : []) {
    if (!p || !idSet.has(p.id)) continue
    total++
    if (p.action === 'FILL') fillCount++
    else if (p.action === 'OVERWRITE') overwriteCount++
    else if (p.action === 'MERGE_LIST') mergeListCount++
  }
  return { total, fillCount, overwriteCount, mergeListCount }
}

export function formatOwnerMissingChecklistText({
  projectName = '贵单位',
  templateShortLabel = '',
  missingItems = [],
  conflicts = [],
  includeConflicts = true
} = {}) {
  const lines = []
  const titleSuffix = templateShortLabel ? `（${templateShortLabel}）` : ''
  lines.push(`您好！为推进「${projectName}」综合能源托管前期评估${titleSuffix}，目前还需协助补充/核实以下资料：`)

  const items = Array.isArray(missingItems) ? missingItems.filter((i) => i && i.itemLabel) : []
  if (items.length > 0) {
    const groups = new Map()
    for (const it of items) {
      const sec = it.section || '其他补充项'
      if (!groups.has(sec)) groups.set(sec, [])
      groups.get(sec).push(it)
    }
    lines.push('')
    lines.push('【一、待补充资料清单】')
    let idx = 1
    for (const [sec, list] of groups.entries()) {
      lines.push(`${sec}：`)
      for (const it of list) {
        const guide = it.guideText ? `（${it.guideText}）` : ''
        lines.push(`  ${idx++}. ${it.itemLabel}${guide}`)
      }
    }
  } else {
    lines.push('')
    lines.push('【一、待补充资料清单】')
    lines.push('  当前结构化收资条目已基本齐备！')
  }

  const confList = Array.isArray(conflicts) ? conflicts.filter((c) => c && (c.title || c.message)) : []
  if (includeConflicts && confList.length > 0) {
    lines.push('')
    lines.push('【二、需协助复核确认的数据疑问】')
    let ci = 1
    for (const c of confList) {
      const sevLabel = c.severity === 'HIGH' ? '重要' : (c.severity === 'LOW' ? '提示' : '核实')
      const head = c.title ? `${c.title}：` : ''
      lines.push(`  ${ci++}. [${sevLabel}] ${head}${c.message || ''}`)
    }
  }

  lines.push('')
  lines.push('如已有电子版账单、word/excel 说明或手机拍照铭牌，直接发我即可，我方将协助整理核对。感谢配合！')
  return lines.join('\n')
}
