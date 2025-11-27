package com.company.baseline.detectHelp;

import com.company.baseline.dto.RepoPathInfo;
import com.company.baseline.exception.BusinessException;
import com.company.baseline.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 仓库操作辅助类
 * 负责处理 Git 仓库的克隆、临时目录管理等操作
 */
@Component
@Slf4j
public class RepositoryHelper {
    
    /**
     * 准备仓库目录（支持指定分支）
     * @param gitPath 远程 Git 地址或本地目录
     * @param branch  目标分支名（为空则默认 main）
     * @param tempDirPath 临时目录路径
     * @return RepoPathInfo 包含路径和是否为临时目录的标识
     */
    public RepoPathInfo prepareRepo(String gitPath, String branch, String tempDirPath) throws Exception {
        File path = new File(gitPath);
        // 判断是否为本地已存在的目录
        if (path.exists() && path.isDirectory()) {
            log.debug("Using local directory: {}", gitPath);
            return new RepoPathInfo(path.toPath(), false); // 本地路径，不需要删除
        }
        // 远程 Git 地址，需要克隆到临时目录
        // 使用配置的临时目录路径（如果未配置则使用系统默认临时目录）
        Path tempBaseDir = Path.of(tempDirPath);
        // 确保临时目录存在
        if (!Files.exists(tempBaseDir)) {
            Files.createDirectories(tempBaseDir);
        }
        Path tmp = Files.createTempDirectory(tempBaseDir, "bds-git-");
        String targetBranch = (branch == null || branch.isBlank()) ? "main" : branch;
        log.info("Cloning remote repository {} branch {} to temporary directory: {} (base temp dir: {})", 
                gitPath, targetBranch, tmp, tempBaseDir);
        try {
            Git.cloneRepository()
                    .setURI(gitPath)
                    .setDirectory(tmp.toFile())
                    .setBranch(targetBranch)
                    .setCloneAllBranches(false)
                    .call()
                    .close();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.GIT_PULL_FAILED);
        }
        return new RepoPathInfo(tmp, true); // 临时目录，需要删除
    }

    /**
     * 安全删除临时目录（处理 Windows 文件锁定问题）
     * 
     * 在 Windows 上，文件句柄可能不会立即释放，导致删除失败。
     * 此方法通过以下策略优化：
     * 1. 强制触发 GC 和文件句柄释放
     * 2. 使用递增延迟重试（500ms, 1000ms, 2000ms）
     * 3. 如果最终失败，记录警告但不抛出异常（清理操作不应影响检测结果）
     * 
     * @param workDir 要删除的临时目录
     */
    public void deleteTempDirectory(Path workDir) {
        if (workDir == null) {
            return;
        }

        // 强制触发 GC，帮助释放文件句柄
        System.gc();
        
        int maxAttempts = 5;
        long[] delays = {500L, 1000L, 2000L, 3000L, 5000L}; // 递增延迟时间（毫秒）
        
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                // 尝试删除目录
                FileUtils.deleteDirectory(workDir.toFile());
                log.debug("Successfully deleted temporary directory: {}", workDir);
                return;
            } catch (Exception e) {
                if (attempt < maxAttempts - 1) {
                    // 不是最后一次尝试，等待后重试
                    long delay = delays[Math.min(attempt, delays.length - 1)];
                    log.debug("Failed to delete temporary directory (attempt {}/{}), retrying after {}ms: {}", 
                            attempt + 1, maxAttempts, delay, workDir);
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        log.warn("Interrupted while waiting to retry directory deletion");
                        break;
                    }
                    // 再次触发 GC
                    System.gc();
                } else {
                    // 最后一次尝试也失败，记录警告但不抛出异常
                    // 这是清理操作，不应该影响检测结果
                    log.warn("Failed to delete temporary directory after {} attempts: {}. " +
                            "The directory may be cleaned up later by the system. Error: {}", 
                            maxAttempts, workDir, e.getMessage());
                    // 尝试标记目录为删除（在 JVM 退出时删除）
                    try {
                        workDir.toFile().deleteOnExit();
                    } catch (Exception ex) {
                        // 忽略标记失败
                    }
                }
            }
        }
    }
}

