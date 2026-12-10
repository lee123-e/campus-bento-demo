package com.neuedu.reggie.dto.employee;

/** 员工账号查询接口返回的基本资料。 */
public record EmployeeAccountResponse(
        long id,
        String username,
        String displayName
) {
}