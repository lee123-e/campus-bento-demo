package com.neuedu.reggie.controller.customer;

import com.neuedu.reggie.dto.Result;
import com.neuedu.reggie.dto.customer.CustomerCodeRequest;
import com.neuedu.reggie.dto.customer.CustomerCodeResponse;
import com.neuedu.reggie.dto.customer.CustomerLoginRequest;
import com.neuedu.reggie.dto.customer.CustomerSessionResponse;
import com.neuedu.reggie.entity.Customer;
import com.neuedu.reggie.exception.BusinessException;
import com.neuedu.reggie.security.CustomerPrincipal;
import com.neuedu.reggie.service.CustomerService;
import com.neuedu.reggie.service.CustomerVerificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

/** 把验证码校验与顾客会话衔接起来，维护顾客端的身份和 CSRF 状态。 */
@RestController
@RequestMapping("/api/customer")
public class CustomerSessionController {

    private static final String CHALLENGE = CustomerSessionController.class.getName() + ".CHALLENGE";

    private final CustomerService customers;
    private final CustomerVerificationService verification;
    private final HttpSessionSecurityContextRepository contexts;
    private final HttpSessionCsrfTokenRepository csrfTokens;
    private final boolean localVerification;

    public CustomerSessionController(CustomerService customers, CustomerVerificationService verification,
                                     HttpSessionSecurityContextRepository contexts, HttpSessionCsrfTokenRepository csrfTokens,
                                     @Value("${reggie.customer.local-verification}") boolean localVerification) {
        this.customers = customers;
        this.verification = verification;
        this.contexts = contexts;
        this.csrfTokens = csrfTokens;
        this.localVerification = localVerification;
    }

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken token) {
        return token;
    }

    @PostMapping("/auth/code")
    public CustomerCodeResponse issueCode(@Valid @RequestBody CustomerCodeRequest input, HttpSession session) {
        // 本地演示直接把验证码返回页面，开关关闭时停止发码。
        if (!localVerification) {
            throw new BusinessException(BusinessException.Reason.SERVICE_UNAVAILABLE, "验证码服务暂未配置。");
        }
        // 发码和登录共用同一把会话锁，避免重发覆盖正在校验的验证码。
        synchronized (WebUtils.getSessionMutex(session)) {
            var previous = (CustomerVerificationService.Challenge) session.getAttribute(CHALLENGE);
            var challenge = verification.issue(previous, input.phone());
            session.setAttribute(CHALLENGE, challenge);
            return new CustomerCodeResponse(challenge.code(), verification.resendDelaySeconds());
        }
    }

    @PostMapping("/auth/login")
    public ResponseEntity<Result<CustomerSessionResponse>> login(
            @Valid @RequestBody(required = false) CustomerLoginRequest input, BindingResult validation,
            HttpServletRequest request, HttpServletResponse response) {
        // 空请求和格式错误先返回 400，未进入验证码校验时不消耗尝试次数。
        if (input == null || validation.hasErrors()) {
            return ResponseEntity.badRequest().body(
                    Result.failure(Result.INVALID_REQUEST, "请填写有效的手机号和六位验证码。"));
        }

        HttpSession session = request.getSession();
        synchronized (WebUtils.getSessionMutex(session)) {
            var challenge = (CustomerVerificationService.Challenge) session.getAttribute(CHALLENGE);
            try {
                verification.verify(challenge, input.phone(), input.code());
            } catch (BusinessException failure) {
                if (failure.reason() != BusinessException.Reason.INVALID_INPUT) {
                    throw failure;
                }
                // 请求格式正确但验证码校验失败，HTTP 仍是 400，响应体用 4001 区分。
                return ResponseEntity.badRequest().body(
                        Result.failure(Result.INVALID_VERIFICATION_CODE, failure.getMessage()));
            }
            session.removeAttribute(CHALLENGE);
            Customer customer = customers.findOrRegister(input.phone());

            // 验证成功后更换会话 ID，防止登录前的会话 ID 被继续利用。
            request.changeSessionId();
            var authentication = UsernamePasswordAuthenticationToken.authenticated(
                    new CustomerPrincipal(customer.id(), customer.phone()), null,
                    List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            contexts.saveContext(context, request, response);
            // 清除登录前的顾客端 CSRF 令牌，让下次写请求使用新令牌。
            csrfTokens.saveToken(null, request, response);
            return ResponseEntity.ok(Result.success(CustomerSessionResponse.from(customer)));
        }
    }

    @GetMapping("/session")
    public CustomerSessionResponse session(@AuthenticationPrincipal CustomerPrincipal customer) {
        return CustomerSessionResponse.from(customers.getProfile(customer.id()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            synchronized (WebUtils.getSessionMutex(session)) {
                session.removeAttribute(CHALLENGE);
                contexts.saveContext(SecurityContextHolder.createEmptyContext(), request, response);
                csrfTokens.saveToken(null, request, response);
            }
        }
        SecurityContextHolder.clearContext();
    }
}
