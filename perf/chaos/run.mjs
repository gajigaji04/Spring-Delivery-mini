// 결제 장애 실험 — 토스 응답 유실·토스 중단·앱 강제 종료를 넣고, 끝난 뒤 "청구된 돈"과 "기록된 돈"을 1건씩 대조
// 실행 (Docker 실행 중, 저장소 루트): ./gradlew bootJar && node perf/chaos/run.mjs      약 6분
//   ONLY_SLOW=1: 4번(토스 지연)만. CHAOS_JAR_DIR: 다른 jar로 실행 (수정 전후 비교)
//   KEEP=1을 주면 컨테이너를 남김 (Grafana 3000·Prometheus 9090·Alertmanager 9093 확인용)
//   지울 때: docker compose -p delivery-chaos down -v
// 결과 해석은 docs/payment-chaos.md. 하나라도 어긋나면 종료 코드 1
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { startStub } from './toss-stub.mjs';

const APP = 'http://localhost:8097';
const PROMETHEUS = 'http://localhost:9090';
const CUSTOMERS = 20;
const COMPOSE = ['compose', '-p', 'delivery-chaos', '--env-file', 'perf/chaos/chaos.env',
  '-f', 'docker-compose.yml', '-f', 'perf/chaos/compose.chaos.yml', '--profile', 'monitoring'];
// 셸 환경변수가 env 파일보다 우선하므로, 사용자 셸에 실제 값이 있어도 실험에 쓰이지 않게 여기서 덮어씀
const ENV = {
  ...process.env, JWT_SECRET: randomBytes(32).toString('base64'), NOTIFICATION_SENDER: 'log', SLACK_WEBHOOK_URL: '',
  ALERTMANAGER_SLACK_WEBHOOK_URL: 'http://host.docker.internal:18090/slack',
  GRAFANA_ADMIN_PASSWORD: randomBytes(16).toString('hex'),
  DB_USERNAME: 'chaos', DB_PASSWORD: 'chaos', DB_PORT: '5442', REDIS_PORT: '6390', KAFKA_PORT: '9095', APP_PORT: '8097',
};

const docker = (...args) => execFileSync('docker', args, { env: ENV, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] });
const compose = (...args) => docker(...COMPOSE, ...args);
const sql = (query) => compose('exec', '-T', 'db', 'psql', '-U', 'chaos', '-d', 'delivery', '-tAF,', '-c', query)
  .trim().split(/\r?\n/).filter(Boolean).map((line) => line.split(','));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const seconds = (ms) => `${(ms / 1000).toFixed(1)}초`;
const log = (message) => console.log(`[${new Date().toLocaleTimeString('ko-KR', { hour12: false })}] ${message}`);

async function until(what, check, timeoutMs, intervalMs = 1000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    const value = await check();
    if (value) return value;
    await sleep(intervalMs);
  }
  throw new Error(`${what} — ${timeoutMs / 1000}초 안에 끝나지 않음`);
}

async function api(method, path, body, token) {
  const res = await fetch(APP + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) },
    body: body && JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, body: text ? JSON.parse(text) : null };
}

async function ok(...args) {
  const res = await api(...args);
  if (res.status >= 300) throw new Error(`${args[0]} ${args[1]} → ${res.status} ${JSON.stringify(res.body)}`);
  return res.body;
}

async function login(username) {
  const credentials = { username, password: 'chaos-password-1!' };
  await api('POST', '/api/users/signup', credentials); // 두 번째부터는 이미 있음
  return (await ok('POST', '/api/users/login', credentials)).accessToken;
}

const stub = await startStub(18090, process.env.STUB_HOST ?? '127.0.0.1');
const results = [];
const problems = [];
let tokens;
let menuId;

// 주문 → 결제창 정보 → 카드 인증까지 끝낸 결제 준비
async function prepare(count) {
  return Promise.all(Array.from({ length: count }, async (_, i) => {
    const token = tokens[i % tokens.length];
    const order = await ok('POST', '/api/orders', {
      items: [{ menuId, quantity: 1 + (i % 3) }], zipCode: '04524', roadAddress: '서울 중구 세종대로 110',
      detailAddress: `${i}호`,
    }, token);
    const checkout = await ok('POST', '/api/payments/toss/checkout', { orderId: order.id }, token);
    return {
      token, orderId: order.id,
      request: {
        orderId: order.id, tossOrderId: checkout.tossOrderId, amount: checkout.amount,
        paymentKey: stub.authorize(checkout.tossOrderId, checkout.amount),
      },
    };
  }));
}

// 고객이 받은 응답 (앱이 죽으면 연결 끊김)
const confirm = (p) => api('POST', '/api/payments/toss/confirm', p.request, p.token)
  .then((r) => r.body?.code ?? String(r.status), () => '연결 끊김');
