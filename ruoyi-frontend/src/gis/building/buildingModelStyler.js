import * as THREE from 'three'
import {
  DEFAULT_VIEWER_CONFIG,
  normalizeViewerConfig,
  parseHexColorInt,
  resolveMeshLayerKey
} from './buildingModelConfig'

/**
 * 预处理加载后的建筑 GLB：按 viewerConfig.naming 建立楼层控制器、区域高亮网格、道具与玻璃材质索引
 */
export function prepareBuildingModel(root, rawViewerConfig, { hidePrefixes = [], forMap = false } = {}) {
  const viewerConfig = rawViewerConfig?.naming ? rawViewerConfig : normalizeViewerConfig(rawViewerConfig || DEFAULT_VIEWER_CONFIG)
  const naming = viewerConfig.naming
  const controllers = new Map()
  const prefixMeshes = new Map()
  const zones = new Map()
  const hiddenMapMeshes = []

  for (const layer of viewerConfig.layers) {
    if (layer.controller) {
      const ctrl = root.getObjectByName(layer.controller)
      if (ctrl) controllers.set(layer.key, ctrl)
    }
    if (layer.meshPrefix) {
      prefixMeshes.set(layer.key, [])
    }
  }

  for (const z of viewerConfig.zones) {
    zones.set(z.id, { vols: [], wires: [], props: [] })
  }

  const prefixes = Array.isArray(hidePrefixes) ? hidePrefixes.filter(Boolean) : []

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

    if (naming.zoneVolPrefix && name.startsWith(naming.zoneVolPrefix)) {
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
      for (const z of viewerConfig.zones) {
        if (name.startsWith(`${naming.zoneVolPrefix}${z.id}_`)) {
          zones.get(z.id)?.vols.push(obj)
        }
      }
      return
    }

    if (naming.zoneWirePrefix && name.startsWith(naming.zoneWirePrefix)) {
      obj.castShadow = false
      obj.receiveShadow = false
      obj.material = new THREE.MeshStandardMaterial({
        color: 0xff7a14,
        emissive: 0xff7a14,
        emissiveIntensity: 1.5,
        roughness: 0.25
      })
      for (const z of viewerConfig.zones) {
        if (name.startsWith(`${naming.zoneWirePrefix}${z.id}_`)) {
          zones.get(z.id)?.wires.push(obj)
        }
      }
      return
    }

    if (naming.propPrefix && name.startsWith(naming.propPrefix)) {
      obj.castShadow = !forMap
      obj.receiveShadow = !forMap
      for (const z of viewerConfig.zones) {
        if (name.startsWith(`${naming.propPrefix}${z.id}_`)) {
          zones.get(z.id)?.props.push(obj)
        }
      }
      return
    }

    if (naming.glassMaterialSubstr && matName.includes(naming.glassMaterialSubstr)) {
      obj.castShadow = false
      obj.receiveShadow = false
      if (obj.material) {
        obj.material.transparent = true
        obj.material.depthWrite = false
        obj.material.side = THREE.DoubleSide
        obj.material.opacity =
          naming.glassBlockSubstr && matName.includes(naming.glassBlockSubstr)
            ? Number(naming.glassBlockOpacity ?? 0.5)
            : Number(naming.glassOpacity ?? 0.28)
      }
    } else {
      obj.castShadow = !forMap
      obj.receiveShadow = !forMap
    }
  })

  return {
    root,
    controllers,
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
 * 将区域状态同步应用到 3D 体积围挡、发光线框及道具显隐
 */
export function applyZoneStatusesToModel(
  indexed,
  rawViewerConfig,
  zoneStatuses = {},
  { showAnnotations = true, layerVis = null } = {}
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
    const volColorInt = parseHexColorInt(cfg.volColor, 0xff6b08)
    const edgeColorInt = parseHexColorInt(cfg.edgeColor, 0xff7a14)

    for (const mesh of bundle.vols) {
      const layerOk = isMeshLayerVisible(mesh.name, viewerConfig.layers, layerVis)
      mesh.material.color.setHex(volColorInt)
      mesh.material.emissive.setHex(volColorInt)
      mesh.material.opacity = Number(cfg.volOpacity ?? 0.2)
      mesh.material.emissiveIntensity = 0.65
      mesh.visible = Boolean(showAnnotations && isActive && layerOk && !mesh.userData?.__hiddenOnMap)
    }

    for (const mesh of bundle.wires) {
      const layerOk = isMeshLayerVisible(mesh.name, viewerConfig.layers, layerVis)
      mesh.material.color.setHex(edgeColorInt)
      mesh.material.emissive.setHex(edgeColorInt)
      mesh.material.emissiveIntensity = Number(cfg.emissiveIntensity ?? 1.2)
      mesh.visible = Boolean(showAnnotations && isActive && layerOk && !mesh.userData?.__hiddenOnMap)
    }

    for (const prop of bundle.props) {
      const layerOk = isMeshLayerVisible(prop.name, viewerConfig.layers, layerVis)
      prop.visible = Boolean(showAnnotations && isActive && layerOk && !prop.userData?.__hiddenOnMap)
    }
  }
}

/**
 * 更新具备 pulse 呼吸配置状态的线框自发光强度；返回当前是否存在激活呼吸动画的区域
 */
export function updateZonePulse(indexed, rawViewerConfig, zoneStatuses = {}, elapsedSec = 0) {
  if (!indexed || !indexed.zones) return false
  const viewerConfig = rawViewerConfig?.statuses ? rawViewerConfig : normalizeViewerConfig(rawViewerConfig)
  let hasPulsing = false

  for (const z of viewerConfig.zones) {
    const stKey = zoneStatuses[z.id] || z.defaultStatus || 'NORMAL'
    const cfg = viewerConfig.statuses[stKey]
    if (!cfg || !cfg.active || !cfg.pulse) continue

    const bundle = indexed.zones.get(z.id)
    if (!bundle || bundle.wires.length === 0) continue

    const base = Number(cfg.pulse.base ?? 1.25)
    const amp = Number(cfg.pulse.amplitude ?? 0.45)
    const speed = Number(cfg.pulse.speed ?? 3.0)
    const pulseVal = base + amp * Math.sin(elapsedSec * speed)
    let anyVisible = false
    for (const w of bundle.wires) {
      if (w.visible) {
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
