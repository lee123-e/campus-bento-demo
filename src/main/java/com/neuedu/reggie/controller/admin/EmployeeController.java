package com.neuedu.reggie.controller.admin;

import com.neuedu.reggie.dto.Result;
import com.neuedu.reggie.dto.employee.EmployeeAccountResponse;
import com.neuedu.reggie.service.EmployeeService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
@RestController
@RequestMapping("/api/admin/employees")
public class EmployeeController {
    private final EmployeeService employees;
    public EmployeeController(EmployeeService employees){
            this.employees=employees;
    }
    @GetMapping
    public ResponseEntity<Result<EmployeeAccountResponse>> findById(
            @RequestParam(name = "id", required = false) String id) {
        // 先以字符串接收，让缺少编号、空值和格式错误统一返回 Result。
        long employeeId;
        try {
            employeeId = Long.parseLong(id == null ? "" : id.trim());
        } catch (NumberFormatException exception) {
            return invalidId();
        }

        if (employeeId < 1) {
            return invalidId();
        }

        return employees.findById(employeeId)
                .map(employee -> ResponseEntity.ok(Result.success(employee)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Result.failure(404, "未找到该员工账号。")));
    }

    private ResponseEntity<Result<EmployeeAccountResponse>> invalidId() {
        return ResponseEntity.badRequest()
                .body(Result.failure(Result.INVALID_REQUEST, "员工编号必须是正整数。"));
    }
}
