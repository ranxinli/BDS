package com.company.baseline.executors;

import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 自定义线程池，用于多模块并行检测。
 * 适合4核CPU，自动复用线程，避免资源浪费。
 */
public class BaselineThreadPool {

    private static final Logger log = LoggerFactory.getLogger(BaselineThreadPool.class);

    // CPU核心数
    private static final int CPU_CORES = Runtime.getRuntime().availableProcessors();

    // 自定义线程池
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
            CPU_CORES,                  // 核心线程数
            CPU_CORES * 2,              // 最大线程数
            60L, TimeUnit.SECONDS,      // 空闲线程回收时间
            new LinkedBlockingQueue<>(100), // 队列容量
            new NamedThreadFactory("baseline-check-"), // 自定义线程名
            new ThreadPoolExecutor.CallerRunsPolicy()   // 拒绝策略
    );

    /**
     * 提交异步任务
     */
    public static <T> Future<T> submit(Callable<T> task) {
        return EXECUTOR.submit(task);
    }

    /**
     * 执行Runnable任务
     */
    public static void execute(Runnable task) {
        EXECUTOR.execute(task);
    }

    /**
     * 优雅关闭线程池
     */
    public static void shutdown() {
        log.info("Shutting down BaselineThreadPool...");
        EXECUTOR.shutdown();
    }

    /**
     * 获取线程池实例（用于自定义并发逻辑）
     */
    public static ExecutorService getExecutor() {
        return EXECUTOR;
    }

    /**
     * 自定义线程工厂：命名 + 异常捕获
     */
    private static class NamedThreadFactory implements ThreadFactory {
        private final String prefix;
        private final ThreadFactory defaultFactory = Executors.defaultThreadFactory();
        private int counter = 0;

        NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable r) {
            Thread t = defaultFactory.newThread(r);
            t.setName(prefix + counter++);
            t.setUncaughtExceptionHandler((thread, ex) ->
                    log.error("Thread {} crashed: {}", thread.getName(), ex.getMessage(), ex));
            return t;
        }
    }
}
