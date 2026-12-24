package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.MenuCreateRequest;
import com.sparta.springdeliverymini.dto.MenuResponse;
import com.sparta.springdeliverymini.dto.MenuUpdateRequest;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.Menu;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.MenuRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class MenuService {

    private final MenuRepository menuRepository;
    private final UserRepository userRepository;
    private final StoreService storeService;

    @Transactional
    public MenuResponse createMenu(MenuCreateRequest request, String username) {
        User owner = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        Store store = storeService.getOwnedStore(request.storeId(), owner);

        Menu menu = new Menu(
                request.name(),
                request.price(),
                request.description(),
                store
        );

        return MenuResponse.from(menuRepository.save(menu));
    }

    public Slice<MenuResponse> getMenus(PageQuery pageQuery) {
        return menuRepository.findAllByDeletedFalse(pageQuery.toPageable())
                .map(MenuResponse::from);
    }

    public MenuResponse getMenu(Long id) {
        Menu menu = menuRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                "메뉴가 없습니다."
                        )
                );

        return MenuResponse.from(menu);
    }

    @Transactional
    public MenuResponse putMenu(
            Long id,
            MenuUpdateRequest request,
            String username
    ) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        Menu menu = menuRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                "메뉴가 없습니다."
                        )
                );

        if (!menu.getStore().isOwnedBy(currentUser)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "다른 사장님의 메뉴입니다."
            );
        }

        menu.update(
                request.name(),
                request.price(),
                request.description()
        );

        // updatedAt은 UPDATE 직전에 채워지므로 먼저 flush해야 응답에 새 시각이 들어간다
        menuRepository.flush();

        return MenuResponse.from(menu);
    }

    @Transactional
    public void deleteMenu(Long id, String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        Menu menu = menuRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                "메뉴가 없습니다."
                        )
                );

        if (!menu.getStore().isOwnedBy(currentUser)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "다른 사장님의 메뉴입니다."
            );
        }

        // 기존 주문이 menu_id를 참조하므로 행을 지우지 않는다
        menu.delete();
    }
}
