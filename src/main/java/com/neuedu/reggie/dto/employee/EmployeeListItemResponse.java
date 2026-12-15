package com.neuedu.reggie.dto.employee;

/** Employee list row; only public account fields are returned to the authenticated admin. */
public record EmployeeListItemResponse(long id, String username, String displayName, int status) {
}
