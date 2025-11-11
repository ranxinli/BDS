package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_info")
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

