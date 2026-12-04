import test from 'node:test'
import assert from 'node:assert/strict'
import {
  EARTH_TILE_SOURCES,
  getEarthTileSource,
  lngLatToWorldPx,
  worldPxToLngLat,
  wgs84ToScreenPx,
  screenPxToWgs84,
  computeZoomedCenter,
  computeVisibleTiles,
  computeScaleBar,
  buildGoogleEarthWebUrl,
  parseEarthLocationInput,
  enuToWgs84,
  computeSegmentMetrics,
  computePolylineMetrics,
  computePolygonMetrics,
  buildOrientedRoofRect,
  matchCityPresetByText,
  polygonWgs84ToLocalCadMeters,
  formatDistance,
  formatArea
} from '../earthMeasureUtils.js'
import { haversineMeters } from '../coordTransform.js'

test('Web Mercator 世界像素与经纬度往返转换精度 < 1e-6°', () => {
  const cases = [
    { lng: 116.4074, lat: 39.9042, zoom: 3 },
    { lng: 121.4737, lat: 31.2304, zoom: 18 },
    { lng: 107.0714, lat: 41.0846, zoom: 22.5 }
  ]
  for (const c of cases) {
    const px = lngLatToWorldPx(c.lng, c.lat, c.zoom)
    const back = worldPxToLngLat(px.x, px.y, c.zoom)
    assert.ok(Math.abs(back.lng - c.lng) < 1e-6, `经度误差过大: ${back.lng} vs ${c.lng}`)
    assert.ok(Math.abs(back.lat - c.lat) < 1e-6, `纬度误差过大: ${back.lat} vs ${c.lat}`)
  }
})

test('WGS-84 与 GCJ-02 屏幕坐标往返转换及以光标为中心缩放锁定锚点', () => {
  for (const crs of ['WGS-84', 'GCJ-02']) {
    const viewport = {
      centerLng: 121.4737,
      centerLat: 31.2304,
      zoom: 18.5,
      width: 900,
      height: 600,
      crs
    }
    const target = { lng: 121.4748, lat: 31.2312 }
    const screen = wgs84ToScreenPx(target.lng, target.lat, viewport)
    const back = screenPxToWgs84(screen.x, screen.y, viewport)
    assert.ok(Math.abs(back.lng - target.lng) < 1e-6)
    assert.ok(Math.abs(back.lat - target.lat) < 1e-6)

    // 以屏幕点 (620, 210) 为锚点从 18.5 放大到 21.0
    const anchorBefore = screenPxToWgs84(620, 210, viewport)
    const nextCenter = computeZoomedCenter(viewport, 620, 210, 21.0)
    const nextScreen = wgs84ToScreenPx(anchorBefore.lng, anchorBefore.lat, {
      ...viewport,
      centerLng: nextCenter.centerLng,
      centerLat: nextCenter.centerLat,
      zoom: 21.0
    })
    assert.ok(Math.abs(nextScreen.x - 620) < 0.05, `X 锚点偏移: ${nextScreen.x}`)
    assert.ok(Math.abs(nextScreen.y - 210) < 0.05, `Y 锚点偏移: ${nextScreen.y}`)
  }
})

test('computeVisibleTiles 支持高倍数字超清放大并生成有效瓦片与兜底底图', () => {
  const googleSat = getEarthTileSource('google_sat')
  const res = computeVisibleTiles(
    {
      centerLng: 116.4074,
      centerLat: 39.9042,
      zoom: 23,
      width: 800,
      height: 600,
      crs: googleSat.crs
    },
    googleSat
  )
  assert.equal(res.nativeZoom, 21)
  assert.equal(res.tileSizePx, 256 * Math.pow(2, 23 - 21)) // 1024px
  assert.ok(res.tiles.length >= 1)
  assert.ok(res.tiles[0].url.includes('&z=21'))
  assert.ok(res.fallbackTiles.length >= 1)
  assert.ok(res.fallbackTiles[0].url.includes('&z=19'))

  const esri = getEarthTileSource('esri_sat')
  assert.equal(esri.id, 'esri_sat')
  assert.equal(getEarthTileSource('wxno_web').id, 'esri_sat')
  const esriRes = computeVisibleTiles(
    { centerLng: 116.4074, centerLat: 39.9042, zoom: 22, width: 800, height: 600, crs: esri.crs },
    esri
  )
  assert.equal(esriRes.nativeZoom, 19)
  assert.equal(esriRes.tileSizePx, 256 * Math.pow(2, 22 - 19)) // 2048px
  assert.ok(esriRes.tiles.length >= 1)
  assert.ok(esriRes.tiles[0].url.includes('/tile/19/'))
  assert.ok(esriRes.fallbackTiles.length >= 1)
  assert.ok(esriRes.fallbackTiles[0].url.includes('/tile/17/'))

  const amap = getEarthTileSource('amap_sat')
  const amapRes = computeVisibleTiles(
    {
      centerLng: 116.4074,
      centerLat: 39.9042,
      zoom: 17,
      width: 800,
      height: 600,
      crs: amap.crs
    },
    amap,
    { showOverlay: true }
  )
  assert.ok(amapRes.tiles.length > 0)
  assert.ok(amapRes.tiles[0].url.includes('style=6'))
  assert.ok(amapRes.tiles[0].overlayUrl.includes('style=8'))
  assert.equal(EARTH_TILE_SOURCES.length, 4)
})

