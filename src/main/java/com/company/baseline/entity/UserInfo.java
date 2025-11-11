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

    // Getter methods
    public String getUserId() { return userId; }
    public String getUserName() { return userName; }
    public String getPassWord() { return passWord; }
    public String getPhone() { return phone; }
    public String getRole() { return role; }
    public LocalDateTime getCreateTime() { return createTime; }
    public String getCreateUser() { return createUser; }

    // Setter methods
    public void setUserId(String userId) { this.userId = userId; }
    public void setUserName(String userName) { this.userName = userName; }
    public void setPassWord(String passWord) { this.passWord = passWord; }
    public void setPhone(String phone) { this.phone = phone; }
    public void setRole(String role) { this.role = role; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public void setCreateUser(String createUser) { this.createUser = createUser; }
}

