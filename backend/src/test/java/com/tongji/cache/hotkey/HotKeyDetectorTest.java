package com.tongji.cache.hotkey;

import com.tongji.cache.config.CacheProperties;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class HotKeyDetectorTest {
    @Test
    void slidingWindowLevelsAndTtl() {
        CacheProperties props = new CacheProperties();
        props.getHotkey().setWindowSeconds(30);
        props.getHotkey().setSegmentSeconds(10);
        props.getHotkey().setLevelLow(2);
        props.getHotkey().setLevelMedium(4);
        props.getHotkey().setLevelHigh(6);
        props.getHotkey().setExtendLowSeconds(10);
        props.getHotkey().setExtendMediumSeconds(20);
        props.getHotkey().setExtendHighSeconds(30);

        HotKeyDetector detector = new HotKeyDetector(props);

        String key = "k";
        detector.record(key);
        detector.record(key);
        Assertions.assertEquals(2, detector.heat(key));
        Assertions.assertEquals(HotKeyDetector.Level.LOW, detector.level(key));
        Assertions.assertEquals(70, detector.ttlForPublic(60, key));

        detector.record(key);
        detector.record(key);
        Assertions.assertEquals(4, detector.heat(key));
        Assertions.assertEquals(HotKeyDetector.Level.MEDIUM, detector.level(key));
        Assertions.assertEquals(80, detector.ttlForPublic(60, key));

        detector.record(key);
        detector.record(key);
        Assertions.assertEquals(6, detector.heat(key));
        Assertions.assertEquals(HotKeyDetector.Level.HIGH, detector.level(key));
        Assertions.assertEquals(90, detector.ttlForPublic(60, key));

        detector.rotate();
        detector.rotate();
        detector.rotate();
        Assertions.assertTrue(detector.heat(key) >= 0);
    }

    /**
     * 并发计数不丢：8 线程各记 20000 次，总热度必须精确等于 160000。
     * 原实现用 int[] 自增（非原子），这个用例会失败。
     */
    @Test
    void concurrentRecordKeepsExactCount() throws Exception {
        CacheProperties props = new CacheProperties();
        props.getHotkey().setWindowSeconds(30);
        props.getHotkey().setSegmentSeconds(10);
        HotKeyDetector detector = new HotKeyDetector(props);

        int threads = 8;
        int perThread = 20000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    for (int j = 0; j < perThread; j++) {
                        detector.record("hot");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        Assertions.assertTrue(done.await(30, TimeUnit.SECONDS));
        pool.shutdown();

        Assertions.assertEquals(threads * perThread, detector.heat("hot"));
    }

    /**
     * 冷 key 回收：一个完整窗口内零访问的 key 必须在轮转时被清掉，
     * 否则 Map 只增不删、内存无界增长。
     */
    @Test
    void idleKeysAreEvictedAfterFullWindow() {
        CacheProperties props = new CacheProperties();
        props.getHotkey().setWindowSeconds(30);
        props.getHotkey().setSegmentSeconds(10);
        HotKeyDetector detector = new HotKeyDetector(props);

        detector.record("cold");
        Assertions.assertEquals(1, detector.trackedKeyCount());

        // 段数 = 30 / 10 = 3，轮转 3 次后整个窗口都归零
        detector.rotate();
        detector.rotate();
        detector.rotate();

        Assertions.assertEquals(0, detector.heat("cold"));
        Assertions.assertEquals(0, detector.trackedKeyCount());
    }
}

