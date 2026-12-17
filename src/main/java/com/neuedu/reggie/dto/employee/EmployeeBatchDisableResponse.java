package com.neuedu.reggie.dto.employee;

/** 2026-12-17 新增：员工批量停用结果。updatedCount 是实际从启用改为停用的条数。 */
public record EmployeeBatchDisableResponse(int updatedCount) {
}
