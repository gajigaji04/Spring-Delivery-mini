-- 가게 소개 — 사장님이 적고 고객 매장 화면에 보이는 문장 (선택)
--   기존 매장과 적지 않은 매장은 NULL. 빈 문자열은 저장하지 않음 (entity.Store.updateInfo)
ALTER TABLE stores ADD COLUMN description varchar(255);
