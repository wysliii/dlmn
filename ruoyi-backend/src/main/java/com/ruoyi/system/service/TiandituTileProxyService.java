package com.ruoyi.system.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * 天地图 WMTS 服务端代理与双级缓存服务：
 * - 隐藏天地图 tk 不下发给普通客户端
 * - 支持离线瓦片目录优先（HIT-OFFLINE）、L1 内存 LRU（HIT-MEM）、L2 本地磁盘持久化（HIT-DISK）
 * - 同瓦片请求单飞去重（Single-Flight）+ 上游限流退避重试
 */
@Service
public class TiandituTileProxyService {

    private static final Set<String> ALLOWED_LAYERS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("img", "cia", "vec", "cva"))
    );
    private static final String[] IMAGE_EXTENSIONS = new String[]{".jpg", ".jpeg", ".png", ".webp"};
    private static final long[] RETRY_DELAYS_MS = new long[]{450L, 1100L};
    private static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final byte[] TRANSPARENT_PNG_1X1 = new byte[]{
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
            0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1f, 0x15, (byte) 0xc4, (byte) 0x89,
            0x00, 0x00, 0x00, 0x0a, 0x49, 0x44, 0x41, 0x54,
            0x78, (byte) 0x9c, 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
            0x0d, 0x0a, 0x2d, (byte) 0xb4,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4e, 0x44,
            (byte) 0xae, 0x42, 0x60, (byte) 0x82
    };

    private final SysMapConfigService mapConfigService;
    private final Path cacheBaseDir;
    private final Path offlineBaseDir;
    private final long cacheTtlMs;
    private final long diskMaxBytes;
    private final int memoryMaxEntries;
    private final int upstreamMaxConcurrency;
    private final long upstreamMinIntervalMs;
    private final String tiandituReferer;
    private final Semaphore upstreamSemaphore;
    private final Object throttleLock = new Object();
    private long lastUpstreamAtMs = 0L;
    private volatile long rateLimitCooldownUntilMs = 0L;

    private final Map<String, CachedTile> memoryCache;
    private final ConcurrentHashMap<String, CompletableFuture<TileResult>> inFlight = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<?>> pendingDiskWrites =
            Collections.newSetFromMap(new ConcurrentHashMap<CompletableFuture<?>, Boolean>());
    private final AtomicInteger diskWriteCounter = new AtomicInteger(0);
    private final AtomicBoolean pruningDisk = new AtomicBoolean(false);
    private final ExecutorService diskWriteExecutor = Executors.newFixedThreadPool(2, new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "tdt-tile-disk-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    });

    private final AtomicLong memoryHitCount = new AtomicLong(0L);
    private final AtomicLong diskHitCount = new AtomicLong(0L);
    private final AtomicLong offlineHitCount = new AtomicLong(0L);
    private final AtomicLong upstreamFetchCount = new AtomicLong(0L);
    private final AtomicLong upstreamErrorCount = new AtomicLong(0L);

    private volatile UpstreamTileFetcher upstreamTileFetcher = new HttpUrlConnectionTileFetcher();

    public TiandituTileProxyService(
            SysMapConfigService mapConfigService,
            @Value("${loadsim.gis.tile-cache-dir:./data/gis-tile-cache}") String tileCacheDir,
            @Value("${loadsim.gis.tile-offline-dir:./data/gis-tile-offline}") String tileOfflineDir,
            @Value("${loadsim.gis.tile-cache-ttl-days:30}") int tileCacheTtlDays,
            @Value("${loadsim.gis.tile-disk-max-mb:512}") long tileDiskMaxMb,
            @Value("${loadsim.gis.tile-memory-max-entries:2048}") int tileMemoryMaxEntries,
            @Value("${loadsim.gis.tile-upstream-max-concurrency:8}") int upstreamMaxConcurrency,
            @Value("${loadsim.gis.tile-upstream-min-interval-ms:15}") long upstreamMinIntervalMs,
            @Value("${loadsim.gis.tianditu-referer:}") String tiandituReferer) {
        this.mapConfigService = mapConfigService;
        this.cacheBaseDir = Paths.get(tileCacheDir).toAbsolutePath().normalize();
        this.offlineBaseDir = Paths.get(tileOfflineDir).toAbsolutePath().normalize();
        this.cacheTtlMs = TimeUnit.DAYS.toMillis(Math.max(1, tileCacheTtlDays));
        this.diskMaxBytes = Math.max(0L, tileDiskMaxMb) * 1024L * 1024L;
        this.memoryMaxEntries = Math.max(32, tileMemoryMaxEntries);
        this.upstreamMaxConcurrency = Math.max(1, upstreamMaxConcurrency);
        this.upstreamMinIntervalMs = Math.max(0L, upstreamMinIntervalMs);
        this.tiandituReferer = tiandituReferer != null ? tiandituReferer.trim() : "";
        this.upstreamSemaphore = new Semaphore(this.upstreamMaxConcurrency);

        final int maxCap = this.memoryMaxEntries;
        this.memoryCache = Collections.synchronizedMap(
                new LinkedHashMap<String, CachedTile>(256, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, CachedTile> eldest) {
                        return size() > maxCap;
                    }
                }
        );
    }

    @PreDestroy
    public void shutdown() {
        awaitPendingDiskWrites();
        diskWriteExecutor.shutdown();
    }

    public void awaitPendingDiskWrites() {
        if (pendingDiskWrites.isEmpty()) {
            return;
        }
        CompletableFuture<?>[] tasks = pendingDiskWrites.toArray(new CompletableFuture<?>[0]);
        if (tasks.length == 0) {
            return;
        }
        try {
            CompletableFuture.allOf(tasks).get(5L, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    public void setUpstreamTileFetcher(UpstreamTileFetcher upstreamTileFetcher) {
        this.upstreamTileFetcher = upstreamTileFetcher != null
                ? upstreamTileFetcher
                : new HttpUrlConnectionTileFetcher();
    }

    public void clearMemoryCache() {
        awaitPendingDiskWrites();
        memoryCache.clear();
    }

    public TileResult fetchTile(String rawLayer, int z, int x, int y) {
        String layer = normalizeAndValidateLayer(rawLayer);
        validateCoords(z, x, y);
        String key = buildTileKey(layer, z, x, y);
        long now = System.currentTimeMillis();

        // 1. 仅当离线底图目录真实存在时优先检查离线目录（避免无目录时多次磁盘 stat）
        if (Files.isDirectory(offlineBaseDir)) {
            CachedTile offlineTile = readFromOfflineDir(layer, z, x, y);
            if (offlineTile != null) {
                offlineHitCount.incrementAndGet();
                return TileResult.ok(offlineTile.bytes, offlineTile.contentType, "HIT-OFFLINE");
            }
        }

        // 2. L1 内存 LRU
        CachedTile memTile = memoryCache.get(key);
        if (memTile != null) {
            if (!memTile.isExpired(now, cacheTtlMs)) {
                memoryHitCount.incrementAndGet();
                return TileResult.ok(memTile.bytes, memTile.contentType, "HIT-MEM");
            }
            memoryCache.remove(key);
        }

        // 3. L2 磁盘持久化缓存
        DiskTile diskTile = readFromDiskCache(layer, z, x, y, now);
        if (diskTile != null && !diskTile.expired) {
            CachedTile cached = new CachedTile(diskTile.bytes, diskTile.contentType, diskTile.lastModifiedMs);
            memoryCache.put(key, cached);
            diskHitCount.incrementAndGet();
            return TileResult.ok(diskTile.bytes, diskTile.contentType, "HIT-DISK");
        }

        // 4. 上游抓图前校验密钥可用性（若无密钥且有过期旧瓦片可兜底）
        String activeTk = mapConfigService.getActiveTiandituTk();
        if (activeTk == null || activeTk.trim().isEmpty()) {
            if (diskTile != null && diskTile.bytes.length > 0) {
                return TileResult.ok(diskTile.bytes, diskTile.contentType, "STALE");
            }
            return TileResult.error(503, "天地图未配置或已停用，请先在地图管理中配置有效密钥");
        }

        // 5. 单飞去重（合并同瓦片并发回源）
        CompletableFuture<TileResult> created = new CompletableFuture<>();
        CompletableFuture<TileResult> existing = inFlight.putIfAbsent(key, created);
        if (existing != null) {
            try {
                return existing.get();
            } catch (Exception ex) {
                return TileResult.error(502, "瓦片并发代理异常: " + ex.getMessage());
            }
        }

        try {
            TileResult result = fetchFromUpstreamWithRetry(layer, z, x, y, activeTk.trim(), diskTile);
            created.complete(result);
            return result;
        } catch (Exception ex) {
            TileResult errResult = TileResult.error(502, "天地图上游请求失败: " + ex.getMessage());
            created.complete(errResult);
            return errResult;
        } finally {
            inFlight.remove(key, created);
        }
    }

    public Map<String, Object> testConnectivity(String customTk) {
        String tk = (customTk != null && !customTk.trim().isEmpty())
                ? customTk.trim()
                : mapConfigService.getActiveTiandituTk();

        Map<String, Object> out = new LinkedHashMap<>();
        if (tk == null || tk.isEmpty()) {
            out.put("ok", false);
            out.put("status", 400);
            out.put("contentType", "");
            out.put("latencyMs", 0L);
            out.put("message", "请先填写天地图密钥 (tk)");
            return out;
        }

        long startMs = System.currentTimeMillis();
        String url = buildTiandituUrl("img", 4, 13, 6, tk, 0);
        try {
            UpstreamResponse resp = upstreamTileFetcher.fetch(url, tiandituReferer);
            long latencyMs = Math.max(0L, System.currentTimeMillis() - startMs);
            String ct = normalizeContentType(resp.contentType);
            boolean ok = resp.status == 200 && ct.startsWith("image/");
            out.put("ok", ok);
            out.put("status", resp.status);
            out.put("contentType", ct);
            out.put("latencyMs", latencyMs);
            if (ok) {
                out.put("message", "服务端代理连通成功：天地图 WMTS 影像瓦片返回 HTTP "
                        + resp.status + " (" + ct + ", " + latencyMs + "ms)");
            } else if (resp.status == 401 || resp.status == 403) {
                out.put("message", "天地图密钥鉴权失败 (HTTP " + resp.status + ")，请检查 tk 是否有效或域名/Referer 白名单配置");
            } else if (resp.status == 429) {
                out.put("message", "天地图上游当前限流 (HTTP 429)，已配置代理缓存时可自动降低后续配额消耗");
            } else {
                out.put("message", "服务端代理测试返回异常 (HTTP " + resp.status + ", " + (ct.isEmpty() ? "非图片响应" : ct) + ")");
            }
            return out;
        } catch (Exception ex) {
            long latencyMs = Math.max(0L, System.currentTimeMillis() - startMs);
            out.put("ok", false);
            out.put("status", 502);
            out.put("contentType", "");
            out.put("latencyMs", latencyMs);
            out.put("message", "服务端无法连接天地图：" + ex.getMessage() + "（无外网环境将自动使用离线底图或离线瓦片目录）");
            return out;
        }
    }

    public Map<String, Object> getCacheStats() {
        awaitPendingDiskWrites();
        long diskFiles = 0L;
        long diskBytes = 0L;
        Path tdtDir = cacheBaseDir.resolve("tdt");
        if (Files.isDirectory(tdtDir)) {
            try (Stream<Path> walk = Files.walk(tdtDir)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (Files.isRegularFile(p) && !p.getFileName().toString().endsWith(".tmp")) {
                        diskFiles += 1L;
                        try {
                            diskBytes += Files.size(p);
                        } catch (IOException ignored) {
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("memoryEntries", memoryCache.size());
        stats.put("memoryMaxEntries", memoryMaxEntries);
        stats.put("diskFileCount", diskFiles);
        stats.put("diskBytes", diskBytes);
        stats.put("diskMaxBytes", diskMaxBytes);
        stats.put("upstreamMaxConcurrency", upstreamMaxConcurrency);
        stats.put("memoryHits", memoryHitCount.get());
        stats.put("diskHits", diskHitCount.get());
        stats.put("offlineHits", offlineHitCount.get());
        stats.put("upstreamFetches", upstreamFetchCount.get());
        stats.put("upstreamErrors", upstreamErrorCount.get());
        stats.put("cacheDir", cacheBaseDir.toString());
        stats.put("offlineDir", offlineBaseDir.toString());
        return stats;
    }

    public Map<String, Object> clearCache() {
        awaitPendingDiskWrites();
        int clearedMem = memoryCache.size();
        memoryCache.clear();

        long deletedDiskFiles = 0L;
        Path tdtDir = cacheBaseDir.resolve("tdt");
        if (Files.isDirectory(tdtDir)) {
            try (Stream<Path> walk = Files.walk(tdtDir)) {
                Path[] paths = walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toArray(Path[]::new);
                for (Path p : paths) {
                    if (p.equals(tdtDir)) {
                        continue;
                    }
                    boolean isFile = Files.isRegularFile(p);
                    if (Files.deleteIfExists(p) && isFile) {
                        deletedDiskFiles += 1L;
                    }
                }
            } catch (IOException ignored) {
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("clearedMemoryEntries", clearedMem);
        res.put("deletedDiskFiles", deletedDiskFiles);
        res.put("stats", getCacheStats());
        return res;
    }

    private TileResult fetchFromUpstreamWithRetry(
            String layer, int z, int x, int y, String tk, DiskTile staleFallback) {
        String key = buildTileKey(layer, z, x, y);
        int lastStatus = 502;
        String lastMessage = "天地图上游服务暂时不可用";

        for (int attempt = 0; attempt <= RETRY_DELAYS_MS.length; attempt++) {
            String url = buildTiandituUrl(layer, z, x, y, tk, attempt);
            UpstreamResponse resp = null;
            try {
                upstreamSemaphore.acquire();
                try {
                    waitUpstreamMinInterval();
                    upstreamFetchCount.incrementAndGet();
                    resp = upstreamTileFetcher.fetch(url, tiandituReferer);
                } finally {
                    upstreamSemaphore.release();
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                upstreamErrorCount.incrementAndGet();
                return fallbackOrError(staleFallback, 503, "瓦片代理请求被中断");
            } catch (Exception ex) {
                lastStatus = 502;
                lastMessage = "天地图网络请求失败: " + ex.getMessage();
            }

            if (resp != null) {
                String ct = normalizeContentType(resp.contentType);
                if (resp.status == 200 && ct.startsWith("image/")) {
                    byte[] body = resp.body != null ? resp.body : new byte[0];
                    if (body.length == 0) {
                        body = TRANSPARENT_PNG_1X1;
                        ct = "image/png";
                    }
                    long now = System.currentTimeMillis();
                    memoryCache.put(key, new CachedTile(body, ct, now));
                    scheduleDiskCacheWrite(layer, z, x, y, body, ct);
                    return TileResult.ok(body, ct, "MISS");
                }

                lastStatus = resp.status > 0 ? resp.status : 502;
                String bodyMsg = resp.body != null && resp.body.length > 0
                        ? new String(resp.body, StandardCharsets.UTF_8)
                        : "";
                if (lastStatus == 401 || lastStatus == 403 || bodyMsg.contains("301012")) {
                    upstreamErrorCount.incrementAndGet();
                    return TileResult.error(lastStatus == 401 ? 401 : 403, "天地图密钥鉴权失败或配额禁止");
                }
                if (lastStatus == 429 || bodyMsg.contains("302010")) {
                    lastStatus = 429;
                    rateLimitCooldownUntilMs = Math.max(
                            rateLimitCooldownUntilMs,
                            System.currentTimeMillis() + 350L
                    );
                    lastMessage = "天地图上游请求频率受限 (HTTP 429)";
                } else {
                    lastMessage = "天地图返回非图片响应 (HTTP " + lastStatus + ")";
                }
            }

            boolean retryable = (lastStatus == 429 || lastStatus >= 500);
            if (retryable && attempt < RETRY_DELAYS_MS.length) {
                try {
                    Thread.sleep(RETRY_DELAYS_MS[attempt]);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                continue;
            }
            break;
        }

        upstreamErrorCount.incrementAndGet();
        return fallbackOrError(staleFallback, lastStatus, lastMessage);
    }

    private TileResult fallbackOrError(DiskTile staleFallback, int status, String message) {
        if (staleFallback != null && staleFallback.bytes.length > 0 && status != 401 && status != 403) {
            return TileResult.ok(staleFallback.bytes, staleFallback.contentType, "STALE");
        }
        return TileResult.error(status, message);
    }

    private void waitUpstreamMinInterval() {
        long now = System.currentTimeMillis();
        long waitMs = Math.max(0L, rateLimitCooldownUntilMs - now);
        if (upstreamMinIntervalMs > 0L) {
            synchronized (throttleLock) {
                now = System.currentTimeMillis();
                long intervalWait = (lastUpstreamAtMs + upstreamMinIntervalMs) - now;
                if (intervalWait > waitMs) {
                    waitMs = intervalWait;
                }
                if (waitMs > 0L) {
                    try {
                        Thread.sleep(waitMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }
                lastUpstreamAtMs = System.currentTimeMillis();
            }
        } else if (waitMs > 0L) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void scheduleDiskCacheWrite(
            final String layer,
            final int z,
            final int x,
            final int y,
            final byte[] body,
            final String contentType) {
        if (body == null || body.length == 0) {
            return;
        }
        try {
            final CompletableFuture<?>[] holder = new CompletableFuture<?>[1];
            CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                try {
                    writeToDiskCache(layer, z, x, y, body, contentType);
                    if (diskMaxBytes > 0L && (diskWriteCounter.incrementAndGet() % 128) == 0) {
                        pruneDiskCacheIfNeeded();
                    }
                } finally {
                    if (holder[0] != null) {
                        pendingDiskWrites.remove(holder[0]);
                    }
                }
            }, diskWriteExecutor);
            holder[0] = future;
            pendingDiskWrites.add(future);
        } catch (Exception ignored) {
            writeToDiskCache(layer, z, x, y, body, contentType);
        }
    }

    private void pruneDiskCacheIfNeeded() {
        if (diskMaxBytes <= 0L || !pruningDisk.compareAndSet(false, true)) {
            return;
        }
        try {
            Path tdtDir = cacheBaseDir.resolve("tdt");
            if (!Files.isDirectory(tdtDir)) {
                return;
            }
            final List<DiskFileEntry> entries = new ArrayList<>();
            long totalBytes = 0L;
            try (Stream<Path> walk = Files.walk(tdtDir)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (Files.isRegularFile(p) && !p.getFileName().toString().endsWith(".tmp")) {
                        try {
                            long sz = Files.size(p);
                            long mtime = Files.getLastModifiedTime(p).toMillis();
                            entries.add(new DiskFileEntry(p, sz, mtime));
                            totalBytes += sz;
                        } catch (IOException ignored) {
                        }
                    }
                }
            } catch (IOException ignored) {
                return;
            }
            if (totalBytes <= diskMaxBytes) {
                return;
            }
            Collections.sort(entries, new Comparator<DiskFileEntry>() {
                @Override
                public int compare(DiskFileEntry a, DiskFileEntry b) {
                    return Long.compare(a.mtimeMs, b.mtimeMs);
                }
            });
            long targetBytes = (long) (diskMaxBytes * 0.85);
            for (DiskFileEntry entry : entries) {
                if (totalBytes <= targetBytes) {
                    break;
                }
                try {
                    if (Files.deleteIfExists(entry.path)) {
                        totalBytes -= entry.sizeBytes;
                    }
                } catch (IOException ignored) {
                }
            }
        } finally {
            pruningDisk.set(false);
        }
    }

    private CachedTile readFromOfflineDir(String layer, int z, int x, int y) {
        Path tileParent = safeTileDir(offlineBaseDir, layer, z, x);
        if (tileParent == null || !Files.isDirectory(tileParent)) {
            return null;
        }
        for (String ext : IMAGE_EXTENSIONS) {
            Path candidate = tileParent.resolve(y + ext);
            if (Files.isRegularFile(candidate)) {
                try {
                    byte[] bytes = Files.readAllBytes(candidate);
                    if (bytes.length > 0) {
                        return new CachedTile(bytes, extensionToContentType(ext), System.currentTimeMillis());
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return null;
    }

    private DiskTile readFromDiskCache(String layer, int z, int x, int y, long now) {
        Path tdtRoot = cacheBaseDir.resolve("tdt");
        Path tileParent = safeTileDir(tdtRoot, layer, z, x);
        if (tileParent == null || !Files.isDirectory(tileParent)) {
            return null;
        }
        for (String ext : IMAGE_EXTENSIONS) {
            Path candidate = tileParent.resolve(y + ext);
            if (Files.isRegularFile(candidate)) {
                try {
                    byte[] bytes = Files.readAllBytes(candidate);
                    if (bytes.length == 0) {
                        continue;
                    }
                    long mtime = Files.getLastModifiedTime(candidate).toMillis();
                    boolean expired = (now - mtime) > cacheTtlMs;
                    return new DiskTile(bytes, extensionToContentType(ext), mtime, expired);
                } catch (IOException ignored) {
                }
            }
        }
        return null;
    }

    private void writeToDiskCache(String layer, int z, int x, int y, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        Path tdtRoot = cacheBaseDir.resolve("tdt");
        Path tileParent = safeTileDir(tdtRoot, layer, z, x);
        if (tileParent == null) {
            return;
        }
        String ext = contentTypeToExtension(contentType);
        Path target = tileParent.resolve(y + ext);
        Path tempFile = tileParent.resolve(y + ext + "." + UUID.randomUUID().toString() + ".tmp");
        try {
            Files.createDirectories(tileParent);
            Files.write(tempFile, bytes);
            Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            try {
                if (Files.exists(tempFile)) {
                    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ignored) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored2) {
                }
            }
        }
    }

    private Path safeTileDir(Path root, String layer, int z, int x) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path resolved = normalizedRoot.resolve(layer)
                .resolve(String.valueOf(z))
                .resolve(String.valueOf(x))
                .normalize();
        if (!resolved.startsWith(normalizedRoot)) {
            return null;
        }
        return resolved;
    }

    private String normalizeAndValidateLayer(String rawLayer) {
        if (rawLayer == null) {
            throw new IllegalArgumentException("瓦片图层参数不能为空");
        }
        String clean = rawLayer.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_LAYERS.contains(clean)) {
            throw new IllegalArgumentException("不支持的天地图瓦片图层: " + rawLayer);
        }
        return clean;
    }

    private void validateCoords(int z, int x, int y) {
        if (z < 0 || z > 18) {
            throw new IllegalArgumentException("缩放级别 z 必须在 0 ~ 18 之间");
        }
        int maxIdx = (1 << z) - 1;
        if (x < 0 || x > maxIdx || y < 0 || y > maxIdx) {
            throw new IllegalArgumentException("瓦片坐标 (x=" + x + ", y=" + y + ") 超出级别 z=" + z + " 范围");
        }
    }

    private String buildTileKey(String layer, int z, int x, int y) {
        return layer + ":" + z + ":" + x + ":" + y;
    }

    private String buildTiandituUrl(String layer, int z, int x, int y, String tk, int attempt) {
        int sub = Math.abs(x + y + attempt) % 8;
        try {
            return "https://t" + sub + ".tianditu.gov.cn/" + layer + "_w/wmts"
                    + "?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0"
                    + "&LAYER=" + URLEncoder.encode(layer, StandardCharsets.UTF_8.name())
                    + "&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles"
                    + "&TILEMATRIX=" + z + "&TILEROW=" + y + "&TILECOL=" + x
                    + "&tk=" + URLEncoder.encode(tk, StandardCharsets.UTF_8.name());
        } catch (Exception ex) {
            throw new IllegalStateException("构建天地图请求 URL 失败", ex);
        }
    }

    private static String normalizeContentType(String rawContentType) {
        if (rawContentType == null) {
            return "";
        }
        String ct = rawContentType.trim().toLowerCase(Locale.ROOT);
        int semi = ct.indexOf(';');
        if (semi >= 0) {
            ct = ct.substring(0, semi).trim();
        }
        if ("image/jpg".equals(ct)) {
            return "image/jpeg";
        }
        return ct;
    }

    private static String extensionToContentType(String ext) {
        if (".png".equalsIgnoreCase(ext)) {
            return "image/png";
        }
        if (".webp".equalsIgnoreCase(ext)) {
            return "image/webp";
        }
        return "image/jpeg";
    }

    private static String contentTypeToExtension(String contentType) {
        if ("image/png".equalsIgnoreCase(contentType)) {
            return ".png";
        }
        if ("image/webp".equalsIgnoreCase(contentType)) {
            return ".webp";
        }
        return ".jpg";
    }

    public interface UpstreamTileFetcher {
        UpstreamResponse fetch(String url, String referer) throws IOException;
    }

    public static class UpstreamResponse {
        private final int status;
        private final String contentType;
        private final byte[] body;

        public UpstreamResponse(int status, String contentType, byte[] body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }

        public int getStatus() {
            return status;
        }

        public String getContentType() {
            return contentType;
        }

        public byte[] getBody() {
            return body;
        }
    }

    private static class HttpUrlConnectionTileFetcher implements UpstreamTileFetcher {
        @Override
        public UpstreamResponse fetch(String rawUrl, String referer) throws IOException {
            URL url = new URL(rawUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Connection", "keep-alive");
            conn.setRequestProperty("User-Agent", DEFAULT_USER_AGENT);
            conn.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
            if (referer != null && !referer.isEmpty()) {
                conn.setRequestProperty("Referer", referer);
            }

            int status = conn.getResponseCode();
            String contentType = conn.getContentType();
            InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (is == null && status >= 400) {
                try {
                    is = conn.getInputStream();
                } catch (IOException ignored) {
                    is = null;
                }
            }
            byte[] bytes = readAll(is);
            return new UpstreamResponse(status, contentType, bytes);
        }

        private byte[] readAll(InputStream is) throws IOException {
            if (is == null) {
                return new byte[0];
            }
            try (InputStream in = is; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            }
        }
    }

    private static class DiskFileEntry {
        private final Path path;
        private final long sizeBytes;
        private final long mtimeMs;

        private DiskFileEntry(Path path, long sizeBytes, long mtimeMs) {
            this.path = path;
            this.sizeBytes = sizeBytes;
            this.mtimeMs = mtimeMs;
        }
    }

    private static class CachedTile {
        private final byte[] bytes;
        private final String contentType;
        private final long cachedAtMs;

        private CachedTile(byte[] bytes, String contentType, long cachedAtMs) {
            this.bytes = bytes;
            this.contentType = contentType;
            this.cachedAtMs = cachedAtMs;
        }

        private boolean isExpired(long nowMs, long ttlMs) {
            return (nowMs - cachedAtMs) > ttlMs;
        }
    }

    private static class DiskTile {
        private final byte[] bytes;
        private final String contentType;
        private final long lastModifiedMs;
        private final boolean expired;

        private DiskTile(byte[] bytes, String contentType, long lastModifiedMs, boolean expired) {
            this.bytes = bytes;
            this.contentType = contentType;
            this.lastModifiedMs = lastModifiedMs;
            this.expired = expired;
        }
    }

    public static class TileResult {
        private final int status;
        private final byte[] body;
        private final String contentType;
        private final String cacheStatus;
        private final String errorMessage;

        private TileResult(int status, byte[] body, String contentType, String cacheStatus, String errorMessage) {
            this.status = status;
            this.body = body;
            this.contentType = contentType;
            this.cacheStatus = cacheStatus;
            this.errorMessage = errorMessage;
        }

        public static TileResult ok(byte[] body, String contentType, String cacheStatus) {
            return new TileResult(200, body, contentType, cacheStatus, "");
        }

        public static TileResult error(int status, String errorMessage) {
            return new TileResult(status, null, "application/json;charset=UTF-8", "ERROR", errorMessage);
        }

        public int getStatus() {
            return status;
        }

        public byte[] getBody() {
            return body;
        }

        public String getContentType() {
            return contentType;
        }

        public String getCacheStatus() {
            return cacheStatus;
        }

        public String getErrorMessage() {
            return errorMessage;
        }
    }
}
