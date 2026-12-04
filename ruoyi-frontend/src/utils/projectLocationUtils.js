/**
 * 项目地理位置（省市区/详细地址/WGS-84 经纬度）工具函数
 */

export const PROJECT_CITY_PRESETS = [
  {
    key: 'wulatehouqi',
    provinceName: '内蒙古自治区',
    cityName: '巴彦淖尔市',
    districtName: '乌拉特后旗',
    locationAddress: '内蒙古自治区巴彦淖尔市乌拉特后旗',
    lon: 107.0714,
    lat: 41.0846
  },
  {
    key: 'bayannur',
    provinceName: '内蒙古自治区',
    cityName: '巴彦淖尔市',
    districtName: '临河区',
    locationAddress: '内蒙古自治区巴彦淖尔市',
    lon: 107.3877,
    lat: 40.7432
  },
  {
    key: 'hohhot',
    provinceName: '内蒙古自治区',
    cityName: '呼和浩特市',
    districtName: '新城区',
    locationAddress: '内蒙古自治区呼和浩特市',
    lon: 111.7492,
    lat: 40.8426
  },
  {
    key: 'baotou',
    provinceName: '内蒙古自治区',
    cityName: '包头市',
    districtName: '昆都仑区',
    locationAddress: '内蒙古自治区包头市',
    lon: 109.8404,
    lat: 40.6574
  },
  {
    key: 'ordos',
    provinceName: '内蒙古自治区',
    cityName: '鄂尔多斯市',
    districtName: '康巴什区',
    locationAddress: '内蒙古自治区鄂尔多斯市',
    lon: 109.7813,
    lat: 39.6083
  },
  {
    key: 'wuhai',
    provinceName: '内蒙古自治区',
    cityName: '乌海市',
    districtName: '海勃湾区',
    locationAddress: '内蒙古自治区乌海市',
    lon: 106.7942,
    lat: 39.655
  },
  {
    key: 'yinchuan',
    provinceName: '宁夏回族自治区',
    cityName: '银川市',
    districtName: '金凤区',
    locationAddress: '宁夏回族自治区银川市',
    lon: 106.2309,
    lat: 38.4872
  },
  {
    key: 'beijing',
    provinceName: '北京市',
    cityName: '北京市',
    districtName: '朝阳区',
    locationAddress: '北京市',
    lon: 116.4074,
    lat: 39.9042
  },
  {
    key: 'shanghai',
    provinceName: '上海市',
    cityName: '上海市',
    districtName: '浦东新区',
    locationAddress: '上海市',
    lon: 121.4737,
    lat: 31.2304
  },
  {
    key: 'guangzhou',
    provinceName: '广东省',
    cityName: '广州市',
    districtName: '天河区',
    locationAddress: '广东省广州市',
    lon: 113.2644,
    lat: 23.1291
  },
  {
    key: 'shenzhen',
    provinceName: '广东省',
    cityName: '深圳市',
    districtName: '南山区',
    locationAddress: '广东省深圳市',
    lon: 114.0579,
    lat: 22.5431
  },
  {
    key: 'hangzhou',
    provinceName: '浙江省',
    cityName: '杭州市',
    districtName: '西湖区',
    locationAddress: '浙江省杭州市',
    lon: 120.1551,
    lat: 30.2741
  },
  {
    key: 'nanjing',
    provinceName: '江苏省',
    cityName: '南京市',
    districtName: '玄武区',
    locationAddress: '江苏省南京市',
    lon: 118.7969,
    lat: 32.0603
  },
  {
    key: 'chengdu',
    provinceName: '四川省',
    cityName: '成都市',
    districtName: '武侯区',
    locationAddress: '四川省成都市',
    lon: 104.0668,
    lat: 30.5728
  },
  {
    key: 'wuhan',
    provinceName: '湖北省',
    cityName: '武汉市',
    districtName: '武昌区',
    locationAddress: '湖北省武汉市',
    lon: 114.3055,
    lat: 30.5928
  },
  {
    key: 'xian',
    provinceName: '陕西省',
    cityName: '西安市',
    districtName: '雁塔区',
    locationAddress: '陕西省西安市',
    lon: 108.9398,
    lat: 34.3416
  },
  {
    key: 'zhengzhou',
    provinceName: '河南省',
    cityName: '郑州市',
    districtName: '郑东新区',
    locationAddress: '河南省郑州市',
    lon: 113.6254,
    lat: 34.7466
  },
  {
    key: 'jinan',
    provinceName: '山东省',
    cityName: '济南市',
    districtName: '历下区',
    locationAddress: '山东省济南市',
    lon: 117.1201,
    lat: 36.6512
  },
  {
    key: 'shenyang',
    provinceName: '辽宁省',
    cityName: '沈阳市',
    districtName: '和平区',
    locationAddress: '辽宁省沈阳市',
    lon: 123.4315,
    lat: 41.8057
  },
  {
    key: 'harbin',
    provinceName: '黑龙江省',
    cityName: '哈尔滨市',
    districtName: '南岗区',
    locationAddress: '黑龙江省哈尔滨市',
    lon: 126.535,
    lat: 45.8038
  },
  {
    key: 'lanzhou',
    provinceName: '甘肃省',
    cityName: '兰州市',
    districtName: '城关区',
    locationAddress: '甘肃省兰州市',
    lon: 103.8343,
    lat: 36.0611
  },
  {
    key: 'urumqi',
    provinceName: '新疆维吾尔自治区',
    cityName: '乌鲁木齐市',
    districtName: '天山区',
    locationAddress: '新疆维吾尔自治区乌鲁木齐市',
    lon: 87.6168,
    lat: 43.8256
  },
  {
    key: 'lhasa',
    provinceName: '西藏自治区',
    cityName: '拉萨市',
    districtName: '城关区',
    locationAddress: '西藏自治区拉萨市',
    lon: 91.1,
    lat: 29.65
  },
  {
    key: 'kashi',
    provinceName: '新疆维吾尔自治区',
    cityName: '喀什地区',
    districtName: '喀什市',
    locationAddress: '新疆维吾尔自治区喀什市',
    lon: 75.9897,
    lat: 39.4677
  },
  {
    key: 'hetian',
    provinceName: '新疆维吾尔自治区',
    cityName: '和田地区',
    districtName: '和田市',
    locationAddress: '新疆维吾尔自治区和田市',
    lon: 79.9222,
    lat: 37.1142
  }
]

