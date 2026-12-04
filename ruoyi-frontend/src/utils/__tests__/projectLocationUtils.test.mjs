import test from 'node:test'
import assert from 'node:assert/strict'
import {
  PROJECT_CITY_PRESETS,
  hasValidProjectCoords,
  formatProjectLocationSummary,
  extractAddressFromAmapRegeocode,
  parseDistrictTextToParts,
  resolveInitialCoordsForModule
} from '../projectLocationUtils.js'

test('PROJECT_CITY_PRESETS 包含乌拉特后旗等核心工程区域预设', () => {
  assert.ok(PROJECT_CITY_PRESETS.length >= 20)
  const wlh = PROJECT_CITY_PRESETS.find((c) => c.key === 'wulatehouqi')
  assert.ok(wlh)
  assert.equal(wlh.provinceName, '内蒙古自治区')
  assert.equal(wlh.cityName, '巴彦淖尔市')
  assert.equal(wlh.districtName, '乌拉特后旗')
  assert.equal(wlh.lon, 107.0714)
  assert.equal(wlh.lat, 41.0846)
})

test('hasValidProjectCoords 正确校验合法与缺失/越界坐标', () => {
  assert.equal(hasValidProjectCoords({ longitude: 107.0714, latitude: 41.0846 }), true)
  assert.equal(hasValidProjectCoords({ longitude: '111.7492', latitude: '40.8426' }), true)
  assert.equal(hasValidProjectCoords({ longitude: null, latitude: 40.8 }), false)
  assert.equal(hasValidProjectCoords({ longitude: '', latitude: '' }), false)
  assert.equal(hasValidProjectCoords({ longitude: 185, latitude: 40 }), false)
  assert.equal(hasValidProjectCoords({ longitude: 110, latitude: -95 }), false)
  assert.equal(hasValidProjectCoords(null), false)
})

test('formatProjectLocationSummary 优先去重拼接省市区并支持地址与台区回退', () => {
  assert.equal(
    formatProjectLocationSummary({
      provinceName: '内蒙古自治区',
      cityName: '巴彦淖尔市',
      districtName: '乌拉特后旗'
    }),
    '内蒙古自治区 / 巴彦淖尔市 / 乌拉特后旗'
  )
  assert.equal(
    formatProjectLocationSummary({
      provinceName: '北京市',
      cityName: '北京市',
      districtName: '海淀区'
    }),
    '北京市 / 海淀区'
  )
  assert.equal(
    formatProjectLocationSummary({
      locationAddress: '赛乌素镇产业园1号楼',
      regionName: '备用台区'
    }),
    '赛乌素镇产业园1号楼'
  )
  assert.equal(formatProjectLocationSummary({ regionName: '中心城区配网' }), '中心城区配网')
})

test('extractAddressFromAmapRegeocode 兼容高德直辖市空 city 字段与详细地址提取', () => {
  assert.deepEqual(
    extractAddressFromAmapRegeocode({
      formattedAddress: '上海市浦东新区海科路99号',
      addressComponent: {
        province: '上海市',
        city: [],
        district: '浦东新区'
      }
    }),
    {
      provinceName: '上海市',
      cityName: '上海市',
      districtName: '浦东新区',
      locationAddress: '上海市浦东新区海科路99号'
    }
  )

  assert.deepEqual(
    extractAddressFromAmapRegeocode({
      formattedAddress: '内蒙古自治区巴彦淖尔市乌拉特后旗巴音宝力格镇',
      addressComponent: {
        province: '内蒙古自治区',
        city: '巴彦淖尔市',
        district: '乌拉特后旗'
      }
    }),
    {
      provinceName: '内蒙古自治区',
      cityName: '巴彦淖尔市',
      districtName: '乌拉特后旗',
      locationAddress: '内蒙古自治区巴彦淖尔市乌拉特后旗巴音宝力格镇'
    }
  )
})

test('parseDistrictTextToParts 解析连续区划文本与空格分隔区划文本', () => {
  assert.deepEqual(parseDistrictTextToParts('内蒙古自治区巴彦淖尔市乌拉特后旗'), {
    provinceName: '内蒙古自治区',
    cityName: '巴彦淖尔市',
    districtName: '乌拉特后旗'
  })
  assert.deepEqual(parseDistrictTextToParts('上海市 浦东新区'), {
    provinceName: '上海市',
    cityName: '上海市',
    districtName: '浦东新区'
  })
})

test('resolveInitialCoordsForModule 按 SAVED > PROJECT > FALLBACK 优先级返回坐标', () => {
  const proj = { longitude: 107.0714, latitude: 41.0846 }
  assert.deepEqual(
    resolveInitialCoordsForModule({ savedCoords: { lon: 121.4737, lat: 31.2304 }, project: proj }),
    { lon: 121.4737, lat: 31.2304, source: 'SAVED' }
  )
  assert.deepEqual(resolveInitialCoordsForModule({ savedCoords: null, project: proj }), {
    lon: 107.0714,
    lat: 41.0846,
    source: 'PROJECT'
  })
  assert.deepEqual(
    resolveInitialCoordsForModule({
      savedCoords: null,
      project: { longitude: null, latitude: null },
      fallback: { lon: 111.7492, lat: 40.8426 }
    }),
    { lon: 111.7492, lat: 40.8426, source: 'FALLBACK' }
  )
})
