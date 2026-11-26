import test from 'node:test'
import assert from 'node:assert/strict'
import {
  safeGetStorageItem,
  safeReadJsonStorage,
  safeRemoveStorageItem,
  safeSetStorageItem
} from '../storageUtils.js'

function createQuotaStorage(limitChars, initialEntries = {}) {
  const map = new Map(Object.entries(initialEntries))
  const totalChars = () => {
    let sum = 0
    for (const [k, v] of map.entries()) {
      sum += k.length + String(v).length
    }
    return sum
  }
  return {
    get length() {
      return map.size
    },
    key(i) {
      return Array.from(map.keys())[i] ?? null
    },
    getItem(k) {
      return map.has(k) ? map.get(k) : null
    },
    setItem(k, v) {
      const val = String(v)
      const prevLen = map.has(k) ? k.length + String(map.get(k)).length : 0
      const nextTotal = totalChars() - prevLen + k.length + val.length
      if (nextTotal > limitChars) {
        const err = new Error(`Failed to execute 'setItem' on 'Storage': Setting the value of '${k}' exceeded the quota.`)
        err.name = 'QuotaExceededError'
        throw err
      }
      map.set(k, val)
    },
    removeItem(k) {
      map.delete(k)
    },
    _dump() {
      return Object.fromEntries(map.entries())
    }
  }
}

test('critical auth/menu write evicts bulky SCADA/PV caches and succeeds without touching critical keys', () => {
  const storage = createQuotaStorage(1000, {
    ry_loadsim_token: 'jwt-abc-123',
    ry_loadsim_project_id: '25',
    ry_loadsim_scada_diagram_v3_10: 'A'.repeat(250),
    ry_loadsim_scada_diagram_v5_11: 'B'.repeat(450),
    ry_loadsim_pv_storage_11: 'C'.repeat(200)
  })

  const menusJson = JSON.stringify(
    Array.from({ length: 6 }, (_, i) => ({ menuId: i + 1, menuName: `菜单-${i}`, path: `/m/${i}` }))
  )
  const ok = safeSetStorageItem('ry_loadsim_menus', menusJson, { critical: true, storage })
  assert.equal(ok, true)
  assert.equal(safeGetStorageItem('ry_loadsim_token', '', storage), 'jwt-abc-123')
  assert.equal(safeGetStorageItem('ry_loadsim_project_id', '', storage), '25')
  assert.deepEqual(safeReadJsonStorage('ry_loadsim_menus', [], storage).length, 6)
  assert.equal(storage.getItem('ry_loadsim_scada_diagram_v3_10'), null)
})

test('oversized non-critical SCADA write fails cleanly without throwing and protects auth keys', () => {
  const storage = createQuotaStorage(300, {
    ry_loadsim_token: 'jwt-keep',
    ry_loadsim_menus: '[{"menuId":1}]',
    ry_loadsim_scada_diagram_v5_8: 'Z'.repeat(80)
  })

  const hugeScada = 'X'.repeat(400)
  const ok = safeSetStorageItem('ry_loadsim_scada_diagram_v5_8', hugeScada, { critical: false, storage })
  assert.equal(ok, false)
  assert.equal(storage.getItem('ry_loadsim_token'), 'jwt-keep')
  assert.equal(storage.getItem('ry_loadsim_menus'), '[{"menuId":1}]')
  assert.equal(storage.getItem('ry_loadsim_scada_diagram_v5_8'), null)
})

test('safeReadJsonStorage handles corrupt JSON and safeRemoveStorageItem works safely', () => {
  const storage = createQuotaStorage(500, { broken_json: '{bad-json' })
  assert.deepEqual(safeReadJsonStorage('broken_json', [], storage), [])
  safeRemoveStorageItem('broken_json', storage)
  assert.equal(storage.getItem('broken_json'), null)
})