function cleanString(val) {
  return typeof val === 'string' ? val.trim() : ''
}

export function hasValidProjectCoords(project) {
  if (!project || typeof project !== 'object') return false
  const rawLon = project.longitude
  const rawLat = project.latitude
  if (rawLon === null || rawLon === undefined || rawLon === '') return false
  if (rawLat === null || rawLat === undefined || rawLat === '') return false
  const lon = Number(rawLon)
  const lat = Number(rawLat)
  return (
    Number.isFinite(lon) &&
    Number.isFinite(lat) &&
    lon >= -180 &&
    lon <= 180 &&
    lat >= -90 &&
    lat <= 90
  )
}

export function formatProjectLocationSummary(project) {
  if (!project || typeof project !== 'object') return ''
  const parts = []
  for (const field of [project.provinceName, project.cityName, project.districtName]) {
    const s = cleanString(field)
    if (s && !parts.includes(s)) {
      parts.push(s)
    }
  }
  if (parts.length > 0) {
    return parts.join(' / ')
  }
  return cleanString(project.locationAddress) || cleanString(project.regionName) || ''
}

export function extractAddressFromAmapRegeocode(regeocode) {
  if (!regeocode || typeof regeocode !== 'object') {
    return {
      provinceName: '',
      cityName: '',
      districtName: '',
      locationAddress: ''
    }
  }
  const comp = regeocode.addressComponent && typeof regeocode.addressComponent === 'object'
    ? regeocode.addressComponent
    : {}
  const provinceName = cleanString(comp.province)
  // 高德直辖市的 addressComponent.city 可能是空字符串或空数组，需要回退为 provinceName
  const rawCity = Array.isArray(comp.city) ? cleanString(comp.city[0]) : cleanString(comp.city)
  const cityName = rawCity || provinceName
  const districtName = cleanString(comp.district)
  const locationAddress = cleanString(regeocode.formattedAddress)

  return {
    provinceName,
    cityName,
    districtName,
    locationAddress
  }
}

export function parseDistrictTextToParts(text) {
  const raw = cleanString(text)
  if (!raw) {
    return { provinceName: '', cityName: '', districtName: '' }
  }
  const normalized = raw.replace(/\s+/g, ' ').trim()
  const match = normalized.match(
    /^(.*?(?:省|自治区|北京市|上海市|天津市|重庆市|特别行政区))?\s*(.*?(?:市|盟|自治州|地区))?\s*(.*?(?:区|县|旗|市))?$/
  )
  if (!match) {
    return { provinceName: '', cityName: '', districtName: normalized }
  }
  let provinceName = cleanString(match[1])
  let cityName = cleanString(match[2])
  let districtName = cleanString(match[3])

  if (!cityName && /^(北京市|上海市|天津市|重庆市)$/.test(provinceName)) {
    cityName = provinceName
  }
  return { provinceName, cityName, districtName }
}

export function resolveInitialCoordsForModule({ savedCoords, project, fallback = { lon: 111.7492, lat: 40.8426 } } = {}) {
  if (savedCoords && typeof savedCoords === 'object') {
    const sLon = savedCoords.lon ?? savedCoords.longitude
    const sLat = savedCoords.lat ?? savedCoords.latitude
    if (hasValidProjectCoords({ longitude: sLon, latitude: sLat })) {
      return {
        lon: Number(sLon),
        lat: Number(sLat),
        source: 'SAVED'
      }
    }
  }
  if (hasValidProjectCoords(project)) {
    return {
      lon: Number(project.longitude),
      lat: Number(project.latitude),
      source: 'PROJECT'
    }
  }
  return {
    lon: Number(fallback?.lon ?? 111.7492),
    lat: Number(fallback?.lat ?? 40.8426),
    source: 'FALLBACK'
  }
}