test('比例尺、外部谷歌地球直达链接及坐标/URL解析', () => {
  const scale = computeScaleBar(39.9042, 19, 120)
  assert.ok(scale.meters > 0 && scale.widthPx >= 24 && scale.widthPx <= 120)
  assert.ok(scale.label.endsWith('m') || scale.label.endsWith('km'))

  const url = buildGoogleEarthWebUrl(39.9042, 116.4074, 20)
  assert.ok(url.startsWith('https://earth.google.com/web/@39.904200,116.407400,'))

  const parsedEarthUrl = parseEarthLocationInput(
    'https://earth.google.com/web/@31.230400,121.473700,120.5a,350d,35y,0h,0t,0r'
  )
  assert.equal(parsedEarthUrl.lat, 31.2304)
  assert.equal(parsedEarthUrl.lon, 121.4737)

  const parsedMapsUrl = parseEarthLocationInput(
    'https://www.google.com/maps/@40.8426,111.7492,19z'
  )
  assert.equal(parsedMapsUrl.lat, 40.8426)
  assert.equal(parsedMapsUrl.lon, 111.7492)
  assert.equal(parsedMapsUrl.zoom, 19)

  const parsedPair = parseEarthLocationInput('39.9042，116.4074')
  assert.equal(parsedPair.lon, 116.4074)
  assert.equal(parsedPair.lat, 39.9042)

  assert.equal(parseEarthLocationInput('清华大学主楼'), null)
})

