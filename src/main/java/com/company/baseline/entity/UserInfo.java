package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.time.LocalDateTime;

@Data
@TableName("user_info")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserInfo {
    @TableId
    private String userId;
    private String userName;
    private String passWord;
    private String phone;
    private String role;
    private LocalDateTime createTime;
    private String createUser;


}

