export const PENDING_REPORT_KEY = 'pendingFireReport';
export const REPORT_QUEUE_TTL_MS = 24 * 60 * 60 * 1000;

function randomSuffix() {
  return Array.from({ length: 4 }, () => Math.floor(Math.random() * 0x100000000).toString(16).padStart(8, '0')).join('');
}

export function createIdempotencyKey(now = Date.now()) {
  return `fire-${now.toString(36)}-${randomSuffix()}`;
}

export function createPendingReport(payload, previous, now = Date.now()) {
  const samePayload = previous && JSON.stringify(previous.payload) === JSON.stringify(payload);
  return {
    key: samePayload ? previous.key : createIdempotencyKey(now),
    payload,
    createdAt: samePayload ? previous.createdAt : now,
  };
}

export async function loadPendingReport(storage, now = Date.now()) {
  try {
    const raw = await storage.getItemAsync(PENDING_REPORT_KEY);
    const queued = raw ? JSON.parse(raw) : null;
    if (!queued) return null;
    if (!queued.key || !queued.payload || !Number.isFinite(queued.createdAt) || now - queued.createdAt > REPORT_QUEUE_TTL_MS) {
      await storage.deleteItemAsync(PENDING_REPORT_KEY);
      return null;
    }
    return queued;
  } catch {
    await storage.deleteItemAsync(PENDING_REPORT_KEY).catch(() => {});
    return null;
  }
}

export async function savePendingReport(storage, queued) {
  await storage.setItemAsync(PENDING_REPORT_KEY, JSON.stringify(queued));
}

export async function clearPendingReport(storage) {
  await storage.deleteItemAsync(PENDING_REPORT_KEY);
}
