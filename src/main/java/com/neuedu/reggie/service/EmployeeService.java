package com.neuedu.reggie.service;

import com.neuedu.reggie.dto.employee.EmployeeAccountResponse;
import com.neuedu.reggie.dto.employee.EmployeeListItemResponse;
import com.neuedu.reggie.entity.EmployeeAccount;
import com.neuedu.reggie.exception.BusinessException;
import com.neuedu.reggie.mapper.EmployeeMapper;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmployeeService {

    private final EmployeeMapper employees;

    public EmployeeService(EmployeeMapper employees) {
        this.employees = employees;
    }

    public Optional<EmployeeAccount> findByUsername(String username) {
        return employees.findByUsername(username);
    }

    public EmployeeAccount requireActive(String username) {
        return findByUsername(username)
                .filter(EmployeeAccount::enabled)
                .orElseThrow(() -> new BusinessException(BusinessException.Reason.SESSION_EXPIRED, "登录已失效，请重新登录。"));
    }

    public List<EmployeeListItemResponse> list(String name, Integer status) {
        String normalizedName = name == null ? null : name.strip();
        return employees.list(normalizedName, status);
    }

    // 2026-12-17 新增：员工批量停用。禁止停用当前账号，合并重复 ID 后再更新。
    @Transactional
    public int batchDisable(List<Long> ids, String operatorUsername) {
        EmployeeAccount operator = requireActive(operatorUsername);
        if (ids.contains(operator.id())) {
            throw new BusinessException(BusinessException.Reason.RULE_CONFLICT, "不能停用当前登录的员工账号。");
        }
        return employees.batchDisable(ids.stream().distinct().toList());
    }

    public Optional<EmployeeAccountResponse> findById(long id){
        return employees.findById(id);
    }
}
