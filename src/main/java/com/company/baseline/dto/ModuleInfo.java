package com.company.baseline.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.File;
import java.nio.file.Path;

/**
 * 模块信息封装类
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModuleInfo {
    private String name;
    private Path path;
    private File pomFile;
}