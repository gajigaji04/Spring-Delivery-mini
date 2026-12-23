package com.sparta.deliverybackoffice.auth;

import org.egovframe.rte.psl.dataaccess.mapper.EgovMapper;

@EgovMapper("userRoleMapper")
public interface UserRoleMapper {

    // 없는 회원이면 null
    String findRoleByUsername(String username);
}
