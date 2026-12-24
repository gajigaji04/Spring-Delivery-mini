// 장애를 넣을 수 있는 가짜 토스 서버 + 가짜 Slack 웹훅 (run.mjs가 같은 프로세스에서 띄움)
// 이 서버의 장부(payments)가 "실제로 청구된 돈" → 실험 끝에 앱 DB와 대조함
import http from 'node:http';
import { randomBytes } from 'node:crypto';

export function startStub(port, host) {
  const payments = new Map();      // paymentKey → { orderId, total, balance, status, approvals }
  const responses = new Map();     // 멱등 키 → 처음 응답
  const slack = [];                // { at, title, text }
  // confirm: ok | lost(승인하고 응답하지 않음) | down(처리하지 않고 503) | slow(승인하고 2초 뒤 응답)
  // query: ok | down
  const fault = { confirm: 'ok', query: 'ok' };
  const stats = { confirms: 0, waiting: 0, maxWaiting: 0 };

  const view = (key, p) => ({
    paymentKey: key, orderId: p.orderId, status: p.status, totalAmount: p.total, balanceAmount: p.balance,
    method: '카드', approvedAt: p.approvedAt,
  });
  const send = (res, status, body) => {
    res.writeHead(status, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(body));
  };
  const error = (res, status, code) => send(res, status, { code, message: code });

  const server = http.createServer(async (req, res) => {
    let raw = '';
    for await (const chunk of req) raw += chunk;
    const body = raw ? JSON.parse(raw) : {};
    const path = new URL(req.url, 'http://stub').pathname;

    if (path === '/slack') {
      for (const a of body.attachments ?? []) slack.push({ at: Date.now(), title: a.title, text: a.text });
      res.end('ok');
      return;
    }
    const idempotencyKey = req.headers['idempotency-key'];
    if (path === '/v1/payments/confirm') {
      stats.confirms += 1;
      const mode = fault.confirm; // 요청이 도착한 순간의 장애를 적용
      if (mode === 'down') return error(res, 503, 'FAILED_INTERNAL_SYSTEM_PROCESSING');
      let result = responses.get(idempotencyKey);
      if (!result) {
        const p = payments.get(body.paymentKey);
        if (!p || p.status !== 'IN_PROGRESS') return error(res, 404, 'NOT_FOUND_PAYMENT_SESSION');
        if (p.orderId !== body.orderId || p.total !== body.amount) return error(res, 400, 'INVALID_REQUEST');
        Object.assign(p, { status: 'DONE', approvals: p.approvals + 1, approvedAt: new Date().toISOString() });
        result = view(body.paymentKey, p);
        responses.set(idempotencyKey, result);
      }
      if (mode === 'lost') return;                                  // 응답하지 않음 → 앱이 시간 초과
      if (mode === 'slow') {
        stats.waiting += 1;
        stats.maxWaiting = Math.max(stats.maxWaiting, stats.waiting);
        await new Promise((r) => setTimeout(r, 2000));
        stats.waiting -= 1;
      }
      return send(res, 200, result);
    }
    const match = path.match(/^\/v1\/payments\/([^/]+)(\/cancel)?$/);
    const p = match && payments.get(decodeURIComponent(match[1]));
    if (!match) return error(res, 404, 'NOT_FOUND');
    if (!match[2] && fault.query === 'down') return error(res, 503, 'FAILED_INTERNAL_SYSTEM_PROCESSING');
    if (!p) return error(res, 404, 'NOT_FOUND_PAYMENT');
    if (match[2]) {
      if (!responses.has(idempotencyKey)) {
        if (p.balance === 0) return error(res, 400, 'ALREADY_CANCELED_PAYMENT');
        p.balance -= body.cancelAmount ?? p.balance;
        p.status = p.balance === 0 ? 'CANCELED' : 'PARTIAL_CANCELED';
        responses.set(idempotencyKey, view(match[1], p));
      }
      return send(res, 200, responses.get(idempotencyKey));
    }
    return send(res, 200, view(match[1], p));
  });

  return new Promise((resolve, reject) => {
    server.on('error', reject);
    server.listen(port, host, () => resolve({
      payments, slack, fault, stats,
      // 고객이 결제창에서 카드 인증을 마친 상태 (승인 전)
      authorize(orderId, total) {
        const key = `chaos_${randomBytes(8).toString('hex')}`;
        payments.set(key, { orderId, total, balance: total, status: 'IN_PROGRESS', approvals: 0, approvedAt: null });
        return key;
      },
      // 승인되지 않은 결제 만료 (토스는 30분 뒤)
      expireUnapproved() {
        for (const p of payments.values()) if (p.status === 'IN_PROGRESS') p.status = 'EXPIRED';
      },
      close() {
        server.closeAllConnections();
        server.close();
      },
    }));
  });
}
