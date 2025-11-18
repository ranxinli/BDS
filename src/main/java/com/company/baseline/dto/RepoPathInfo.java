package com.company.baseline.dto;

import java.nio.file.Path;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RepoPathInfo {
    private Path path;
    private boolean isTemp;
}
