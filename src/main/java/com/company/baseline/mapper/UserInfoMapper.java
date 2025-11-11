package com.company.baseline.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.company.baseline.entity.UserInfo;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserInfoMapper extends BaseMapper<UserInfo> {
}

