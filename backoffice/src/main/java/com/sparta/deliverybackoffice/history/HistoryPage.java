package com.sparta.deliverybackoffice.history;

import java.util.List;

public record HistoryPage(List<HistoryItem> items, boolean hasNext) {
}
