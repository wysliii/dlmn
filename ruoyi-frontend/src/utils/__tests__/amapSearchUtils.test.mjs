import test from 'node:test'
import assert from 'node:assert/strict'
import {
  parseAmapLocation,
  normalizeAmapPoiList,
  normalizeAmapCityList,
  formatAmapSearchError
} from '../amapSearchUtils.js'

test('parseAmapLocation 兼容 LngLat 对象、普通对象、数组与字符串', () => {
  assert.deepEqual(
    parseAmapLocation({ getLng: () => 121.4737, getLat: () => 31.2304 }),
    { lng: 121.4737, lat: 31.2304 }
  )
  assert.deepEqual(parseAmapLocation({ lng: '116.3974', lat: '39.9092' }), {
    lng: 116.3974,
    lat: 39.9092
  })
  assert.deepEqual(parseAmapLocation([107.09, 41.43]), { lng: 107.09, lat: 41.43 })
  assert.deepEqual(parseAmapLocation('121.5, 31.2'), { lng: 121.5, lat: 31.2 })
  assert.equal(parseAmapLocation(null), null)
  assert.equal(parseAmapLocation('invalid'), null)
  assert.equal(parseAmapLocation([]), null)
})

test('normalizeAmapPoiList 兼容 PlaceSearch 与 AutoComplete、数组 address、去重与缺失坐标', () => {
  const pois = normalizeAmapPoiList([
    {
      id: 'B001',
      name: '张江科学城',
      pname: '上海市',
      cityname: '上海市',
      adname: '浦东新区',
      address: '海科路99号',
      location: { getLng: () => 121.601, getLat: () => 31.201 }
    },
    {
      // 重复条目应去重
      id: 'B001-dup',
      name: '张江科学城',
      pname: '上海市',
      cityname: '上海市',
      adname: '浦东新区',
      address: '海科路99号',
      location: { lng: 121.601, lat: 31.201 }
    },
    {
      // AutoComplete tip，address 为空数组且无坐标
      id: 'TIP002',
      name: '乌拉特后旗政府',
      district: '内蒙古自治区巴彦淖尔市乌拉特后旗',
      address: [],
      location: ''
    },
    {
      // 无名称的条目应被忽略
      id: 'EMPTY',
      name: '   '
    }
  ])

  assert.equal(pois.length, 2)
  assert.deepEqual(pois[0], {
    id: 'B001',
    name: '张江科学城',
    fullAddress: '上海市 浦东新区 海科路99号',
    district: '上海市 浦东新区',
    address: '海科路99号',
    lng: 121.601,
    lat: 31.201,
    hasLocation: true
  })
  assert.deepEqual(pois[1], {
    id: 'TIP002',
    name: '乌拉特后旗政府',
    fullAddress: '内蒙古自治区巴彦淖尔市乌拉特后旗',
    district: '内蒙古自治区巴彦淖尔市乌拉特后旗',
    address: '',
    lng: null,
    lat: null,
    hasLocation: false
  })
})

test('normalizeAmapCityList 规范化多城市消歧列表并去重', () => {
  const cities = normalizeAmapCityList([
    { name: '北京市', adcode: '110000', citycode: '010', count: 42 },
    { name: '北京市', adcode: '110000', citycode: '010', count: 42 },
    { name: '上海市', adcode: '310000', citycode: '021', count: '18' },
    { name: '   ', adcode: '000000' }
  ])
  assert.equal(cities.length, 2)
  assert.deepEqual(cities[0], {
    id: 'city_0_110000',
    name: '北京市',
    adcode: '110000',
    citycode: '010',
    count: 42
  })
  assert.deepEqual(cities[1], {
    id: 'city_2_310000',
    name: '上海市',
    adcode: '310000',
    citycode: '021',
    count: 18
  })
})

test('formatAmapSearchError 返回清晰中文诊断提示及未知错误码', () => {
  assert.match(formatAmapSearchError('timeout', null), /超时/)
  assert.match(formatAmapSearchError('no_data', null), /未找到匹配地点/)
  assert.match(formatAmapSearchError('error', 'INVALID_USER_SCODE'), /安全密钥/)
  assert.match(formatAmapSearchError('error', { info: 'INVALID_USER_SCODE' }), /安全密钥/)
  assert.match(formatAmapSearchError('error', 'INVALID_USER_KEY'), /高德 Key 无效/)
  assert.match(formatAmapSearchError('error', 'USERKEY_PLAT_NOMATCH'), /Web 端/)
  assert.match(formatAmapSearchError('error', 'DAILY_QUERY_OVER_LIMIT'), /配额或并发/)
  assert.match(formatAmapSearchError('error', { message: 'NETWORK_ERR' }), /NETWORK_ERR/)
  assert.match(formatAmapSearchError('error', 'SOME_OTHER_CODE'), /SOME_OTHER_CODE/)
  assert.match(formatAmapSearchError('error', ''), /地点搜索失败/)
})
