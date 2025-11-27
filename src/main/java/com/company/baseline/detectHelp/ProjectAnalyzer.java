package com.company.baseline.detectHelp;

import com.company.baseline.dto.ModuleInfo;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.FileReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 项目分析辅助类
 * 负责分析项目结构，判断项目类型，获取模块信息等
 */
@Component
@Slf4j
public class ProjectAnalyzer {
    
    /**
     * 判断是否是多模块项目（检查是否有 <modules> 标签）
     */
    public boolean isMultiModuleProject(File rootPom) throws Exception {
        if (!rootPom.exists()) return false;
        MavenXpp3Reader reader = new MavenXpp3Reader();
        Model model = reader.read(new FileReader(rootPom));
        List<String> modules = model.getModules();
        return modules != null && !modules.isEmpty();
    }

    /**
     * 获取所有模块路径（使用 Maven Model API）
     */
    public List<ModuleInfo> getModulePaths(Path workDir) throws Exception {
        List<ModuleInfo> modules = new ArrayList<>();
        
        // 解析根 pom.xml 获取模块列表
        File rootPom = workDir.resolve("pom.xml").toFile();
        MavenXpp3Reader reader = new MavenXpp3Reader();
        Model model = reader.read(new FileReader(rootPom));
        
        List<String> moduleNames = model.getModules();
        if (moduleNames != null && !moduleNames.isEmpty()) {
            for (String moduleName : moduleNames) {
                moduleName = moduleName.trim();
                if (!moduleName.isEmpty()) {
                    Path modulePath = workDir.resolve(moduleName);
                    File modulePom = modulePath.resolve("pom.xml").toFile();
                    
                    if (modulePom.exists()) {
                        modules.add(new ModuleInfo(moduleName, modulePath, modulePom));
                        log.debug("Found module: {} at {}", moduleName, modulePath);
                    } else {
                        log.warn("Module {} declared but pom.xml not found at {}", moduleName, modulePom);
                    }
                }
            }
        }
        
        return modules;
    }
}

