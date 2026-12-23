-- docker compose용: backoffice 전용 계정을 만들고 권한을 부여 (docker-compose.yml의 backoffice-db)
-- 여러 번 실행해도 결과가 같음 → 시작할 때마다 실행해 grants.sql 변경과 .env의 비밀번호 변경을 반영
-- 비밀번호는 명령줄이 아니라 환경변수로 받음 (프로세스 목록에 남지 않도록)
\set ON_ERROR_STOP on
\getenv password BACKOFFICE_DB_PASSWORD
SELECT 'CREATE ROLE delivery_backoffice LOGIN'
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'delivery_backoffice') \gexec
ALTER ROLE delivery_backoffice PASSWORD :'password';
\ir grants.sql
