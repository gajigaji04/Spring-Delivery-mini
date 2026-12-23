package com.sparta.deliverybackoffice.history;

import com.sparta.deliverybackoffice.auth.DemoScope;
import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class HistoryService extends EgovAbstractServiceImpl {

    static final int PAGE_SIZE = 20;
    private static final int MAX_PAGE = 1000; // 뒤로 갈수록 건너뛸 행이 많아져 느려지므로 상한을 둠

    private final HistoryMapper mapper;
    private final DemoScope demoScope;

    public HistoryService(HistoryMapper mapper, DemoScope demoScope) {
        this.mapper = mapper;
        this.demoScope = demoScope;
    }

    @Transactional(readOnly = true)
    public HistoryPage getHistories(HistoryType type, int page, String admin) throws Exception {
        if (page < 0 || page > MAX_PAGE) {
            throw processException("history.page.invalid", new String[]{String.valueOf(MAX_PAGE)});
        }
        // 한 건 더 읽어 다음 페이지가 있는지 판단 (전체 건수를 세지 않음)
        List<HistoryItem> rows = mapper.findHistories(type, demoScope.visibleOwner(admin),
                demoScope.visibleUsernames(admin), PAGE_SIZE + 1, page * PAGE_SIZE);
        return new HistoryPage(rows.subList(0, Math.min(rows.size(), PAGE_SIZE)), rows.size() > PAGE_SIZE);
    }
}
