package com.company.baseline.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DetectRequest {
    @NotBlank(message = "gitPath不能为空")
    private String gitPath;
    @NotBlank(message = "branch不能为空")
    private String branch;
    /**
     * 可选：指定检测所使用的 Spring profile（如 dev/test/prod）
     * 如果为空，后端会尝试从待检测项目的配置文件中解析 spring.profiles.active
     */
    private String profile;
}

