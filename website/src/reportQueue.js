export const REPORT_QUEUE_KEY = 'fire-pending-report';
export const REPORT_QUEUE_TTL_MS = 24 * 60 * 60 * 1000;

function fallbackId() {
  return Array.from({ length: 4 }, () => Math.floor(Math.random() * 0x100000000).toString(16).padStart(8, '0')).join('');
}

export function createIdempotencyKey() {
  const id = globalThis.crypto?.randomUUID?.() || fallbackId();
  return `fire-${id}`;
}

export function createPendingReport(payload, previous, now = Date.now()) {
  const samePayload = previous && JSON.stringify(previous.payload) === JSON.stringify(payload);
  return {
    key: samePayload ? previous.key : createIdempotencyKey(),
    payload,
    createdAt: samePayload ? previous.createdAt : now,
  };
}

export function loadPendingReport(storage, now = Date.now()) {
  try {
    const queued = JSON.parse(storage.getItem(REPORT_QUEUE_KEY) || 'null');
    if (!queued) return null;
    if (!queued.key || !queued.payload || !Number.isFinite(queued.createdAt) || now - queued.createdAt > REPORT_QUEUE_TTL_MS) {
      storage.removeItem(REPORT_QUEUE_KEY);
      return null;
    }
    return queued;
  } catch {
    storage.removeItem(REPORT_QUEUE_KEY);
    return null;
  }
}

export function savePendingReport(storage, queued) {
  storage.setItem(REPORT_QUEUE_KEY, JSON.stringify(queued));
}

export function clearPendingReport(storage) {
  storage.removeItem(REPORT_QUEUE_KEY);
}
