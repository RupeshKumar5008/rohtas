import test from 'node:test';
import assert from 'node:assert/strict';
import { clearPendingReport, createPendingReport, loadPendingReport, PENDING_REPORT_KEY, savePendingReport } from './reportQueue.js';

function secureStore() {
  const values = new Map();
  return {
    getItemAsync: async key => values.get(key) ?? null,
    setItemAsync: async (key, value) => values.set(key, value),
    deleteItemAsync: async key => values.delete(key),
  };
}

test('mobile retry retains the same key for unchanged report details', () => {
  const payload = { phone: '9876543210', village: 'Kargahar' };
  const original = createPendingReport(payload, null, 1000);
  assert.equal(createPendingReport(payload, original, 2000).key, original.key);
});

test('mobile edited report uses a fresh key', () => {
  const original = createPendingReport({ village: 'Kargahar' }, null, 1000);
  assert.notEqual(createPendingReport({ village: 'Purahara' }, original, 2000).key, original.key);
});

test('mobile secure queue expires and can be explicitly cleared', async () => {
  const storage = secureStore();
  const original = createPendingReport({ village: 'Kargahar' }, null, 1000);
  await savePendingReport(storage, original);
  assert.equal((await loadPendingReport(storage, 1000 + 24 * 60 * 60 * 1000 + 1)), null);
  assert.equal(await storage.getItemAsync(PENDING_REPORT_KEY), null);
  await savePendingReport(storage, original);
  await clearPendingReport(storage);
  assert.equal(await storage.getItemAsync(PENDING_REPORT_KEY), null);
});
