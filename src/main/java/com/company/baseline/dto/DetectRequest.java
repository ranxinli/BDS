package com.company.baseline.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DetectRequest {
    @NotBlank(message = "gitPath不能为空")
    private String gitPath;
    @NotBlank(message = "branch不能为空")
    private String branch;

    public String getGitPath() {
        return gitPath;
    }

    public void setGitPath(String gitPath) {
        this.gitPath = gitPath;
    }

    public String getBranch() {
        return branch;
    }

    public void setBranch(String branch) {
        this.branch = branch;
    }
}

