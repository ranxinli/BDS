package com.company.baseline.context;

import java.util.List;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RequestUserInfo {
    private String userId;
    private String username;
    private String role;
    private List<String> authorities;
    private String token;
}
