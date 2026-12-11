import * as THREE from 'three'
import {
  DEFAULT_VIEWER_CONFIG,
  matchesZoneMesh,
  normalizeViewerConfig,
  parseHexColorInt,
  resolveMeshLayerKey,
  resolveZoneMeshKind
} from './buildingModelConfig'

const _pulseBaseColor = new THREE.Color()
const _pulsePeakColor = new THREE.Color()
const _pulseTmpColor = new THREE.Color()

/**
 * 预处理加载后的建筑 GLB：按 viewerConfig.naming 建立楼层控制器、区域高亮网格、道具与玻璃材质索引
 */
export function prepareBuildingModel(root, rawViewerConfig, { hidePrefixes = [], forMap = false } = {}) {
  const viewerConfig = rawViewerConfig?.naming ? rawViewerConfig : normalizeViewerConfig(rawViewerConfig || DEFAULT_VIEWER_CONFIG)
  const naming = viewerConfig.naming
  const controllers = new Map()
  const layerControllers = new Map()
  const prefixMeshes = new Map()
  const zones = new Map()
  const hiddenMapMeshes = []

  for (const layer of viewerConfig.layers) {
    const ctrlList = []
    if (layer.controller) {
      const ctrl = root.getObjectByName(layer.controller)
      if (ctrl) {
        controllers.set(layer.key, ctrl)
        ctrlList.push(ctrl)
      }
    }
    if (Array.isArray(layer.extraControllers)) {
      for (const extraName of layer.extraControllers) {
        const extraObj = root.getObjectByName(extraName)
        if (extraObj && !ctrlList.includes(extraObj)) {
          ctrlList.push(extraObj)
        }
      }
    }
    if (ctrlList.length > 0) {
      layerControllers.set(layer.key, ctrlList)
    }
    if (layer.meshPrefix) {
      prefixMeshes.set(layer.key, [])
    }
  }

  for (const z of viewerConfig.zones) {
    zones.set(z.id, { vols: [], wires: [], props: [] })
  }

  const prefixes = Array.isArray(hidePrefixes) ? hidePrefixes.filter(Boolean) : []
  const modelOffset = viewerConfig.scene?.modelOffset
  if (Array.isArray(modelOffset) && modelOffset.length >= 3) {
    const ox = Number(modelOffset[0]) || 0
    const oy = Number(modelOffset[1]) || 0
    const oz = Number(modelOffset[2]) || 0
    if (ox !== 0 || oy !== 0 || oz !== 0) {
      root.position.set(ox, oy, oz)
    }
  }

  root.traverse((obj) => {
    if (!obj.isMesh) return
    const name = obj.name || ''
    const matName = obj.material?.name || ''

    for (const layer of viewerConfig.layers) {
      if (layer.meshPrefix && name.startsWith(layer.meshPrefix)) {
        prefixMeshes.get(layer.key)?.push(obj)
      }
    }

    if (prefixes.some((p) => name.startsWith(p))) {
      obj.visible = false
      obj.userData = { ...(obj.userData || {}), __hiddenOnMap: true }
      hiddenMapMeshes.push(obj)
    }

    const zoneKind = resolveZoneMeshKind(name, naming)

    if (zoneKind === 'vol') {
      obj.castShadow = false
      obj.receiveShadow = false
      obj.material = new THREE.MeshStandardMaterial({
        color: 0xff6b08,
        emissive: 0xff6b08,
        emissiveIntensity: 0.65,
        transparent: true,
        opacity: 0.23,
        roughness: 0.3,
        depthWrite: false,
        side: THREE.DoubleSide
      })
      let matched = false
      for (const z of viewerConfig.zones) {
        if (matchesZoneMesh(name, z.id, 'vol', naming)) {
          zones.get(z.id)?.vols.push(obj)
          matched = true
        }
      }
      if (!matched) {
        obj.visible = false
      }
      return
    }

    if (zoneKind === 'wire') {
      obj.castShadow = false
      obj.receiveShadow = false
      obj.material = new THREE.MeshStandardMaterial({
        color: 0xff7a14,
        emissive: 0xff7a14,
        emissiveIntensity: 1.5,
        roughness: 0.25
      })
      let matched = false
      for (const z of viewerConfig.zones) {
        if (matchesZoneMesh(name, z.id, 'wire', naming)) {
          zones.get(z.id)?.wires.push(obj)
          matched = true
        }
      }
      if (!matched) {
        obj.visible = false
      }
      return
    }

    if (zoneKind === 'prop') {
      obj.castShadow = !forMap
      obj.receiveShadow = !forMap
      for (const z of viewerConfig.zones) {
        if (matchesZoneMesh(name, z.id, 'prop', naming)) {
          zones.get(z.id)?.props.push(obj)
        }
      }
      return
    }

    const matList = Array.isArray(obj.material) ? obj.material : obj.material ? [obj.material] : []
    for (const m of matList) {
      if (m && Number(m.transmission) > 0) {
        m.transmission = 0
      }
    }

    if (naming.glassMaterialSubstr && matName.includes(naming.glassMaterialSubstr)) {
      obj.castShadow = false
      obj.receiveShadow = false
      if (obj.material) {
        obj.material.side = THREE.DoubleSide
        if (naming.preserveGlassOpacity) {
          obj.material.transparent = obj.material.opacity < 0.99
          obj.material.depthWrite = obj.material.opacity >= 0.9
        } else {
          obj.material.transparent = true
          obj.material.depthWrite = false
          obj.material.opacity =
            naming.glassBlockSubstr && matName.includes(naming.glassBlockSubstr)
              ? Number(naming.glassBlockOpacity ?? 0.5)
              : Number(naming.glassOpacity ?? 0.28)
        }
      }
    } else {
      obj.castShadow = !forMap
      obj.receiveShadow = !forMap
    }
  })

  return {
    root,
    controllers,
    layerControllers,
    prefixMeshes,
    zones,
    hiddenMapMeshes
  }
}

