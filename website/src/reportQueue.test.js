import test from 'node:test';
import assert from 'node:assert/strict';
import { clearPendingReport, createPendingReport, loadPendingReport, REPORT_QUEUE_KEY, savePendingReport } from './reportQueue.js';

function memoryStorage() {
  const values = new Map();
  return {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key),
  };
}

test('an unchanged queued report keeps the same retry key', () => {
  const payload = { phone: '9876543210', village: 'Kargahar' };
  const first = createPendingReport(payload, null, 1000);
  const retry = createPendingReport(payload, first, 2000);
  assert.equal(retry.key, first.key);
  assert.equal(retry.createdAt, first.createdAt);
});

test('editing a queued report gets a new idempotency key', () => {
  const first = createPendingReport({ village: 'Kargahar' }, null, 1000);
  const edited = createPendingReport({ village: 'Purahara' }, first, 2000);
  assert.notEqual(edited.key, first.key);
});

test('pending reports expire after 24 hours and clear from storage', () => {
  const storage = memoryStorage();
  const queued = createPendingReport({ village: 'Kargahar' }, null, 1000);
  savePendingReport(storage, queued);
  assert.equal(loadPendingReport(storage, 1000 + 24 * 60 * 60 * 1000 + 1), null);
  assert.equal(storage.getItem(REPORT_QUEUE_KEY), null);
});

test('a resident can clear the pending report from this browser tab', () => {
  const storage = memoryStorage();
  savePendingReport(storage, createPendingReport({ village: 'Kargahar' }, null, 1000));
  clearPendingReport(storage);
  assert.equal(loadPendingReport(storage, 1000), null);
});
