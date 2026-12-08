import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js'
import { DRACOLoader } from 'three/examples/jsm/loaders/DRACOLoader.js'
import { normalizeDracoDecoderPath } from './buildingModelConfig'

export const DEFAULT_DRACO_DECODER_PATH = '/draco/gltf/'

export function normalizeDracoPath(rawPath) {
  return normalizeDracoDecoderPath(rawPath, DEFAULT_DRACO_DECODER_PATH)
}

/**
 * 创建带离线 Draco 解码器的 GLTFLoader 包装对象，dispose() 时释放 Worker
 */
export function createBuildingGltfLoader({ dracoDecoderPath = DEFAULT_DRACO_DECODER_PATH } = {}) {
  const dracoLoader = new DRACOLoader()
  dracoLoader.setDecoderPath(normalizeDracoPath(dracoDecoderPath))

  const loader = new GLTFLoader()
  loader.setDRACOLoader(dracoLoader)

  return {
    loader,
    dracoLoader,
    dispose() {
      dracoLoader.dispose()
    }
  }
}