function isMeshLayerVisible(meshName, layers, layerVis) {
  if (!layerVis) return true
  const layerKey = resolveMeshLayerKey(meshName, layers)
  if (!layerKey) return true
  return layerVis[layerKey] !== false
}

/**
 * 将区域改造情况同步应用到 3D 体积围挡、发光线框、道具显隐及选中轮廓提示
 */
export function applyZoneStatusesToModel(
  indexed,
  rawViewerConfig,
  zoneStatuses = {},
  { showAnnotations = true, layerVis = null, selectedZoneId = null } = {}
) {
  if (!indexed || !indexed.zones) return
  const viewerConfig = rawViewerConfig?.statuses ? rawViewerConfig : normalizeViewerConfig(rawViewerConfig)
  const statuses = viewerConfig.statuses
  const fallbackStatus = statuses.NORMAL || Object.values(statuses)[0]

  for (const z of viewerConfig.zones) {
    const bundle = indexed.zones.get(z.id)
    if (!bundle) continue

    const stKey = zoneStatuses[z.id] || z.defaultStatus || 'NORMAL'
    const cfg = statuses[stKey] || fallbackStatus
    if (!cfg) continue

    const isActive = Boolean(cfg.active)
    const isSelected = Boolean(selectedZoneId && z.id === selectedZoneId)
    const zoneLayerOk = !layerVis || !z.layerKey || layerVis[z.layerKey] !== false
    const volColorInt = parseHexColorInt(cfg.volColor, 0xff6b08)
    const edgeColorInt = parseHexColorInt(cfg.edgeColor, 0xff7a14)
    const baseVolOpacity = Number(cfg.volOpacity ?? 0.2)
    const baseEdgeIntensity = Number(cfg.emissiveIntensity ?? 1.2)

    for (const mesh of bundle.vols) {
      const layerOk = isMeshLayerVisible(mesh.name, viewerConfig.layers, layerVis) && zoneLayerOk
      if (isActive) {
        mesh.material.color.setHex(volColorInt)
        mesh.material.emissive.setHex(volColorInt)
        mesh.material.opacity = isSelected ? Math.min(0.42, baseVolOpacity + 0.08) : baseVolOpacity
        mesh.material.emissiveIntensity = isSelected ? 0.9 : 0.65
        mesh.visible = Boolean(showAnnotations && layerOk && !mesh.userData?.__hiddenOnMap)
      } else if (isSelected) {
        mesh.material.color.setHex(0x38bdf8)
        mesh.material.emissive.setHex(0x38bdf8)
        mesh.material.opacity = 0.14
        mesh.material.emissiveIntensity = 0.35
        mesh.visible = Boolean(layerOk && !mesh.userData?.__hiddenOnMap)
      } else {
        mesh.visible = false
      }
    }

    for (const mesh of bundle.wires) {
      const layerOk = isMeshLayerVisible(mesh.name, viewerConfig.layers, layerVis) && zoneLayerOk
      if (isActive) {
        mesh.material.color.setHex(edgeColorInt)
        mesh.material.emissive.setHex(edgeColorInt)
        mesh.material.emissiveIntensity = isSelected ? baseEdgeIntensity + 0.35 : baseEdgeIntensity
        mesh.visible = Boolean(showAnnotations && layerOk && !mesh.userData?.__hiddenOnMap)
      } else if (isSelected) {
        mesh.material.color.setHex(0x7dd3fc)
        mesh.material.emissive.setHex(0x7dd3fc)
        mesh.material.emissiveIntensity = 1.15
        mesh.visible = Boolean(layerOk && !mesh.userData?.__hiddenOnMap)
      } else {
        mesh.visible = false
      }
    }

    for (const prop of bundle.props) {
      const layerOk = isMeshLayerVisible(prop.name, viewerConfig.layers, layerVis) && zoneLayerOk
      prop.visible = Boolean(showAnnotations && isActive && layerOk && !prop.userData?.__hiddenOnMap)
    }
  }
}

/**
 * 更新具备 pulse 呼吸配置状态的线框与体积盒自发光/透明度闪动；返回当前是否存在激活呼吸动画的区域
 */
