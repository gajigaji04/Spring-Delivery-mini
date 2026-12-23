package com.sparta.deliverybackoffice.code;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// 공통코드 관리 API — 권한은 SecurityConfig의 기본 규칙 (조회 ADMIN, 쓰기는 체험 관리자 제외)
@RestController
@RequestMapping("/api/backoffice/code-groups")
public class CommonCodeController {

    private final CommonCodeService service;

    public CommonCodeController(CommonCodeService service) {
        this.service = service;
    }

    @GetMapping
    public List<CodeGroup> getGroups() {
        return service.getGroups();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CodeGroup createGroup(@Valid @RequestBody CodeRequests.CreateGroup request,
                                 Authentication authentication) throws Exception {
        return service.createGroup(request, authentication.getName());
    }

    @PutMapping("/{groupCode}")
    public CodeGroup updateGroup(@PathVariable("groupCode") String groupCode,
                                 @Valid @RequestBody CodeRequests.UpdateGroup request,
                                 Authentication authentication) throws Exception {
        return service.updateGroup(groupCode, request, authentication.getName());
    }

    @GetMapping("/{groupCode}/codes")
    public List<CommonCode> getCodes(@PathVariable("groupCode") String groupCode) throws Exception {
        return service.getCodes(groupCode);
    }

    @PostMapping("/{groupCode}/codes")
    @ResponseStatus(HttpStatus.CREATED)
    public CommonCode createCode(@PathVariable("groupCode") String groupCode,
                                 @Valid @RequestBody CodeRequests.CreateCode request,
                                 Authentication authentication) throws Exception {
        return service.createCode(groupCode, request, authentication.getName());
    }

    @PutMapping("/{groupCode}/codes/{code}")
    public CommonCode updateCode(@PathVariable("groupCode") String groupCode, @PathVariable("code") String code,
                                 @Valid @RequestBody CodeRequests.UpdateCode request,
                                 Authentication authentication) throws Exception {
        return service.updateCode(groupCode, code, request, authentication.getName());
    }
}
