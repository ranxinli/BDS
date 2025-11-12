package com.company.baseline.config;

import com.company.baseline.enums.MatchType;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

@MappedTypes(MatchType.class)
public class MatchTypeHandler extends BaseTypeHandler<MatchType> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, MatchType parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setString(i, parameter.getCode());
    }

    @Override
    public MatchType getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return MatchType.fromCode(rs.getString(columnName));
    }

    @Override
    public MatchType getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return MatchType.fromCode(rs.getString(columnIndex));
    }

    @Override
    public MatchType getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return MatchType.fromCode(cs.getString(columnIndex));
    }
}
