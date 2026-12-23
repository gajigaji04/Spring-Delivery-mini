package com.sparta.deliverybackoffice.code;

import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

// 공통코드 관리 — 삭제 기능은 없음 (과거 기록이 참조하므로 "사용 안 함"으로만 숨김, V26)
// rollbackFor: eGovFrame의 업무 예외는 체크 예외라, 지정하지 않으면 예외가 나도 커밋됨
@Service
@Transactional(rollbackFor = Exception.class)
public class CommonCodeService extends EgovAbstractServiceImpl {

    private final CommonCodeMapper mapper;
    private final Clock clock;

    public CommonCodeService(CommonCodeMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CodeGroup> getGroups() {
        return mapper.findGroups();
    }

    @Transactional(readOnly = true, rollbackFor = Exception.class)
    public List<CommonCode> getCodes(String groupCode) throws Exception {
        requireGroup(groupCode);
        return mapper.findCodes(groupCode);
    }

    public CodeGroup createGroup(CodeRequests.CreateGroup request, String admin) throws Exception {
        try {
            mapper.insertGroup(request.groupCode(), request.name().strip(), blankToNull(request.description()), now(), admin);
        } catch (DuplicateKeyException e) {
            // 먼저 조회해서 확인하면 동시 요청이 둘 다 통과할 수 있음 → PK 위반으로 판단
            throw processException("code.group.duplicate", new String[]{request.groupCode()}, e);
        }
        return mapper.findGroup(request.groupCode());
    }

    public CodeGroup updateGroup(String groupCode, CodeRequests.UpdateGroup request, String admin) throws Exception {
        int updated = mapper.updateGroup(groupCode, request.name().strip(), blankToNull(request.description()),
                request.version(), now(), admin);
        CodeGroup group = requireGroup(groupCode);
        if (updated == 0) {
            throw processException("code.modified");
        }
        return group;
    }

    public CommonCode createCode(String groupCode, CodeRequests.CreateCode request, String admin) throws Exception {
        requireGroup(groupCode);
        try {
            mapper.insertCode(groupCode, request.code(), request.name().strip(), request.sortOrder(), now(), admin);
        } catch (DuplicateKeyException e) {
            throw processException("code.duplicate", new String[]{request.code()}, e);
        }
        return mapper.findCode(groupCode, request.code());
    }

    public CommonCode updateCode(String groupCode, String code, CodeRequests.UpdateCode request, String admin)
            throws Exception {
        int updated = mapper.updateCode(groupCode, code, request.name().strip(), request.sortOrder(),
                request.enabled(), request.version(), now(), admin);
        CommonCode current = mapper.findCode(groupCode, code);
        if (current == null) {
            throw processException("code.notFound", new String[]{code});
        }
        if (updated == 0) {
            throw processException("code.modified");
        }
        return current;
    }

    private CodeGroup requireGroup(String groupCode) throws Exception {
        CodeGroup group = mapper.findGroup(groupCode);
        if (group == null) {
            throw processException("code.group.notFound", new String[]{groupCode});
        }
        return group;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
