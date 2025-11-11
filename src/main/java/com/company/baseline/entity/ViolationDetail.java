package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("violation_detail")
public class ViolationDetail {
    @TableId
    private String detailId;
    private String resultId;
    private String ruleId;
    private String configKey;
    private String expectedValue;
    private String actualValue;
    private String violationDesc;

}

