package com.neuedu.reggie.dto.employee;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 2026-12-17 新增：员工批量停用请求。员工 ID 必须是正整数，单批最多 100 个。 */
public record EmployeeBatchDisableRequest(
        @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> ids) {
}
