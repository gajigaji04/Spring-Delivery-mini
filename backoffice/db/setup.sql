-- docker compose에서 전용 계정을 만들고 권한을 준다.
-- 권한이나 비밀번호가 바뀐 것을 반영하도록 시작할 때마다 실행한다.
-- 비밀번호는 프로세스 목록에 남지 않도록 환경변수로 받는다
\set ON_ERROR_STOP on
\getenv password BACKOFFICE_DB_PASSWORD
SELECT 'CREATE ROLE delivery_backoffice LOGIN'
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'delivery_backoffice') \gexec
ALTER ROLE delivery_backoffice PASSWORD :'password';
\ir grants.sql