test('局部 ENU 测距、多边形面积与 3 点定向屋顶矩形 (L × W) 测量精度验证', () => {
  const origin = { lng: 116.4074, lat: 39.9042 }

  // 场景 A：正东西 25 m × 正南北 10 m 屋顶
  const p2East = enuToWgs84(25, 0, origin.lng, origin.lat)
  const p3SouthEast = enuToWgs84(25, -10, origin.lng, origin.lat)

  const seg = computeSegmentMetrics(origin, p2East)
  const hav = haversineMeters(origin.lat, origin.lng, p2East.lat, p2East.lng)
  assert.ok(Math.abs(seg.distanceM - 25) < 0.15, `线段距离误差过大: ${seg.distanceM}`)
  assert.ok(Math.abs(seg.distanceM - hav) / hav < 0.005)

  const rectA = buildOrientedRoofRect(origin, p2East, p3SouthEast)
  assert.ok(Math.abs(rectA.roofLengthEwM - 25) < 0.15)
  assert.ok(Math.abs(rectA.roofWidthNsM - 10) < 0.15)
  assert.ok(Math.abs(rectA.areaM2 - 250) < 2)
  assert.equal(rectA.corners.length, 4)

  // 场景 B：先点南北向 12 m，再拉出东西向 30 m（应自动归类 L=30, W=12）
  const p2North = enuToWgs84(0, 12, origin.lng, origin.lat)
  const p3NorthEast = enuToWgs84(30, 12, origin.lng, origin.lat)
  const rectB = buildOrientedRoofRect(origin, p2North, p3NorthEast)
  assert.ok(Math.abs(rectB.roofLengthEwM - 30) < 0.15)
  assert.ok(Math.abs(rectB.roofWidthNsM - 12) < 0.15)
  assert.equal(rectB.ewEdgeIndex, 1)

  // 场景 C：斜向旋转 20° 的 40 m × 15 m 屋顶
  const rad = (20 * Math.PI) / 180
  const ux = Math.cos(rad)
  const uy = Math.sin(rad)
  const vx = -uy
  const vy = ux
  const p2Rot = enuToWgs84(40 * ux, 40 * uy, origin.lng, origin.lat)
  const p3Rot = enuToWgs84(40 * ux + 15 * vx, 40 * uy + 15 * vy, origin.lng, origin.lat)
  const rectRot = buildOrientedRoofRect(origin, p2Rot, p3Rot)
  assert.ok(Math.abs(rectRot.roofLengthEwM - 40) < 0.2)
  assert.ok(Math.abs(rectRot.roofWidthNsM - 15) < 0.2)
  assert.ok(Math.abs(rectRot.rotationFromEwDeg - 20) < 0.3)

  // 场景 D：L 型多边形面积 (20×10 + 10×10 = 300 m²)
  const lPoly = [
    origin,
    enuToWgs84(20, 0, origin.lng, origin.lat),
    enuToWgs84(20, 10, origin.lng, origin.lat),
    enuToWgs84(10, 10, origin.lng, origin.lat),
    enuToWgs84(10, 20, origin.lng, origin.lat),
    enuToWgs84(0, 20, origin.lng, origin.lat)
  ]
  const polyMetrics = computePolygonMetrics(lPoly)
  assert.ok(Math.abs(polyMetrics.areaM2 - 300) < 2, `L型面积偏差: ${polyMetrics.areaM2}`)
  assert.ok(Math.abs(polyMetrics.perimeterM - 80) < 0.5)

  const lineMetrics = computePolylineMetrics([origin, p2East, p3SouthEast])
  assert.ok(Math.abs(lineMetrics.totalLengthM - 35) < 0.2)

  assert.equal(formatDistance(25.4), '25.40 m')
  assert.equal(formatDistance(1250), '1.250 km')
  assert.equal(formatArea(250.56), '250.6 m²')
})

test('matchCityPresetByText 能根据项目地区或名称匹配默认坐标', () => {
  assert.equal(matchCityPresetByText('呼和浩特市实验中学屋顶项目')?.city, '呼和浩特市')
  assert.equal(matchCityPresetByText('乌拉特后旗能源改造')?.city, '乌拉特后旗')
  assert.equal(matchCityPresetByText('未知测试项目'), null)
})

test('polygonWgs84ToLocalCadMeters 能将谷歌地球多边形转为西北角原点局部米制坐标', () => {
  const origin = { lng: 116.4074, lat: 39.9042 }
  // 构造 L 型 WGS-84 多边形（总跨度 20m × 20m，东北缺口 10m × 10m，面积 300m²）
  const lPolyWgs = [
    origin,
    enuToWgs84(10, 0, origin.lng, origin.lat),
    enuToWgs84(10, -10, origin.lng, origin.lat),
    enuToWgs84(20, -10, origin.lng, origin.lat),
    enuToWgs84(20, -20, origin.lng, origin.lat),
    enuToWgs84(0, -20, origin.lng, origin.lat)
  ]
  const cadPoly = polygonWgs84ToLocalCadMeters(lPolyWgs)
  assert.ok(cadPoly !== null)
  assert.equal(cadPoly.vertices.length, 6)
  // 原点应在包络西北角 (0, 0)，向南 yM 为正
  assert.ok(Math.abs(cadPoly.vertices[0].xM - 0) < 0.05)
  assert.ok(Math.abs(cadPoly.vertices[0].yM - 0) < 0.05)
  assert.ok(Math.abs(cadPoly.vertices[3].xM - 20) < 0.1)
  assert.ok(Math.abs(cadPoly.vertices[3].yM - 10) < 0.1)
  assert.ok(Math.abs(cadPoly.vertices[4].yM - 20) < 0.1)
  assert.ok(Math.abs(cadPoly.areaM2 - 300) < 2)
  assert.ok(Math.abs(cadPoly.spanEwM - 20) < 0.1)
  assert.ok(Math.abs(cadPoly.spanNsM - 20) < 0.1)
  assert.equal(polygonWgs84ToLocalCadMeters([origin, lPolyWgs[1]]), null)
})
