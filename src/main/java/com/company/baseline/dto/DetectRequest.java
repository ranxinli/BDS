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
}

