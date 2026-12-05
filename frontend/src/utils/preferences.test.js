import test from 'node:test';
import assert from 'node:assert/strict';
import { validatePreferences } from './preferences.js';

test('validatePreferences accepts valid non-sensitive preferences', () => {
  const result = validatePreferences({
    apiBaseUrl: 'http://localhost:8080/api/',
    healthPollingSec: 15,
    alertPollingSec: 30,
    theme: 'light',
    autoRefresh: true,
  });

  assert.equal(result.valid, true);
  assert.equal(result.normalized.apiBaseUrl, 'http://localhost:8080/api');
  assert.equal(result.normalized.healthPollingSec, 15);
  assert.equal(result.normalized.alertPollingSec, 30);
  assert.equal(result.normalized.theme, 'light');
  assert.equal(result.normalized.autoRefresh, true);
});

test('validatePreferences rejects polling intervals under 5 seconds and invalid URLs', () => {
  const result = validatePreferences({
    apiBaseUrl: 'ftp://admin:secret@bad.example/api',
    healthPollingSec: 3,
    alertPollingSec: 2,
    theme: 'dark',
    autoRefresh: false,
  });

  assert.equal(result.valid, false);
  assert.ok(result.errors.apiBaseUrl);
  assert.ok(result.errors.healthPollingSec);
  assert.ok(result.errors.alertPollingSec);
});

test('validatePreferences rejects embedded credentials even on https URLs', () => {
  const result = validatePreferences({
    apiBaseUrl: 'https://user:pass@api.tracenest.local/api',
    healthPollingSec: 10,
    alertPollingSec: 10,
    theme: 'dark',
    autoRefresh: true,
  });

  assert.equal(result.valid, false);
  assert.match(result.errors.apiBaseUrl, /credentials/i);
});