const tally = (codes) => Object.entries(Object.groupBy(codes, (c) => c)).map(([c, l]) => `${c} ${l.length}건`).join(', ');

// 청구됐는데 앱에 기록이 없는 돈 — 복구 작업이 없었다면 그대로 남았을 금액
function unrecorded(payments) {
  const recorded = new Set(sql('SELECT pg_payment_key FROM payments WHERE pg_payment_key IS NOT NULL').map(([k]) => k));
  const lost = payments.filter((p) => stub.payments.get(p.request.paymentKey).balance > 0
    && stub.payments.get(p.request.paymentKey).status === 'DONE' && !recorded.has(p.request.paymentKey));
  return { count: lost.length, amount: lost.reduce((sum, p) => sum + p.request.amount, 0) };
}

const allSettled = () => until('승인 시도 결론', () =>
  Number(sql("SELECT count(*) FROM payment_attempts WHERE status IN ('REQUESTED','UNKNOWN')")[0][0]) === 0
  && Number(sql("SELECT count(*) FROM pg_cancel_requests WHERE status <> 'DONE'")[0][0]) === 0, 120_000);
const alerted = (name, since, resolved = false) => until(`알림 ${name}`, () => stub.slack.find((m) =>
  m.at >= since && m.title.endsWith(name) && m.title.startsWith('[해결]') === resolved), 420_000);

async function scenario(name, payments, codes, lost, start) {
  await allSettled();
  const statuses = sql(`SELECT status, count(*) FROM payment_attempts WHERE order_id IN (${
    payments.map((p) => p.orderId)}) GROUP BY status ORDER BY status`).map(([s, c]) => `${s} ${c}`).join(', ');
  results.push({ 실험: name, 결제: payments.length, '고객이 받은 응답': tally(codes),
    '장애 직후 기록 없는 승인': `${lost.count}건 ${lost.amount.toLocaleString()}원`,
    '회복 후 결론까지': seconds(Date.now() - start), '최종 상태': statuses });
  log(`${name} 완료 — ${JSON.stringify(results.at(-1))}`);
}