export function updateZonePulse(
  indexed,
  rawViewerConfig,
  zoneStatuses = {},
  elapsedSec = 0,
  { showcaseFlash = false } = {}
) {
  if (!indexed || !indexed.zones) return false
  const viewerConfig = rawViewerConfig?.statuses ? rawViewerConfig : normalizeViewerConfig(rawViewerConfig)
  let hasPulsing = false

  for (const z of viewerConfig.zones) {
    const stKey = zoneStatuses[z.id] || z.defaultStatus || 'NORMAL'
    const cfg = viewerConfig.statuses[stKey]
    if (!cfg || !cfg.active || (!cfg.pulse && !showcaseFlash)) continue

    const bundle = indexed.zones.get(z.id)
    if (!bundle || (bundle.wires.length === 0 && bundle.vols.length === 0)) continue

    const base = Number(cfg.pulse?.base ?? 1.75)
    const amp = Number(cfg.pulse?.amplitude ?? 0.95)
    const speed = Number(cfg.pulse?.speed ?? 4.5)
    const volColorInt = parseHexColorInt(cfg.volColor, 0xff3b00)
    const edgeColorInt = parseHexColorInt(cfg.edgeColor, 0xff6a00)
    const baseVolOpacity = Number(cfg.volOpacity ?? 0.36)

    let anyVisible = false
    if (showcaseFlash) {
      const flash = Math.pow(0.5 + 0.5 * Math.sin(elapsedSec * speed * 1.85), 1.4)
      for (const v of bundle.vols) {
        if (!v.visible) continue
        _pulseBaseColor.setHex(volColorInt)
        _pulsePeakColor.setHex(0xffd426)
        _pulseTmpColor.copy(_pulseBaseColor).lerp(_pulsePeakColor, flash)
        v.material.emissive.copy(_pulseTmpColor)
        v.material.opacity = Math.min(0.68, 0.22 + 0.42 * flash)
        v.material.emissiveIntensity = 0.7 + 1.8 * flash
        anyVisible = true
      }
      for (const w of bundle.wires) {
        if (!w.visible) continue
        _pulseBaseColor.setHex(edgeColorInt)
        _pulsePeakColor.setHex(0xffe14d)
        _pulseTmpColor.copy(_pulseBaseColor).lerp(_pulsePeakColor, flash)
        w.material.emissive.copy(_pulseTmpColor)
        w.material.emissiveIntensity = 1.4 + 2.8 * flash
        anyVisible = true
      }
    } else {
      const rawSin = Math.sin(elapsedSec * speed)
      const wave = 0.5 + 0.5 * rawSin
      const pulseVal = base + amp * rawSin
      for (const v of bundle.vols) {
        if (!v.visible) continue
        v.material.emissive.setHex(volColorInt)
        v.material.opacity = Math.min(0.6, baseVolOpacity * (0.78 + 0.36 * wave))
        v.material.emissiveIntensity = 0.75 + 0.55 * wave
        anyVisible = true
      }
      for (const w of bundle.wires) {
        if (!w.visible) continue
        w.material.emissive.setHex(edgeColorInt)
        w.material.emissiveIntensity = pulseVal
        anyVisible = true
      }
    }

    if (anyVisible) hasPulsing = true
  }

  return hasPulsing
}

export function disposeThreeObject(root) {
  if (!root) return
  root.traverse((obj) => {
    if (obj.geometry) {
      obj.geometry.dispose()
    }
    if (obj.material) {
      const mats = Array.isArray(obj.material) ? obj.material : [obj.material]
      for (const mat of mats) {
        for (const key of Object.keys(mat)) {
          if (mat[key] && mat[key].isTexture) {
            mat[key].dispose()
          }
        }
        mat.dispose()
      }
    }
  })
}

/**
 * 仅释放克隆实例自建的材质/几何体/贴图，保留与缓存 GLB 模板共享的 GPU 资源，避免提前销毁模板导致其他实例变黑
 */
export function disposeClonedThreeObject(root, sharedTemplate) {
  if (!root) return
  if (!sharedTemplate) {
    disposeThreeObject(root)
    return
  }
  const sharedGeos = new Set()
  const sharedMats = new Set()
  const sharedTexs = new Set()
  sharedTemplate.traverse((obj) => {
    if (obj.geometry) sharedGeos.add(obj.geometry)
    if (obj.material) {
      const mats = Array.isArray(obj.material) ? obj.material : [obj.material]
      for (const mat of mats) {
        sharedMats.add(mat)
        for (const key of Object.keys(mat)) {
          if (mat[key] && mat[key].isTexture) {
            sharedTexs.add(mat[key])
          }
        }
      }
    }
  })
  root.traverse((obj) => {
    if (obj.geometry && !sharedGeos.has(obj.geometry)) {
      obj.geometry.dispose()
    }
    if (obj.material) {
      const mats = Array.isArray(obj.material) ? obj.material : [obj.material]
      for (const mat of mats) {
        if (sharedMats.has(mat)) continue
        for (const key of Object.keys(mat)) {
          if (mat[key] && mat[key].isTexture && !sharedTexs.has(mat[key])) {
            mat[key].dispose()
          }
        }
        mat.dispose()
      }
    }
  })
}
