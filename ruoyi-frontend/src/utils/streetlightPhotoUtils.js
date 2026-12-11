/**
 * 零依赖浏览器端照片压缩与无遮挡底栏水印工具
 * - 长边压缩至 1280px，JPEG 0.78 质量（约 250~450KB），大幅省 4G 流量与服务器磁盘
 * - 水印绘制在图片底部新增的独立深色信息条上，绝不遮挡配电箱铭牌与接线细节
 */

function formatTimestamp(date = new Date()) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function loadImageFromFile(file) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      URL.revokeObjectURL(url)
      resolve(img)
    }
    img.onerror = (err) => {
      URL.revokeObjectURL(url)
      reject(err || new Error('无法解码所选照片'))
    }
    img.src = url
  })
}

export async function compressAndWatermarkPhoto(file, meta = {}) {
  const maxLongEdge = meta.maxLongEdge || 1280
  const quality = meta.quality || 0.78
  const img = await loadImageFromFile(file)

  const srcW = img.naturalWidth || img.width
  const srcH = img.naturalHeight || img.height
  const scale = Math.min(1, maxLongEdge / Math.max(srcW, srcH))
  const targetW = Math.max(320, Math.round(srcW * scale))
  const targetH = Math.max(240, Math.round(srcH * scale))

  // 底部独立信息黑条（不遮盖照片主体）
  const barHeight = Math.max(54, Math.round(targetW * 0.055))
  const canvas = document.createElement('canvas')
  canvas.width = targetW
  canvas.height = targetH + barHeight
  const ctx = canvas.getContext('2d')

  ctx.fillStyle = '#0f172a'
  ctx.fillRect(0, 0, canvas.width, canvas.height)
  ctx.drawImage(img, 0, 0, targetW, targetH)

  // 信息条分隔线
  ctx.fillStyle = '#38bdf8'
  ctx.fillRect(0, targetH, targetW, 2)

  const line1Parts = []
  if (meta.roadName) line1Parts.push(meta.roadName)
  if (meta.code) line1Parts.push(meta.code)
  if (meta.tagLabel) line1Parts.push(`[${meta.tagLabel}]`)
  const line1 = line1Parts.join(' · ') || '市政路灯现场普查留底'

  const coordText =
    Number.isFinite(Number(meta.longitude)) && Number.isFinite(Number(meta.latitude))
      ? `WGS84: ${Number(meta.longitude).toFixed(6)}, ${Number(meta.latitude).toFixed(6)}`
      : 'WGS84: 待纠偏'
  const timeText = formatTimestamp(meta.takenAt || new Date())
  const surveyorText = meta.surveyorName ? `普查员: ${meta.surveyorName}` : ''
  const line2 = [coordText, timeText, surveyorText].filter(Boolean).join('  |  ')

  const fontSize1 = Math.max(13, Math.round(barHeight * 0.30))
  const fontSize2 = Math.max(11, Math.round(barHeight * 0.24))
  ctx.fillStyle = '#f8fafc'
  ctx.font = `600 ${fontSize1}px -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif`
  ctx.fillText(line1, 14, targetH + Math.round(barHeight * 0.44), targetW - 28)

  ctx.fillStyle = '#cbd5e1'
  ctx.font = `400 ${fontSize2}px ui-monospace, SFMono-Regular, Menlo, monospace`
  ctx.fillText(line2, 14, targetH + Math.round(barHeight * 0.82), targetW - 28)

  const blob = await new Promise((resolve, reject) => {
    canvas.toBlob(
      (b) => {
        if (b) resolve(b)
        else reject(new Error('Canvas 生成压缩图片失败'))
      },
      'image/jpeg',
      quality
    )
  })
  const cleanCode = String(meta.code || 'photo').replace(/[^a-zA-Z0-9_\u4e00-\u9fa5-]/g, '_')
  const fileName = `${cleanCode}_${meta.photoTag || 'general'}_${Date.now()}.jpg`
  return {
    blob,
    fileName,
    width: canvas.width,
    height: canvas.height,
    size: blob.size
  }
}