try {
  log('컨테이너 시작 (delivery-chaos)');
  compose('up', '-d', '--wait', 'db', 'redis', 'kafka', 'app', 'alertmanager', 'prometheus', 'grafana');
  const owner = 'chaosowner';
  await login(owner);
  sql(`UPDATE users SET role = 'OWNER' WHERE username = '${owner}'`);
  const ownerToken = await login(owner);
  const store = await ok('POST', '/api/stores', { name: '장애 실험' }, ownerToken);
  menuId = (await ok('POST', '/api/menus', { storeId: store.id, name: '메뉴', price: 12000 }, ownerToken)).id;
  tokens = await Promise.all(Array.from({ length: CUSTOMERS }, (_, i) => login(`chaoscustomer${i}`)));
  await until('Prometheus 수집', async () => {
    const res = await fetch(`${PROMETHEUS}/api/v1/query?query=up{job="delivery-app"}`).then((r) => r.json());
    return res.data.result[0]?.value[1] === '1';
  }, 60_000);

  let payments;
  let codes;
  if (!process.env.ONLY_SLOW) {
    // 0. 정상
    payments = await prepare(40);
    codes = await Promise.all(payments.map(confirm));
    await scenario('0. 정상', payments, codes, unrecorded(payments), Date.now());

    // 1. 응답 유실: 토스는 승인했는데 응답이 오지 않고, 조회도 안 됨
    payments = await prepare(40);
    let faultAt = Date.now();
    Object.assign(stub.fault, { confirm: 'lost', query: 'down' });
    codes = await Promise.all(payments.map(confirm));
    let lost = unrecorded(payments);
    const pgAlert = await alerted('PgResultUnknown', faultAt);
    log(`Slack 수신: ${pgAlert.title} (장애 시작 ${seconds(pgAlert.at - faultAt)} 뒤)`);
    results.push({ 실험: '알림 PgResultUnknown', '회복 후 결론까지': `장애 시작 ${seconds(pgAlert.at - faultAt)} 뒤 수신` });
    // 고객 행동을 셋으로: 10명은 주문을 취소, 10명은 회복 뒤 같은 요청을 3번 동시에 재시도(복구 작업과 겹침), 나머지는 떠남
    await Promise.all(payments.slice(0, 10).map((p) => ok('PATCH', `/api/orders/${p.orderId}/cancel`, null, p.token)));
    Object.assign(stub.fault, { confirm: 'ok', query: 'ok' });
    let healedAt = Date.now();
    await Promise.all(payments.slice(10, 20).flatMap((p) => [confirm(p), confirm(p), confirm(p)]));
    await scenario('1. 토스 응답 유실', payments, codes, lost, healedAt);

    // 2. 토스 중단: 처리하지 않고 503 → 승인되지 않은 결제는 만료됨
    payments = await prepare(20);
    Object.assign(stub.fault, { confirm: 'down', query: 'down' });
    codes = await Promise.all(payments.map(confirm));
    lost = unrecorded(payments);
    stub.expireUnapproved();
    Object.assign(stub.fault, { confirm: 'ok', query: 'ok' });
    await scenario('2. 토스 중단(503)', payments, codes, lost, Date.now());

    // 3. 앱 강제 종료: 토스는 승인했고 앱은 응답을 받기 전에 죽음
    payments = await prepare(20);
    stub.fault.confirm = 'slow';
    const seen = stub.stats.confirms;
    const inFlight = Promise.all(payments.map(confirm));
    await until('승인 요청 도착', () => stub.stats.confirms - seen >= payments.length, 10_000, 20);
    faultAt = Date.now();
    compose('kill', 'app'); // SIGKILL — 정리할 기회를 주지 않음
    codes = await inFlight;
    lost = unrecorded(payments);
    const downAlert = await alerted('AppDown', faultAt);
    log(`Slack 수신: ${downAlert.title} (종료 ${seconds(downAlert.at - faultAt)} 뒤)`);
    results.push({ 실험: '알림 AppDown', '회복 후 결론까지': `종료 ${seconds(downAlert.at - faultAt)} 뒤 수신` });
    stub.fault.confirm = 'ok';
    compose('up', '-d', '--wait', 'app');
    await scenario('3. 앱 강제 종료', payments, codes, lost, Date.now());
    const resolved = await alerted('AppDown', faultAt, true);
    log(`Slack 수신: ${resolved.title}`);
  }

  // 4. 토스가 느림(2초): 결제 40건이 동시에 기다리는 동안 결제와 상관없는 API가 멈추지 않는지
  payments = await prepare(40);
  stub.fault.confirm = 'slow';
  stub.stats.maxWaiting = 0;
  let waiting = true;
  const started = Date.now();
  const slowConfirms = Promise.all(payments.map(confirm)).finally(() => { waiting = false; });
  let slowest = 0;
  while (waiting) {
    const at = Date.now();
    await ok('GET', '/api/stores');
    slowest = Math.max(slowest, Date.now() - at);
    await sleep(50);
  }
  codes = await slowConfirms;
  stub.fault.confirm = 'ok';
  results.push({ 실험: '4. 토스 지연 2초', 결제: 40, '고객이 받은 응답': tally(codes),
    '최종 상태': `토스 동시 대기 최대 ${stub.stats.maxWaiting}건, 결제 전체 ${seconds(Date.now() - started)}, 그동안 매장 조회 최대 ${slowest}ms` });
  log(results.at(-1)['최종 상태']);
  await allSettled();

  // 대조 — 토스 장부의 모든 결제를 앱 DB와 1건씩
  const rows = new Map(sql(`SELECT pg_payment_key, amount - refunded_amount, order_id FROM payments`)
    .map(([key, net, orderId]) => [key, { net: Number(net), orderId }]));
  let charged = 0;
  let recorded = 0;
  for (const [key, p] of stub.payments) {
    const net = p.approvals > 0 ? p.balance : 0;
    const row = rows.get(key);
    charged += net;
    recorded += row?.net ?? 0;
    if (p.approvals > 1) problems.push(`${key}: ${p.approvals}번 승인됨`);
    if (net !== (row?.net ?? 0)) problems.push(`${key}: 토스 ${net}원 / 앱 ${row?.net ?? '기록 없음'}`);
  }
  if (rows.size > new Set([...rows.values()].map((r) => r.orderId)).size) problems.push('한 주문에 결제가 2건');
  const review = Number(sql("SELECT count(*) FROM payment_attempts WHERE status = 'NEEDS_REVIEW'")[0][0]);
  if (review) problems.push(`운영자 확인 필요 ${review}건`);
  console.table(results);
  console.log(`결제 ${stub.payments.size}건 대조: 토스 청구 ${charged.toLocaleString()}원 / 앱 기록 ${recorded.toLocaleString()}원`);
  console.log(problems.length ? `어긋남 ${problems.length}건\n${problems.join('\n')}` : '어긋남 0건 (누락·이중 청구 없음)');
  console.log('Slack으로 받은 메시지');
  stub.slack.forEach((m) => console.log(`- ${new Date(m.at).toLocaleTimeString('ko-KR', { hour12: false })} ${m.title}\n    ${m.text.trim().replaceAll('\n', '\n    ')}`));
} catch (e) {
  problems.push(e.message);
  console.error(e, e.stderr ?? '');
  try { console.error(compose('logs', '--tail', '40', 'app')); } catch { /* 기동 전 실패 */ }
} finally {
  stub.close();
  if (!process.env.KEEP) compose('down', '-v');
}
process.exitCode = problems.length ? 1 : 0;
