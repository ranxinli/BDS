package com.company.baseline.dto;

import java.io.File;
import java.nio.file.Path;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModuleInfo {
    private String name;
    private Path path;
    private File pomFile;
}
